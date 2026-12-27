/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.StartpageResolver;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.i18n.web.I18nEL;
import jakarta.faces.context.FacesContext;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Karte 3042: start page on the page «Einstellungen» of ROOT (setup.xhtml). Storage and sanitizing lie in {@link HomeSeite}. */
@Component("startseiteSetupBean")
@Scope("session")
@SuppressWarnings("java:S6813") // field injection: session-scoped and serializable (Karte 1273)
public class StartseiteSetupBean implements Serializable {

    @Autowired
    private transient HomeSeite homeSeite;
    @Autowired
    private transient PlaintextSecurity security;
    @Autowired
    private transient ObjectProvider<MenuItemImpl> menue;
    @Autowired
    private transient I18nEL i18n;

    /** Start page as chosen, empty = as configured. */
    @Getter
    @Setter
    private String seite = "";

    /** Karte 3334: show the menu entry «Home». */
    @Getter
    @Setter
    private boolean home = true;

    /** Karte 3087: show the dashboard at all. */
    @Getter
    @Setter
    private boolean dashboard = true;

    /** Content per language, as typed. */
    @Getter
    private final Map<String, String> texte = new HashMap<>();

    /** preRenderView listener: reads fresh on every call of the page, not on a postback. */
    public void onLoad() throws IOException {
        FacesContext faces = FacesContext.getCurrentInstance();
        if (!darf()) {
            faces.getExternalContext().redirect(faces.getExternalContext().getRequestContextPath() + "/"
                    + StartpageResolver.DEFAULT_PAGE);
            faces.responseComplete();
        } else if (!faces.isPostback()) {
            laden();
        }
    }

    void laden() {
        seite = homeSeite.gespeicherteSeite();
        home = homeSeite.isHomeSichtbar();
        dashboard = homeSeite.isDashboardSichtbar();
        getSprachen().forEach(sprache -> texte.put(sprache, homeSeite.inhaltFuerMaske(sprache)));
    }

    public List<String> getSprachen() {
        return HomeSeite.SPRACHEN;
    }

    public int getMaxLaenge() {
        return HomeSeite.MAX_LAENGE;
    }

    public String getKonfiguriert() {
        return homeSeite.seiteDerKonfiguration();
    }

    /** Pages of the menu that can be a start page: link to title, sorted by title. */
    public List<Map.Entry<String, String>> getSeiten() {
        Map<String, String> seiten = new TreeMap<>();
        menue.stream().filter(m -> m.getCommand() != null && !m.getCommand().isBlank()).forEach(m -> {
            String link = m.getCommand().replaceFirst("\\.htm$", ".html");
            if (!StartpageResolver.DEFAULT_PAGE.equals(link) && !HomeSeite.HOME.equals(link) && homeSeite.ablehnung(link) == null) {
                seiten.putIfAbsent(link, i18n.t(m.getTitle()) + " (" + link + ")");
            }
        });
        // Without its own entry the list would show another page for a saved one that no longer exists.
        if (!seite.isBlank() && !StartpageResolver.DEFAULT_PAGE.equals(seite) && !HomeSeite.HOME.equals(seite)) {
            seiten.putIfAbsent(seite, seite + " (" + i18n.t("nicht im Menü") + ")");
        }
        return seiten.entrySet().stream().sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** Exactly what «Home» would show for this text. */
    public String vorschau(String sprache) {
        return HomeSeite.bereinigt(texte.get(sprache));
    }

    public void speichern() {
        if (!darf()) {
            FacesMessages.error(i18n.t("Nur ROOT darf die Startseite ändern."));
            return;
        }
        String grund = homeSeite.ablehnung(seite);
        if (grund != null) {
            FacesMessages.error(i18n.t("Diese Seite gibt es in dieser Anwendung nicht."), seite);
            return;
        }
        for (String sprache : getSprachen()) {
            if (vorschau(sprache).length() > HomeSeite.MAX_LAENGE) {
                FacesMessages.error(i18n.t("Der Inhalt ist zu lang."), sprache + ": " + vorschau(sprache).length() + " / " + HomeSeite.MAX_LAENGE);
                return;
            }
        }
        if (HomeSeite.HOME.equals(seite) && vorschau(HomeSeite.VORGABE).isBlank()) {
            FacesMessages.error(i18n.t("Die eigene Seite braucht einen deutschen Inhalt, er gilt für alle Sprachen ohne eigenen Text."));
            return;
        }
        String wirksam = seite.isBlank() ? getKonfiguriert() : seite;
        if (!dashboard && (HomeSeite.istDashboard(StartpageResolver.safe(wirksam))
                || HomeSeite.HOME.equals(wirksam) && vorschau(HomeSeite.VORGABE).isBlank())) {
            FacesMessages.error(i18n.t("Ohne Dashboard braucht es eine andere Startseite. Zuerst oben eine Seite wählen."));
            return;
        }
        if (!home && StartpageResolver.safe(wirksam).matches("home\\.x?html(\\?.*)?")) {
            FacesMessages.error(i18n.t("Ohne Home braucht es eine andere Startseite. Zuerst oben eine Seite wählen."));
            return;
        }
        homeSeite.speichern(seite, home, dashboard, texte);
        laden();
        FacesMessages.info(i18n.t("Startseite gespeichert, sie gilt sofort."));
    }

    public void zuruecksetzen() {
        if (!darf()) {
            FacesMessages.error(i18n.t("Nur ROOT darf die Startseite ändern."));
            return;
        }
        homeSeite.zuruecksetzen();
        laden();
        FacesMessages.info(i18n.t("Zurückgesetzt, es gilt wieder die Konfiguration der Instanz."));
    }

    private boolean darf() {
        return security.ifGranted("ROLE_ROOT");
    }
}
