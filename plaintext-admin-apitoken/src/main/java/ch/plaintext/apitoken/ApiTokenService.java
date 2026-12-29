/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.apitoken;

import ch.plaintext.adresse.MandatAdressen;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Autowired;
import ch.plaintext.modules.ModulApiUmsetzung;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Service for managing API tokens with JWT support.
 * Implements {@link IApiTokenService} for cross-module usage.
 * <p>
 * Tokens are RS256-signed JWTs. Only the SHA-256 hash of the JWT is stored in the database.
 * The actual JWT string is returned once at creation time and cannot be recovered.
 * <p>
 * Validation flow:
 * 1. Validate JWT signature (PKI/RS256) via {@link JwtTokenService}
 * 2. Compute SHA-256 hash of the JWT
 * 3. Look up hash in DB to check revocation/invalidation status
 *
 * @author Plaintext GmbH
 * @since 2026
 */
@Service
@RequiredArgsConstructor
@Slf4j
@ModulApiUmsetzung(beschreibung = "Manages API tokens as RS256-signed JWTs; only the SHA-256 hash is stored, the plain token is shown once when it is created.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.INTERN,
        hinweise = {"A token belongs to one user and their tenant", "Revocation takes effect at the next check", "A lost plain token cannot be recovered, only reissued"},
        beispiele = {"createToken(\"ci\", ...) returns the JWT exactly once"})
public class ApiTokenService implements IApiTokenService {

    private final ApiTokenRepository apiTokenRepository;
    private final JwtTokenService jwtTokenService;

    /**
     * Leak-free read access for the revocation check (card 659) — see
     * {@link ApiTokenRevocationLookup} for the reason why this one path bypasses JPA.
     */
    private final ApiTokenRevocationLookup revocationLookup;

    /** Karte 3280, absent without the shell. */
    @Setter(onMethod_ = @Autowired(required = false))
    private MandatAdressen adressen;

    /** Karte 3385: tells whether the bearer filter reads the token row; absent where the filter is not registered. */
    @Setter(onMethod_ = @Autowired(required = false))
    private McpBearerTokenFilterProperties bearerFilter;

    private static final int MAX_TOKENS_PER_USER = 20;

    /**
     * {@inheritDoc}
     * <p>
     * Generates a JWT token, computes its SHA-256 hash, stores only the hash in the database,
     * and returns the JWT string (one-time, not recoverable).
     */
    @Override
    @Transactional
    public String createToken(Long userId, String mandat, String tokenName, String email, int validityDays) {
        return erzeugeToken(userId, mandat, tokenName, email, validityDays, null, null);
    }

    /**
     * Like {@link #createToken(Long, String, String, String, int)}, but with an explicit permission
     * {@code scope} ({@code READ}/{@code EINTRAGEN}/{@code ADMIN}) in the JWT.
     *
     * <p><b>Why this is necessary (card 312, H-7):</b> up to this point the issuing always created
     * tokens <em>without</em> a {@code scope} claim, and {@code McpBearerTokenFilter} read a
     * missing scope as {@code ADMIN}. That effectively made every API token a full-access token. The
     * filter is being switched to fail-closed ({@code READ}) — but that is only safe if the
     * issuing <em>can</em> assign a scope at all. That is exactly what this overload provides.</p>
     *
     * @param scope {@code READ}, {@code EINTRAGEN} or {@code ADMIN}; {@code null}/empty omits the
     *              claim (legacy behaviour, the filter's fail-closed default then applies)
     */
    @Override
    @Transactional
    public String createToken(Long userId, String mandat, String tokenName, String email, int validityDays,
                              String scope) {
        return erzeugeToken(userId, mandat, tokenName, email, validityDays, scope, null);
    }

    /**
     * Karte 3385: like {@link #createToken(Long, String, String, String, int, String)}, limited to the MCP tool groups
     * {@code mcpModule} (names of {@code McpWerkzeugVerzeichnis}); empty = every module. The list lives with the row
     * only, so renewing keeps it and nothing reachable through the token can change it.
     */
    @Transactional
    public String createToken(Long userId, String mandat, String tokenName, String email, int validityDays,
                              String scope, Collection<String> mcpModule) {
        return erzeugeToken(userId, mandat, tokenName, email, validityDays, scope, ApiToken.moduleText(mcpModule));
    }

