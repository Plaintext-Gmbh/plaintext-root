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
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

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

    @SuppressWarnings("unchecked")
    private HomeSeite seite() {
        ObjectProvider<UserPreferencesBackingBean> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(benutzer);
        ObjectProvider<MenuItemImpl> menue = mock(ObjectProvider.class);
        when(shorts.getCommand()).thenReturn("shorts.htm");
        when(menue.stream()).thenAnswer(i -> Stream.of(shorts));
        return new HomeSeite(properties, null, provider, menue, konfig.toString());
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
            "<form action=\"https://boese.example\"></form>", "<p style=\"background:url(boese)\">x</p>"})
    void aktiverInhaltWirdEntfernt(String html) {
        assertFalse(HomeSeite.bereinigt(html).contains("boese"));
    }
}
