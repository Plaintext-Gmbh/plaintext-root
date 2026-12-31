/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.settings.ISettingsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Karte 3340: colour of the tenant, who sets it and what a user sees. */
class FarbeJeMandatTest {

    private static final String FARBE = "oberflaeche.farbe";
    private static final String EIGENE = "oberflaeche.eigene-farbe";

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final ISettingsService settings = mock(ISettingsService.class);
    private final Dienst beans = new Dienst(settings);
    private final FarbeJeMandat farbe = new FarbeJeMandat(security, beans.provider(), new TopbarJeMandat(security, beans.provider(), new Oberflaeche()));
    private final UserPreference wahl = new UserPreference();
    private final UserPreferencesBackingBean benutzer = new UserPreferencesBackingBean();

    private record Dienst(ISettingsService settings) {
        org.springframework.beans.factory.ObjectProvider<ISettingsService> provider() {
            return new StaticListableBeanFactory(Map.of("settings", settings)).getBeanProvider(ISettingsService.class);
        }
    }

    @BeforeEach
    void inAlpha() {
        when(security.getMandat()).thenReturn("alpha");
        User user = new User("kunde", "x", List.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, "x", List.of()));
        ReflectionTestUtils.setField(benutzer, "farbeJeMandat", farbe);
        ReflectionTestUtils.setField(benutzer, "prefs", wahl);
    }

    @AfterEach
    void abmelden() {
        SecurityContextHolder.clearContext();
    }

    private void eigeneWahl(String thema, String hex) {
        wahl.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        wahl.setComponentTheme(thema);
        wahl.setCustomColor(hex);
    }

    @Test
    void ohneEinstellungBleibtAllesWieBisher() {
        assertFalse(benutzer.isFarbeGewaehlt());
        assertTrue(benutzer.isFarbwahlOffen());
        eigeneWahl("custom", "#123456");
        assertTrue(benutzer.isFarbeGewaehlt());
        assertEquals("custom", benutzer.getComponentTheme());
        assertEquals("#123456", benutzer.getCustomColor());
    }

    @Test
    void farbeDesMandatsGiltWoKeineEigeneGewaehltIst() {
        when(settings.getString(FARBE, "alpha")).thenReturn("orange");
        assertTrue(benutzer.isFarbeGewaehlt());
        assertEquals("orange", benutzer.getComponentTheme());
        assertNull(benutzer.getCustomColor());
        when(settings.getString(FARBE, "alpha")).thenReturn("#ABCDEF");
        assertEquals("custom", benutzer.getComponentTheme());
        assertEquals("#ABCDEF", benutzer.getCustomColor());
        eigeneWahl("blue", null);
        assertEquals("blue", benutzer.getComponentTheme());
    }

    @Test
    void abgestellteEigeneFarbeGiltNichtMehrUndFragtNicht() {
        when(settings.getString(EIGENE, "alpha")).thenReturn("false");
        assertFalse(benutzer.isFarbwahlOffen());
        eigeneWahl("custom", "#123456");
        assertFalse(benutzer.isFarbeGewaehlt(), "ohne Farbe des Mandats gilt die der Instanz");
        assertNull(benutzer.getCustomColor());
        when(settings.getString(FARBE, "alpha")).thenReturn("blue");
        assertEquals("blue", benutzer.getComponentTheme());
        assertEquals("#123456", wahl.getCustomColor(), "die Wahl bleibt gespeichert");
        when(security.getMandat()).thenReturn("beta");
        assertEquals("#123456", benutzer.getCustomColor(), "anderes Mandat unberührt");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "red", "#12345", "#123456;}body{display:none", "</style>"})
    void fremderWertInDerEinstellungGiltNicht(String wert) {
        when(settings.getString(FARBE, "alpha")).thenReturn(wert);
        assertNull(farbe.stand().farbe());
    }

    @Test
    void nurAdminUndRootSetzen() {
        assertThrows(AccessDeniedException.class, () -> farbe.setzeFarbe("blue"));
        assertThrows(AccessDeniedException.class, () -> farbe.setzeEigeneErlaubt(true));
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        assertThrows(IllegalArgumentException.class, () -> farbe.setzeFarbe("</style>"));
        verify(settings, never()).setSetting(any(), any(), any(), any(), any());

        farbe.setzeFarbe("blue");
        verify(settings).setSetting(eq(FARBE), eq("alpha"), eq("blue"), eq("STRING"), anyString());
        verify(settings, never()).setSetting(eq(EIGENE), any(), any(), any(), any());
        farbe.setzeEigeneErlaubt(false);
        verify(settings).setSetting(eq(EIGENE), eq("alpha"), eq("false"), eq("BOOLEAN"), anyString());

        when(settings.exists(FARBE, "alpha")).thenReturn(true);
        farbe.setzeFarbe("");
        verify(settings).deleteSetting(FARBE, "alpha");

        when(security.getMandat()).thenReturn("global");
        assertThrows(AccessDeniedException.class, () -> farbe.setzeFarbe("blue"), "der Wert für alle gehört ROOT");
    }
}
