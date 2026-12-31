/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import ch.plaintext.boot.web.StartseiteSetup.Maske;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karten 3042, 3448: who may save the start page, and what is refused. */
class StartseiteSetupTest {

    private final Map<String, String> gespeichert = new HashMap<>();
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private RedirectAttributes ziel;
    private StartseiteSetup seite;

    @BeforeEach
    void aufbau() throws Exception {
        ServletContext servletContext = mock(ServletContext.class);
        when(servletContext.getResource("/shorts.xhtml")).thenReturn(URI.create("file:/shorts.xhtml").toURL());
        when(servletContext.getResource("/home.xhtml")).thenReturn(URI.create("file:/home.xhtml").toURL());
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        HomeSeite home = new HomeSeite(new PlaintextSecurityProperties(), servletContext, HomeSeiteFixture.provider(null), HomeSeiteFixture.provider(null),
                HomeSeiteFixture.provider(HomeSeiteFixture.settings(gespeichert)), "/gibt-es-nicht");
        seite = new StartseiteSetup(home, security, HomeSeiteFixture.provider(HomeSeiteFixture.eintrag("Shorts", "shorts.htm")));
    }

    private ExtendedModelMap model() {
        ExtendedModelMap m = new ExtendedModelMap();
        seite.zeige(m);
        return m;
    }

    /** @param rest fields that differ from «both menus on, no text» */
    private void speichere(String startseite, String... rest) {
        Map<String, String> werte = new HashMap<>(Map.of("stand", ((Maske) model().get("startseite")).stand(), "seite", startseite, "home", "true", "dashboard", "true"));
        for (int i = 0; i < rest.length; i += 2) {
            if (rest[i + 1] == null) {
                werte.remove(rest[i]);
            } else {
                werte.put(rest[i], rest[i + 1]);
            }
        }
        ziel = new RedirectAttributesModelMap();
        seite.speichern(werte, ziel);
    }

    private boolean abgelehnt() {
        return ((Meldung) ziel.getFlashAttributes().get("hinweis")).fehler() && ziel.getFlashAttributes().containsKey("startseite");
    }

    @Test
    void ohneRootNichts() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        assertTrue(model().isEmpty());
        gespeichert.put("startseite.seite", "shorts.html");
        RedirectAttributes r = new RedirectAttributesModelMap();
        assertThrows(ResponseStatusException.class, () -> seite.speichern(Map.of(), r));
        assertThrows(ResponseStatusException.class, () -> seite.vorschau("de", Map.of(), r));
        assertThrows(ResponseStatusException.class, () -> seite.zuruecksetzen(r));
        assertEquals(Map.of("startseite.seite", "shorts.html"), gespeichert);
    }

    @Test
    void speichertUndSetztZurueck() {
        speichere("shorts.html");
        assertEquals(Map.of("startseite.seite", "shorts.html"), gespeichert);
        seite.zuruecksetzen(new RedirectAttributesModelMap());
        assertEquals(Map.of(), gespeichert);
    }

    @Test
    void ablehnungenBehaltenDieEingabe() {
        speichere("gibtesnicht.html", "text_de", "getippt");
        assertTrue(abgelehnt());
        assertEquals("getippt", ((Maske) ziel.getFlashAttributes().get("startseite")).texte().get("de"));
        speichere("home.html");
        assertTrue(abgelehnt(), "eigene Seite ohne Inhalt");
        speichere("", "text_de", "x".repeat(HomeSeite.MAX_LAENGE + 1));
        assertTrue(abgelehnt(), "zu lang");
        speichere("index.html", "dashboard", null);
        assertTrue(abgelehnt(), "Dashboard aus und zugleich Startseite");
        speichere("home.html", "home", null, "text_de", "<h1>x</h1>");
        assertTrue(abgelehnt(), "Home aus und zugleich Startseite");
        speichere("shorts.html", "stand", "alt");
        assertTrue(abgelehnt(), "inzwischen geändert");
        assertEquals(Map.of(), gespeichert);
    }

    @Test
    void menuepunkteAusNurMitAndererStartseite() {
        speichere("shorts.html", "home", null, "dashboard", null);
        assertEquals(Map.of("startseite.seite", "shorts.html", "startseite.home", "false", "startseite.dashboard", "false"), gespeichert);
    }

    @Test
    @SuppressWarnings("unchecked")
    void auswahlNenntSeitenDesMenuesUndDieGespeicherteAuchWennSieFehlt() {
        assertEquals(List.of(new StartseiteSetup.Seite("shorts.html", "Shorts", true)), model().get("seiten"));
        gespeichert.put("startseite.seite", "weg.html");
        assertEquals(2, ((List<StartseiteSetup.Seite>) model().get("seiten")).size());
    }
}
