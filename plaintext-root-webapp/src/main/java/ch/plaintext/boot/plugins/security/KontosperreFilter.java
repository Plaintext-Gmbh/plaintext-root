/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.security.service.KontosperreService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Karte 3243: ends the session of a locked account on its next request, wherever the session came from. The request goes on
 * anonymously. While impersonating, the person who really signed in counts, so ROOT can still look at a locked account.
 *
 * <p>Deliberately no bean: Spring Boot would register it a second time as a servlet filter (Karte 1290).</p>
 */
@RequiredArgsConstructor
class KontosperreFilter extends OncePerRequestFilter {

    private final KontosperreService kontosperre;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        Long userId = angemeldet(session);
        if (userId != null && kontosperre.istGesperrt(userId)) {
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
        }
        chain.doFilter(request, response);
    }

    private static Long angemeldet(HttpSession session) {
        if (session != null
                && session.getAttribute(PlaintextSecurityImpl.SESSION_ORIGINAL_USER_ID) instanceof Long original) {
            return original;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return null;
        }
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(a -> a != null && a.startsWith(PlaintextSecurityImpl.USER_ID_PREFIX))
                .map(a -> Long.valueOf(a.substring(PlaintextSecurityImpl.USER_ID_PREFIX.length())))
                .findFirst().orElse(null);
    }
}