    /**
     * Karte 3385: a module list is enforced only where the bearer filter reads the token row
     * ({@code plaintext.mcp.bearer-filter.validation: DATABASE}). Elsewhere it would be stored but never read, so it
     * is neither offered nor accepted there.
     */
    public boolean istModulbegrenzungMoeglich() {
        return bearerFilter != null && bearerFilter.isEnabled()
                && bearerFilter.getValidation() == McpBearerTokenFilterProperties.Validation.DATABASE;
    }

    /** Karte 3280: a token lives for months and reads the roles again on every call; a tenant only visited must not get into it. */
    private void nurImEigenenMandat() {
        if (adressen != null && adressen.istZuBesuch()) {
            throw new IllegalStateException("Ein API-Token gibt es nur unter der Adresse, zu der Ihr Konto gehört.");
        }
    }

    /**
     * The actual issuing, <b>private</b> on purpose (java:S6809/S2229, card 1273).
     *
     * <p>Four public entry points lead here: two {@code createToken} overloads and both
     * {@code regenerateToken} overloads. As long as one public method called another, the call
     * went past the Spring proxy and the {@code @Transactional} of the called method was without
     * effect — here it happened to do no harm, because every caller already carries the
     * annotation and the outer transaction was open. That is luck, not a design: the moment a
     * caller without an annotation is added, the write silently runs unbounded. With a private
     * implementation the question cannot arise, because the boundary sits where it is entered.</p>
     */
    private String erzeugeToken(Long userId, String mandat, String tokenName, String email, int validityDays,
                                String scope, String mcpModule) {
        nurImEigenenMandat();
        if (mcpModule != null && !mcpModule.isBlank()) {
            // Karte 3385: a list nothing would read is not stored, and a browser credential never reaches /mcp.
            if (!istModulbegrenzungMoeglich()) {
                throw new IllegalStateException("Eine Modulliste ist in dieser Anwendung nicht möglich.");
            }
            if (McpBearerTokenFilter.istNurFuerDieOberflaeche(tokenName)) {
                throw new IllegalStateException("Ein Token für die Oberfläche kann keine Modulliste tragen.");
            }
        }
        // Check max tokens limit — Karte 3380: only tokens that can actually be used count
        // towards the budget. Expired rows stayed in the count before and blocked issuing
        // although the user had freed their budget by letting tokens lapse.
        long existingCount = apiTokenRepository
                .findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(userId, mandat, false).stream()
                .filter(t -> !t.isExpired())
                .count();
        if (existingCount >= MAX_TOKENS_PER_USER) {
            throw new IllegalStateException("Maximale Anzahl Tokens erreicht (" + MAX_TOKENS_PER_USER + ")");
        }

        // Check for duplicate name
        if (tokenName != null && !tokenName.isBlank()) {
            Optional<ApiToken> existing = apiTokenRepository
                    .findByUserIdAndMandatAndTokenNameAndDeleted(userId, mandat, tokenName, false);
            if (existing.isPresent()) {
                throw new IllegalStateException("Ein Token mit diesem Namen existiert bereits: " + tokenName);
            }
        }

        // Enforce bounds
        if (validityDays < JwtTokenService.MIN_VALIDITY_DAYS) validityDays = JwtTokenService.MIN_VALIDITY_DAYS;
        if (validityDays > JwtTokenService.MAX_VALIDITY_DAYS) validityDays = JwtTokenService.MAX_VALIDITY_DAYS;

        // Generate JWT token (with explicit scope claim, if set — see Javadoc/card 312)
        String jwtToken = jwtTokenService.generateToken(userId, mandat, email, tokenName, validityDays, scope);

        // Compute SHA-256 hash of the JWT - only the hash is stored
        String hash = sha256(jwtToken);

        Instant expiresAt = Instant.now().plus(Duration.ofDays(validityDays));

        ApiToken token = new ApiToken();
        token.setTokenHash(hash);
        // Card 664: without the jti in the row, the filter cannot map an incoming token to its
        // row -> revoke_api_token reports success and the token keeps working.
        token.setJti(jwtTokenService.extractJti(jwtToken).orElse(null));
        token.setUserId(userId);
        token.setMandat(mandat);
        token.setTokenName(tokenName);
        token.setUserEmail(email);
        token.setDescription("JWT API Token" + (tokenName != null ? " - " + tokenName : ""));
        token.setScope(scope);
        token.setMcpModule(mcpModule);
        token.setExpiresAt(LocalDateTime.ofInstant(expiresAt, ZoneId.systemDefault()));
        token.setDeleted(false);

        apiTokenRepository.save(token);
        log.info("Created new JWT token '{}' for userId={}, mandat={}, validityDays={}, expiresAt={}",
                tokenName, userId, mandat, validityDays, token.getExpiresAt());

        // Return the JWT string - this is the only time it is available
        return jwtToken;
    }

