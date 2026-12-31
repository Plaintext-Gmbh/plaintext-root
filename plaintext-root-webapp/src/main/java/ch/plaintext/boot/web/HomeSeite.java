/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.StartpageResolver;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuLinkZiel;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.ServletContext;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * {@code home.html}, the target of the menu entry «Home» (Karte 3005, ADR 0012). It leads to the start page
 * of the user or of the instance; an instance that sets {@code plaintext.security.startseite: home.html}
 * designs that page itself in {@code startseite.html} (optionally {@code startseite.<language>.html}) next to its
 * {@code application.yml}. The file is read on every call, a change needs no restart.
 *
 * <p>Karte 3042: what ROOT saves on the page «Startseite» ({@link StartseiteSetup}) takes precedence over both.
 * It lies in the global settings, is read per request and sanitized on output, whoever wrote it.
 */
@Component("homeSeite")
@Slf4j
public class HomeSeite implements MenuLinkZiel {

    static final String HOME = "home.html";
    /** The content without a translation: {@code startseite.html}, tab «de» on the setup page. */
    static final String VORGABE = "de";
    static final List<String> SPRACHEN = List.of(VORGABE, "en", "fr", "it");
    /** Column length of {@code setting.setting_value}. */
    static final int MAX_LAENGE = 5000;

    private static final String KEY_SEITE = SettingsKeys.STARTSEITE_PREFIX + "seite";
    /** {@code false} = the instance shows no dashboard; not stored while it does (Karte 3087). */
    private static final String KEY_DASHBOARD = SettingsKeys.STARTSEITE_PREFIX + "dashboard";
    /** {@code false} = no menu entry «Home»; not stored while it is shown (Karte 3334). */
    private static final String KEY_HOME = SettingsKeys.STARTSEITE_PREFIX + "home";
    private static final String KEY_INHALT = SettingsKeys.STARTSEITE_PREFIX + "inhalt.";

    /** Only for jsoup: relative links need a base to be checked, they are written out unchanged. */
    private static final String BASIS = "https://instanz.invalid/";

    private static final Safelist ERLAUBT = Safelist.relaxed()
            .addTags("section", "article", "header", "footer", "figure", "figcaption", "hr")
            .addAttributes(":all", "class", "id", "lang", "aria-label", "aria-labelledby", "aria-hidden")
            .addAttributes("a", "target")
            .addEnforcedAttribute("a", "rel", "noopener")
            .addProtocols("a", "href", "#")
            .preserveRelativeLinks(true);

    /** A path of this instance: no scheme, no {@code //host}, no backslash (browsers read it as a slash). */
    private static final Pattern EIGENES_BILD = Pattern.compile("(?!//)[^:\\\\\\p{Cntrl}]+");

    private final PlaintextSecurityProperties securityProperties;
    private final ServletContext servletContext;
    private final ObjectProvider<UserPreferencesBackingBean> benutzer;
    private final ObjectProvider<MenuItemImpl> menue;
    private final ObjectProvider<ISettingsService> einstellungen;
    private final Path verzeichnis;

    public HomeSeite(PlaintextSecurityProperties securityProperties, ServletContext servletContext,
                     ObjectProvider<UserPreferencesBackingBean> benutzer, ObjectProvider<MenuItemImpl> menue,
                     ObjectProvider<ISettingsService> einstellungen,
                     @Value("${plaintext.startseite.verzeichnis:${PLAINTEXT_KONFIG_VERZEICHNIS:/data/config}}") String verzeichnis) {
        this.securityProperties = securityProperties;
        this.servletContext = servletContext;
        this.benutzer = benutzer;
        this.menue = menue;
        this.einstellungen = einstellungen;
        this.verzeichnis = Path.of(verzeichnis);
    }

    /** Page «Home» leads to: {@link #HOME} only if the instance has content for it, otherwise never itself. */
    public String ziel() {
        return ziel(SecurityContextHolder.getContext().getAuthentication());
    }

    /** Like {@link #ziel()}, for {@code /} and the login: the same page, so nobody lands on one closed to him. */
    public String ziel(Authentication auth) {
        String seite = offeneSeite(auth == null ? null : auth.getAuthorities());
        // Without the dashboard an own start page «Dashboard» or one closed to the user gives way to that of the instance.
        return istDashboard(seite) && !isDashboardSichtbar() ? offeneSeite(null) : seite;
    }

