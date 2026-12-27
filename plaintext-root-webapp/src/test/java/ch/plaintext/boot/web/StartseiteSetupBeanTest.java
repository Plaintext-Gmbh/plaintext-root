/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import ch.plaintext.i18n.web.I18nEL;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3042: who may save the start page, and what is refused. */
class StartseiteSetupBeanTest {

    private final Map<String, String> gespeichert = new HashMap<>();
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final StartseiteSetupBean bean = new StartseiteSetupBean();

    @BeforeEach
    void aufbau() throws Exception {
        ServletContext servletContext = mock(ServletContext.class);
        when(servletContext.getResource("/shorts.xhtml")).thenReturn(URI.create("file:/shorts.xhtml").toURL());
        when(servletContext.getResource("/home.xhtml")).thenReturn(URI.create("file:/home.xhtml").toURL());
        I18nEL i18n = mock(I18nEL.class);
        when(i18n.t(anyString())).thenAnswer(i -> i.getArgument(0));
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        ReflectionTestUtils.setField(bean, "homeSeite", new HomeSeite(new PlaintextSecurityProperties(), servletContext,
                HomeSeiteFixture.provider(null), HomeSeiteFixture.provider(null),
                HomeSeiteFixture.provider(HomeSeiteFixture.settings(gespeichert)), "/gibt-es-nicht"));
        ReflectionTestUtils.setField(bean, "security", security);
        ReflectionTestUtils.setField(bean, "menue", HomeSeiteFixture.provider(HomeSeiteFixture.eintrag("Shorts", "shorts.htm")));
        ReflectionTestUtils.setField(bean, "i18n", i18n);
        bean.laden();
    }

    @Test
    void ohneRoot_wirdNichtsGespeichertOderGeloescht() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        bean.setSeite("shorts.html");
        bean.speichern();
        assertEquals(Map.of(), gespeichert);

        gespeichert.put("startseite.seite", "shorts.html");
        bean.zuruecksetzen();
        assertEquals(Map.of("startseite.seite", "shorts.html"), gespeichert);
    }

    @Test
    void root_speichertUndSetztZurueck() {
        bean.setSeite("shorts.html");
        bean.speichern();
        assertEquals(Map.of("startseite.seite", "shorts.html"), gespeichert);
        bean.zuruecksetzen();
        assertEquals(Map.of(), gespeichert);
        assertEquals("", bean.getSeite());
    }

    @Test
    void unbekannteSeite_eigeneSeiteOhneInhalt_zuLang_werdenAbgelehnt() {
        bean.setSeite("gibtesnicht.html");
        bean.speichern();
        bean.setSeite("home.html");
        bean.speichern();
        bean.getTexte().put("de", "x".repeat(HomeSeite.MAX_LAENGE + 1));
        bean.speichern();
        assertEquals(Map.of(), gespeichert);
    }

    @Test
    void ohneDashboard_nurMitAndererStartseite() {
        bean.setDashboard(false);
        bean.speichern();
        bean.setSeite("index.html");
        bean.speichern();
        assertEquals(Map.of(), gespeichert, "Dashboard aus und zugleich Startseite");

        bean.setSeite("shorts.html");
        bean.speichern();
        assertEquals(Map.of("startseite.seite", "shorts.html", "startseite.dashboard", "false"), gespeichert);
        assertFalse(bean.isDashboard());
        bean.zuruecksetzen();
        assertTrue(bean.isDashboard());
    }

    @Test
    void ohneHome_nurMitAndererStartseite() {
        bean.setHome(false);
        bean.setSeite("home.html");
        bean.getTexte().put("de", "<h1>x</h1>");
        bean.speichern();
        assertEquals(Map.of(), gespeichert, "Home aus und zugleich Startseite");
        bean.getTexte().put("de", "");
        bean.setSeite("shorts.html");
        bean.speichern();
        assertEquals(Map.of("startseite.seite", "shorts.html", "startseite.home", "false"), gespeichert);
        bean.zuruecksetzen();
        assertTrue(bean.isHome());
    }

    @Test
    void auswahl_nenntSeitenDesMenues_undDieGespeicherteAuchWennSieFehlt() {
        assertEquals(List.of(Map.entry("shorts.html", "Shorts (shorts.html)")), bean.getSeiten());
        bean.setSeite("weg.html");
        assertEquals(2, bean.getSeiten().size());
    }
}
