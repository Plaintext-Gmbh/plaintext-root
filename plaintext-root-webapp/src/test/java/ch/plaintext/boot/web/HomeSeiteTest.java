/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3005: start page file of the instance — language, fallback, sanitizing. */
class HomeSeiteTest {

    @TempDir
    Path konfig;

    private final PlaintextSecurityProperties properties = new PlaintextSecurityProperties();
    private final UserPreferencesBackingBean benutzer = mock(UserPreferencesBackingBean.class);

    private final MenuItemImpl shorts = mock(MenuItemImpl.class);

    private final Map<String, String> gespeichert = new HashMap<>();

    @SuppressWarnings("unchecked")
    private HomeSeite seite() {
        ObjectProvider<UserPreferencesBackingBean> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(benutzer);
        ObjectProvider<MenuItemImpl> menue = mock(ObjectProvider.class);
        when(shorts.getCommand()).thenReturn("shorts.htm");
        when(menue.stream()).thenAnswer(i -> Stream.of(shorts));
        return new HomeSeite(properties, null, provider, menue,
                HomeSeiteFixture.provider(HomeSeiteFixture.settings(gespeichert)), konfig.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"home.html", "home.xhtml", "home.html?x=1"})
    void homeOhneDateiFuehrtZumDashboard_nieAufSichSelbst(String startseite) throws IOException {
        properties.setStartseite(startseite);
        assertEquals("index.html", seite().ziel());

        Files.writeString(konfig.resolve("startseite.html"), "x");
        assertEquals("home.html", seite().ziel());
    }

    @Test
    void andereStartseiteDerInstanzGewinnt() throws IOException {
        Files.writeString(konfig.resolve("startseite.html"), "x");
        properties.setStartseite("shorts.html");
        when(shorts.isOn()).thenReturn(true);
        assertEquals("shorts.html", seite().ziel());
        assertEquals("shorts.html", seite().anzeigeLink("home.html"));
        assertEquals("andere.html", seite().anzeigeLink("andere.html"));
    }

    @Test
    void gesperrteStartseite_fuehrtZumDashboard() {
        properties.setStartseite("shorts.html");
        assertEquals("index.html", seite().anzeigeLink("home.html"));
    }

    @Test
    void spracheDesBenutzers_sonstVorgabe_nieEinPfad() throws IOException {
        Files.writeString(konfig.resolve("startseite.html"), "Vorgabe");
        Files.writeString(konfig.resolve("startseite.fr.html"), "Français");
        when(benutzer.getLanguage()).thenReturn("fr", "it", "../fr", null);
        HomeSeite seite = seite();
        assertEquals("Français", seite.getInhalt());
        assertEquals("Vorgabe", seite.getInhalt());
        assertEquals("Vorgabe", seite.getInhalt());
        assertEquals("Vorgabe", seite.getInhalt());
    }

    @Test
    void bausteineBleiben() {
        String html = "<section class=\"pt-start-held\" id=\"a\"><a class=\"pt-start-knopf\" href=\"praesentation.html\" "
                + "rel=\"noopener\">Los</a><a href=\"#a\" rel=\"noopener\">x</a><img src=\"/start/beispiel.webp\" alt=\"b\"></section>";
        assertEquals(html, HomeSeite.bereinigt(html));
    }

    @ParameterizedTest
    @ValueSource(strings = {"<script>boese()</script>", "<img src=\"/x.png\" onerror=\"boese()\">",
            "<a href=\"javascript:boese()\">x</a>", "<iframe src=\"https://boese.example\"></iframe>",
            "<form action=\"https://boese.example\"></form>", "<p style=\"background:url(boese)\">x</p>",
            "<img src=\"https://boese.example/x.png\">", "<img src=\"//boese.example/x.png\">",
            "<img src=\"/\\\\boese.example/x.png\">", "<img src=\" //boese.example/x.png\">", "<img src=\"/\t/boese.example/x.png\">",
            "<object data=\"/boese\"></object>", "<link rel=\"stylesheet\" href=\"/boese.css\">"})
    void aktiverInhaltWirdEntfernt(String html) {
        assertFalse(HomeSeite.bereinigt(html).contains("boese"));
    }

