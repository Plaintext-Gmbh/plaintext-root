/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.apitoken;

import ch.plaintext.mcpfreigabe.McpFreigabe;
import ch.plaintext.security.Systemlauf;
import ch.plaintext.McpUserRoles;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Canonical bearer token filter for MCP/token REST endpoints ({@code /mcp/*} and the like).
 *
 * <p>Centralizes the {@code McpBearerTokenFilter} implementations that were previously copied —
 * and had diverged — in plaintext-app, plaintext-iot and plaintext-schuetu. The endpoints are
 * registered as {@code permitAll} in the Spring Security chain (see
 * {@code plaintext.security.permitAllPatterns}) so that the request gets through to the servlet;
 * the actual authentication is performed by THIS filter. It is registered via
 * {@link org.springframework.boot.web.servlet.FilterRegistrationBean} (see
 * {@link McpBearerTokenFilterConfig}, property-driven), validates the
 * {@code Bearer} token and returns 401 JSON for a missing/invalid token without continuing the
 * filter chain.</p>
 *
 * <p><b>Validation strategies</b> (configurable, see {@link McpBearerTokenFilterProperties}):</p>
 * <ul>
 *   <li>{@link #jwtOnly(JwtTokenService, McpUserRoles)} — pure JWT signature/expiry check without
 *       DB access. Historically the workaround for the Hikari connection leak of
 *       {@link ApiTokenService#validateToken(String)}, which back then was still annotated
 *       {@code @Transactional}.
 *       Trade-off: server-side token revocation only takes effect at the JWT expiry.</li>
 *   <li>{@link #withRevocationCheck(IApiTokenService, McpUserRoles)} — full validation
 *       including a DB revocation check. Since the leak fix in {@link ApiTokenService#validateToken(String)}
 *       (no longer {@code @Transactional}, root ≥ 1.246.0) it can be called leak-free from servlet
 *       filters as well and is therefore the recommended strategy.</li>
 * </ul>
 *
 * <p><b>SecurityContext hygiene:</b> The filter NEVER mutates the existing
 * {@link SecurityContext} object in place. If the request is sent with an HTTP session cookie
 * (e.g. SPAs that poll a token REST API WITH the session cookie of the logged-in user),
 * {@code HttpSessionSecurityContextRepository} holds exactly that context reference — a
 * {@code getContext().setAuthentication(...)} would overwrite the session authentication in place
 * with the reduced token set and rob the user of their real roles. A fresh context is therefore
 * set and the original one restored in the {@code finally}; that way no token authentication is
 * left behind on pooled Tomcat threads either.</p>
 *
 * <p><b>Roles:</b> The MCP JWT deliberately carries NO roles. So that
 * {@code PlaintextSecurity#getAllowedMandate()} recognizes ROOT, the filter loads the real roles
 * of the token user leak-free via {@link McpUserRoles} and stores them as
 * {@code ROLE_*}/{@code PROPERTY_*} authorities.</p>
 *
 * <p><b>Scope:</b> If the token carries a {@code scope} claim ({@code READ}/{@code WRITE}/
 * {@code ADMIN}, see {@link JwtTokenService#generateToken(Long, String, String, String, int, String)}),
 * the filter grants CUMULATIVE {@code SCOPE_*} authorities (ADMIN also gets SCOPE_WRITE +
 * SCOPE_READ, WRITE also SCOPE_READ) — downstream apps then check via {@code @PreAuthorize
 * ("hasAuthority('SCOPE_WRITE')")} or similar, without hasAnyAuthority chains. <b>If the claim is
 * missing, only {@code READ} applies since card 312</b> (fail-closed). Before that {@code ADMIN}
 * applied as a "gentle migration" — since token issuance did not assign any scope back then, every
 * API token was effectively a full-access token. Anyone still running scope-less legacy tokens in
 * production can restore the old behaviour for a limited time via
 * {@code plaintext.mcp.bearer-filter.legacy-scope-admin=true}.</p>
 *
 * <p><b>Scope cap (cards 1363/1365):</b> the claim is no longer taken on its own. The effective
 * scope is min(claim, what the owner's <em>current</em> roles allow), see
 * {@link ApiTokenScopeDeckel}: by default WRITE/ADMIN only for the roles ADMIN/ROOT, everybody else
 * READ. An owner without any role permitted to use tokens (app setting {@code lese-rollen}) gets 403.</p>
 *
 * <p><b>Revocation:</b> If the token carries a {@code jti} claim AND a {@link JtiRevocationChecker}
 * is available (optional collaborator, see {@link McpBearerTokenFilterConfig}), a request with a
 * revoked token is rejected with 401 just like an invalid token. Without a checker (default) or
 * without a {@code jti} claim (legacy token) no revocation check takes place.</p>
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@Slf4j
public class McpBearerTokenFilter implements Filter {

    /** Scope-Stufe ADMIN (Karte 1416, Sonar java:S1192). */
    private static final String SCOPE_STUFE_ADMIN = "ADMIN";

    /**
     * A role of the user as authority; {@code null} for null/blank and for the reserved
     * {@code PROPERTY_TOKEN_MANDAT_*} (card 1416, Sonar java:S135: split out of the filter loop).
     *
     * <p>PROPERTY_TOKEN_MANDAT_* is reserved and comes EXCLUSIVELY from the token (card 670). If it
     * could also come from the roles column, more than one would be in the context again — and worse:
     * an entry in {@code my_user_entity.roles} could override the tenant of the token and thereby
     * shift the tenant boundary. It is therefore discarded here instead of being adopted.</p>
     */
    private static GrantedAuthority rollenAuthority(String role, Object userId) {
        if (role == null || role.isBlank() || Systemlauf.istSystemrolle(role)) {
            return null; // Karte 1863: die Maschinenrolle vergibt kein Anmeldeweg
        }
        String r = role.toUpperCase();
        if (r.startsWith(TOKEN_MANDAT_PREFIX) || r.startsWith(McpFreigabe.TOKEN_KENNUNG)
                || r.startsWith(McpFreigabe.TOKEN_MODUL)) {
            log.warn("Rolle {} des Benutzers {} ignoriert: {}* ist fuer den Token-Mandanten reserviert",
                    role, userId, TOKEN_MANDAT_PREFIX);
            return null;
        }
        return new SimpleGrantedAuthority(r.startsWith("PROPERTY_") ? r : "ROLE_" + r);
    }

    private static final String BEARER_PREFIX = "Bearer ";

    /**
     * Prefix of the authority that carries the tenant <b>of the presented token</b> (card 670).
     *
     * <p>{@code PROPERTY_MANDAT_*} already exists — but regularly <b>two</b> of them are in the
     * context: one from the token claim and one from the user roles in
     * {@code my_user_entity.roles}, where in PROD the same tenant is stored in upper case
     * ({@code PROPERTY_MANDAT_PLAINTEXT} next to {@code PROPERTY_MANDAT_plaintext}). Whoever pulls
     * "the" tenant out of that set gets sometimes one and sometimes the other, depending on the
     * hash order — measured on 11.08.2026 as two different results for the same token, which left
     * 28 token rows temporarily neither listable nor revocable.
     *
     * <p>This authority comes from exactly one source and therefore occurs exactly once. The
     * existing {@code PROPERTY_MANDAT_*} remain untouched — {@code getAllowedMandate()} and the
     * role check depend on them.
     */
    static final String TOKEN_MANDAT_PREFIX = "PROPERTY_TOKEN_MANDAT_";
    /** Karte 3385: the only address a token limited to MCP modules may use, whatever url-patterns the app adds. */
    static final String MCP_PFAD = "/mcp/*";

    private final TokenValidator tokenValidator;
    private final McpUserRoles mcpUserRoles;
    private final JtiRevocationChecker revocationChecker;

    /**
     * Legacy behaviour for tokens without a {@code scope} claim (card 312, H-7): {@code true} still
     * interprets a missing scope as {@code ADMIN}, {@code false} (default) grants only {@code READ}.
     * Set from {@code plaintext.mcp.bearer-filter.legacy-scope-admin}; as a setter instead of a
     * constructor parameter, so that the existing factories/constructors remain unchanged.
     */
    @Setter
    private boolean legacyScopeAdmin = false;

    /**
     * Caps the claim by the owner's current roles (cards 1363/1365). Default = the secure rule
     * (WRITE/ADMIN only for ADMIN/ROOT); {@link McpBearerTokenFilterConfig} sets the app's
     * configured instance. As a setter for the same reason as {@link #legacyScopeAdmin}.
     */
    @Setter
    private ApiTokenScopeDeckel scopeDeckel = new ApiTokenScopeDeckel();

    /**
     * Servlet URL patterns on which a {@code ui:} token is accepted (card 1492), from
     * {@code plaintext.mcp.bearer-filter.ui-token-url-patterns}. Default empty = nowhere, the
     * behaviour before. {@link McpBearerTokenFilterConfig} refuses any pattern that reaches
     * {@code /mcp}.
     */
    @Setter
    private List<String> uiTokenUrlPatterns = List.of();

    /**
     * @param tokenValidator    validation strategy for the raw bearer token (without prefix)
     * @param mcpUserRoles      leak-free role lookup for the token user
     * @param revocationChecker optional jti blocklist check (never {@code null} — no-op default
     *                          via the static factories when no app bean is present)
     */
    public McpBearerTokenFilter(TokenValidator tokenValidator, McpUserRoles mcpUserRoles, JtiRevocationChecker revocationChecker) {
        this.tokenValidator = Objects.requireNonNull(tokenValidator, "tokenValidator");
        this.mcpUserRoles = Objects.requireNonNull(mcpUserRoles, "mcpUserRoles");
        this.revocationChecker = Objects.requireNonNull(revocationChecker, "revocationChecker");
    }

    /**
     * JWT-only validation (signature + expiry, NO DB access, no revocation before expiry) —
     * the previous behaviour of the app/schuetu copies, without a jti blocklist check.
     */
    public static McpBearerTokenFilter jwtOnly(JwtTokenService jwtTokenService, McpUserRoles mcpUserRoles) {
        return jwtOnly(jwtTokenService, mcpUserRoles, jti -> false);
    }

    /** Like {@link #jwtOnly(JwtTokenService, McpUserRoles)}, additionally with a jti blocklist check. */
    public static McpBearerTokenFilter jwtOnly(JwtTokenService jwtTokenService, McpUserRoles mcpUserRoles,
                                                JtiRevocationChecker revocationChecker) {
        Objects.requireNonNull(jwtTokenService, "jwtTokenService");
        return new McpBearerTokenFilter(
                token -> jwtTokenService.validateToken(token)
                        .map(r -> new ValidatedToken(r.userId(), r.mandat(), r.email(), r.scope(), r.jti(),
                                r.tokenName())),
                mcpUserRoles, revocationChecker);
    }

    /**
     * Full validation including a DB revocation check — the previous behaviour of the iot copy
     * and the recommended strategy.
     * <p>
     * <b>No longer "leak-free since root ≥ 1.246.0" (card 655, 11.08.2026).</b> That fix removed
     * the {@code @Transactional} leak; the view-bound one remains: the OSIV filter wraps this
     * filter chain, which is why the JPA revocation lookup holds its DB connection until the end
     * of the request — with an MCP session therefore for its entire lifetime. Measured in
     * plaintext-iot: 15 {@code Apparent connection leak detected} in 7 days with
     * {@code ApiTokenService.validateVerifiedToken} on the stack. Assessment and the reasoning why
     * this is not (yet) reworked are in the Javadoc of {@link ApiTokenService#validateToken}. Without a jti blocklist check
     * (the hash allowlist in {@link ApiTokenService} already covers revocation here; tokens minted
     * by this strategy currently carry no scope/jti claim).
     */
    public static McpBearerTokenFilter withRevocationCheck(IApiTokenService apiTokenService, McpUserRoles mcpUserRoles) {
        return withRevocationCheck(apiTokenService, mcpUserRoles, jti -> false);
    }

    /** Like {@link #withRevocationCheck(IApiTokenService, McpUserRoles)}, additionally with a jti blocklist check. */
    public static McpBearerTokenFilter withRevocationCheck(IApiTokenService apiTokenService, McpUserRoles mcpUserRoles,
                                                             JtiRevocationChecker revocationChecker) {
        Objects.requireNonNull(apiTokenService, "apiTokenService");
        return new McpBearerTokenFilter(
                token -> apiTokenService.validateToken(token)
                        // scope MUST be passed through (card 349): otherwise every token in this
                        // strategy would arrive without a claim and the fail-closed default would
                        // degrade it to READ — switching to validation: DATABASE would then silently
                        // cut all EINTRAGEN flows (Zeiterfassung-Uhr, Juriwagen) down to read access.
                        .map(r -> new ValidatedToken(r.userId(), r.mandat(), r.email(), r.scope(), null,
                                r.tokenName(), r.mcpModule())),
                mcpUserRoles, revocationChecker);
    }

    /** The bearer token from the header, or {@code null} (with a log line) when header or prefix is missing. */
    private static String tokenAusKopf(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        boolean praefixPasst = authHeader != null && authHeader.startsWith(BEARER_PREFIX);
        if (!praefixPasst || authHeader.substring(BEARER_PREFIX.length()).isBlank()) {
            // Card 2906: this branch used to be silent, so a client with a misnamed header left no
            // trace at all. Never the value: only whether the header exists, the prefix and the length.
            log.warn("Bearer request rejected: {} {} — Authorization header {}, prefix 'Bearer ' {}, length {} → 401",
                    request.getMethod(), request.getRequestURI(),
                    authHeader == null ? "missing" : "present", praefixPasst ? "ok" : "wrong",
                    authHeader == null ? 0 : authHeader.length());
            return null;
        }
        return authHeader.substring(BEARER_PREFIX.length());
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String token = tokenAusKopf(httpRequest);
        if (token == null) {
            unauthorized(httpResponse);
            return;
        }

        Optional<ValidatedToken> result = tokenValidator.validate(token);
        if (result.isEmpty()) {
            unauthorized(httpResponse);
            return;
        }

        ValidatedToken validation = result.get();
        if (gesperrt(httpRequest, validation)) {
            unauthorized(httpResponse);
            return;
        }
        // Karte 3385: a token issued for MCP modules only is worth nothing at any other address of this filter.
        if (!validation.mcpModule().isEmpty() && !passt(pfad(httpRequest), MCP_PFAD)) {
            log.warn("MCP request rejected: token '{}' (userId={}, mandat={}) is limited to MCP modules, {} is not MCP",
                    validation.tokenName(), validation.userId(), validation.mandat(), httpRequest.getRequestURI());
            forbidden(httpResponse);
            return;
        }

        // Real roles of the user, loaded once: they feed the role authorities below AND cap the
        // scope (cards 1363/1365). A failing lookup yields no roles and thereby at most READ.
        Set<String> userRoles = mcpUserRoles.rolesForUser(validation.userId());
        if (userRoles == null) {
            userRoles = Set.of();
        }

        // SECURITY (cards 1363/1365, HD7): the scope in the claim was chosen by the user; it must
        // not replace the role. Effective scope = min(claim, what the CURRENT roles allow) —
        // existing tokens of non-admins drop to READ on their next request, without revocation.
        String claim = scopeClaimOderFallback(validation.scope());
        Optional<String> gedeckelt = scopeDeckel.deckeln(claim, userRoles, validation.tokenName());
        if (gedeckelt.isEmpty()) {
            log.warn("MCP request rejected: userId={} (mandat={}) has no role that may use API tokens here",
                    validation.userId(), validation.mandat());
            forbidden(httpResponse);
            return;
        }
        if (ApiTokenScopeDeckel.stufe(gedeckelt.get()) < ApiTokenScopeDeckel.stufe(claim)) {
            log.info("MCP token scope capped: userId={} token='{}' claim={} -> {} (roles do not allow more)",
                    validation.userId(), validation.tokenName(), claim, gedeckelt.get());
        }

        Set<GrantedAuthority> authorities = authorities(validation, gedeckelt.get(), userRoles);
        var auth = new UsernamePasswordAuthenticationToken(validation.email(), null, authorities);

        // IMPORTANT: do NOT mutate the existing SecurityContext object (session context protection,
        // see class Javadoc). Set a fresh context, restore the previous one in the finally —
        // that also defensively clears the token authentication off the pooled thread.
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext bearerContext = SecurityContextHolder.createEmptyContext();
        bearerContext.setAuthentication(auth);
        SecurityContextHolder.setContext(bearerContext);
        try {
            log.debug("MCP request authenticated for user {} mandat={}", validation.userId(), validation.mandat());
            chain.doFilter(request, response);
        } catch (ServletException | RuntimeException ex) {
            AccessDeniedException e = findeAccessDenied(ex);
            if (e == null) {
                throw ex;
            }
            // SECURITY/API CONTRACT (card 652): a bearer client lacking a permission used to get
            // HTTP 302 to /login.html — HTML for a device that expects JSON. Measured on
            // schuetu INT on 11.08.2026: READ token against
            // @PreAuthorize("hasAuthority('SCOPE_WRITE')") -> 302; with `curl -L` that turns into
            // HTTP 200 with 14 534 bytes of login page, i.e. a success in the calling script.
            //
            // WHY THE CATCH TYPE IS BROADER THAN THE EXPECTED EXCEPTION (card 652, measured on
            // 11.08.2026): the first attempt caught AccessDeniedException here exclusively — and
            // was never executed. The reason is not the position of this filter, but the
            // WRAPPING: the AuthorizationDeniedException from @PreAuthorize is wrapped by the
            // DispatcherServlet into a jakarta.servlet.ServletException before it reaches the
            // filter chain. An integration test over the real chain made that visible
            // (BearerAccessDeniedChainTest): "filter sees exception
            // jakarta.servlet.ServletException". Spring's own ExceptionTranslationFilter therefore
            // does the same as this method — it searches the cause chain.
            //
            // Without that unwrapping the exception travelled further outwards to the
            // ExceptionTranslationFilter; there the SecurityContext had already been made anonymous
            // again by the finally below, and the LoginUrlAuthenticationEntryPoint turned the
            // denied permission into a redirect to /login.html. A device got HTML instead of JSON,
            // a script with `curl -L` even HTTP 200 — a missing permission reported as success.
            //
            // The case is concluded here, where it arose: the same JSON shape as the 401
            // above, and only for the url-patterns of this filter — JSF/browser paths never come
            // through here and still redirect to /login.html.
            if (httpResponse.isCommitted()) {
                // The response is already under way (e.g. an SSE connection under /mcp): appending a
                // JSON body would destroy the data stream. Better to pass the exception on instead.
                throw e;
            }
            log.warn("MCP request abgewiesen (Recht fehlt): {} {} — userId={}, scope={} → 403 JSON",
                    httpRequest.getMethod(), httpRequest.getRequestURI(),
                    validation.userId(), validation.scope());
            forbidden(httpResponse);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    /** UI-Ausweis an der API oder widerrufener Token: beides ist hier nichts wert (401). */
    private boolean gesperrt(HttpServletRequest httpRequest, ValidatedToken validation) {
        // SECURITY (card 1257): a browser credential is not an API credential. The watch phone
        // link is a signed token in a URL; whoever gets the link holds it. Its scope cannot say
        // "watch pages only" — the ladder knows READ/EINTRAGEN/ADMIN, and an unknown value falls
        // back to READ, which HERE is read access to the whole application with the owner's
        // roles. The name prefix says it instead, and this is where it is enforced: such a token
        // is worth nothing at the API, no matter what its scope claims.
        if (istNurFuerDieOberflaeche(validation.tokenName()) && !uiTokenErlaubt(httpRequest)) {
            log.warn("MCP request rejected: token '{}' (userId={}, mandat={}) is a UI credential ('{}')",
                    validation.tokenName(), validation.userId(), validation.mandat(),
                    IApiTokenService.UI_TOKEN_NAME_PREFIX);
            return true;
        }
        if (validation.jti() != null && revocationChecker.isRevoked(validation.jti())) {
            log.warn("MCP request rejected: token jti={} (userId={}, mandat={}) is revoked",
                    validation.jti(), validation.userId(), validation.mandat());
            return true;
        }
        return false;
    }

    private Set<GrantedAuthority> authorities(ValidatedToken validation, String scope, Set<String> userRoles) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
        authorities.add(new SimpleGrantedAuthority("PROPERTY_MYUSERID_" + validation.userId()));
        authorities.add(new SimpleGrantedAuthority("PROPERTY_MANDAT_" + validation.mandat()));
        // Unambiguous second copy of the same value — see TOKEN_MANDAT_PREFIX. It is the only
        // tenant authority that is guaranteed to occur exactly once.
        authorities.add(new SimpleGrantedAuthority(TOKEN_MANDAT_PREFIX + validation.mandat()));
        // Karte 2890: the name of the presented token (OAuth: one per connector connection, stable across refresh),
        // reserved like the token tenant; the MCP release narrows per token with it. Never the token value.
        if (validation.tokenName() != null && !validation.tokenName().isBlank()) {
            authorities.add(new SimpleGrantedAuthority(McpFreigabe.TOKEN_KENNUNG + validation.tokenName()));
        }
        // Karte 3385: the MCP tool groups the token was issued for; McpWerkzeugKatalog lists and calls only those.
        for (String modul : validation.mcpModule()) {
            authorities.add(new SimpleGrantedAuthority(McpFreigabe.TOKEN_MODUL + modul));
        }
        addScopeAuthorities(authorities, scope);
        // Real roles of the user (ROOT/ADMIN/PROPERTY_MANDAT_* etc.) — so that getAllowedMandate() is correct.
        for (String role : userRoles) {
            GrantedAuthority a = rollenAuthority(role, validation.userId());
            if (a != null) {
                authorities.add(a);
            }
        }
        return authorities;
    }

    /**
     * Searches the cause chain for an {@link AccessDeniedException} (card 652).
     *
     * <p>The exception from {@code @PreAuthorize} does not reach a servlet filter in its own
     * shape, but wrapped in a {@link ServletException}. That is exactly what the first attempt
     * missed. Spring Security's own {@code ExceptionTranslationFilter} solves it the same way,
     * via its {@code ThrowableAnalyzer}.</p>
     *
     * <p>The chain is traversed with a depth limit: an exception that carries itself as its cause
     * (occurs with some wrappers) would otherwise lead to an endless loop.</p>
     *
     * @return the exception found, or {@code null} if none is contained in the chain
     */
    public static AccessDeniedException findeAccessDenied(Throwable ex) {
        Throwable aktuell = ex;
        for (int tiefe = 0; aktuell != null && tiefe < 10; tiefe++) {
            if (aktuell instanceof AccessDeniedException treffer) {
                return treffer;
            }
            Throwable ursache = aktuell.getCause();
            if (ursache == aktuell) {
                return null;
            }
            aktuell = ursache;
        }
        return null;
    }

    private void unauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"Unauthorized\",\"message\":\"Valid Bearer token required\"}");
    }

    /**
     * Counterpart to {@link #unauthorized(HttpServletResponse)} for the case "token valid, permission
     * missing" (card 652). Deliberately without stating which scope was missing: the client cannot
     * change anything about it, and the endpoint permission matrix does not belong in an error response.
     */
    private void forbidden(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"Forbidden\",\"message\":\"Token lacks the required scope for this endpoint\"}");
    }

    /**
     * Whether the token name marks it as a browser credential
     * ({@link IApiTokenService#UI_TOKEN_NAME_PREFIX}). A token without a name is <b>not</b> one:
     * machine tokens minted directly via {@code JwtTokenService} carry none, and they must keep
     * working (card 305).
     */
    static boolean istNurFuerDieOberflaeche(String tokenName) {
        return tokenName != null
                && tokenName.trim().toLowerCase(java.util.Locale.ROOT)
                        .startsWith(IApiTokenService.UI_TOKEN_NAME_PREFIX);
    }

    /** Whether the request path lies on one of {@link #uiTokenUrlPatterns} (card 1492). */
    private boolean uiTokenErlaubt(HttpServletRequest request) {
        String pfad = pfad(request);
        return uiTokenUrlPatterns.stream().anyMatch(muster -> passt(pfad, muster));
    }

    /** servletPath + pathInfo: decoded and normalized by the container, unlike getRequestURI(). */
    private static String pfad(HttpServletRequest request) {
        return Objects.toString(request.getServletPath(), "") + Objects.toString(request.getPathInfo(), "");
    }

    /** Servlet URL pattern match: {@code /x/*} covers {@code /x} and everything below, otherwise exact. */
    static boolean passt(String pfad, String muster) {
        if (muster.endsWith("/*")) {
            String basis = muster.substring(0, muster.length() - 2);
            return pfad.equals(basis) || pfad.startsWith(basis + "/");
        }
        return pfad.equals(muster);
    }

    /**
     * Grants cumulative {@code SCOPE_*} authorities: SCOPE_READ always, SCOPE_WRITE <b>and</b>
     * SCOPE_EINTRAGEN additionally for WRITE/EINTRAGEN/ADMIN, SCOPE_ADMIN additionally for ADMIN. An
     * unrecognized claim value gets ONLY SCOPE_READ (least privilege).
     *
     * <p><b>Transition window (card 545):</b> {@code WRITE} is the new name of the previous scope
     * {@code EINTRAGEN} (decision by Daniel, 05.08.2026). Both claim values are valid and grant
     * the <em>same</em> authorities — otherwise one half of the code would check against
     * SCOPE_EINTRAGEN and the other against SCOPE_WRITE, and a token would only make it half the
     * way. The old name is only dropped once all downstream {@code @PreAuthorize} expressions use
     * {@code SCOPE_WRITE} (stage 3 of the card).</p>
     *
     * <p><b>Missing/empty claim ⇒ {@code READ} (card 312, H-7).</b> Previously {@code ADMIN} applied
     * here as a "gentle migration" — combined with the fact that token issuance did not assign any
     * scope at all, that made <em>every</em> API token a full-access token in practice. Anyone who
     * needs the legacy behaviour for a limited time sets
     * {@code plaintext.mcp.bearer-filter.legacy-scope-admin=true}
     * (see {@link McpBearerTokenFilterProperties#isLegacyScopeAdmin()}).</p>
     */
    private void addScopeAuthorities(Set<GrantedAuthority> authorities, String scope) {
        String effective = scopeClaimOderFallback(scope);
        authorities.add(new SimpleGrantedAuthority("SCOPE_READ"));
        if (effective.equals("WRITE") || effective.equals("EINTRAGEN") || effective.equals(SCOPE_STUFE_ADMIN)) {
            authorities.add(new SimpleGrantedAuthority("SCOPE_WRITE"));
            authorities.add(new SimpleGrantedAuthority("SCOPE_EINTRAGEN"));
        }
        if (effective.equals(SCOPE_STUFE_ADMIN)) {
            authorities.add(new SimpleGrantedAuthority("SCOPE_ADMIN"));
        }
    }

    /**
     * The claim, or the fallback for a missing/empty claim (READ; ADMIN with
     * {@code legacy-scope-admin}, card 312), upper case.
     */
    private String scopeClaimOderFallback(String scope) {
        String fallback = legacyScopeAdmin ? SCOPE_STUFE_ADMIN : "READ";
        return (scope == null || scope.isBlank()) ? fallback : scope.trim().toUpperCase();
    }

    /**
     * Validation strategy: raw bearer token (without the {@code "Bearer "} prefix) in,
     * validated principal out — or {@link Optional#empty()} for an invalid token.
     */
    @FunctionalInterface
    public interface TokenValidator {
        Optional<ValidatedToken> validate(String token);
    }

    /**
     * Minimal validated principal that the filter needs for authentication + authorities.
     *
     * @param userId user ID from the token
     * @param mandat mandat identifier from the token
     * @param email  e-mail of the token user (becomes the principal name)
     * @param scope  {@code READ}/{@code EINTRAGEN}/{@code ADMIN}, or {@code null} (legacy token
     *               without a scope claim; then the fail-closed default applies)
     * @param jti    token ID for the revocation check, or {@code null} (legacy token, or the
     *               DATABASE strategy, which uses its own hash-based revocation)
     */
    public record ValidatedToken(Long userId, String mandat, String email, String scope, String jti,
                                 String tokenName, Set<String> mcpModule) {

        /** Karte 3385: {@code mcpModule} are the MCP tool groups the token is limited to; {@code null} or empty = all. */
        public ValidatedToken {
            mcpModule = mcpModule == null ? Set.of() : Set.copyOf(mcpModule);
        }

        /** Without a module list: the token may use every module. */
        public ValidatedToken(Long userId, String mandat, String email, String scope, String jti, String tokenName) {
            this(userId, mandat, email, scope, jti, tokenName, null);
        }

        /**
         * Without a name — the previous shape of this record. Kept so that a validation
         * strategy outside this reactor keeps compiling; such a token then counts as an API
         * token, which is the behaviour before card 1257.
         */
        public ValidatedToken(Long userId, String mandat, String email, String scope, String jti) {
            this(userId, mandat, email, scope, jti, null);
        }
    }
}
