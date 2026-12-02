/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.magiclink;

import ch.plaintext.boot.plugins.security.PlaintextAuthenticationSuccessHandler;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.io.IOException;
import java.util.Optional;

/**
 * Karte 2622: Anmeldung des Testkontos ohne Passwort, fuer Rauchtests und Agenten im Browser.
 *
 * <ol>
 *   <li>{@code POST /nosec/testkonto/link} mit {@code Authorization: Bearer <Schluessel aus dem Vault>}
 *       liefert den Pfad eines Einmal-Links (ohne Host: der Aufrufer setzt die Adresse davor, die er
 *       selbst prueft, auch einen inaktiven Slot).</li>
 *   <li>{@code GET /nosec/testkonto/anmelden?t=...} meldet das Testkonto einmal an, dann gilt der Link nicht mehr.</li>
 * </ol>
 * Muster: Handy-Link der Watch ({@code WatchTokenAnmeldeController}), aber einmalig und kurz gueltig.
 */
@Controller
@RequiredArgsConstructor
@Slf4j
public class TestkontoController {

    static final String LINK_PFAD = "/nosec/testkonto/link";
    static final String ANMELDE_PFAD = "/nosec/testkonto/anmelden";
    private static final String BEARER = "Bearer ";

    private final TestkontoProperties properties;
    private final TestkontoService service;
    private final UserDetailsService userDetailsService;
    private final SecurityContextRepository securityContextRepository;
    private final PlaintextAuthenticationSuccessHandler successHandler;

    @PostMapping(LINK_PFAD)
    public void link(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                     HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!properties.isAktiv()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String schluessel = authorization != null && authorization.startsWith(BEARER)
                ? authorization.substring(BEARER.length()).trim() : null;
        Optional<String> token = service.ausstellen(schluessel);
        if (token.isEmpty()) {
            log.warn("Testkonto: Einmal-Link abgelehnt (Schluessel falsch oder Konto nicht bereit)");
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        response.setContentType("text/plain;charset=UTF-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.getWriter().write(request.getContextPath() + ANMELDE_PFAD + "?t=" + token.get());
    }

    @GetMapping(ANMELDE_PFAD)
    public void anmelden(@RequestParam(name = "t", required = false) String token,
                         HttpServletRequest request, HttpServletResponse response) throws IOException, ServletException {
        if (!properties.isAktiv()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        Optional<String> benutzer = service.einloesen(token);
        if (benutzer.isEmpty()) {
            log.info("Testkonto: Einmal-Link abgewiesen (unbekannt, abgelaufen oder schon benutzt)");
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("Dieser Link gilt nicht mehr.");
            return;
        }
        UserDetails details = userDetailsService.loadUserByUsername(benutzer.get());
        Authentication auth = UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities());

        // Neue Sitzung (keine Sitzungsfixierung), dann wie jede Anmeldung weiter (Startseite, Protokoll).
        HttpSession alt = request.getSession(false);
        if (alt != null) {
            alt.invalidate();
        }
        request.getSession(true);
        SecurityContext kontext = SecurityContextHolder.createEmptyContext();
        kontext.setAuthentication(auth);
        securityContextRepository.saveContext(kontext, request, response);
        log.info("Testkonto: per Einmal-Link angemeldet (Mandant {})", properties.getMandat());
        successHandler.onAuthenticationSuccess(request, response, auth);
    }
}
