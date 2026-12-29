/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.ratelimit;

import ch.plaintext.NosecTokenSchluessel;
import ch.plaintext.arch.AllowRawScheduled;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.SicherheitsEreignis;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.util.UriUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Rate limiting filter for REST API endpoints.
 * Limits requests per IP address to prevent abuse.
 *
 * <p>SECURITY (card 303, finding 1): the filter has to run <b>before</b> the
 * {@code springSecurityFilterChain}, otherwise the branches for {@code POST /login} and
 * {@code POST /ott/generate} are dead code — Spring's {@code UsernamePasswordAuthenticationFilter}
 * ends the request inside the security chain and no longer calls {@code chain.doFilter()}.
 * The order is therefore set explicitly in {@link RateLimitFilterConfig}; a
 * plain {@code @Component} ends up at {@code Ordered.LOWEST_PRECEDENCE} and thus far
 * <em>behind</em> security.
 */
@Slf4j
@Component
@AllowRawScheduled // System guard: cleanup of rate-limit buckets on a sub-minute interval, no cron expression possible
public class RateLimitFilter implements Filter {

    private static final String CLAUDE_PFAD = "/nosec/api/claude";

    /** Card 1495 (S-4): a path parameter ({@code ;x=1}) up to the end of its segment. */
    private static final Pattern PFAD_PARAMETER = Pattern.compile(";[^/]*");

    /**
     * The request URI as Spring Security and MVC compare it: path parameters ({@code ;…}) removed in every segment,
     * then percent-decoded. Every filter that decides by path has to look at this form, not at the raw URI.
     */
    public static String vergleichspfad(String requestUri) {
        return UriUtils.decode(PFAD_PARAMETER.matcher(requestUri).replaceAll(""), StandardCharsets.UTF_8);
    }

    private final RateLimiter apiLimiter;
    private final RateLimiter loginLimiter;
    private final RateLimiter claudeLimiter;
    private final RateLimiter nosecTokenLimiter;
    /** SECURITY (card 314, item 16): catch-all limit for all remaining /nosec/ paths. */
    private final RateLimiter nosecPublicLimiter;
    /**
     * Card 657: a separate, considerably larger bucket for CalDAV/CardDAV. These paths lie under
     * {@code /nosec/} only so that the form login does not intercept them — they are
     * protected by basic auth and precisely not "public".
     */
    private final RateLimiter davLimiter;
    private final ClientIpResolver clientIpResolver;
    /**
     * Karte 2933: /nosec requests with a token a module recognises as valid ({@link NosecTokenSchluessel}) count per
     * token instead of per IP. A room shares one address; 30 phones reacting used to exhaust the 60/min IP bucket.
     */
    private RateLimiter nosecSaalLimiter = new RateLimiter(DEFAULT_SAAL_MAX_REQUESTS, 60_000L);
    private ObjectProvider<NosecTokenSchluessel> tokenSchluessel;

    /** Default of the per-token bucket: the presentation module itself caps a room at 20 reactions/s. */
    static final int DEFAULT_SAAL_MAX_REQUESTS = 1200;

    /** Default of the DAV bucket, also for the test constructors (card 657). */
    static final int DEFAULT_DAV_MAX_REQUESTS = 240;
    static final int DEFAULT_DAV_WINDOW_SECONDS = 60;

