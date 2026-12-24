/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.service;

import ch.plaintext.McpUserRoles;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.sessions.entity.UserSession;
import ch.plaintext.sessions.repository.UserSessionRepository;
import jakarta.inject.Named;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Named("sessionAuditService")
@Slf4j
public class SessionAuditServiceImpl {
    private static final String UNBEKANNT = "unknown";

    private final UserSessionRepository repository;
    private final HttpSessionRegistry sessionRegistry;
    /** Both optional: the module also runs in applications without plaintext-root-webapp. */
    private final ObjectProvider<AnmeldungsWiderruf> anmeldungsWiderruf;
    private final ObjectProvider<McpUserRoles> userRoles;

    public SessionAuditServiceImpl(UserSessionRepository repository, HttpSessionRegistry sessionRegistry,
                                   ObjectProvider<AnmeldungsWiderruf> anmeldungsWiderruf,
                                   ObjectProvider<McpUserRoles> userRoles) {
        this.repository = repository;
        this.sessionRegistry = sessionRegistry;
        this.anmeldungsWiderruf = anmeldungsWiderruf;
        this.userRoles = userRoles;
    }

    @Transactional
    public void updateOrCreate(Long userId, String sessionId, Authentication authentication, String userAgent) {
        if (userId == null || sessionId == null) {
            log.warn("updateOrCreate called with null userId or sessionId");
            return;
        }

        try {
            String username = authentication != null ? authentication.getName() : UNBEKANNT;
            String mandat = UNBEKANNT;
            if (authentication != null && authentication.getAuthorities() != null) {
                mandat = authentication.getAuthorities().stream()
                    .map(auth -> auth.getAuthority())
                    .filter(auth -> auth.startsWith("PROPERTY_MANDAT_"))
                    .map(auth -> auth.substring("PROPERTY_MANDAT_".length()))
                    .findFirst()
                    .orElse(UNBEKANNT);
            }

            repository.upsertSession(userId, username, HttpSessionRegistry.hash(sessionId), mandat,
                userAgent != null ? userAgent : "", LocalDateTime.now());

            log.debug("Session updated/created: userId={}", userId);
        } catch (Exception e) {
            log.error("Error updating/creating session: userId={}", userId, e);
        }
    }

    @Transactional
    public void commit(Long userId) {
        if (userId == null) {
            log.warn("commit called with null userId");
            return;
        }

        try {
            List<UserSession> activeSessions = repository.findByUserIdAndActive(userId, true);
            for (UserSession session : activeSessions) {
                session.setActive(false);
                repository.save(session);
            }
            log.debug("Marked {} sessions as inactive for userId={}", activeSessions.size(), userId);
        } catch (Exception e) {
            log.error("Error committing sessions for userId={}", userId, e);
        }
    }

    public List<UserSession> getAllActiveSessions() {
        try {
            return repository.findAllByActive(true);
        } catch (Exception e) {
            log.error("Error getting all active sessions", e);
            return List.of();
        }
    }

    /**
     * The sessions an ADMIN of {@code mandat} may see and end: those of the tenant without the ones of
     * ROOT accounts (Karte 3050). If the roles cannot be determined, the list stays empty.
     */
    public List<UserSession> getActiveSessionsByMandat(String mandat) {
        if (mandat == null || mandat.trim().isEmpty()) {
            log.warn("getActiveSessionsByMandat called with null or empty mandat");
            return List.of();
        }

        try {
            McpUserRoles roles = userRoles.getIfAvailable();
            if (roles == null) {
                log.warn("Rollen nicht verfuegbar, Sitzungsliste fuer mandat={} bleibt leer", mandat);
                return List.of();
            }
            Map<Long, Boolean> rootAccounts = new HashMap<>();
            return repository.findByMandatIgnoreCaseAndActive(mandat, true).stream()
                    .filter(s -> !rootAccounts.computeIfAbsent(s.getUserId(), id ->
                            roles.rolesForUser(id).stream().anyMatch("ROOT"::equalsIgnoreCase)))
                    .toList();
        } catch (Exception e) {
            log.error("Error getting active sessions for mandat={}", mandat, e);
            return List.of();
        }
    }

    /**
     * Logs the user of {@code selected} out (Karte 3050): ends the selected HTTP session, the user's
     * other sessions and the remember-me tokens.
     *
     * @param selected     the session chosen in the list
     * @param ownSessionId session of the caller; it survives unless it is the selected one
     */
    @Transactional
    public void forceLogout(UserSession selected, String ownSessionId) {
        String ownHash = HttpSessionRegistry.hash(ownSessionId);
        for (UserSession session : repository.findByUserIdAndActive(selected.getUserId(), true)) {
            if (session.getSessionId().equals(selected.getSessionId())
                    || !session.getSessionId().equals(ownHash)) {
                session.setActive(false);
                repository.save(session);
            }
        }
        anmeldungsWiderruf.ifAvailable(w -> w.widerrufe(selected.getUsername()));
        // By id as well: widerrufe() spares the caller's session and matches by the current login name.
        sessionRegistry.invalidateSession(selected.getSessionId());
        log.info("Forced logout for username={}", Log.mail(selected.getUsername()));
    }
}
