/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3388 (Teil 2): who may create and delete passkeys, for the page and the server alike. */
class PasskeyVerwaltungTest {

    private final MyUserRepository konten = mock(MyUserRepository.class);
    private final PasskeyVerwaltung verwaltung = new PasskeyVerwaltung(konten);

    @AfterEach
    void abmelden() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletRequest angemeldet(String name, long vorMillis) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(name, "x", "ROLE_USER"));
        MockHttpServletRequest r = new MockHttpServletRequest("POST", "/webauthn/register/options");
        r.setRequestURI("/webauthn/register/options");
        r.getSession(true).setAttribute(PlaintextAuthenticationSuccessHandler.SESSION_ZEIT, System.currentTimeMillis() - vorMillis);
        return r;
    }

    private MyUserEntity konto(boolean passwordless) {
        MyUserEntity k = new MyUserEntity();
        k.setPasswordless(passwordless);
        return k;
    }

    @Test
    @DisplayName("Nur das frisch angemeldete Konto selbst, auch OpenID-only, nie bei Impersonation")
    void grund() {
        assertNotNull(verwaltung.grund(new MockHttpServletRequest()), "anonym");

        when(konten.findByUsername("a")).thenReturn(konto(false));
        assertNull(verwaltung.grund(angemeldet("a", 0)));
        assertNotNull(verwaltung.grund(angemeldet("a", PasskeyVerwaltung.FRISCH.toMillis() + 1000)), "nicht mehr frisch");

        MockHttpServletRequest impersoniert = angemeldet("a", 0);
        impersoniert.getSession().setAttribute(PlaintextSecurityImpl.SESSION_ORIGINAL_USER_ID, 7L);
        assertNotNull(verwaltung.grund(impersoniert), "wer als a handelt, verwaltet a's Passkeys nicht");

        when(konten.findByUsername("o")).thenReturn(konto(true));
        assertNull(verwaltung.grund(angemeldet("o", 0)), "Karte 3425: auch OpenID-only erstellt eigene Passkeys");
        assertNotNull(verwaltung.grund(angemeldet("niemand", 0)));
    }

    @Test
    @DisplayName("Der Filter schuetzt /webauthn/register und darunter mit 403, alles andere laeuft durch")
    void filter() throws Exception {
        when(konten.findByUsername("a")).thenReturn(konto(false));
        MockHttpServletRequest alt = angemeldet("a", PasskeyVerwaltung.FRISCH.toMillis() + 1000);
        MockHttpServletResponse antwort = new MockHttpServletResponse();
        MockFilterChain kette = new MockFilterChain();
        verwaltung.filter().doFilter(alt, antwort, kette);
        assertEquals(403, antwort.getStatus());
        assertNull(kette.getRequest(), "nicht weitergereicht");

        MockHttpServletRequest frisch = angemeldet("a", 0);
        kette = new MockFilterChain();
        verwaltung.filter().doFilter(frisch, new MockHttpServletResponse(), kette);
        assertNotNull(kette.getRequest());

        MockHttpServletRequest anmeldung = new MockHttpServletRequest("POST", "/login/webauthn");
        anmeldung.setRequestURI("/login/webauthn");
        SecurityContextHolder.clearContext();
        kette = new MockFilterChain();
        verwaltung.filter().doFilter(anmeldung, new MockHttpServletResponse(), kette);
        assertNotNull(kette.getRequest(), "die Anmeldung selbst ist anonym und frei");
    }

    @Test
    @DisplayName("Adresse: rpId ist der Host, ohne brauchbare Adresse bleibt der Weg aus")
    void adresse() {
        ch.plaintext.boot.plugins.adresse.AdressenService adressen = mock(ch.plaintext.boot.plugins.adresse.AdressenService.class);
        ch.plaintext.settings.ISettingsService settings = mock(ch.plaintext.settings.ISettingsService.class);
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<ch.plaintext.settings.ISettingsService> quelle = mock(org.springframework.beans.factory.ObjectProvider.class);
        when(quelle.getIfAvailable()).thenReturn(settings);
        PasskeyAdresse a = new PasskeyAdresse(adressen, quelle);
        org.springframework.test.util.ReflectionTestUtils.setField(a, "adresse", "https://app.example:8443/");
        assertEquals("app.example", a.rpId());
        assertEquals("https://app.example:8443", a.origin());
        assertTrue(a.konfiguriert());
        MockHttpServletRequest r = new MockHttpServletRequest();
        when(adressen.ort(r)).thenReturn(new ch.plaintext.boot.plugins.adresse.AdressenService.Ort(null, true));
        assertTrue(a.hier(r), "eigene Adresse");
        when(adressen.ort(r)).thenReturn(new ch.plaintext.boot.plugins.adresse.AdressenService.Ort("kunde", true));
        assertFalse(a.hier(r), "Mandatsadresse (Karte 3280)");
        when(adressen.ort(r)).thenReturn(new ch.plaintext.boot.plugins.adresse.AdressenService.Ort(null, true));

        for (String leer : new String[] {"", "   ", "app.example", "https://", "http://[::x", "http://app.example"}) {
            org.springframework.test.util.ReflectionTestUtils.setField(a, "adresse", leer);
            assertFalse(a.konfiguriert(), "'" + leer + "'");
            assertNull(a.origin());
            assertFalse(a.hier(r));
        }

        // Karte 3425: baseurl is only proposed, what ROOT entered counts at once, the configuration wins
        org.springframework.test.util.ReflectionTestUtils.setField(a, "baseurl", "http://192.0.2.7:1132");
        assertEquals("", a.vorschlag(), "keine IP vorschlagen");
        org.springframework.test.util.ReflectionTestUtils.setField(a, "baseurl", "https://App.Example.com/");
        assertEquals("https://app.example.com", a.vorschlag());
        assertFalse(a.konfiguriert(), "der Vorschlag gilt nicht ungefragt");
        when(settings.getString("login.passkey.adresse", "global")).thenReturn("https://neu.example.com");
        assertEquals("neu.example.com", a.rpId());
        assertEquals("https://neu.example.com", a.vorschlag());
        assertFalse(a.fest());
        org.springframework.test.util.ReflectionTestUtils.setField(a, "adresse", "https://fest.example.com");
        assertEquals("fest.example.com", a.rpId());
        assertTrue(a.fest());
    }
}
