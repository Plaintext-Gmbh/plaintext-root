/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3388: a way that is off is refused before any sign-in filter runs. */
class AnmeldeWegeFilterTest {

    private final AnmeldeWegeImpl wege = mock(AnmeldeWegeImpl.class);
    private final AnmeldeWegeFilter filter = new AnmeldeWegeFilter(wege);

    private static MockHttpServletRequest anfrage(String methode, String pfad) {
        MockHttpServletRequest r = new MockHttpServletRequest(methode, pfad);
        r.setRequestURI(pfad);
        return r;
    }

    @Test
    @DisplayName("Welche Anfrage zu welchem Weg gehoert; /login/ott und GET /login bleiben frei")
    void zuordnung() {
        assertEquals(Weg.PASSWORT, AnmeldeWegeFilter.weg(anfrage("POST", "/login")));
        assertEquals(Weg.PASSWORT, AnmeldeWegeFilter.weg(anfrage("GET", "/password-reset")));
        assertEquals(Weg.PASSWORT, AnmeldeWegeFilter.weg(anfrage("POST", "/password-reset/confirm")));
        assertEquals(Weg.EMAIL, AnmeldeWegeFilter.weg(anfrage("GET", "/anmelden")));
        assertEquals(Weg.EMAIL, AnmeldeWegeFilter.weg(anfrage("POST", "/anmelden/code")));
        assertEquals(Weg.EMAIL, AnmeldeWegeFilter.weg(anfrage("POST", "/ott/generate")));
        assertEquals(Weg.OIDC, AnmeldeWegeFilter.weg(anfrage("GET", "/oauth2/authorization/keycloak")));
        assertEquals(Weg.OIDC, AnmeldeWegeFilter.weg(anfrage("GET", "/login/oauth2/code/keycloak")));
        assertEquals(Weg.PASSKEY, AnmeldeWegeFilter.weg(anfrage("POST", "/login/webauthn")));
        assertEquals(Weg.PASSKEY, AnmeldeWegeFilter.weg(anfrage("POST", "/webauthn/authenticate/options")));
        assertEquals(Weg.PASSKEY, AnmeldeWegeFilter.weg(anfrage("POST", "/webauthn/register/options")));
        assertEquals(Weg.PASSKEY, AnmeldeWegeFilter.weg(anfrage("DELETE", "/webauthn/register/abc")));
        assertNull(AnmeldeWegeFilter.weg(anfrage("GET", "/login/webauthn")), "GET ist keine Anmeldung");
        // the path as Spring Security sees it: percent-decoded, without path parameters
        assertEquals(Weg.PASSWORT, AnmeldeWegeFilter.weg(anfrage("POST", "/%6Cogin")));
        assertEquals(Weg.PASSWORT, AnmeldeWegeFilter.weg(anfrage("POST", "/login;x=1")));
        assertEquals(Weg.EMAIL, AnmeldeWegeFilter.weg(anfrage("GET", "/%61nmelden")));
        assertEquals(Weg.OIDC, AnmeldeWegeFilter.weg(anfrage("GET", "/oauth2/%61uthorization/x")));
        assertNull(AnmeldeWegeFilter.weg(anfrage("GET", "/login")));
        assertNull(AnmeldeWegeFilter.weg(anfrage("GET", "/login.html")));
        assertNull(AnmeldeWegeFilter.weg(anfrage("GET", "/login/ott?token=x")));
        assertNull(AnmeldeWegeFilter.weg(anfrage("GET", "/anmeldenx")));
        assertNull(AnmeldeWegeFilter.weg(anfrage("GET", "/index.html")));
    }

    @Test
    @DisplayName("Weg aus: Umleitung auf die Login-Seite mit ?error=weg; Weg an: weiter in der Kette")
    void ablehnenOderWeiter() throws Exception {
        FilterChain kette = mock(FilterChain.class);
        MockHttpServletResponse antwort = new MockHttpServletResponse();
        when(wege.offen(Weg.EMAIL)).thenReturn(false);
        filter.doFilter(anfrage("GET", "/anmelden"), antwort, kette);
        assertEquals("/login.html?error=weg", antwort.getRedirectedUrl());
        verify(kette, never()).doFilter(any(), any());

        when(wege.offen(Weg.OIDC)).thenReturn(true);
        MockHttpServletRequest offen = anfrage("GET", "/oauth2/authorization/keycloak");
        filter.doFilter(offen, new MockHttpServletResponse(), kette);
        verify(kette).doFilter(eq(offen), any());

        MockHttpServletRequest fremd = anfrage("GET", "/index.html");
        filter.doFilter(fremd, new MockHttpServletResponse(), kette);
        verify(kette).doFilter(eq(fremd), any());
    }

    @Test
    @DisplayName("Passwort aus: POST /login nur mit Notzugang fuer das genannte ROOT-Konto")
    void notzugang() throws Exception {
        FilterChain kette = mock(FilterChain.class);
        when(wege.offen(Weg.PASSWORT)).thenReturn(false);
        when(wege.notzugangFuer("root")).thenReturn(true);

        MockHttpServletRequest root = anfrage("POST", "/login");
        root.addParameter("username", "root");
        filter.doFilter(root, new MockHttpServletResponse(), kette);
        verify(kette).doFilter(eq(root), any());

        MockHttpServletRequest user = anfrage("POST", "/login");
        user.addParameter("username", "user");
        MockHttpServletResponse antwort = new MockHttpServletResponse();
        filter.doFilter(user, antwort, kette);
        assertEquals("/login.html?error=weg", antwort.getRedirectedUrl());
    }

    private static <T> T any() {
        return org.mockito.ArgumentMatchers.any();
    }

    private static <T> T eq(T wert) {
        return org.mockito.ArgumentMatchers.eq(wert);
    }
}