    /**
     * Create a new named token with default validity (90 days).
     */
    @Transactional
    public String createToken(Long userId, String mandat, String tokenName, String email) {
        return erzeugeToken(userId, mandat, tokenName, email, JwtTokenService.DEFAULT_VALIDITY_DAYS, null, null);
    }

    /**
     * Issues a token for a <b>machine</b> issuing flow and persists it like a
     * UI token (SHA-256 hash in {@code api_token}) — the prerequisite for
     * {@code plaintext.mcp.bearer-filter.validation: DATABASE} not locking such flows out (card 349).
     *
     * <p><b>Why not {@link #createToken(Long, String, String, String, int, String)}?</b> Its two
     * protective rules are right for the UI, but fatal for automatic issuers:</p>
     * <ul>
     *   <li><b>Duplicate name check</b> — the Juriwagen mints a token on <em>every</em> opening of the
     *       SPA; on the second opening "Ein Token mit diesem Namen existiert bereits" would be thrown.</li>
     *   <li><b>{@code MAX_TOKENS_PER_USER}</b> — after twenty openings the flow would be blocked for good,
     *       in the middle of the tournament day.</li>
     * </ul>
     *
     * <p>Therefore: service tokens of the same name are <b>allowed</b> here and the limit does not apply.
     * So that the table nevertheless does not grow without bound, the <b>expired</b>
     * tokens of the same flow ({@code userId}/{@code mandat}/{@code tokenName}) are soft-deleted first.</p>
     *
     * <p>The respective previous token is deliberately <b>not</b> replaced: two devices or browser tabs
     * of the same user have to be able to work at the same time — an "only ever one active token" would
     * cut off the jury member's access mid-operation on the tournament day.</p>
     *
     * @param scope {@code READ}/{@code EINTRAGEN}/{@code ADMIN}, or {@code null} (the filter's
     *              fail-closed default then applies, see card 312)
     */
    @Override
    @Transactional
    public String createServiceToken(Long userId, String mandat, String tokenName, String email,
                                     int validityDays, String scope) {
        nurImEigenenMandat();
        if (validityDays < JwtTokenService.MIN_VALIDITY_DAYS) {
            validityDays = JwtTokenService.MIN_VALIDITY_DAYS;
        }
        if (validityDays > JwtTokenService.MAX_VALIDITY_DAYS) {
            validityDays = JwtTokenService.MAX_VALIDITY_DAYS;
        }

        int aufgeraeumt = raeumeAbgelaufeneAuf(userId, mandat, tokenName);

        String jwtToken = jwtTokenService.generateToken(userId, mandat, email, tokenName, validityDays, scope);
        Instant expiresAt = Instant.now().plus(Duration.ofDays(validityDays));

        ApiToken token = new ApiToken();
        token.setTokenHash(sha256(jwtToken));
        // Card 664: see createToken — service tokens must be revocable too.
        token.setJti(jwtTokenService.extractJti(jwtToken).orElse(null));
        token.setUserId(userId);
        token.setMandat(mandat);
        token.setTokenName(tokenName);
        token.setUserEmail(email);
        token.setDescription("Service-Token" + (tokenName != null ? " - " + tokenName : ""));
        token.setScope(scope);
        token.setExpiresAt(LocalDateTime.ofInstant(expiresAt, ZoneId.systemDefault()));
        token.setDeleted(false);
        apiTokenRepository.save(token);

        log.info("Service-Token '{}' ausgestellt (userId={}, mandat={}, {} Tage, scope={}, "
                        + "{} abgelaufene aufgeraeumt)",
                tokenName, userId, mandat, validityDays, scope, aufgeraeumt);
        return jwtToken;
    }

