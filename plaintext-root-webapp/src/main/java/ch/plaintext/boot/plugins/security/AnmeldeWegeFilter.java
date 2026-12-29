/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.boot.plugins.security.ratelimit.RateLimitFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Karte 3388: a way that is off is refused before Spring Security would sign anybody in. The browser lands on the login
 * page with {@code ?error=weg}. {@code /login/ott} stays open for links that were sent before.
 *
 * <p>Deliberately no bean: Spring Boot would register it a second time as a servlet filter (Karte 1290).</p>
 */
@RequiredArgsConstructor
@Slf4j
class AnmeldeWegeFilter extends OncePerRequestFilter {

    static final String FEHLER = "/login.html?error=weg";

    private final AnmeldeWegeImpl wege;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Weg weg = weg(request);
        if (weg == null || wege.offen(weg) || weg == Weg.PASSWORT && wege.notzugangFuer(request.getParameter("username"))) {
            chain.doFilter(request, response);
            return;
        }
        log.info("Anmeldeweg {} ist ausgeschaltet, {} {} abgelehnt", weg, request.getMethod(), request.getRequestURI());
        response.sendRedirect(request.getContextPath() + FEHLER);
    }

    /** The way a request belongs to, or null for everything else. */
    static Weg weg(HttpServletRequest request) {
        // the same path Spring Security matches: without path parameters, percent-decoded (RateLimitFilter, Karte 1495)
        String pfad = RateLimitFilter.vergleichspfad(request.getRequestURI()).substring(request.getContextPath().length());
        boolean post = "POST".equals(request.getMethod());
        if (post && pfad.equals("/login") || pfad.equals("/password-reset") || pfad.startsWith("/password-reset/")) {
            return Weg.PASSWORT;
        }
        if (pfad.equals("/anmelden") || pfad.startsWith("/anmelden/") || post && pfad.equals("/ott/generate")) {
            return Weg.EMAIL;
        }
        if (pfad.startsWith("/oauth2/authorization/") || pfad.startsWith("/login/oauth2/")) {
            return Weg.OIDC;
        }
        // Teil 2: sign-in and the management of passkeys (options, register, delete); off means both are refused
        if (post && pfad.equals("/login/webauthn") || pfad.startsWith("/webauthn/")) {
            return Weg.PASSKEY;
        }
        return null;
    }
}