    @org.springframework.beans.factory.annotation.Autowired
    public RateLimitFilter(
            @Value("${plaintext.rate-limit.api.max-requests:60}") int apiMaxRequests,
            @Value("${plaintext.rate-limit.api.window-seconds:60}") int apiWindowSeconds,
            @Value("${plaintext.rate-limit.login.max-requests:10}") int loginMaxRequests,
            @Value("${plaintext.rate-limit.login.window-seconds:60}") int loginWindowSeconds,
            @Value("${plaintext.rate-limit.claude.max-requests:60}") int claudeMaxRequests,
            @Value("${plaintext.rate-limit.claude.window-seconds:60}") int claudeWindowSeconds,
            @Value("${plaintext.rate-limit.nosec-token.max-requests:20}") int nosecTokenMaxRequests,
            @Value("${plaintext.rate-limit.nosec-token.window-seconds:60}") int nosecTokenWindowSeconds,
            @Value("${plaintext.rate-limit.nosec-public.max-requests:60}") int nosecPublicMaxRequests,
            @Value("${plaintext.rate-limit.nosec-public.window-seconds:60}") int nosecPublicWindowSeconds,
            // Card 657: measured against the nginx access log of plaintext-app, 7 days — one
            // Apple sync run reaches peaks of 85 CalDAV requests per minute, several
            // minutes were above 60. The generic /nosec limit therefore rejected real clients
            // 73 times, among them four calls of the public appointment page by
            // a browser that shared the bucket with the concurrent sync.
            // 240 instead of 90: a first sync of a new device makes a multiple of a
            // follow-up sync, and one connection has several devices behind the same address.
            @Value("${plaintext.rate-limit.dav.max-requests:240}") int davMaxRequests,
            @Value("${plaintext.rate-limit.dav.window-seconds:60}") int davWindowSeconds,
            @Value("${plaintext.rate-limit.trusted-proxies:" + ClientIpResolver.DEFAULT_TRUSTED_PROXIES + "}")
            String trustedProxies,
            @Value("${plaintext.rate-limit.max-buckets:" + RateLimiter.DEFAULT_MAX_BUCKETS + "}") int maxBuckets) {
        this.apiLimiter = new RateLimiter(apiMaxRequests, apiWindowSeconds * 1000L, maxBuckets);
        this.loginLimiter = new RateLimiter(loginMaxRequests, loginWindowSeconds * 1000L, maxBuckets);
        this.claudeLimiter = new RateLimiter(claudeMaxRequests, claudeWindowSeconds * 1000L, maxBuckets);
        this.nosecTokenLimiter = new RateLimiter(nosecTokenMaxRequests, nosecTokenWindowSeconds * 1000L, maxBuckets);
        this.nosecPublicLimiter = new RateLimiter(nosecPublicMaxRequests, nosecPublicWindowSeconds * 1000L, maxBuckets);
        this.davLimiter = new RateLimiter(davMaxRequests, davWindowSeconds * 1000L, maxBuckets);
        this.clientIpResolver = new ClientIpResolver(trustedProxies);
        log.info("Rate limiting enabled: API={} req/{}s, Login={} req/{}s, Claude-Automation={} req/{}s, "
                        + "Nosec-Token={} req/{}s, Nosec-Public={} req/{}s, CalDAV/CardDAV={} req/{}s, "
                        + "max-buckets={}, trusted-proxies={}",
                apiMaxRequests, apiWindowSeconds, loginMaxRequests, loginWindowSeconds,
                claudeMaxRequests, claudeWindowSeconds, nosecTokenMaxRequests, nosecTokenWindowSeconds,
                nosecPublicMaxRequests, nosecPublicWindowSeconds, davMaxRequests, davWindowSeconds,
                maxBuckets, trustedProxies);
    }

    /** Karte 2933: modules that name the bucket of their valid /nosec tokens, and the size of that bucket. */
    @Autowired
    void setTokenSchluessel(ObjectProvider<NosecTokenSchluessel> tokenSchluessel,
                            @Value("${plaintext.rate-limit.nosec-saal.max-requests:" + DEFAULT_SAAL_MAX_REQUESTS + "}") int max,
                            @Value("${plaintext.rate-limit.nosec-saal.window-seconds:60}") int sekunden,
                            @Value("${plaintext.rate-limit.max-buckets:" + RateLimiter.DEFAULT_MAX_BUCKETS + "}") int maxBuckets) {
        this.tokenSchluessel = tokenSchluessel;
        this.nosecSaalLimiter = new RateLimiter(max, sekunden * 1000L, maxBuckets);
        log.info("Rate limiting: Nosec-Saal (valid module token)={} req/{}s", max, sekunden);
    }

    /** Convenience constructor for tests: default trusted proxies and default bucket cap. */
    RateLimitFilter(int apiMaxRequests, int apiWindowSeconds,
                    int loginMaxRequests, int loginWindowSeconds,
                    int claudeMaxRequests, int claudeWindowSeconds,
                    int nosecTokenMaxRequests, int nosecTokenWindowSeconds) {
        this(apiMaxRequests, apiWindowSeconds, loginMaxRequests, loginWindowSeconds,
                claudeMaxRequests, claudeWindowSeconds, nosecTokenMaxRequests, nosecTokenWindowSeconds,
                60, 60);
    }

