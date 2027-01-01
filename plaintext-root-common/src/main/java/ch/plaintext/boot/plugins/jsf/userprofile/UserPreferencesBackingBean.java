/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.userprofile;
import ch.plaintext.boot.plugins.jsf.oberflaeche.FarbeJeMandat;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.startseite.StartseitenLayout;
import ch.plaintext.boot.table.TableState;
import jakarta.annotation.PostConstruct;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.primefaces.PrimeFaces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.stereotype.Component;
import org.springframework.util.SerializationUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Session-scoped bean for managing user preferences with PrimeFaces integration.
 * Refactored to use composition instead of duplicating fields from UserPreference.
 *
 * REFACTORED: Removed field duplication - now delegates to UserPreference instance.
 * Single source of truth: all preference data stored in 'prefs' field.
 *
 * <h2>Why field injection stays here (java:S6813, card 1273)</h2>
 *
 * <p>This bean is <b>session-scoped and serializable</b> — the one case in which constructor
 * injection is the wrong answer. On a deserialization <b>no constructor runs</b>: a service
 * field set only through the
 * constructor stays {@code null} forever, and being {@code final} nothing can set it afterwards,
 * not even the context. A {@code NotSerializableException} would thereby turn into a permanent
 * {@code NullPointerException} (cards 915/1246). Field injection ({@code @Autowired}, not
 * {@code final}) lets the context refill the field after a deserialization — that is the house
 * rule, and {@code PlaintextSessionBeanSerialisierbarTest} enforces it as a build-breaking
 * guard.</p>
 *
 * <p>{@code java:S6813} demands the exact opposite at these fields, so both cannot hold at once.
 * The guard wins: it protects against a defect that is silent and permanent, the rule protects a
 * style. The suppression sits on the class because every injected service of such a bean falls
 * under the house rule — card 1273 carries the measurement and the decision.</p>
 */
@Slf4j
@Scope(value = "session", proxyMode = ScopedProxyMode.TARGET_CLASS)
@Component("userPreferencesBackingBean")
@SuppressWarnings("java:S6813") // begruendet im Klassenkommentar oben (Karte 1273) — nicht umbauen
public class UserPreferencesBackingBean implements Serializable {

    /** Name, den Spring Security einem nicht angemeldeten Aufruf gibt. */
    static final String ANONYM = "anonymousUser";

    private static final String LIGHT = "light";
    private static final FarbeJeMandat.Stand OHNE_MANDAT = new FarbeJeMandat.Stand(null, true);
    private static final String LAYOUT_MENU = "layout-menu";
    private static final String LAYOUT_TOPBAR = "layout-topbar";
    private static final String LAYOUT_HORIZONTAL = "layout-horizontal";

    @Autowired
    private transient UserPrefsSimpleStorage storage;

    /** Karte 3340; missing where an application does not scan the package. */
    @Autowired(required = false)
    private transient FarbeJeMandat farbeJeMandat;

    /** Sprache vor der Anmeldung und fuer neue Benutzer (Karte 2042: die oeffentliche Demo spricht Englisch). */
    @Value("${plaintext.i18n.default-language:de}")
    private String defaultLanguage = "de";

    /** Karte 2566: hell/dunkel fuer Anonyme und neue Benutzer ({@code plaintext.oberflaeche.standard-modus}). */
    @Value("${plaintext.oberflaeche.standard-modus:}")
    private String standardModus = "";

    /** Karte 2590: nur wo die Instanz den Umschalter vor der Anmeldung zeigt (shorts), übernimmt ein neues Konto die Wahl. */
    @Value("${plaintext.oberflaeche.modus-umschalter:false}")
    private boolean modusUmschalter;

    /**
     * Single source of truth for all user preference data.
     * Replaces previous field duplication.
     * Transient: after a session has been restored it is loaded again.
     *
     * <p>Karte 3449: all requests of the session share this object, and saving walks through its maps. So nobody
     * changes it once it is set; {@link #aendere} replaces it with a changed copy.</p>
     */
    private transient volatile UserPreference prefs;

    /** Each conflict means that another request has saved, so a handful of attempts is enough. */
    private static final int MAX_KONFLIKTE = 10;

    @Getter
    @Setter
    private List<ComponentTheme> componentThemes = new ArrayList<>();

    @PostConstruct
    public void init() {
        laden(angemeldeterBenutzer());

        // Karte 1548: drei Varianten (Begruendung und Rueckfall der gestrichenen sieben in
        // ThemeColorProvider.VARIANTEN / RUECKFALL). Reihenfolge = ThemeColorProvider.VARIANTEN.
        componentThemes.add(new ComponentTheme("Grün", "green", "#2E7D32"));
        componentThemes.add(new ComponentTheme("Blau", "blue", "#2196F3"));
        componentThemes.add(new ComponentTheme("Orange", "orange", "#FF9800"));
    }

