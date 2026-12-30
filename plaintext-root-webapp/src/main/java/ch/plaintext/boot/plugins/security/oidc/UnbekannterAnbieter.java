/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.oidc;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

import java.io.IOException;

/**
 * Karte 3393: {@code /oauth2/authorization/<unbekannt>} is a typo or a probe, not a failure of the instance. Spring's filter
 * answers every error with 500 and the stack trace in the log; this handler answers 400 with one line for an unknown
 * provider and leaves the rest as it was.
 */
@Slf4j
public class UnbekannterAnbieter implements ObjectPostProcessor<OAuth2AuthorizationRequestRedirectFilter>, AuthenticationFailureHandler {

    @Override
    public <O extends OAuth2AuthorizationRequestRedirectFilter> O postProcess(O filter) {
        filter.setAuthenticationFailureHandler(this);
        return filter;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        // the exception class of Spring is package-private, so its name decides; AnmeldeWegeChainTest guards the name
        if (ex.getCause() != null && "InvalidClientRegistrationIdException".equals(ex.getCause().getClass().getSimpleName())) {
            log.info("OIDC: Anmeldung über einen unbekannten Anbieter abgewiesen (400)");
            response.sendError(HttpServletResponse.SC_BAD_REQUEST);
            return;
        }
        log.error("OIDC: Start der Anmeldung fehlgeschlagen", ex);
        response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
    }
}