    /** Convenience constructor for tests incl. the generic /nosec limit (card 314, item 16). */
    RateLimitFilter(int apiMaxRequests, int apiWindowSeconds,
                    int loginMaxRequests, int loginWindowSeconds,
                    int claudeMaxRequests, int claudeWindowSeconds,
                    int nosecTokenMaxRequests, int nosecTokenWindowSeconds,
                    int nosecPublicMaxRequests, int nosecPublicWindowSeconds) {
        this(apiMaxRequests, apiWindowSeconds, loginMaxRequests, loginWindowSeconds,
                claudeMaxRequests, claudeWindowSeconds, nosecTokenMaxRequests, nosecTokenWindowSeconds,
                nosecPublicMaxRequests, nosecPublicWindowSeconds,
                DEFAULT_DAV_MAX_REQUESTS, DEFAULT_DAV_WINDOW_SECONDS,
                ClientIpResolver.DEFAULT_TRUSTED_PROXIES, RateLimiter.DEFAULT_MAX_BUCKETS);
    }

    /** As above, but with a separate CalDAV/CardDAV limit (card 657). */
    RateLimitFilter(int apiMaxRequests, int apiWindowSeconds,
                    int loginMaxRequests, int loginWindowSeconds,
                    int claudeMaxRequests, int claudeWindowSeconds,
                    int nosecTokenMaxRequests, int nosecTokenWindowSeconds,
                    int nosecPublicMaxRequests, int nosecPublicWindowSeconds,
                    int davMaxRequests, int davWindowSeconds) {
        this(apiMaxRequests, apiWindowSeconds, loginMaxRequests, loginWindowSeconds,
                claudeMaxRequests, claudeWindowSeconds, nosecTokenMaxRequests, nosecTokenWindowSeconds,
                nosecPublicMaxRequests, nosecPublicWindowSeconds,
                davMaxRequests, davWindowSeconds,
                ClientIpResolver.DEFAULT_TRUSTED_PROXIES, RateLimiter.DEFAULT_MAX_BUCKETS);
    }

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse,
                         FilterChain filterChain) throws IOException, ServletException {
        if (!(servletRequest instanceof HttpServletRequest request) ||
            !(servletResponse instanceof HttpServletResponse response)) {
            filterChain.doFilter(servletRequest, servletResponse);
            return;
        }

        // Card 1495 (S-4): compare the path the way Spring Security and MVC will see it, not the raw URI.
        // `POST /login;x=1` (path parameter) or `/log%69n` (encoded letter) used to miss every exact
        // branch below, while PathParameterFilter and Spring's matcher still treated them as /login —
        // the login, TOTP and magic-link limits were bypassed. Hence: strip `;…` in every segment,
        // then percent-decode (encoded `/`, `;`, `%`, `.` are refused later by the StrictHttpFirewall anyway).
        // For the exact login endpoints one trailing slash is dropped as well (fail-closed; the
        // prefix branches keep it, `/nosec/caldav/` must stay a DAV path). The client IP is still
        // read raw (getClientIp).
        String path = vergleichspfad(request.getRequestURI());
        String endpunkt = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;

        // Karte 2965: the spoof-safe client IP for SicherheitsEreignis further down the chain
        // (ForwardedHeaderFilter hides the XFF chain after this filter).
        request.setAttribute(SicherheitsEreignis.IP_ATTRIBUT, getClientIp(request));
        if (pfadAbgewiesen(request, response, path)) {
            return;
        }

        boolean post = "POST".equalsIgnoreCase(request.getMethod());
        if (post && loginBremseOhneRueckgabe(path, endpunkt) && loginGebremst(request, response, path, getClientIp(request))) {
            return;
        }

        if (post && endpunkt.equals("/login")) {
            String clientIp = getClientIp(request);
            if (loginGebremst(request, response, path, clientIp)) {
                return;
            }
            // The limit is meant to slow down guessing attempts, not real logins. Therefore the
            // token is returned after a demonstrably successful login. Deliberately
            // "consume and refund if applicable" instead of "consume only on failure": should the
            // success detection ever fail, the attempt is counted in case of doubt (fail-closed) instead of not at all.
            filterChain.doFilter(servletRequest, servletResponse);
            if (isAuthenticated(request)) {
                loginLimiter.refund(clientIp);
            }
            return;
        }

        // Card 560: the branch for /token-login has been dropped, because the endpoint no longer
        // exists. It thereby falls under anyRequest().authenticated() and is no longer reachable
        // for anonymous users at all -- a rate limit on it would have nothing left to throttle.

        filterChain.doFilter(servletRequest, servletResponse);
    }

    /** Verbraucht ein Token des Login-Limiters; {@code true} wenn keines mehr da war und die 429 geschrieben ist. */
    private boolean loginGebremst(HttpServletRequest request, HttpServletResponse response, String path, String clientIp) throws IOException {
        if (loginLimiter.tryConsume(clientIp)) {
            return false;
        }
        rejectLogin(request, response, path, clientIp);
        return true;
    }

    /** Buckets nach Pfad (API, Claude, /nosec): {@code true} wenn abgewiesen, die 429-Antwort ist dann geschrieben. */
    private boolean pfadAbgewiesen(HttpServletRequest request, HttpServletResponse response, String path)
            throws IOException {
        if (path.startsWith("/api/")) {
            String clientIp = getClientIp(request);
            if (!apiLimiter.tryConsume(clientIp)) {
                log.warn("Rate limit exceeded for API from IP: {}", clientIp);
                rejectJson(request, response);
                return true;
            }
            response.setHeader("X-RateLimit-Remaining", String.valueOf(apiLimiter.getRemainingRequests(clientIp)));
        }

        // H3 hardening: brute-force brake for the token-based Claude automation endpoints.
        // /nosec/** is permitAll — without a limit one IP could guess tokens without bound.
        if (path.startsWith(CLAUDE_PFAD)) {
            String clientIp = getClientIp(request);
            if (!claudeLimiter.tryConsume(clientIp)) {
                log.warn("Rate limit exceeded for Claude automation API from IP: {}", clientIp);
                rejectJson(request, response);
                return true;
            }
        }

        return nosecAbgewiesen(request, response, path);
    }

    /** Die /nosec-Buckets (Token-Pfade, DAV, Rest): {@code true} wenn abgewiesen. */
    private boolean nosecAbgewiesen(HttpServletRequest request, HttpServletResponse response, String path)
            throws IOException {
        // Card 1257: the watch phone link. A signed token in a query string is guessable in
        // principle, so it belongs in the STRICT bucket next to schiri-mobile and not in the
        // generous /nosec one — behind that sit publicly readable pages that several visitors
        // share, here sits a personal permanent pass. One person opening their watch needs a
        // handful of requests a minute, not twenty.
        if (path.startsWith("/nosec/schiri-mobile") || path.startsWith("/nosec/watch")) {
            String clientIp = getClientIp(request);
            if (!nosecTokenLimiter.tryConsume(clientIp)) {
                log.warn("Rate limit exceeded for nosec-token endpoint {} from IP: {}", Log.pfad(path), clientIp);
                rejectJson(request, response);
                return true;
            }
        } else if (path.startsWith("/nosec/caldav/") || path.startsWith("/nosec/carddav/")) {
            // Card 657: CalDAV/CardDAV gets a bucket of its OWN instead of the generic
            // /nosec limit. Two reasons, and the second one is the more important:
            //
            // 1. Order of magnitude. An Apple sync (remindd/dataaccessd) produces
            //    dozens of PROPFIND/REPORT within seconds — measured against the nginx log of plaintext-app over 7 days:
            //    peaks of 85 requests per minute, several minutes above the limit of 60.
            //
            // 2. Different things share the same pot. The shared bucket did not only throttle the
            //    sync, but the PUBLIC appointment page along with it: on 08.08.2026
            //    a browser got HTTP 429 four times within 22 seconds on
            //    /nosec/khost/termin/<token>, because a sync was running in parallel. A visitor
            //    thereby pays for somebody else's devices.
            //
            // Deliberately did NOT raise the generic limit: the justification from card 314/16
            // (fail-closed default for every new /nosec endpoint) remains valid. Besides, CalDAV
            // is not "public" at all — it authenticates via basic auth and lies under /nosec/
            // only so that the form login does not intercept it.
            //
            // The bucket remains effective per client IP: the rejections name the real
            // public address (Graylog: "from IP: 144.2.66.241"), not the Docker bridge --
            // the ClientIpResolver evaluates X-Forwarded-For correctly.
            String clientIp = getClientIp(request);
            if (!davLimiter.tryConsume(clientIp)) {
                log.warn("Rate limit exceeded for CalDAV/CardDAV endpoint {} from IP: {}", Log.pfad(path), clientIp);
                rejectJson(request, response);
                return true;
            }
        } else if (nosecOhneClaude(path) && saalSchluessel(request, path) instanceof String saal) {
            // Karte 2933: a valid module token (audience or screen link of a running presentation) gets its own,
            // larger bucket. Invented tokens yield no key and fall through to the IP bucket below.
            if (!nosecSaalLimiter.tryConsume(saal)) {
                log.warn("Rate limit exceeded for nosec token bucket {} on {}", saal, Log.pfad(path));
                rejectJson(request, response);
                return true;
            }
        } else if (nosecOhneClaude(path)) {
            // SECURITY (card 314, item 16): generic catch-all branch for ALL remaining
            // /nosec/ paths. Until now only /nosec/api/claude and /nosec/schiri-mobile were
            // covered by name; /nosec/wiki and /nosec/challenge (plaintext-app) had
            // NO limit despite a statement to the contrary in their controller Javadocs. Because
            // /nosec/** is permitAll, the default has to be fail-closed: new /nosec endpoints
            // of a consuming app are automatically limited from now on, instead of standing
            // open unnoticed until the next audit.
            //
            // Deliberately a SEPARATE, more generous limiter instead of the strict token limit:
            // behind /nosec/wiki there are publicly readable pages that several visitors
            // behind the same NAT address may fetch. The strict limit still applies
            // to the token-guessing paths above.
            String clientIp = getClientIp(request);
            if (!nosecPublicLimiter.tryConsume(clientIp)) {
                log.warn("Rate limit exceeded for public nosec endpoint {} from IP: {}", Log.pfad(path), clientIp);
                rejectJson(request, response);
                return true;
            }
        }
        return false;
    }

    /** /nosec, ausser der Claude-Automation: die hat oben ihren eigenen Bucket. */
    private static boolean nosecOhneClaude(String path) {
        return path.startsWith("/nosec/") && !path.startsWith(CLAUDE_PFAD);
    }

    /** Karte 2933: the bucket key of the first module that recognises a valid token, else {@code null}. Never throws. */
    private String saalSchluessel(HttpServletRequest request, String path) {
        if (tokenSchluessel == null) {
            return null;
        }
        for (NosecTokenSchluessel q : (Iterable<NosecTokenSchluessel>) tokenSchluessel.orderedStream()::iterator) {
            try {
                String k = q.schluessel(path, request::getParameter);
                if (k != null && !k.isBlank()) {
                    return "saal:" + k;
                }
            } catch (RuntimeException e) { // NOSONAR - a broken module must not open or block /nosec; IP bucket then
                log.warn("NosecTokenSchluessel {} failed on {}: {}", q.getClass().getName(), Log.pfad(path), e.toString());
            }
        }
        return null;
    }

    /**
     * POST-Pfade auf dem Login-Limiter ohne Rueckgabe des Tokens (ausser {@code /login}, das im
     * Filter selbst behandelt wird, weil es nach Erfolg zurueckgibt).
     */
    private static boolean loginBremseOhneRueckgabe(String path, String endpunkt) {
        // SECURITY (card 314, item 10): /password-reset and /register are permitAll and
        // both send mails to an address chosen by the caller. Without a limit this can be
        // abused both to misuse the mail dispatch as a spam relay and to probe the
        // existence of accounts. They run on the login limiter, because they
        // follow the same abuse pattern (login/account operations per IP).
        if (path.startsWith("/password-reset") || path.startsWith("/register")
                || path.equals("/anmelden") || path.startsWith("/anmelden/")) { // Karte 3156: same pattern, mails and codes
            return true;
        }
        // Karte 2676 (M1): POST /ki/oauth/register (RFC 7591, plaintext-modul-mcp-oauth) is permitAll and
        // creates a row per call; the module stops at 5000 clients with 503, so an unauthenticated flood
        // locks every new MCP client out. Same abuse pattern as /register, same bucket, no refund.
        if (endpunkt.equals("/ki/oauth/register")) {
            return true;
        }
        // Status report 29.08.2026 (H3): the second factor was the only login stage without a
        // brake. The lockout key "totp:<user>" in the TotpVerificationController counts
        // failed attempts per account; this branch additionally throttles per address, so that an attacker
        // who has the password cannot try the six digits second by second. No
        // refund: a legitimate user needs exactly one attempt.
        // Karte 3388 (Teil 2): a passkey sign-in is two POSTs (challenge, assertion); a guesser gains nothing from
        // either, so both count on the login limiter without refund.
        return endpunkt.equals("/login/totp") || endpunkt.equals("/ott/generate")
                || endpunkt.equals("/login/webauthn") || endpunkt.equals("/webauthn/authenticate/options");
    }

    /**
     * Does the session hold an authenticated (non-anonymous) user after the request? What is read
     * is the session store of Spring's {@code HttpSessionSecurityContextRepository} — the
     * {@code SecurityContextHolder} has already been cleared at this point. Deliberately no
     * evaluation of the redirect target: that depends on the configuration of the failure handler.
     */
    private boolean isAuthenticated(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return false;
        }
        Object context = session.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        if (!(context instanceof SecurityContext securityContext)) {
            return false;
        }
        Authentication authentication = securityContext.getAuthentication();
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private void rejectJson(HttpServletRequest request, HttpServletResponse response) throws IOException {
        SicherheitsEreignis.melde(request, "rate_limit");
        response.setStatus(429);
        response.setContentType("application/json");
        response.setHeader("Retry-After", "60");
        response.getWriter().write("{\"error\":\"Too many requests\"}");
    }

    /**
     * Response for the login paths. Previously {@code setStatus(429)} was combined here with a
     * subsequent {@code sendRedirect(...)} — the redirect overrides the status,
     * so in the end a 302 went out and the client could not tell at all that it had been
     * limited (the target page does not evaluate {@code error=rate_limited} anywhere either). Now a
     * real 429 with {@code Retry-After} and a short, linked message goes out.
     */
    private void rejectLogin(HttpServletRequest request, HttpServletResponse response, String path, String clientIp) throws IOException {
        SicherheitsEreignis.melde(request, "rate_limit", "bucket", "login");
        log.warn("Rate limit exceeded for login path {} from IP: {}", Log.pfad(path), clientIp);
        response.setStatus(429);
        response.setContentType("text/html;charset=UTF-8");
        response.setHeader("Retry-After", "60");
        response.getWriter().write("<!DOCTYPE html><html lang=\"de\"><head><meta charset=\"utf-8\">"
                + "<title>Zu viele Anmeldeversuche</title></head><body>"
                + "<h1>Zu viele Anmeldeversuche</h1>"
                + "<p>Bitte in einer Minute erneut versuchen.</p>"
                + "<p><a href=\"/login.xhtml?error=rate_limited\">Zurueck zur Anmeldung</a></p>"
                + "</body></html>");
    }

    /**
     * SECURITY (card 303, finding 2): previously the first — freely choosable by the client —
     * {@code X-Forwarded-For} element was used as the bucket key. For details on the current
     * procedure see {@link ClientIpResolver}. {@code X-Real-IP} is deliberately no longer
     * evaluated: the header carries no hop chain and is therefore not verifiable.
     */
    String getClientIp(HttpServletRequest request) {
        return clientIpResolver.resolve(request);
    }

    @Scheduled(fixedRate = 300000)
    public void cleanupExpiredBuckets() {
        apiLimiter.cleanup();
        loginLimiter.cleanup();
        claudeLimiter.cleanup();
        nosecTokenLimiter.cleanup();
        nosecPublicLimiter.cleanup();
        nosecSaalLimiter.cleanup();
        davLimiter.cleanup();
    }
}