    /**
     * Soft-deletes expired tokens of the same service flow. Keeps {@code api_token} small without
     * touching active tokens — a still valid token of a second device is left in place.
     *
     * @return number of rows cleaned up
     */
    private int raeumeAbgelaufeneAuf(Long userId, String mandat, String tokenName) {
        if (tokenName == null || tokenName.isBlank()) {
            return 0;
        }
        LocalDateTime jetzt = LocalDateTime.now();
        List<ApiToken> abgelaufen = apiTokenRepository
                .findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(userId, mandat, false).stream()
                .filter(t -> tokenName.equals(t.getTokenName()))
                .filter(t -> t.getExpiresAt() != null && t.getExpiresAt().isBefore(jetzt))
                .toList();
        abgelaufen.forEach(t -> t.setDeleted(true));
        if (!abgelaufen.isEmpty()) {
            apiTokenRepository.saveAll(abgelaufen);
        }
        return abgelaufen.size();
    }

    /**
     * Get all active (non-deleted) tokens for a user.
     */
    public List<ApiToken> getAllTokens(Long userId, String mandat) {
        return apiTokenRepository.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(userId, mandat, false);
    }

    /**
     * Get all non-deleted, non-expired tokens of a user across all mandats (Karte 3059).
     */
    public List<ApiToken> getAktiveTokensAllerMandate(Long userId) {
        return apiTokenRepository.findByUserIdAndDeletedOrderByCreatedAtDesc(userId, false).stream()
                .filter(t -> !t.isInvalidated() && !t.isExpired()).toList();
    }

    /**
     * Get all active (non-deleted) tokens for a mandat (admin view).
     */
    public List<ApiToken> getAllTokensByMandat(String mandat) {
        return apiTokenRepository.findByMandatAndDeletedOrderByCreatedAtDesc(mandat, false);
    }

    /**
     * Regenerate a specific token (by ID).
     * Invalidates the old token and creates a new one with the same name.
     *
     * @return The new JWT token string (one-time, not recoverable)
     */
    @Transactional
    public String regenerateToken(Long tokenId, Long userId, String mandat, String email, int validityDays) {
        return erneuereToken(tokenId, userId, mandat, email, validityDays);
    }

    /**
     * Implementation of the regeneration — private for the reason given at {@link #erzeugeToken}.
     *
     * <p>Karte 2992: the new token keeps the scope of the old one. Before, it was issued with
     * {@code scope=null}, i.e. without a claim, and a WRITE token silently became READ (403).</p>
     *
     * @param validityDays {@code null} = keep the lifetime of the old token
     */
    private String erneuereToken(Long tokenId, Long userId, String mandat, String email, Integer validityDays) {
        Optional<ApiToken> existing = apiTokenRepository.findById(tokenId);

        if (existing.isEmpty() || existing.get().getDeleted() ||
                !existing.get().getUserId().equals(userId) ||
                !existing.get().getMandat().equals(mandat)) {
            throw new IllegalArgumentException("Token nicht gefunden");
        }

        ApiToken oldToken = existing.get();
        String tokenName = oldToken.getTokenName();

        // Invalidate the old token
        oldToken.setInvalidated(true);
        oldToken.setDeleted(true);
        apiTokenRepository.save(oldToken);

        int tage = validityDays != null ? validityDays : laufzeitTage(oldToken);
        // Create a new token with the same name, scope, module list (Karte 3385) and (by default) lifetime
        return erzeugeToken(userId, mandat, tokenName, email, tage, oldToken.getScope(), oldToken.getMcpModule());
    }

    /**
     * Regenerate a specific token with the lifetime and scope of the old one (Karte 2992).
     *
     * @return The new JWT token string (one-time, not recoverable)
     */
    @Transactional
    public String regenerateToken(Long tokenId, Long userId, String mandat, String email) {
        return erneuereToken(tokenId, userId, mandat, email, null);
    }

