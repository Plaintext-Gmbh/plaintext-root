/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.StartpageResolver;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuLinkZiel;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.ServletContext;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * {@code home.html}, the target of the menu entry «Home» (Karte 3005, ADR 0012). It leads to the start page
 * of the user or of the instance; an instance that sets {@code plaintext.security.startseite: home.html}
 * designs that page itself in {@code startseite.html} (optionally {@code startseite.<language>.html}) next to its
 * {@code application.yml}. The file is read on every call, a change needs no restart.
 */
@Component("homeSeite")
@Slf4j
public class HomeSeite implements MenuLinkZiel {

    static final String HOME = "home.html";

    /** Only for jsoup: relative links need a base to be checked, they are written out unchanged. */
    private static final String BASIS = "https://instanz.invalid/";

    private static final Safelist ERLAUBT = Safelist.relaxed()
            .addTags("section", "article", "header", "footer", "figure", "figcaption", "hr")
            .addAttributes(":all", "class", "id", "lang", "aria-label", "aria-labelledby", "aria-hidden")
            .addAttributes("a", "target")
            .addEnforcedAttribute("a", "rel", "noopener")
            .addProtocols("a", "href", "#")
            .preserveRelativeLinks(true);

    private final PlaintextSecurityProperties securityProperties;
    private final ServletContext servletContext;
    private final ObjectProvider<UserPreferencesBackingBean> benutzer;
    private final ObjectProvider<MenuItemImpl> menue;
    private final Path verzeichnis;

    public HomeSeite(PlaintextSecurityProperties securityProperties, ServletContext servletContext,
                     ObjectProvider<UserPreferencesBackingBean> benutzer, ObjectProvider<MenuItemImpl> menue,
                     @Value("${plaintext.startseite.verzeichnis:${PLAINTEXT_KONFIG_VERZEICHNIS:/data/config}}") String verzeichnis) {
        this.securityProperties = securityProperties;
        this.servletContext = servletContext;
        this.benutzer = benutzer;
        this.menue = menue;
        this.verzeichnis = Path.of(verzeichnis);
    }

    /** Page «Home» leads to: {@link #HOME} only if the instance has a content file, otherwise never itself. */
    public String ziel() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String seite = StartpageResolver.resolve(auth == null ? null : auth.getAuthorities(), servletContext,
                securityProperties.getStartseite());
        if (!seite.matches("home\\.x?html(\\?.*)?")) {
            return gesperrt(seite) ? StartpageResolver.DEFAULT_PAGE : seite;
        }
        return datei(null) == null ? StartpageResolver.DEFAULT_PAGE : HOME;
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
            FacesContext faces = FacesContext.getCurrentInstance();
            faces.getExternalContext().redirect(faces.getExternalContext().getRequestContextPath() + "/" + ziel);
            faces.responseComplete();
        }
    }

    /** The content of the instance in the language of the user, sanitized; empty without a file. */
    public String getInhalt() {
        Path datei = datei(benutzer.getObject().getLanguage());
        if (datei == null) {
            return "";
        }
        try {
            return bereinigt(Files.readString(datei));
        } catch (IOException e) {
            log.warn("Startseite {} nicht lesbar: {}", datei, e.getMessage());
            return "";
        }
    }

    static String bereinigt(String html) {
        return Jsoup.clean(html, BASIS, ERLAUBT, new Document.OutputSettings().prettyPrint(false));
    }

    private Path datei(String sprache) {
        // The language is a user setting and becomes part of a file name.
        if (sprache != null && sprache.matches("[a-z]{2}")) {
            Path uebersetzt = verzeichnis.resolve("startseite." + sprache + ".html");
            if (Files.isRegularFile(uebersetzt)) {
                return uebersetzt;
            }
        }
        Path vorgabe = verzeichnis.resolve("startseite.html");
        return Files.isRegularFile(vorgabe) ? vorgabe : null;
    }
}
