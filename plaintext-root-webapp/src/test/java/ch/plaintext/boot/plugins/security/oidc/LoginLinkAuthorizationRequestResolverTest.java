/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.oidc;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 2608: Login-Link-Parameter landen in der Autorisierungsanfrage, PKCE bleibt. */
class LoginLinkAuthorizationRequestResolverTest {

    private final LoginLinkAuthorizationRequestResolver resolver = new LoginLinkAuthorizationRequestResolver(
            new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("kc")
                    .clientId("plaintext-folien")
                    .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .scope("openid")
                    .authorizationUri("https://login.example/auth")
                    .tokenUri("https://login.example/token")
                    .build()), null);

    private OAuth2AuthorizationRequest anfrage(String query) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", "/oauth2/authorization/kc");
        r.setServletPath("/oauth2/authorization/kc");
        if (query != null) {
            for (String kv : query.split("&")) {
                String[] t = kv.split("=");
                r.addParameter(t[0], t[1]);
            }
        }
        return resolver.resolve(r);
    }

    @Test
    void parameterGehenAnKeycloak() {
        String uri = anfrage("idp=google&lang=en&theme=dunkel").getAuthorizationRequestUri();
        assertTrue(uri.contains("kc_idp_hint=google"), uri);
        assertTrue(uri.contains("ui_locales=en"), uri);
        assertTrue(uri.contains("pt_theme=dark"), uri);
        assertTrue(uri.contains("code_challenge_method=S256"), uri);
    }

    private static String farbeAn(String autorisierung, String instanz, String cookie) {
        var r = new LoginLinkAuthorizationRequestResolver(new InMemoryClientRegistrationRepository(
                ClientRegistration.withRegistrationId("kc").clientId("test")
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}").scope("openid")
                        .authorizationUri(autorisierung).tokenUri("https://login.example/token").build()), instanz);
        MockHttpServletRequest anfrage = new MockHttpServletRequest("GET", "/oauth2/authorization/kc");
        anfrage.setServletPath("/oauth2/authorization/kc");
        if (cookie != null) {
            anfrage.setCookies(new jakarta.servlet.http.Cookie("plaintext-color", cookie));
        }
        Object farbe = r.resolve(anfrage).getAdditionalParameters().get("pt_farbe");
        return farbe == null ? null : farbe.toString();
    }

    @Test
    void farbeRangfolgeCookieVorInstanzUndNurFesteNamen() {
        String kc = "https://login.example/auth/realms/x/protocol/openid-connect/auth";
        assertEquals("orange", farbeAn(kc, "plaintext", "orange"));
        assertEquals("blue", farbeAn(kc, "plaintext", "purple"), "gestrichene Variante auf ihre Ersatzfarbe");
        assertEquals("plaintext", farbeAn(kc, "plaintext", null));
        assertEquals("plaintext", farbeAn(kc, "plaintext", "red;}body{x"), "freier Text fällt weg");
        assertNull(farbeAn(kc, "#ff0000", "custom"));
        assertNull(farbeAn("https://andere.example/authorize", "plaintext", "orange"), "nur an Keycloak");
    }

    @Test
    void ohneParameterUnveraendert() {
        String uri = anfrage(null).getAuthorizationRequestUri();
        assertFalse(uri.contains("kc_idp_hint"), uri);
        assertTrue(uri.contains("code_challenge_method=S256"), uri);
    }

    @Test
    void ungueltigeWerteGehenNichtWeiter() {
        String uri = anfrage("idp=%3Cx%3E&lang=xx").getAuthorizationRequestUri();
        assertFalse(uri.contains("kc_idp_hint"), uri);
        assertFalse(uri.contains("ui_locales"), uri);
    }
}
