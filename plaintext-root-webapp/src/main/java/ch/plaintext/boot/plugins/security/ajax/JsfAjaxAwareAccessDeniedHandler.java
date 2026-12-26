/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.ajax;

import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.SicherheitsEreignis;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.web.csrf.CsrfException;

import java.io.IOException;
import java.net.URI;

/**
 * {@link AccessDeniedHandler} that delivers a processable XML {@code partial-response} to
 * JSF/PrimeFaces Ajax requests instead of a JSON 403 (card 385).
 *
 * <p>An expired CSRF token ({@link CsrfException}) without a valid login — the normal case after every
 * deploy — leads to a redirect to the login page. With a valid login the token is merely stale
 * (another tab re-logged in and rotated it): the page itself is reloaded instead (card 2548), because
 * the login page would log in again via SSO, rotate the token once more and so knock out the next
 * tab — an endless ping-pong between open tabs, each landing on the dashboard. A
 * genuine authorization denial of a logged-in user, in contrast, is returned as an
 * {@code <error>}: sending that user to the login page would be misleading, and
 * the spinner has to stop regardless.</p>
 *
 * <p>Non-Ajax requests are passed through unchanged by the handler to the Spring default
 * behaviour.</p>
 */
@Slf4j
public class JsfAjaxAwareAccessDeniedHandler implements AccessDeniedHandler {

    /** Request parameter with which a page says that it was open too long (Karte 3236). */
    public static final String ABGELAUFEN = "pt-abgelaufen";

    private final AccessDeniedHandler delegate = new AccessDeniedHandlerImpl();
    private final AuthenticationTrustResolver trustResolver = new AuthenticationTrustResolverImpl();
    private final String loginUrl;

    public JsfAjaxAwareAccessDeniedHandler(String loginUrl) {
        this.loginUrl = loginUrl;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException, ServletException {
        if (accessDeniedException instanceof CsrfException) {
            // Karte 2965: Ajax and full-page alike; angemeldet=true after a deploy is mostly a stale tab.
            SicherheitsEreignis.melde(request, "csrf_abgewiesen", "angemeldet", String.valueOf(isAuthenticated()));
        }
        if (accessDeniedException instanceof CsrfException && isPageRequest(request)) {
            // Karte 3236: a plain form of a page that was open longer than the session lived. The rejected request is
            // never repeated, the browser only gets a fresh page (303 = GET) that says why.
            response.setStatus(HttpServletResponse.SC_SEE_OTHER);
            response.setHeader("Location", mitHinweis(pageUrl(request)));
            return;
        }
        if (!JsfAjaxResponses.isJsfAjaxRequest(request)) {
            delegate.handle(request, response, accessDeniedException);
            return;
        }
        // LOGGING (card 385, manager review): before this fix every denial left an
        // HTTP 403 in the access log. The response is now an HTTP 200 — without a log entry of our own
        // rejected requests, including genuine CSRF attack attempts, would be completely
        // invisible. Exactly this invisibility made the diagnosis of this bug take four attempts.
        // Deliberately WARN and not INFO: a CSRF denial is either an
        // attack attempt or a deploy/tab side effect — one wants to find both in Graylog,
        // and the frequency is a direct measure of the residual effect of this bug.
        // Deliberately NOT logged: token, session id, user name, request parameters.
        if (accessDeniedException instanceof CsrfException && isAuthenticated()) {
            String reload = reloadUrl(request);
            log.warn("Ajax-Request abgewiesen (CSRF-Token veraltet, Anmeldung gueltig): {} {} "
                            + "— beantwortet mit JSF-partial-response, Seite neu laden: {}",
                    request.getMethod(), Log.pfad(request.getRequestURI()), Log.pfad(reload));
            JsfAjaxResponses.sendPartialRedirect(response, reload);
            return;
        }
        if (accessDeniedException instanceof CsrfException) {
            log.warn("Ajax-Request abgewiesen (CSRF-Token fehlt oder ist ungueltig): {} {} "
                            + "— beantwortet mit JSF-partial-response, Redirect auf {}",
                    request.getMethod(), Log.pfad(request.getRequestURI()), loginUrl);
            JsfAjaxResponses.sendPartialRedirect(response, request.getContextPath() + loginUrl);
            return;
        }
        if (!isAuthenticated()) {
            log.warn("Ajax-Request abgewiesen (keine gueltige Anmeldung, Session abgelaufen): {} {} "
                            + "— beantwortet mit JSF-partial-response, Redirect auf {}",
                    request.getMethod(), Log.pfad(request.getRequestURI()), loginUrl);
            JsfAjaxResponses.sendPartialRedirect(response, request.getContextPath() + loginUrl);
            return;
        }
        log.warn("Ajax-Request abgewiesen (Autorisierung verweigert): {} {} "
                        + "— beantwortet mit JSF-partial-response mit <error>",
                request.getMethod(), Log.pfad(request.getRequestURI()));
        JsfAjaxResponses.sendPartialError(response, "AccessDenied",
                "Keine Berechtigung fuer diese Aktion.");
    }

    /**
     * The page the Ajax request came from: only path and query of the Referer, never its host, so the
     * redirect stays on this origin (no open redirect). Otherwise the requested view as {@code .html}.
     */
    static String reloadUrl(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        if (referer != null) {
            try {
                URI uri = URI.create(referer);
                String path = uri.getRawPath();
                if (path != null && path.startsWith("/") && !path.startsWith("//")) {
                    return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
                }
            } catch (IllegalArgumentException ignored) {
                // unparsable Referer -> fall back to the requested view
            }
        }
        String uri = request.getRequestURI();
        return uri.endsWith(".xhtml") ? uri.substring(0, uri.length() - ".xhtml".length()) + ".html" : uri;
    }

    /** A browser that shows the answer as a page; API, MCP and scripts do not ask for {@code text/html}. */
    private static boolean isPageRequest(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        return accept != null && accept.contains("text/html")
                && request.getHeader("X-Requested-With") == null && !JsfAjaxResponses.isJsfAjaxRequest(request);
    }

    /**
     * The own page the form was sent from, signed in or not: public forms have visitors without an account, and a protected
     * page leads to the sign-in by itself. Without such a page the start page or, not signed in, the sign-in page. Whether it is
     * an own page says the browser ({@code Sec-Fetch-Site}, no page can set it), not a comparison with the host of the request
     * (PlaintextHostAbleitungTest).
     */
    private String pageUrl(HttpServletRequest request) {
        if (request.getHeader("Referer") != null && "same-origin".equals(request.getHeader("Sec-Fetch-Site"))) {
            return reloadUrl(request);
        }
        return request.getContextPath() + (isAuthenticated() ? "/" : loginUrl);
    }

    private static String mitHinweis(String url) {
        return url.contains(ABGELAUFEN + "=") ? url : url + (url.contains("?") ? "&" : "?") + ABGELAUFEN + "=1";
    }

    private boolean isAuthenticated() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.isAuthenticated()
                && !trustResolver.isAnonymous(authentication);
    }
}
