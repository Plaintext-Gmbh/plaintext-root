/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.service;

import ch.plaintext.settings.ISetupConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Writes the session audit entry <b>outside</b> the request thread.
 *
 * <p><b>Why a bean of its own (card 968, Sonar {@code java:S6809}).</b> In the
 * {@code SessionTrackingFilter}, {@code @Async} sat on a method that the filter called via
 * {@code this}. A self-invocation bypasses the Spring proxy — the annotation had no
 * effect, the write ran on the request thread. The comment next to it claimed the
 * opposite ("asynchronously to avoid performance impact").
 *
 * <p><b>Why this could not simply be cured by injecting the bean into itself.</b> The old method
 * read three things bound to the thread or to the request: {@code SecurityContextHolder}, the
 * {@code HttpServletRequest} and {@link ch.plaintext.PlaintextSecurity}. Had it really
 * run asynchronously, the {@code SecurityContextHolder} would have been empty on the pool thread —
 * the recording would have <i>stopped entirely and silently</i>. So the self-invocation was
 * load-bearing by accident. That is why everything thread-bound is read in the filter and only the
 * database write is handed over here; {@link SessionAuditServiceImpl#updateOrCreate} takes
 * only parameters anyway and reads no thread state.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SessionAuditWriter {

    private final SessionAuditServiceImpl sessionAuditService;
    /**
     * Optional: the module {@code plaintext-admin-settings} is not wired into every application
     * (this module does not depend on it). Without the bean, recording happens as before card 627 —
     * a missing switch must not keep an application from starting, nor silently turn it off.
     */
    private final ObjectProvider<ISetupConfigService> setupConfigService;

    /**
     * @param authentication collected on the request thread — the
     *                       {@code SecurityContextHolder} is deliberately NOT queried here
     * @param mandat         active tenant, also from the request thread; its switch decides
     */
    @Async
    public void schreibe(Long userId, String sessionId, Authentication authentication, String userAgent, String mandat) {
        try {
            if (aufzeichnungAktiv(mandat)) {
                sessionAuditService.updateOrCreate(userId, sessionId, authentication, userAgent);
            }
        } catch (Exception e) {
            // A failed recording must not affect the request - by this point it has long since
            // been answered anyway.
            log.debug("Session tracking error (non-critical): {}", e.getMessage());
        }
    }

    /**
     * Card 627: switch from Root→Setup, read before every write (flipping it takes effect at once, without
     * a restart). <b>true</b> when in doubt — a missing settings module, a missing configuration or
     * an error while reading must not silently end the recording; that would be a data loss nobody
     * notices.
     */
    private boolean aufzeichnungAktiv(String mandat) {
        ISetupConfigService service = setupConfigService.getIfAvailable();
        if (service == null) {
            return true;
        }
        try {
            return service.isSessionTrackingEnabled(mandat);
        } catch (Exception e) {
            log.debug("Session-Tracking-Schalter nicht lesbar, zeichne auf: {}", e.getMessage());
            return true;
        }
    }
}