    // ── Karte 3042: saved on the setup page ──

    @Test
    void gespeicherteSeiteGehtDerKonfigurationVor_zuruecksetzenGibtSieFrei() {
        when(shorts.isOn()).thenReturn(true);
        properties.setStartseite("shorts.html");
        HomeSeite seite = seite();
        seite.speichern("index.html", true, true, Map.of());
        assertEquals("index.html", seite.ziel());

        seite.speichern("", true, true, Map.of());
        assertEquals("shorts.html", seite.ziel());

        seite.speichern("home.html", true, true, Map.of("de", "<h1>Eigene</h1>", "fr", "<h1>Propre</h1>"));
        assertEquals("home.html", seite.ziel());

        seite.zuruecksetzen();
        assertEquals("shorts.html", seite.ziel());
        assertEquals(Map.of(), gespeichert);
    }

    @Test
    void gespeicherterInhaltJeSprache_vorDerDatei() throws IOException {
        Files.writeString(konfig.resolve("startseite.html"), "Datei");
        Files.writeString(konfig.resolve("startseite.en.html"), "File");
        HomeSeite seite = seite();
        seite.speichern("home.html", true, true, Map.of("de", "Neu", "fr", "Nouveau"));
        when(benutzer.getLanguage()).thenReturn("de", "fr", "en", "it");
        assertEquals("Neu", seite.getInhalt());
        assertEquals("Nouveau", seite.getInhalt());
        assertEquals("File", seite.getInhalt());
        assertEquals("Neu", seite.getInhalt());
    }

    @Test
    void unveraenderterInhaltDerDatei_wirdNichtFestgeschrieben() throws IOException {
        Files.writeString(konfig.resolve("startseite.html"), "<h1>a</h1>\n<p>b</p>\n");
        HomeSeite seite = seite();
        seite.speichern("", true, true, Map.of("de", "<h1>a</h1>\r\n<p>b</p>\r\n", "en", ""));
        assertEquals(Map.of(), gespeichert);
    }

    @Test
    void bereinigtBeimSpeichernUndBeimAnzeigen() {
        HomeSeite seite = seite();
        seite.speichern("home.html", true, true, Map.of("de", "<p>gut</p><script>boese()</script>"));
        assertEquals("<p>gut</p>", gespeichert.get("startseite.inhalt.de"));

        gespeichert.put("startseite.inhalt.de", "<p>gut</p><script>an der Maske vorbei</script>");
        when(benutzer.getLanguage()).thenReturn("de");
        assertEquals("<p>gut</p>", seite.getInhalt());
    }

    // ── Karte 3087: instance without a dashboard ──

    @Test
    void ohneDashboard_gehtDieStartseiteDerInstanzVor() {
        when(shorts.isOn()).thenReturn(true);
        HomeSeite seite = seite();
        seite.speichern("shorts.html", true, true, Map.of());
        assertTrue(seite.isDashboardSichtbar());
        assertEquals("index.html", seite.ziel(mitStartseite("index.html")));

        seite.speichern("shorts.html", true, false, Map.of());
        assertFalse(seite.isDashboardSichtbar());
        for (String eigene : List.of("index.html", "index.xhtml", "index.html?a=1")) {
            assertEquals("shorts.html", seite.ziel(mitStartseite(eigene)), eigene);
        }
        assertEquals("andere.html", seite.ziel(mitStartseite("andere.html")));

        seite.zuruecksetzen();
        assertTrue(seite.isDashboardSichtbar());
        assertEquals(Map.of(), gespeichert);
    }

    @Test
    void ohneDashboard_undStartseiteGesperrt_bleibtDasDashboardAlsLetzterAusweg() {
        HomeSeite seite = seite();
        seite.speichern("shorts.html", true, false, Map.of());
        assertEquals("index.html", seite.ziel());
    }

    private static Authentication mitStartseite(String startseite) {
        return new UsernamePasswordAuthenticationToken("x", "x",
                List.of(new SimpleGrantedAuthority("PROPERTY_STARTPAGE_" + startseite)));
    }
}
