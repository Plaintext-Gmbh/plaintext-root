/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.service.MyUserDetailsService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationFilter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;

/**
 * Karte 3388 (Teil 2): what happens after the browser proved a passkey ({@code POST /login/webauthn}). Spring's filter
 * would store its own {@code WebAuthnAuthentication} in the session, without the session-id change, the account status
 * check and the login event every other way gets. So the filter keeps nothing (request-scoped context) and hands over to
 * {@link SessionLoginFinalizer}, which builds the session exactly like the form login, with the way marked as
 * {@link Weg#PASSKEY} so the success handler skips the second factor.
 *
 * <p>The cookie {@link #COOKIE} remembers only that this browser signed in with a passkey, so the login page offers that
 * first next time. It holds no secret and signs nobody in; it is set only after a successful sign-in.
 */
@Component
@Slf4j
public class PasskeyAnmeldung implements ObjectPostProcessor<WebAuthnAuthenticationFilter>, AuthenticationSuccessHandler {

    public static final String COOKIE = "plaintext-anmeldung";
    public static final String COOKIE_WERT = "passkey";

    private final SessionLoginFinalizer finalizer;
    private final MyUserDetailsService konten;
    private final ObjectProvider<WebAuthnRelyingPartyOperations> operationen; // comes from the configuration that uses this class

    public PasskeyAnmeldung(SessionLoginFinalizer finalizer, MyUserDetailsService konten,
                            ObjectProvider<WebAuthnRelyingPartyOperations> operationen) {
        this.operationen = operationen;
        this.finalizer = finalizer;
        this.konten = konten;
    }

    @Override
    public <O extends WebAuthnAuthenticationFilter> O postProcess(O filter) {
        filter.setSecurityContextRepository(new RequestAttributeSecurityContextRepository());
        filter.setAuthenticationSuccessHandler(this);
        // Karte 3425: Spring's own provider asks loadUserByUsername, which refuses «OpenID only» accounts
        filter.setAuthenticationManager(new ProviderManager(
                new WebAuthnAuthenticationProvider(operationen.getObject(), name -> konten.loadUser(name, Weg.PASSKEY))));
        return filter;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        request.setAttribute(AnmeldeWege.SESSION_WEG, Weg.PASSKEY);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, COOKIE_WERT).path(pfad(request))
                .maxAge(Duration.ofDays(365)).httpOnly(true).secure(true).sameSite("Lax").build().toString());
        try {
            UserDetails konto = konten.loadUser(authentication.getName(), Weg.PASSKEY);
            finalizer.finalizeLogin(konto, konto.getAuthorities(), "Passkey", request, response);
        } catch (AuthenticationException e) {
            // locked or unknown: the same answer as a wrong passkey, and nothing of this request stays behind
            log.info("Passkey-Anmeldung abgelehnt fuer {}: {}", Log.mail(authentication.getName()), e.getMessage());
            SecurityContextHolder.clearContext();
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            response.reset();
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
        }
    }

    static String pfad(HttpServletRequest request) {
        String kontext = request.getContextPath();
        return kontext == null || kontext.isEmpty() ? "/" : kontext;
    }
}
