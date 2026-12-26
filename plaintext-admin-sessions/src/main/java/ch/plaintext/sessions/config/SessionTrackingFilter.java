/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.config;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.sessions.service.HttpSessionRegistry;
import ch.plaintext.sessions.service.SessionAuditServiceImpl;
import ch.plaintext.sessions.service.SessionAuditWriter;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Filter that records sessions. Writing to the database runs outside the
 * request thread ({@link SessionAuditWriter}); everything thread-bound is read here beforehand.
 * Updates session audit trail on every request to keep track of active sessions.
 *
 * <p>Card 627: the <em>recording</em> into {@code USER_SESSION} can be switched off per tenant
 * via Root&nbsp;→&nbsp;Setup. The transient registration in the
 * {@link HttpSessionRegistry} deliberately stays unaffected by that — it is the basis for
 * forcibly terminating a session, and is not a recording.</p>
 *
 * <p><b>Karte 1290:</b> die Anmeldung des Filters steht seit dem 20.09.2026 in
 * {@link SessionTrackingFilterConfig} statt in einem {@code @Order} an dieser Klasse — sie muss
 * {@code FORWARD} mitbringen, sonst laeuft der Filter auf keiner Seite. Dort steht die
 * Begruendung samt Messung.</p>
 */
@Component
@Slf4j
public class SessionTrackingFilter implements Filter {

    /**
     * Verhindert eine doppelte Aufzeichnung, wenn REQUEST- und FORWARD-Durchgang derselben
     * Anfrage beide hier ankommen (Karte 1290).
     */
    static final String ATTRIBUT_GEZAEHLT = SessionTrackingFilter.class.getName() + ".gezaehlt";

    private final SessionAuditWriter sessionAuditWriter;
    private final PlaintextSecurity security;
    private final HttpSessionRegistry sessionRegistry;

    public SessionTrackingFilter(SessionAuditWriter sessionAuditWriter,
                                PlaintextSecurity security,
                                HttpSessionRegistry sessionRegistry) {
        this.sessionAuditWriter = sessionAuditWriter;
        this.security = security;
        this.sessionRegistry = sessionRegistry;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        if (request instanceof HttpServletRequest httpRequest
                && httpRequest.getAttribute(ATTRIBUT_GEZAEHLT) == null) {
            httpRequest.setAttribute(ATTRIBUT_GEZAEHLT, Boolean.TRUE);
            sammleUndUebergib(httpRequest);
        }

        chain.doFilter(request, response);
    }

    /**
     * Reads everything thread- and request-bound <b>here</b>, on the request thread, and hands only
     * the database write on to {@link SessionAuditWriter}.
     *
     * <p><b>Card 968 (Sonar {@code java:S6809}).</b> Previously this method itself carried
     * {@code @Async} and was called via {@code this} — the self-invocation bypasses the Spring
     * proxy, the annotation had no effect, everything ran on the request thread. The comment
     * next to it claimed the opposite.
     *
     * <p>The obvious route — injecting the bean into itself — would have been <b>wrong</b>
     * here: {@code SecurityContextHolder}, {@code HttpServletRequest} and
     * {@link PlaintextSecurity} are bound to the request thread. On a pool thread the
     * login would no longer have been visible and the recording would have stopped silently. So
     * the self-invocation was load-bearing by accident; that is exactly what makes this finding
     * more dangerous than the 71 remaining S6809 sites, where the outer method already brings
     * the same wrapper along.
     *
     * <p>The tenant is thread-bound as well. The switch of card 627 for that tenant is read by the
     * writer: it is in the database, and no request may wait for a free connection (Karte 3258).
     */
    private void sammleUndUebergib(HttpServletRequest request) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !authentication.isAuthenticated()
                    || "anonymousUser".equals(authentication.getPrincipal())) {
                return;
            }

            HttpSession session = request.getSession(false);
            if (session == null) {
                return;
            }
            String sessionId = session.getId();
            Long userId = security.getId();
            if (userId == null || sessionId == null) {
                return;
            }
            String userAgent = request.getHeader("User-Agent");

            // Stays synchronous: an entry in an in-memory map, and the basis for forcibly
            // terminating a session. It must not lag behind.
            sessionRegistry.registerSession(sessionId, session);

            sessionAuditWriter.schreibe(userId, sessionId, authentication, userAgent, security.getMandat());
        } catch (Exception e) {
            // Log but don't fail the request
            log.debug("Session tracking error (non-critical): {}", e.getMessage());
        }
    }
}