    /**
     * Lifetime the token was issued with, in whole days (rounded: {@code createdAt} is set at
     * persist, a moment after {@code expiresAt} was computed). Without both timestamps the default.
     */
    static int laufzeitTage(ApiToken token) {
        if (token.getCreatedAt() == null || token.getExpiresAt() == null) {
            return JwtTokenService.DEFAULT_VALIDITY_DAYS;
        }
        long sekunden = Duration.between(token.getCreatedAt(), token.getExpiresAt()).getSeconds();
        return (int) Math.round(sekunden / 86_400.0);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Invalidates a token (soft-delete). The token record remains in the database for auditing
     * but is marked as invalidated and deleted.
     */
    @Override
    @Transactional
    public void invalidateToken(Long tokenId, Long userId, String mandat) {
        Optional<ApiToken> existing = apiTokenRepository.findById(tokenId);

        if (existing.isPresent() &&
                existing.get().getUserId().equals(userId) &&
                existing.get().getMandat().equals(mandat)) {
            ApiToken token = existing.get();
            token.setInvalidated(true);
            token.setDeleted(true);
            apiTokenRepository.save(token);
            log.info("Invalidated token '{}' (ID={}) for userId={}, mandat={}",
                    token.getTokenName(), tokenId, userId, mandat);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>Reads with {@code deleted=false} and writes both flags, exactly like
     * {@link #invalidateToken(Long, Long, String)} — a revoked token is gone from the lists and
     * fails {@link #validateVerifiedToken} twice over (hash no longer found, and invalidated).</p>
     */
    @Override
    @Transactional
    public int invalidateTokensByName(Long userId, String mandat, String tokenName) {
        if (userId == null || tokenName == null || tokenName.isBlank()) {
            return 0;
        }
        List<ApiToken> treffer = apiTokenRepository
                .findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(userId, mandat, false).stream()
                .filter(t -> tokenName.equals(t.getTokenName()))
                .toList();
        for (ApiToken t : treffer) {
            t.setInvalidated(true);
            t.setDeleted(true);
        }
        if (!treffer.isEmpty()) {
            apiTokenRepository.saveAll(treffer);
            log.info("{} Token(s) '{}' widerrufen (userId={}, mandat={})",
                    treffer.size(), tokenName, userId, mandat);
        }
        return treffer.size();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Invalidates a token by admin (any user in the mandat).
     */
    @Override
    @Transactional
    public void invalidateTokenByAdmin(Long tokenId, String mandat) {
        Optional<ApiToken> existing = apiTokenRepository.findById(tokenId);

        if (existing.isPresent() && existing.get().getMandat().equals(mandat)) {
            ApiToken token = existing.get();
            token.setInvalidated(true);
            token.setDeleted(true);
            apiTokenRepository.save(token);
            log.info("Admin invalidated token '{}' (ID={}) for userId={}, mandat={}",
                    token.getTokenName(), tokenId, token.getUserId(), mandat);
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Invalidates a token by root (no mandat restriction).
     */
    @Override
    @Transactional
    public void invalidateTokenByRoot(Long tokenId) {
        Optional<ApiToken> existing = apiTokenRepository.findById(tokenId);

        if (existing.isPresent()) {
            ApiToken token = existing.get();
            token.setInvalidated(true);
            token.setDeleted(true);
            apiTokenRepository.save(token);
            log.info("Root invalidated token '{}' (ID={}) for userId={}, mandat={}",
                    token.getTokenName(), tokenId, token.getUserId(), token.getMandat());
        }
    }

    /**
     * Get all active (non-deleted) tokens across all mandats (root view).
     */
    public List<ApiToken> getAllTokensAllMandats() {
        return apiTokenRepository.findByDeletedOrderByCreatedAtDesc(false);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Validation flow:
     * 1. Validate JWT signature and expiry via JwtTokenService (PKI/RS256)
     * 2. Compute SHA-256 hash of the JWT
     * 3. Look up hash in DB to check if token was revoked/invalidated
     * 4. Update last-used timestamp (best effort)
     * <p>
     * <b>Deliberately NOT {@code @Transactional}.</b> This method is called from servlet
     * filters and non-MVC / reactive (Spring-AI MCP) request contexts outside the
     * DispatcherServlet. A method-level transaction bound to such
     * a thread never gets its {@code TransactionSynchronizationManager} thread-locals cleaned up,
     * so the Hikari connection is committed but never returned to the pool — the pool is exhausted
     * after {@code maxPoolSize} validations. The read ({@code findByTokenHash}) and the best-effort
     * last-used write ({@code save}) therefore each run in their own short Spring Data transaction.
     * They need no shared transaction: the last-used
     * update is non-critical statistics, not atomic with the revocation check.
     * <p>
     * <b>Correction, card 655 (11.08.2026): the connection is NOT released immediately, and this
     * path is NOT outside the OpenSessionInView lifecycle.</b> A full Hikari leak stack trace from
     * PROD shows {@code OpenEntityManagerInViewFilter.doFilterInternal} <i>below</i> the entire
     * Spring Security filter chain — it wraps {@link McpBearerTokenFilter} as well. With
     * {@code spring.jpa.open-in-view=true} (Boot default, disabled in none of the repos) the first
     * JPA access binds an EntityManager to the request, so {@code findByTokenHash} keeps its
     * connection until the request ends. For an MCP session ({@code protocol: STREAMABLE}) that is
     * the whole session, and HikariCP reports it after 60 s as
     * {@code Apparent connection leak detected} — 15 times in 7 days in plaintext-iot, every single
     * one on an {@code http-nio-8080-exec-*} thread with this method in the stack.
     * <p>
     * This is the same mechanism {@code McpUserRolesImpl} already documents and avoids for the role
     * lookup (card 437, {@code JdbcTemplate} instead of JPA); the revocation lookup here was left
     * on JPA. It is a warning sign, not an outage: the connections come back when the session ends,
     * and no pool exhaustion has ever been observed. Converting this lookup to JDBC is deliberately
     * <b>not</b> done as a side effect — it touches revocation, i.e. security-relevant behaviour,
     * and needs its own card and its own evidence.
     * <p>
     * <b>Card 659 (11.08.2026): that card exists and the conversion is done.</b> Both DB accesses
     * of {@link #validateVerifiedToken(String, JwtTokenService.JwtValidationResult)} — the
     * revocation read and the best-effort last-used write — now run through
     * {@link ApiTokenRevocationLookup} on {@code JdbcTemplate}, so no EntityManager is bound to the
     * request any more. The behaviour is unchanged and pinned by {@code ApiTokenRevocationVertragIT},
     * which runs both paths against the same data. Everything <i>except</i> validation still uses
     * JPA: those calls come from MVC requests with a normal request lifetime.
     */
    @Override
    public Optional<ApiTokenValidationResult> validateToken(String jwtToken) {
        if (jwtToken == null || jwtToken.isEmpty()) {
            log.debug("Token validation failed: token is null or empty");
            return Optional.empty();
        }

        // Step 1: Validate JWT signature and expiry (PKI check)
        Optional<JwtTokenService.JwtValidationResult> jwtResult = jwtTokenService.validateToken(jwtToken);
        if (jwtResult.isEmpty()) {
            return Optional.empty();
        }

        return validateVerifiedToken(jwtToken, jwtResult.get());
    }

    /**
     * Revocation/DB part of the validation (steps 2-3) for a token whose signature and expiry have
     * ALREADY been checked. Allows callers such as {@link ApiTokenValidatorServiceImpl}
     * to check the JWT signature exactly ONCE and pass the result on to here,
     * instead of validating it a second time. Same transaction considerations as for
     * {@link #validateToken(String)} (deliberately not {@code @Transactional}).
     *
     * @param jwtToken the raw JWT string (for the hash lookup)
     * @param jwt      result of the JWT signature/expiry validation that has already taken place
     * @return validation result, or empty if revoked/invalidated/deleted
     */
    public Optional<ApiTokenValidationResult> validateVerifiedToken(String jwtToken, JwtTokenService.JwtValidationResult jwt) {
        // Step 2: Compute SHA-256 hash and look up in DB for revocation check.
        // Card 659: via ApiTokenRevocationLookup (JDBC) instead of via the JPA repository — this
        // path runs out of a servlet filter, and with open-in-view=true the first JPA access would
        // hold the DB connection for the whole request duration (with MCP: session-long).
        String hash = sha256(jwtToken);
        Optional<ApiTokenRevocationLookup.TokenZustand> apiToken = revocationLookup.findForValidation(hash);
        if (apiToken.isEmpty()) {
            log.warn("JWT token hash not found in database for userId={}, mandat={} - possibly revoked",
                    jwt.userId(), jwt.mandat());
            return Optional.empty();
        }

        ApiTokenRevocationLookup.TokenZustand t = apiToken.get();

        if (t.deleted()) {
            log.warn("JWT token was deleted for userId={}, mandat={}",
                    jwt.userId(), jwt.mandat());
            return Optional.empty();
        }

        if (t.invalidated()) {
            log.warn("JWT token was invalidated for userId={}, mandat={}",
                    jwt.userId(), jwt.mandat());
            return Optional.empty();
        }

        // Card 1359: a token must not outlive its owner. Until then a deleted user's token kept
        // working with ROLE_USER and its scope (iot-prod had one). FAIL-CLOSED on a read error:
        // the database has just answered the hash lookup, so an error here is no outage case.
        if (jwt.userId() == null) {
            log.warn("JWT token without userId (mandat={}) - rejected", jwt.mandat());
            return Optional.empty();
        }
        boolean benutzerGeloescht;
        try {
            benutzerGeloescht = revocationLookup.isUserDeleted(jwt.userId());
        } catch (RuntimeException e) {
            log.warn("Benutzerpruefung fuer Token id={} nicht moeglich, weise ab: {}", t.id(), e.toString());
            return Optional.empty();
        }
        if (benutzerGeloescht) {
            log.warn("JWT token belongs to deleted userId={}, mandat={} - rejected", jwt.userId(), jwt.mandat());
            return Optional.empty();
        }

        // Card 1449 S-7: the tenant claim lives up to 365 days; a withdrawn tenant must end the
        // token's access there. Fail-closed like the user check above.
        boolean mandatZugang;
        try {
            mandatZugang = revocationLookup.hasMandatAccess(jwt.userId(), jwt.mandat());
        } catch (RuntimeException e) {
            log.warn("Mandantenpruefung fuer Token id={} nicht moeglich, weise ab: {}", t.id(), e.toString());
            return Optional.empty();
        }
        if (!mandatZugang) {
            log.warn("JWT token of userId={} for mandat={} without tenant access - rejected", jwt.userId(), jwt.mandat());
            return Optional.empty();
        }

        // Step 3: Update last used timestamp and use count (best effort, likewise via JDBC).
        // An error here must not overturn the access decision already taken: the numbers
        // are statistics, not part of the validation.
        try {
            revocationLookup.markUsed(t.id());
        } catch (RuntimeException e) {
            log.warn("Nutzungsstatistik für Token id={} nicht fortgeschrieben: {}", t.id(), e.toString());
        }

        log.debug("Token validated successfully for userId={}, mandat={}", jwt.userId(), jwt.mandat());
        // Card 309: pass the scope claim along so that callers (e.g. TokenLoginController) can
        // evaluate the token's permission restriction at all.
        return Optional.of(new ApiTokenValidationResult(jwt.userId(), jwt.mandat(), t.userEmail(),
                jwt.tokenName(), jwt.expiresAt(), jwt.scope(), ApiToken.moduleAus(t.mcpModule())));
    }

    /**
     * Check if a token will expire within the given duration.
     */
    public boolean willExpireSoon(ApiToken token, Duration threshold) {
        if (token.getExpiresAt() == null) {
            return true;
        }
        LocalDateTime warningTime = LocalDateTime.now().plus(threshold);
        return token.getExpiresAt().isBefore(warningTime);
    }

    @Override
    public List<String> getActiveTokenNames(Long userId, String mandat) {
        return apiTokenRepository.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(userId, mandat, false)
                .stream()
                .filter(t -> !t.isInvalidated() && !t.isExpired())
                .map(ApiToken::getTokenName)
                .filter(name -> name != null && !name.isBlank())
                .toList();
    }

    @Override
    public boolean isTokenActiveByName(String tokenName, String mandat) {
        if (tokenName == null || tokenName.isBlank()) return false;
        return apiTokenRepository.findByMandatAndDeletedOrderByCreatedAtDesc(mandat, false)
                .stream()
                .anyMatch(t -> tokenName.equals(t.getTokenName()) && !t.isInvalidated() && !t.isExpired());
    }

    /**
     * Compute SHA-256 hash of the input string, returned as lowercase hex.
     */
    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) hexString.append(String.format("%02x", b));
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
