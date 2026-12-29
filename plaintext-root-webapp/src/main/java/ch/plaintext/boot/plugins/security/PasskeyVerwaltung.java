/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.ratelimit.RateLimitFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Karte 3388 (Teil 2): who may create or delete passkeys. Only the account itself, signed in freshly (at most
 * {@link #FRISCH} ago, {@code SESSION_ZEIT}), never while acting as another user (impersonation), and never an account
 * that is «OpenID only» (passwordless). The same answer serves the profile page (which hides the buttons) and the filter
 * in front of Spring's registration endpoints ({@code /webauthn/register/**}), so the server refuses what the page
 * does not offer.
 */
@Component
@Slf4j
public class PasskeyVerwaltung {

    static final Duration FRISCH = Duration.ofMinutes(15);

    private final MyUserRepository konten;

    public PasskeyVerwaltung(MyUserRepository konten) {
        this.konten = konten;
    }

    /** Why the caller may not manage passkeys right now, as the sentence for the page; {@code null} = allowed. */
    public String grund(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        HttpSession session = request.getSession(false);
        if (auth == null || auth instanceof AnonymousAuthenticationToken || session == null) {
            return "Bitte melden Sie sich an.";
        }
        if (session.getAttribute(PlaintextSecurityImpl.SESSION_ORIGINAL_USER_ID) != null) {
            return "Passkeys verwaltet nur der Benutzer selbst, nicht wer gerade als er handelt.";
        }
        MyUserEntity konto = konten.findByUsername(auth.getName());
        if (konto == null) {
            return "Bitte melden Sie sich an.";
        }
        if (konto.isPasswordless()) {
            return "Dieses Konto meldet sich nur über OpenID Connect an und hat keine Passkeys.";
        }
        if (!frisch(session)) {
            return "Zum Erstellen oder Löschen von Passkeys melden Sie sich bitte neu an.";
        }
        return null;
    }

    static boolean frisch(HttpSession session) {
        Object zeit = session.getAttribute(PlaintextAuthenticationSuccessHandler.SESSION_ZEIT);
        return zeit instanceof Long l && System.currentTimeMillis() - l <= FRISCH.toMillis();
    }

    /**
     * The gate in front of Spring's registration endpoints, wired by {@code PlaintextSecurityConfig}. Not a bean on
     * purpose: a {@code Filter} bean would also be registered with the servlet container and run twice.
     */
    public OncePerRequestFilter filter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                String pfad = RateLimitFilter.vergleichspfad(request.getRequestURI()).substring(request.getContextPath().length());
                if (pfad.equals("/webauthn/register") || pfad.startsWith("/webauthn/register/")) {
                    String grund = grund(request);
                    if (grund != null) {
                        log.info("Passkey-Verwaltung abgelehnt ({} {}): {}", request.getMethod(), pfad, grund);
                        response.sendError(HttpServletResponse.SC_FORBIDDEN);
                        return;
                    }
                }
                chain.doFilter(request, response);
            }
        };
    }
}
