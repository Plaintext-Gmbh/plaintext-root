/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.oidc;

import ch.plaintext.boot.plugins.security.PlaintextAuthenticationSuccessHandler;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.totp.TotpAuthenticationService;
import ch.plaintext.boot.web.HomeSeiteFixture;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.rememberme.PersistentTokenBasedRememberMeServices;
import org.springframework.security.web.context.SecurityContextRepository;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3050: der Name der Sitzung ist der Benutzername des lokalen Kontos. */
class PlaintextOidcUserServiceSitzungsnameTest {

    private static final String LOKAL = "eigen@example.org";

    /** Real {@code loadUser} for an account linked by its subject; without a userinfo endpoint nothing is fetched. */
    private static OidcUser anmelden(String adresseBeimAnbieter) {
        return anmelden(adresseBeimAnbieter, false);
    }

    private static OidcUser anmelden(String adresseBeimAnbieter, boolean gesperrt) {
        MyUserEntity konto = new MyUserEntity();
        konto.setGesperrt(gesperrt);
        konto.setId(77L);
        konto.setUsername(LOKAL);
        konto.setRoles(Set.of("user"));
        MyUserRepository repo = mock(MyUserRepository.class);
        when(repo.findByOidcSubject("sub-77")).thenReturn(konto);
        OidcConfigService config = mock(OidcConfigService.class);
        OidcConfig aktiv = new OidcConfig();
        aktiv.setUsernameAttribute("email");
        when(config.getActiveConfig()).thenReturn(Optional.of(aktiv));

        Instant jetzt = Instant.now();
        ClientRegistration client = ClientRegistration.withRegistrationId("keycloak")
                .clientId("test").authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://example.org/cb").authorizationUri("https://example.org/auth")
                .tokenUri("https://example.org/token").scope("openid").build();
        return new PlaintextOidcUserService(repo, config, new PlaintextSecurityProperties())
                .loadUser(new OidcUserRequest(client,
                        new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "t", jetzt, jetzt.plusSeconds(60)),
                        new OidcIdToken("id", jetzt, jetzt.plusSeconds(60),
                                Map.of("sub", "sub-77", "email", adresseBeimAnbieter))));
    }

    @Test
    void nameIstDasLokaleKonto() {
        OidcUser user = anmelden("anderes-konto@example.org");

        assertEquals(LOKAL, user.getName());
        assertEquals("anderes-konto@example.org", user.getEmail());
    }

    /** Karte 3243 */
    @Test
    void gesperrtesKontoWirdAbgelehnt() {
        assertThrows(OAuth2AuthenticationException.class, () -> anmelden(LOKAL, true));
    }

    @Test
    void gleicheAdresseBleibtUnveraendert() {
        assertEquals(LOKAL, anmelden(LOKAL).getName());
    }

    /** The second factor and the remember-me cookie follow the name of the authentication. */
    @Test
    void zweiterFaktorUndRememberMeGeltenFuerDasLokaleKonto() throws Exception {
        OidcUser user = anmelden("anderes-konto@example.org");
        TotpAuthenticationService totp = mock(TotpAuthenticationService.class);
        PersistentTokenBasedRememberMeServices rememberMe = mock(PersistentTokenBasedRememberMeServices.class);
        PlaintextSecurityProperties props = new PlaintextSecurityProperties();
        props.setRememberMeOnOauth(true);

        new PlaintextAuthenticationSuccessHandler(mock(ApplicationEventPublisher.class), totp,
                mock(SecurityContextRepository.class), props, HomeSeiteFixture.ohneEingabe(props, null), rememberMe)
                .onAuthenticationSuccess(new MockHttpServletRequest(), new MockHttpServletResponse(),
                        new OAuth2AuthenticationToken(user, user.getAuthorities(), "keycloak"));

        verify(totp).isTotpRequired(LOKAL);
        verify(rememberMe).loginSuccess(any(), any(), argThat(a -> LOKAL.equals(a.getName())));
    }
}