    /**
     * Name des angemeldeten Benutzers, oder {@code null} fuer "niemand" — kein Kontext, nicht
     * authentisiert oder anonym ({@code anonymousUser}).
     */
    static String angemeldeterBenutzer() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return null;
        }
        String name = auth.getName();
        return name == null || name.isBlank() || ANONYM.equals(name) ? null : name;
    }

    /**
     * Karte 1336: die Einstellungen <b>des gerade angemeldeten Benutzers</b> — bei jedem Zugriff
     * abgeglichen.
     *
     * <p><b>Warum das noetig ist.</b> Dieses Bean lebt in der Session, und die Session ueberlebt
     * die Anmeldung: Spring Security wechselt nur die Session-Id und nimmt alle Attribute mit
     * ({@code ChangeSessionIdAuthenticationStrategy}). Die Anmeldeseite ruft aber schon
     * {@code #{i18n.t(...)}} auf, und {@code I18nEL} fragt dieses Bean nach der Sprache — es
     * entstand also VOR der Anmeldung, fuer {@code anonymousUser}, und blieb danach so. Jede
     * Einstellung jedes Benutzers, der ueber die Anmeldeseite kam — Theme, Sprache,
     * Tabellenstaende —, landete im selben Datensatz {@code anonymousUser} und galt damit fuer
     * alle. Gefunden am 29.09.2026 vom Zwei-Benutzer-Durchgang
     * ({@code TabellenstandZweiBenutzerPlaywrightIT}): in der Ablage stand nach dem Einrichten
     * durch A genau ein Datensatz, {@code anonymousUser}.</p>
     *
     * <p>Wechselt der angemeldete Name (Anmeldung, Impersonate), werden die Einstellungen des
     * neuen Benutzers geladen. Ohne Anmeldung bleibt es bei einem Stand nur im Speicher, der nie
     * gespeichert wird (siehe {@link #save()}).</p>
     */
    private UserPreference prefs() {
        String benutzer = angemeldeterBenutzer();
        if (benutzer != null && storage != null
                && (prefs == null || !benutzer.equals(prefs.getUniqueId()))) {
            log.info("PREFS-WECHSEL von {} auf {}",
                    prefs == null || prefs.getUniqueId() == null ? "anonym" : Log.mail(prefs.getUniqueId()),
                    Log.mail(benutzer));
            laden(benutzer);
        }
        return prefs;
    }

    /**
     * Laedt die Einstellungen von {@code username}; {@code null} ergibt einen anonymen Stand nur
     * im Speicher — ohne Datensatz, damit nie wieder ein gemeinsamer {@code anonymousUser}
     * entsteht.
     */
    private void laden(String username) {
        UserPreference vorher = prefs;
        if (username == null) {
            UserPreference anonym = new UserPreference();
            anonym.setLanguage(defaultLanguage);
            standardModusSetzen(anonym);
            setzeFallsNochGilt(vorher, anonym);
            return;
        }
        UserPreference geladen = storage.findByUniqueId(username);

        // Load theme from cookie if available (for seamless login experience)
        String cookieTheme = loadThemeFromCookie();

        // Load color theme from cookie if available
        String cookieColor = loadCookieValue("plaintext-color");

        if (geladen != null) {
            log.info("PREFS-INIT user={} componentTheme={} darkMode={} customColor={} farbwahl={}",
                    Log.mail(username), geladen.getComponentTheme(), geladen.getDarkMode(), geladen.getCustomColor(), geladen.getFarbwahl());

            themaAusCookie(geladen, cookieTheme);
            // Beide Schritte laufen immer, erst danach wird entschieden (Karte 1410: aufgeteilt,
            // Reihenfolge und Wirkung wie vorher).
            boolean farbwahlGeaendert = farbwahlNachtragen(geladen, cookieColor);
            boolean themenGeaendert = themenAngleichen(geladen);
            boolean varianteGeaendert = gestricheneVarianteErsetzen(geladen);
            if (setzeFallsNochGilt(vorher, geladen) && (farbwahlGeaendert || themenGeaendert || varianteGeaendert)) {
                save(); // Persist the corrected values
            }
            // Karte 3086: die Datenbank gilt, nicht das Cookie. Vorher schrieb ein altes Cookie eines zweiten Geräts
            // (oder eines anderen Benutzers) seine Farbe zurück. Das Cookie zieht nach, für die Anmeldeseite.
            if (isEigeneFarbeErlaubt() && gewaehlt(geladen)) {
                saveCookie("plaintext-color", geladen.getComponentTheme());
                saveCookie("plaintext-custom-color", geladen.getCustomColor() == null ? "" : geladen.getCustomColor());
            }
        } else {
            geladen = new UserPreference();
            geladen.setUniqueId(username);
            geladen.setLanguage(spracheNeuesKonto(loadCookieValue("plaintext-lang"), defaultLanguage));
            standardModusSetzen(geladen);
            if (modusUmschalter) {
                themaAusCookie(geladen, cookieTheme); // Karte 2590: neues Konto übernimmt die Wahl von vor der Anmeldung
            }
            themenAngleichen(geladen); // Karte 2578: sonst bleiben Topbar und Menü bis zur nächsten Anmeldung hell
            if (setzeFallsNochGilt(vorher, geladen)) {
                save();
            }
        }
    }

    /** Two first requests load at the same time: the later one must not replace what the earlier one has already changed. */
    private synchronized boolean setzeFallsNochGilt(UserPreference vorher, UserPreference neu) {
        if (prefs != vorher) {
            return false;
        }
        prefs = neu;
        return true;
    }

    /**
     * Karte 2612: ein neues Konto spricht die Sprache, die vor der Anmeldung ausdrücklich gewählt wurde (Cookie
     * «plaintext-lang» von Startseite, Registrierung oder Login-Link), sonst die Vorgabe der Instanz.
     */
    static String spracheNeuesKonto(String cookie, String vorgabe) {
        return cookie != null && java.util.List.of("de", "en", "fr", "it").contains(cookie) ? cookie : vorgabe;
    }

    private void standardModusSetzen(UserPreference prefs) {
        if ("dark".equals(standardModus) || LIGHT.equals(standardModus)) {
            prefs.setDarkMode(standardModus);
        }
    }

    /**
     * Theme (hell/dunkel) aus dem Cookie in die Einstellungen uebernehmen, wenn es abweicht (nahtloser
     * Wechsel nach der Anmeldung). Loest fuer sich keine Speicherung aus, wie vor Karte 1410.
     */
    private void themaAusCookie(UserPreference prefs, String cookieTheme) {
        if (cookieTheme != null && !cookieTheme.equals(prefs.getDarkMode())) {
            log.debug("Cookie theme differs from DB '{}', taking it over", prefs.getDarkMode());
            prefs.setDarkMode(cookieTheme);
            prefs.setTopbarTheme(cookieTheme);
            prefs.setMenuTheme(cookieTheme);
            prefs.setLightLogo(!cookieTheme.equals(LIGHT));
        }
    }

    /**
     * Karte 1548: eine gestrichene Farbvariante (z.B. {@code purple}) durch die naechstliegende
     * der drei verbliebenen ersetzen und das zurueckschreiben — sonst stuende der alte Name ewig
     * in der Datenbank und jede Stelle, die ihn liest, muesste den Rueckfall selbst kennen.
     */
    private boolean gestricheneVarianteErsetzen(UserPreference prefs) {
        String gespeichert = prefs.getComponentTheme();
        String gilt = ThemeColorProvider.variante(gespeichert);
        if (gilt == null || gilt.equals(gespeichert)) {
            return false;
        }
        log.info("Farbvariante '{}' gibt es nicht mehr (Karte 1548), ersetzt durch '{}'", gespeichert, gilt);
        prefs.setComponentTheme(gilt);
        return true;
    }

    /**
     * Karte 3086: Konten von vor der Farbwahl einordnen. Eine andere Farbe als die Vorgabe wurde gewählt, ebenso die
     * Vorgabe, wenn das Cookie dieses Browsers sie bestätigt (es entsteht nur beim Wählen). {@code true}, wenn geändert.
     */
    private boolean farbwahlNachtragen(UserPreference prefs, String cookieColor) {
        String farbe = prefs.getComponentTheme();
        if (prefs.getFarbwahl() != null || farbe == null
                || new UserPreference().getComponentTheme().equals(farbe)
                && !farbe.equals(ThemeColorProvider.variante(cookieColor))) {
            return false;
        }
        prefs.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        return true;
    }

    /**
     * Topbar- und Menue-Theme auf {@code darkMode} angleichen (sonst rendern sie falsch) und den alten
     * Vorgabewert {@code menuStatic=false} migrieren; {@code true}, wenn sich etwas geaendert hat.
     */
    private boolean themenAngleichen(UserPreference prefs) {
        boolean geaendert = false;
        if (!prefs.getTopbarTheme().equals(prefs.getDarkMode())) {
            log.debug("Syncing topbarTheme from '{}' to '{}' to match darkMode", prefs.getTopbarTheme(), prefs.getDarkMode());
            prefs.setTopbarTheme(prefs.getDarkMode());
            geaendert = true;
        }
        if (!prefs.getMenuTheme().equals(prefs.getDarkMode())) {
            log.debug("Syncing menuTheme from '{}' to '{}' to match darkMode", prefs.getMenuTheme(), prefs.getDarkMode());
            prefs.setMenuTheme(prefs.getDarkMode());
            geaendert = true;
        }
        // Migration: Set menuStatic to true if it was false (old default)
        if (!prefs.isMenuStatic()) {
            log.debug("Migrating menuStatic from false to true (new default: sidebar expanded)");
            prefs.setMenuStatic(true);
            geaendert = true;
        }
        return geaendert;
    }

    /**
     * Karte 937: remember the width of a draggable splitter.
     *
     * <p><b>Why this method sits here instead of the UI touching the field itself.</b> Setting and
     * saving belong together — a value that is set without {@code save()} is gone at the next
     * login, and that would be exactly the kind of bug nobody notices, because it only shows up
     * the following day. It also puts the range check in ONE place instead of in every calling
     * page.
     *
     * <p><b>The lower bound is the actual point of the check.</b> Without it a tree can be dragged
     * down to 0 pixels — after which the handle can no longer be grabbed, and because the value is
     * persisted, the user locks themselves out for good. A value of {@code 0}, by contrast, stays
     * explicitly allowed: it means "the layout's default" and is the way back.
     *
     * @param bereich {@code "wiki"} or {@code "mail"} — unknown areas are ignored instead of
     *                throwing an exception into an Ajax response
     * @param breite  pixels; 0 resets to the layout default
     */
    /**
     * Request by Daniel, 25.08.2026: remember a table's column selection per user.
     *
     * <p>Built like {@link #merkeTrennerBreite(String, int)} and for the same reason: setting and
     * saving belong together. A selection that only sits in the field is gone at the next login —
     * the bug only shows up the following day, and by then nobody looks here any more.
     *
     * <p>An <b>empty</b> selection is stored like any other: "I want to see none of these columns"
     * is a valid statement and must not silently fall back to the default. That is why
     * {@link #tabellenSpalten(String)} distinguishes "empty" from "never set" ({@code null}).
     *
     * @param tabelle identifier of the table, e.g. {@code "useradmin"}
     * @param spalten the visible column keys; {@code null} is treated as empty
     */
    public void merkeTabellenSpalten(String tabelle, List<String> spalten) {
        if (prefs() == null || tabelle == null || tabelle.isBlank()) {
            log.debug("Spaltenauswahl nicht gespeichert (Tabelle '{}', Einstellungen geladen: {})",
                    tabelle, prefs != null);
            return;
        }
        List<String> kopie = spalten == null ? new ArrayList<>() : new ArrayList<>(spalten);
        aendere(p -> p.getTabellenSpalten().put(tabelle, kopie));
        save();
    }

    /** Karte 2792: Schlüssel des Merkers «Touren aus» in den Benutzer-Einstellungen (Ablage wie die Spaltenauswahl). */
    static final String TOUR = "tour";

    /**
     * Karte 2792 (Entscheid Daniel): Touren je Person aus. Gesetzt, sobald eine Tour zu Ende ist (tour.js meldet es
     * über {@code /api/preferences/tour}), und über den Schalter in den Benutzer-Einstellungen wieder einzuschalten.
     */
    public boolean isTourAus() {
        List<String> tour = tabellenSpalten(TOUR);
        return tour != null && tour.contains("aus");
    }

    /** Karte 2792: Touren aus- oder wieder einschalten (gespeichert je Person). */
    public void setTourAus(boolean aus) {
        merkeTabellenSpalten(TOUR, aus ? List.of("aus") : List.of());
    }

    /** Karte 2792: Schalter «Touren anzeigen» in den Benutzer-Einstellungen. */
    public boolean isTourAn() {
        return !isTourAus();
    }

    public void setTourAn(boolean an) {
        setTourAus(!an);
    }

    /**
     * The remembered column selection of a table.
     *
     * <p>Counterpart to {@link #merkeTabellenSpalten(String, List)}. A return value of
     * {@code null} explicitly means <b>"never set"</b> and must be distinguished from an empty
     * list: the calling table has to interpret {@code null} as its own default, but an empty list
     * as a deliberate choice by the user.
     *
     * @return the stored column keys or {@code null}
     */
    public List<String> tabellenSpalten(String tabelle) {
        if (prefs() == null || tabelle == null) {
            // After a session has been restored, the transient field is empty.
            return null;
        }
        return prefs().getTabellenSpalten().get(tabelle);
    }

    /**
     * Karte 1077: the full display state of a table ({@link TableState}) — the storage behind
     * {@code pt:tableSettings}. Counterpart to {@link #tabellenStand(String)}; built like
     * {@link #merkeTabellenSpalten(String, List)} and for the same reason: setting and saving
     * belong together.
     *
     * <p>The caller ({@code UserPreferenceTableStateStore}) hands in the <b>complete</b> key,
     * tenant included; this class does not know which tenant is active.
     *
     * @param schluessel key of the table state, e.g. {@code "guild42/guild-member"}
     * @param stand      the state to remember; {@code null} removes the entry
     */
    public void merkeTabellenStand(String schluessel, TableState stand) {
        if (prefs() == null || schluessel == null || schluessel.isBlank()) {
            log.debug("Tabellenstand nicht gespeichert (Schluessel '{}', Einstellungen geladen: {})",
                    schluessel, prefs != null);
            return;
        }
        TableState kopie = kopie(stand);
        aendere(p -> {
            if (kopie == null) {
                p.getTabellenStaende().remove(schluessel);
            } else {
                p.getTabellenStaende().put(schluessel, kopie);
            }
        });
        try {
            speichern();
        } catch (DataIntegrityViolationException e) {
            // Karte 2333 (Daniel 17.11.): passen die Staende nicht in die Spalte (vor Karte 2347
            // VARCHAR(30000), seither TEXT), zaehlt der neue - die alten der anderen Tabellen fallen weg, "das ist nicht
            // so schlimm". Jeder andere Fehler laesst sie stehen (Karte 3449).
            aendere(p -> p.getTabellenStaende().keySet().retainAll(java.util.Set.of(schluessel)));
            log.warn("Tabellenstand '{}' nur ohne die uebrigen Staende speicherbar", schluessel);
            save();
        } catch (RuntimeException e) {
            log.error("Error saving user preferences: " + e.getMessage(), e);
        }
    }

    /**
     * The remembered display state of a table, or {@code null} for "never set up" — the caller
     * then starts with the table's defaults (and, in the store, with the fallback to
     * {@link #tabellenSpalten(String)}).
     *
     * <p>Returns a copy: {@code TableSettings} keeps working on it while another request of the same session may be
     * saving (Karte 3449), and hands it back to {@link #merkeTabellenStand(String, TableState)} after every change.
     *
     * @param schluessel key of the table state, tenant included
     * @return the stored state or {@code null}
     */
    public TableState tabellenStand(String schluessel) {
        if (prefs() == null || schluessel == null) {
            // After a session has been restored, the transient field is empty.
            return null;
        }
        return kopie(prefs().getTabellenStaende().get(schluessel));
    }

    /**
     * Karte 1351: remember the start page arrangement — built like
     * {@link #merkeTabellenStand(String, TableState)}: setting and saving belong together.
     *
     * @param schluessel the tenant (empty string without one)
     * @param layout     the arrangement; {@code null} removes it ("Standard wiederherstellen")
     */
    public void merkeStartseite(String schluessel, StartseitenLayout layout) {
        if (prefs() == null || schluessel == null) {
            log.debug("Startseite nicht gespeichert (Schluessel '{}', Einstellungen geladen: {})",
                    schluessel, prefs != null);
            return;
        }
        StartseitenLayout kopie = kopie(layout);
        aendere(p -> {
            if (kopie == null) {
                p.getStartseiten().remove(schluessel);
            } else {
                p.getStartseiten().put(schluessel, kopie);
            }
        });
        save();
    }

    /**
     * The remembered start page arrangement of the tenant, or {@code null} for "never set up".
     *
     * @param schluessel the tenant (empty string without one)
     * @return the stored arrangement or {@code null}
     */
    public StartseitenLayout startseite(String schluessel) {
        if (prefs() == null || schluessel == null) {
            return null;
        }
        return kopie(prefs().getStartseiten().get(schluessel));
    }

    public void merkeTrennerBreite(String bereich, int breite) {
        int wert = breite <= 0 ? 0 : Math.clamp(breite, MIN_TRENNER_PX, MAX_TRENNER_PX);
        if ("wiki".equals(bereich)) {
            aendere(p -> p.setWikiTreeWidth(wert));
        } else if ("mail".equals(bereich)) {
            aendere(p -> p.setMailListWidth(wert));
        } else {
            log.debug("Unbekannter Trenner-Bereich '{}' — ignoriert", bereich);
            return;
        }
        save();
    }

    /**
     * Karte 937: the remembered width of a draggable splitter, {@code 0} = the layout's default.
     *
     * <p><b>Why this method is needed and the page does not read {@code prefs}.</b> The field is
     * private and {@code transient} and therefore unreachable from an EL expression. A page that
     * tries anyway does not fail at compile time but only while rendering — with an
     * {@code ELException} in the middle of a response that has already been sent: the menu is
     * already in place, the content is missing, and what is left in the browser is a white area
     * without any error message. That is exactly how wiki.xhtml failed from 19.08.2026 on.
     *
     * <p>Counterpart to {@link #merkeTrennerBreite(String, int)}: reading and writing share the
     * same area names, so the mapping cannot drift apart in two places.
     *
     * @param bereich {@code "wiki"} or {@code "mail"}
     * @return the remembered width in pixels; {@code 0} for unknown areas and for as long as no
     *         settings are loaded — for the page both mean "use your own default"
     */
    public int trennerBreite(String bereich) {
        if (prefs() == null) {
            // After a session has been restored the transient field is empty: better the
            // layout default than an exception thrown out of an attribute.
            return 0;
        }
        if ("wiki".equals(bereich)) {
            return prefs().getWikiTreeWidth();
        }
        if ("mail".equals(bereich)) {
            return prefs().getMailListWidth();
        }
        log.debug("Unbekannter Trenner-Bereich '{}' — Vorgabe", bereich);
        return 0;
    }

    /** Lower bound: below this the handle can no longer be hit. */
    public static final int MIN_TRENNER_PX = 140;

    /** Upper bound: above this nothing is left for the content. */
    public static final int MAX_TRENNER_PX = 900;

    /**
     * Replaces the settings with a changed copy. The lock covers memory only, never the database: whoever waits here
     * may already hold a connection.
     */
    private void aendere(Consumer<UserPreference> aenderung) {
        if (prefs() == null) {
            return;
        }
        synchronized (this) {
            UserPreference neu = kopie(prefs);
            aenderung.accept(neu);
            prefs = neu;
        }
    }

    private static <T extends Serializable> T kopie(T original) {
        return original == null ? null : SerializationUtils.clone(original);
    }

    /** Saves the settings of this session; {@code false} when they are not in the database afterwards. */
    public boolean save() {
        try {
            return speichern();
        } catch (RuntimeException e) {
            log.error("Error saving user preferences: " + e.getMessage(), e);
            return false;
        }
    }

    /**
     * Karte 3449: several requests of the session save at the same time without waiting for each other. After a
     * conflict ({@code @Version}) this request saves again, with the current state instead of the one from the database,
     * which would drop its own change. If a newer state appeared while it was writing, it writes that one as well;
     * otherwise a slow request could leave an older state behind.
     */
    private boolean speichern() {
        int konflikte = 0;
        while (true) {
            UserPreference aktuell = prefs();
            if (aktuell == null || aktuell.getUniqueId() == null) {
                // Ohne Anmeldung (Anmeldeseite) wird nichts gespeichert — ein Datensatz
                // "anonymousUser" waere der gemeinsame Stand aller, siehe prefs().
                log.debug("Einstellungen ohne angemeldeten Benutzer - nicht gespeichert");
                return false;
            }
            try {
                boolean gespeichert = storage.save(aktuell);
                if (!gespeichert || aktuell == prefs) {
                    return gespeichert;
                }
            } catch (OptimisticLockingFailureException e) {
                if (++konflikte >= MAX_KONFLIKTE) {
                    throw e;
                }
            }
        }
    }

    /**
     * Update fields directly from REST API without triggering PrimeFaces scripts.
     * This is used when the REST API saves preferences - we need to update the
     * session-scoped bean but can't call the normal setters (which use PrimeFaces).
     */
    public void updateFromRestApi(String componentTheme, String darkMode, String menuMode,
                                   String topbarTheme, String menuTheme, String inputStyle,
                                   String menuStatic, String customColor) {
        aendere(p -> {
            if (componentTheme != null && !componentTheme.isEmpty()) {
                p.setComponentTheme(ThemeColorProvider.variante(componentTheme));
                p.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
            }
            wennGesetzt(darkMode, p::setDarkMode);
            wennGesetzt(menuMode, p::setMenuMode);
            wennGesetzt(topbarTheme, p::setTopbarTheme);
            wennGesetzt(menuTheme, p::setMenuTheme);
            wennGesetzt(inputStyle, p::setInputStyle);
            wennGesetzt(menuStatic, v -> p.setMenuStatic(Boolean.parseBoolean(v)));
            if (customColor != null) {
                // Allow empty string to clear custom color
                p.setCustomColor(customColor.isEmpty() ? null : customColor);
            }
        });
        log.debug("✅ Session bean updated via REST API");
    }

    private static void wennGesetzt(String wert, Consumer<String> setter) {
        if (wert != null && !wert.isEmpty()) {
            setter.accept(wert);
        }
    }

    // ==================== Farbwahl (Karte 3086) ====================

    /** Eine Farbe des Benutzers oder seines Mandats (Karte 3340); nur dann geht sie vor die Farbe der Instanz. */
    public boolean isFarbeGewaehlt() {
        return isEigeneFarbeErlaubt() && gewaehlt(prefs()) || mandat().farbe() != null;
    }

    private static boolean gewaehlt(UserPreference prefs) {
        return UserPreference.FARBE_GEWAEHLT.equals(prefs.getFarbwahl());
    }

    /** Karte 3340: das Mandat kann die eigene Farbe abstellen; die gespeicherte Wahl bleibt und gilt danach wieder. */
    public boolean isEigeneFarbeErlaubt() {
        return mandat().eigeneErlaubt();
    }

    private FarbeJeMandat.Stand mandat() {
        return farbeJeMandat == null || angemeldeterBenutzer() == null ? OHNE_MANDAT : farbeJeMandat.stand();
    }

    /** Farbe des Mandats, wo keine eigene gilt; {@code null}, wenn die eigene oder die Vorgabe gilt. */
    private String mandatsfarbe() {
        return isEigeneFarbeErlaubt() && gewaehlt(prefs()) ? null : mandat().farbe();
    }

    /** Auswahl beim ersten Anmelden zeigen: angemeldet und noch nie gefragt. */
    public boolean isFarbwahlOffen() {
        return prefs().getFarbwahl() == null && angemeldeterBenutzer() != null && isEigeneFarbeErlaubt();
    }

    /** «Überspringen»: es bleibt bei der Farbe der Instanz, gefragt wird nicht mehr. */
    public void farbwahlUeberspringen() {
        if (isFarbwahlOffen()) {
            aendere(p -> p.setFarbwahl(UserPreference.FARBE_UEBERSPRUNGEN));
            save();
        }
    }

    // ==================== Custom Color ====================

    public String getCustomColor() {
        String farbe = mandatsfarbe();
        if (farbe != null) {
            return farbe.startsWith("#") ? farbe : null;
        }
        return isEigeneFarbeErlaubt() ? prefs().getCustomColor() : null;
    }

    public void setCustomColor(String customColor) {
        aendere(p -> p.setCustomColor(customColor));
        save();
    }

    // ==================== Color Palette ====================

    /**
     * Returns predefined themes filtered by the user's hidden colors set.
     */
    public List<ComponentTheme> getVisibleComponentThemes() {
        java.util.Set<String> hidden = prefs().getHiddenColors();
        if (hidden == null || hidden.isEmpty()) {
            return componentThemes;
        }
        List<ComponentTheme> visible = new ArrayList<>();
        for (ComponentTheme theme : componentThemes) {
            if (!hidden.contains(theme.getFile())) {
                visible.add(theme);
            }
        }
        return visible;
    }

    /** Adds a colour to the palette; {@code false} when it could not be saved. */
    public boolean farbeHinzufuegen(String name, String hex) {
        aendere(p -> p.getCustomColors().add(new UserPreference.NamedColor(name, hex)));
        return save();
    }

    /** Removes the user's own colour of that name; any other key hides a predefined colour. */
    public boolean farbeEntfernen(String farbe) {
        aendere(p -> {
            if (!p.getCustomColors().removeIf(c -> farbe.equals(c.getName()))) {
                p.getHiddenColors().add(farbe);
            }
        });
        return save();
    }

    /** Shows all hidden predefined colours again. */
    public boolean farbenEinblenden() {
        aendere(p -> p.getHiddenColors().clear());
        return save();
    }

    /**
     * Returns the user's custom named colors.
     */
    public List<UserPreference.NamedColor> getCustomColors() {
        return prefs().getCustomColors();
    }

    /**
     * Returns the set of hidden predefined color names.
     */
    public java.util.Set<String> getHiddenColors() {
        return prefs().getHiddenColors();
    }

    /**
     * Returns true if any predefined colors are hidden.
     */
    public boolean isHasHiddenColors() {
        java.util.Set<String> hidden = prefs().getHiddenColors();
        // Karte 1548: nur verbliebene Varianten zaehlen — eine frueher ausgeblendete, inzwischen
        // gestrichene Farbe wuerde sonst "Show all colors" anbieten, ohne dass etwas erscheint.
        return hidden != null && hidden.stream().anyMatch(ThemeColorProvider.VARIANTEN::contains);
    }

    // ==================== Delegating Getters ====================

    public String getDarkMode() {
        return prefs().getDarkMode();
    }

    public String getDarkMode2() {
        return prefs().getDarkMode();
    }

    public boolean isLightLogo() {
        return prefs().isLightLogo();
    }

    public String getComponentTheme() {
        // Karte 1548: auch ein Stand, der noch nicht neu geladen wurde (Session von vor dem
        // Update), zeigt nie eine gestrichene Variante als ausgewaehlt.
        String farbe = mandatsfarbe();
        if (farbe != null) {
            return farbe.startsWith("#") ? "custom" : farbe;
        }
        return ThemeColorProvider.variante((isEigeneFarbeErlaubt() ? prefs() : new UserPreference()).getComponentTheme());
    }

    public String getMenuTheme() {
        return prefs().getMenuTheme();
    }

    public String getTopbarTheme() {
        return prefs().getTopbarTheme();
    }

    public String getMenuMode() {
        return prefs().getMenuMode();
    }

    public String getInputStyle() {
        return prefs().getInputStyle();
    }

    public boolean isMenuStatic() {
        return prefs().isMenuStatic();
    }

    // ==================== Language ====================

    public String getLanguage() {
        return prefs().getLanguage();
    }

    public void setLanguage(String language) {
        aendere(p -> p.setLanguage(language));
        save();
    }

    // ==================== Computed Properties ====================

    public String getLayout() {
        // Only reference the layout CSS files that actually exist (layout-light.css / layout-dark.css).
        // darkMode is, among other things, taken unchecked from a theme cookie; a deviating value
        // (e.g. "auto"/empty) otherwise produced 'css/layout-<value>.css' -> RES_NOT_FOUND -> the browser
        // discards the stylesheet (strict MIME, application/json) and the layout/the cards break.
        return "dark".equalsIgnoreCase(prefs().getDarkMode()) ? "layout-dark" : "layout-light";
    }

    public String getTheme() {
        return prefs().getComponentTheme() + '-' + prefs().getDarkMode();
    }

    public String getInputStyleClass() {
        return prefs().getInputStyle().equals("filled") ? "ui-input-filled" : "";
    }

    public String getMenuStaticClass() {
        // Only apply layout-static for sidebar mode
        // For horizontal/slim, layout-static doesn't make sense and causes flickering
        if ("layout-sidebar".equals(prefs().getMenuMode()) && prefs().isMenuStatic()) {
            return "layout-static";
        }
        return "";
    }

    // ==================== Setters with PrimeFaces Integration ====================

    public void setDarkMode2(String darkMode) {
        aendere(p -> {
            p.setDarkMode(darkMode);
            p.setMenuTheme(darkMode);
            p.setTopbarTheme(darkMode);
            p.setLightLogo(!darkMode.equals(LIGHT));
        });
        // Update data-theme attribute on HTML element to prevent flash
        PrimeFaces.current().executeScript("document.documentElement.setAttribute('data-theme', '" + darkMode + "')");
        // Save theme to cookie for consistent login experience
        saveCookie("plaintext-theme", darkMode);
        save();
    }

    public void toggleDarkMode() {
        String newTheme = LIGHT.equals(prefs().getDarkMode()) ? "dark" : LIGHT;
        setDarkMode2(newTheme);
    }

    /**
     * Loads the dark mode theme from cookie if available.
     * @return theme value from cookie or null if not found
     */
    private String loadThemeFromCookie() {
        String value = loadCookieValue("plaintext-theme");
        if (value != null && (LIGHT.equals(value) || "dark".equals(value))) {
            return value;
        }
        return null;
    }

    /**
     * Loads a named cookie value.
     * @return cookie value or null if not found
     */
    private String loadCookieValue(String cookieName) {
        try {
            HttpServletRequest request = anfrage();
            if (request == null) {
                return null;
            }

            Cookie[] cookies = request.getCookies();
            if (cookies != null) {
                for (Cookie cookie : cookies) {
                    if (cookieName.equals(cookie.getName())) {
                        String value = cookie.getValue();
                        if (value != null && !value.isEmpty()) {
                            // SECURITY (forensics 23.08.2026): log the name only. This method
                            // reads an ARBITRARY cookie name — anyone who ever points it at a
                            // session or remember-me cookie would otherwise have its value in the log.
                            log.debug("Loaded cookie '{}' ({} Zeichen)", cookieName, value.length());
                            return value;
                        }
                    }
                }
            }
        } catch (Exception e) {
            cookieFehler("loading", cookieName, e);
        }
        return null;
    }

    /**
     * Saves a display preference (light/dark, colour) to a cookie for the login page.
     */
    private void saveCookie(String name, String wert) {
        try {
            HttpServletResponse response = antwort();
            if (response == null || response.isCommitted()) {
                return;
            }

            Cookie cookie = new Cookie(name, wert);
            cookie.setPath("/");
            cookie.setMaxAge(365 * 24 * 60 * 60); // 1 year
            // NOSONAR (S3330): the cookie carries nothing but a display choice (e.g. "dark") and
            // MUST be readable by JavaScript, otherwise the page flickers in the wrong theme while
            // loading. It contains no secret and no session identifier; Secure and SameSite=Lax
            // are set (Karte 458).
            cookie.setHttpOnly(false); // NOSONAR — theme is read client-side via JavaScript
            cookie.setSecure(true);    // HTTPS only; harmless on http://localhost dev
            cookie.setAttribute("SameSite", "Lax");
            response.addCookie(cookie);
            log.debug("Saved cookie {}", name);
        } catch (Exception e) {
            cookieFehler("saving", name, e);
        }
    }

    /** Karte 3450: the page after the login may come from a controller, without JSF. {@code null} outside a request. */
    private static HttpServletRequest anfrage() {
        FacesContext faces = FacesContext.getCurrentInstance();
        if (faces != null) {
            return (HttpServletRequest) faces.getExternalContext().getRequest();
        }
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    private static HttpServletResponse antwort() {
        FacesContext faces = FacesContext.getCurrentInstance();
        if (faces != null) {
            return (HttpServletResponse) faces.getExternalContext().getResponse();
        }
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getResponse() : null;
    }

    /** Without JSF the request may already be over (background work), which is no error. Never logs the value. */
    private static void cookieFehler(String was, String name, Exception e) {
        if (FacesContext.getCurrentInstance() == null) {
            log.debug("No {} of cookie '{}': {}", was, name, e.getClass().getSimpleName());
        } else {
            log.error("Error {} cookie '{}': {}", was, name, e.getMessage(), e);
        }
    }

    public void setComponentTheme(String componentTheme) {
        aendere(p -> {
            p.setComponentTheme(componentTheme);
            p.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        });
        save();
    }

    private static void wechsleBereich(String theme, String bereich) {
        PrimeFaces.current().executeScript("Plaintext.Configurator.changeSectionTheme('" + theme + "' , '" + bereich + "')");
    }

    public void setMenuTheme(String menuTheme) {
        aendere(p -> p.setMenuTheme(menuTheme));
        wechsleBereich(menuTheme, LAYOUT_MENU);
        save();
    }

    public void setTopbarTheme(String topbarTheme) {
        aendere(p -> {
            p.setTopbarTheme(topbarTheme);
            p.setLightLogo(!topbarTheme.equals(LIGHT));
        });

        wechsleBereich(topbarTheme, LAYOUT_TOPBAR);
        if (LAYOUT_HORIZONTAL.equals(prefs().getMenuMode())) {
            wechsleBereich(topbarTheme, LAYOUT_MENU);
        }
        save();
    }

    public void setMenuMode(String menuMode) {
        aendere(p -> p.setMenuMode(menuMode));
        if (LAYOUT_HORIZONTAL.equals(menuMode)) {
            aendere(p -> p.setMenuTheme(p.getTopbarTheme()));
            wechsleBereich(prefs().getMenuTheme(), LAYOUT_MENU);
        }
        PrimeFaces.current().executeScript("Plaintext.Configurator.changeMenuMode('" + menuMode + "')");
        save();
    }

    public void setInputStyle(String inputStyle) {
        aendere(p -> p.setInputStyle(inputStyle));
        PrimeFaces.current().executeScript("Plaintext.Configurator.updateInputStyle('" + inputStyle + "')");
        save();
    }

    public void setMenuStatic(boolean menuStatic) {
        aendere(p -> p.setMenuStatic(menuStatic));
        save();
    }

    public void toggleMenuStatic() {
        aendere(p -> p.setMenuStatic(!p.isMenuStatic()));
        save();
    }

    public void onMenuTypeChange() {
        if (LAYOUT_HORIZONTAL.equals(prefs().getMenuMode())) {
            aendere(p -> p.setMenuTheme(p.getTopbarTheme()));
            wechsleBereich(prefs().getMenuTheme(), LAYOUT_MENU);
        }
        save();
    }

    // ==================== Inner Class ====================

    public static class ComponentTheme implements Serializable {
        String name;
        String file;
        String color;

        public ComponentTheme(String name, String file, String color) {
            this.name = name;
            this.file = file;
            this.color = color;
        }

        public String getName() {
            return this.name;
        }

        public String getFile() {
            return this.file;
        }

        public String getColor() {
            return this.color;
        }
    }

}