    private String offeneSeite(Collection<? extends GrantedAuthority> rechte) {
        String seite = StartpageResolver.resolve(rechte, servletContext,
                gespeichert(KEY_SEITE).orElseGet(securityProperties::getStartseite));
        if (!seite.matches("home\\.x?html(\\?.*)?")) {
            return gesperrt(seite) ? StartpageResolver.DEFAULT_PAGE : seite;
        }
        if (!isHomeSichtbar()) {
            // Karte 3334: an own start page «Home» gives way as well.
            return rechte == null ? StartpageResolver.DEFAULT_PAGE : offeneSeite(null);
        }
        return inhalt(null).isEmpty() ? StartpageResolver.DEFAULT_PAGE : HOME;
    }

    /** Karte 3087: ROOT can switch the dashboard of the instance off on the page «Startseite». */
    public boolean isDashboardSichtbar() {
        return !gespeichert(KEY_DASHBOARD).filter("false"::equals).isPresent();
    }

    /** Karte 3334: the same for the page «Home»; the logo then leads to the start page. */
    public boolean isHomeSichtbar() {
        return !gespeichert(KEY_HOME).filter("false"::equals).isPresent();
    }

    static boolean istDashboard(String seite) {
        return ohneEndung(StartpageResolver.DEFAULT_PAGE).equals(ohneEndung(seite));
    }

    /**
     * The menu entry «Home» links to its target directly: every menu link has to answer 200 without a redirect,
     * the smoke test before a rollout checks exactly that.
     */
    @Override
    public String anzeigeLink(String link) {
        return HOME.equals(link) ? ziel() : link;
    }

    /** The page has menu entries, but none is open to the user: «Home» must not end at «access denied». */
    private boolean gesperrt(String seite) {
        List<MenuItemImpl> eintraege = menue.stream().filter(m -> ohneEndung(seite).equals(ohneEndung(m.getCommand()))).toList();
        return !eintraege.isEmpty() && eintraege.stream().noneMatch(MenuItemImpl::isOn);
    }

    private static String ohneEndung(String link) {
        return link == null ? "" : link.replaceFirst("\\.x?html?(\\?.*)?$", "");
    }

    /** Before rendering {@code home.xhtml}: leave unless the page itself is the start page. */
    public void weiterleiten() throws IOException {
        String ziel = ziel();
        if (!HOME.equals(ziel)) {
            umleiten(ziel);
        }
    }

    /**
     * Before rendering {@code index.xhtml}: leave if the instance shows no dashboard. If no other page is open to the
     * user it stays, nobody is locked out or sent in a circle.
     */
    public void dashboardVerlassen() throws IOException {
        String ziel = ziel();
        if (!isDashboardSichtbar() && !istDashboard(ziel)) {
            umleiten(ziel);
        }
    }

    private static void umleiten(String ziel) throws IOException {
        FacesContext faces = FacesContext.getCurrentInstance();
        faces.getExternalContext().redirect(faces.getExternalContext().getRequestContextPath() + "/" + ziel);
        faces.responseComplete();
    }

    /** The content of the instance in the language of the user, sanitized; empty without content. */
    public String getInhalt() {
        return inhalt(benutzer.getObject().getLanguage()).map(HomeSeite::bereinigt).orElse("");
    }

    // ── Setup page (Karte 3042); the caller checks the role ──────────────────────────────────────────

    /** Start page saved on the setup page, empty = the one from the {@code application.yml} applies. */
    String gespeicherteSeite() {
        return gespeichert(KEY_SEITE).orElse("");
    }

    String seiteDerKonfiguration() {
        return securityProperties.getStartseite();
    }

    /** Content of exactly this language, saved or from the file, without falling back to another language. */
    String inhaltFuerMaske(String sprache) {
        return gespeichert(KEY_INHALT + sprache).or(() -> dateiInhalt(sprache)).orElse("");
    }

    /** Why the page cannot be the start page, {@code null} if it can. */
    String ablehnung(String seite) {
        return StartpageResolver.rejectionReason(seite, servletContext);
    }

