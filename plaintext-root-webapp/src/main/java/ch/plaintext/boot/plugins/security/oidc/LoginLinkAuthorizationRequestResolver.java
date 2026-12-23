/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.oidc;

import ch.plaintext.boot.plugins.jsf.userprofile.ThemeColorProvider;
import ch.plaintext.oidc.web.LoginLink;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import java.util.Map;

/**
 * Karte 2608: gibt die Parameter eines Login-Links an den Anbieter weiter:
 * {@code /oauth2/authorization/{id}?idp=google&lang=en&theme=dunkel} → {@code kc_idp_hint=google&ui_locales=en&pt_theme=dark}.
 * Karte 3086: dazu {@code pt_farbe} für den Knopf auf der Keycloak-Seite: letzte Wahl aus dem Cookie {@code plaintext-color},
 * sonst die Farbe der Instanz; nur Namen aus {@link LoginLink#farbe} und nur an Keycloak, andere Anbieter bekommen nichts Neues.
 * Ohne solche Parameter arbeitet der Standard-Resolver unverändert (PKCE, nonce, state).
 */
public class LoginLinkAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

    static final String BASIS = "/oauth2/authorization";

    private final ClientRegistrationRepository repository;
    private final DefaultOAuth2AuthorizationRequestResolver standard;
    private final String instanzFarbe;

    public LoginLinkAuthorizationRequestResolver(ClientRegistrationRepository repository, String instanzFarbe) {
        this.repository = repository;
        this.instanzFarbe = LoginLink.farbe(instanzFarbe);
        this.standard = new DefaultOAuth2AuthorizationRequestResolver(repository, BASIS);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        return fuer(request).resolve(request);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        return fuer(request).resolve(request, clientRegistrationId);
    }

    // Der Customizer sieht die Anfrage nicht; darum ein eigener Resolver je Link-Anfrage (selten, billig).
    private DefaultOAuth2AuthorizationRequestResolver fuer(HttpServletRequest request) {
        Map<String, Object> zusatz = LoginLink.keycloak(request::getParameter);
        String farbe = farbe(request);
        if (zusatz.isEmpty() && farbe == null) {
            return standard;
        }
        DefaultOAuth2AuthorizationRequestResolver r = new DefaultOAuth2AuthorizationRequestResolver(repository, BASIS);
        r.setAuthorizationRequestCustomizer(b -> {
            boolean keycloak = b.build().getAuthorizationUri().contains("/protocol/openid-connect/");
            b.additionalParameters(p -> {
                p.putAll(zusatz);
                if (farbe != null && keycloak) {
                    p.put("pt_farbe", farbe); // liest das Keycloak-Theme «plaintext» (template.ftl)
                }
            });
        });
        return r;
    }

    private String farbe(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (Cookie c : request.getCookies()) {
                String farbe = "plaintext-color".equals(c.getName())
                        ? LoginLink.farbe(ThemeColorProvider.variante(c.getValue())) : null;
                if (farbe != null) {
                    return farbe;
                }
            }
        }
        return instanzFarbe;
    }
}