    /**
     * Saves page, switches of Home and dashboard and contents (key = language). An empty value and a content equal to the file are not stored, so a
     * later change of the file still counts.
     */
    public void speichern(String seite, boolean home, boolean dashboard, Map<String, String> inhalte) {
        setzen(KEY_SEITE, seite == null ? "" : seite.trim(), "Startseite der Instanz (Root, Einstellungen)");
        setzen(KEY_HOME, home ? "" : "false", "Home anzeigen (Root, Einstellungen)");
        setzen(KEY_DASHBOARD, dashboard ? "" : "false", "Dashboard anzeigen (Root, Einstellungen)");
        inhalte.forEach((sprache, html) -> {
            String sauber = bereinigt(html);
            boolean wieDatei = dateiInhalt(sprache).map(HomeSeite::bereinigt).filter(sauber::equals).isPresent();
            setzen(KEY_INHALT + sprache, wieDatei ? "" : sauber, "Inhalt der Startseite (Root, Einstellungen)");
        });
    }

    /** Deletes everything saved: {@code application.yml} and files apply again. */
    public void zuruecksetzen() {
        setzen(KEY_SEITE, "", null);
        setzen(KEY_HOME, "", null);
        setzen(KEY_DASHBOARD, "", null);
        SPRACHEN.forEach(sprache -> setzen(KEY_INHALT + sprache, "", null));
    }

    private void setzen(String key, String wert, String beschreibung) {
        ISettingsService settings = einstellungen.getObject();
        if (wert.equals(settings.getString(key, SettingsKeys.MANDAT_GLOBAL))) {
            return; // Karte 3448: only what changed is written
        }
        if (!wert.isBlank()) {
            settings.setSetting(key, SettingsKeys.MANDAT_GLOBAL, wert, "STRING", beschreibung);
        } else if (settings.exists(key, SettingsKeys.MANDAT_GLOBAL)) {
            settings.deleteSetting(key, SettingsKeys.MANDAT_GLOBAL);
        }
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) {
            request.removeAttribute(merker(key), RequestAttributes.SCOPE_REQUEST);
        }
    }

    /** Read once per request: menu, logo and page ask for the same value several times (compare Karte 3021). */
    @SuppressWarnings("unchecked")
    private Optional<String> gespeichert(String key) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(merker(key), RequestAttributes.SCOPE_REQUEST) instanceof Optional<?> bekannt) {
            return (Optional<String>) bekannt;
        }
        ISettingsService settings = einstellungen.getIfAvailable();
        Optional<String> wert = Optional.ofNullable(settings == null ? null : settings.getString(key, SettingsKeys.MANDAT_GLOBAL))
                .filter(w -> !w.isBlank());
        if (request != null) {
            request.setAttribute(merker(key), wert, RequestAttributes.SCOPE_REQUEST);
        }
        return wert;
    }

    private static String merker(String key) {
        return HomeSeite.class.getName() + "." + key;
    }

    // ── Content ─────────────────────────────────────────────────────────────────────────────────────

    /** Per language the saved content before the file; a language without content shows the default one. */
    private Optional<String> inhalt(String sprache) {
        // The language is a user setting and becomes part of a file name.
        Optional<String> uebersetzt = sprache != null && sprache.matches("[a-z]{2}")
                ? gespeichert(KEY_INHALT + sprache).or(() -> lesen("startseite." + sprache + ".html"))
                : Optional.empty();
        return uebersetzt.or(() -> gespeichert(KEY_INHALT + VORGABE)).or(() -> lesen("startseite.html"));
    }

    private Optional<String> dateiInhalt(String sprache) {
        Optional<String> datei = lesen("startseite." + sprache + ".html");
        return VORGABE.equals(sprache) ? datei.or(() -> lesen("startseite.html")) : datei;
    }

    private Optional<String> lesen(String name) {
        Path datei = verzeichnis.resolve(name);
        if (!Files.isRegularFile(datei)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(datei));
        } catch (IOException e) {
            log.warn("Startseite {} nicht lesbar: {}", datei, e.getMessage());
            return Optional.empty();
        }
    }

    /** Allowlist plus images of this instance only; line ends as in a file, a browser sends {@code \r\n}. */
    static String bereinigt(String html) {
        if (html == null) {
            return "";
        }
        Document sauber = new Cleaner(ERLAUBT).clean(Jsoup.parseBodyFragment(html.replace("\r\n", "\n").strip(), BASIS));
        sauber.select("img").removeIf(bild -> !EIGENES_BILD.matcher(bild.attr("src").strip()).matches());
        return sauber.outputSettings(new Document.OutputSettings().prettyPrint(false)).body().html();
    }
}
