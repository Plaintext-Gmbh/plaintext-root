/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.apitoken;

import ch.plaintext.McpUserRoles;
import ch.plaintext.modules.ModulApiUmsetzung;

import ch.plaintext.apitoken.IApiTokenService.ApiTokenValidationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;

/**
 * Centralized Bearer token validation for all REST API controllers.
 * Extracts JWT from Authorization header, validates signature, expiry, and revocation.
 *
 * @author Plaintext GmbH
 * @since 2026
 */
@Service
@RequiredArgsConstructor
@Slf4j
@ModulApiUmsetzung(beschreibung = "Checks the bearer header of a REST call (signature, expiry, revocation and scope) and returns either the outcome or an RFC 7807 error response.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.KEINE,
        hinweise = {"Reads only, writes nothing", "A missing, invalid, expired or revoked token yields an error response (hasError)",
                "A request other than GET/HEAD/OPTIONS needs the scope WRITE, capped by the owner's roles (ApiTokenScopeDeckel); otherwise 403 INSUFFICIENT_SCOPE",
                "A token limited to MCP modules (Karte 3385) is refused here: REST is outside MCP"},
        beispiele = {"validateRequest(request).hasError() -> return the error response"})
public class ApiTokenValidatorServiceImpl implements ApiTokenValidatorService {

    private final ApiTokenService apiTokenService;
    private final JwtTokenService jwtTokenService;
    private final McpUserRoles mcpUserRoles;
    private final ApiTokenScopeDeckel scopeDeckel;

    private static final String BEARER_PREFIX = "Bearer ";
    private static final Set<String> LESENDE_METHODEN = Set.of("GET", "HEAD", "OPTIONS");

    @Override
    public ITokenValidationOutcome validateRequest(String authorizationHeader, String requestPath) {
        String token = extractBearerToken(authorizationHeader);

        if (token == null || token.isEmpty()) {
            log.warn("API request without token to {}", requestPath);
            return errorOutcome(ApiErrorResponse.tokenMissing(requestPath));
        }

        // Check JWT signature + expiry EXACTLY ONCE; the result is passed on to the
        // revocation check (previously the signature was validated twice:
        // once implicitly in apiTokenService.validateToken, once explicitly here).
        Optional<JwtTokenService.JwtValidationResult> jwtResult = jwtTokenService.validateToken(token);

        if (jwtResult.isEmpty()) {
            // Signature invalid OR expired — an actual exp check tells the two apart.
            if (isTokenExpired(token)) {
                Instant expiredAt = getTokenExpiry(token);
                log.warn("API request with expired token to {} - expired at {}", requestPath, expiredAt);
                return errorOutcome(ApiErrorResponse.tokenExpired(expiredAt, requestPath));
            }
            log.warn("API request with invalid token to {}", requestPath);
            return errorOutcome(ApiErrorResponse.tokenInvalid(requestPath));
        }

        // Signature valid & not expired → hash lookup in the DB (revocation check),
        // without validating the signature again.
        Optional<ApiTokenValidationResult> result = apiTokenService.validateVerifiedToken(token, jwtResult.get());

        if (result.isPresent()) {
            return pruefeBerechtigung(result.get(), requestPath);
        }

        // JWT is valid, but not (any longer) in the DB or invalidated → revoked
        log.warn("API request with revoked token to {} for userId={}", requestPath, jwtResult.get().userId());
        return errorOutcome(ApiErrorResponse.tokenRevoked(requestPath));
    }

    /** Token is valid and not revoked: UI credential and scope check (cards 1484/1485). */
    private ITokenValidationOutcome pruefeBerechtigung(ApiTokenValidationResult v, String requestPath) {
        // SECURITY (card 1484): a ui: token (watch link, viewer link) is a browser credential
        // for its own page, which validates it via IApiTokenService.validateToken. At a REST
        // controller it is worth nothing, same rule as McpBearerTokenFilter at /mcp.
        if (McpBearerTokenFilter.istNurFuerDieOberflaeche(v.tokenName())) {
            log.warn("API request to {} rejected: token '{}' (userId={}) is a UI credential",
                    requestPath, v.tokenName(), v.userId());
            return errorOutcome(ApiErrorResponse.tokenInvalid(requestPath));
        }
        // SECURITY (card 1485, M1 from review 1450): same scope rule as /mcp. Effective scope =
        // min(claim, what the owner's CURRENT roles allow); a write (any method but
        // GET/HEAD/OPTIONS) needs WRITE. Before, a READ token wrote packing lists and uploads.
        // Karte 3385: a token issued for MCP modules only is worth nothing at a REST address.
        if (!v.mcpModule().isEmpty()) {
            log.warn("API request to {} rejected: token '{}' (userId={}) is limited to MCP modules",
                    requestPath, v.tokenName(), v.userId());
            return errorOutcome(ApiErrorResponse.insufficientScope(requestPath));
        }
        Set<String> rollen = mcpUserRoles.rolesForUser(v.userId());
        String claim = v.scope() == null || v.scope().isBlank() ? ApiTokenScopeDeckel.READ : v.scope();
        Optional<String> wirksam = scopeDeckel.deckeln(claim, rollen == null ? Set.of() : rollen, v.tokenName());
        boolean schreibend = istSchreibend();
        if (wirksam.isEmpty() || (schreibend
                && ApiTokenScopeDeckel.stufe(wirksam.get()) < ApiTokenScopeDeckel.stufe(ApiTokenScopeDeckel.WRITE))) {
            log.warn("API request to {} rejected: token '{}' (userId={}) has scope {} (claim {}), write={}",
                    requestPath, v.tokenName(), v.userId(), wirksam.orElse("none"), claim, schreibend);
            return errorOutcome(ApiErrorResponse.insufficientScope(requestPath));
        }
        return new TokenValidationOutcome(null, v);
    }

    /** Method of the current MVC request; without a bound request it fails closed (= write). */
    private static boolean istSchreibend() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
            return !LESENDE_METHODEN.contains(a.getRequest().getMethod());
        }
        return true;
    }

    private String extractBearerToken(String authHeader) {
        if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
            return authHeader.substring(BEARER_PREFIX.length());
        }
        return null;
    }

    private ITokenValidationOutcome errorOutcome(ApiErrorResponse error) {
        return new TokenValidationOutcome(
                ResponseEntity.status(HttpStatus.valueOf(error.status())).body(error),
                null
        );
    }

    /**
     * Actual expiry check: parses the {@code exp} claim out of the (unverified) JWT payload
     * and compares it with the current time. Serves solely to CLASSIFY the error
     * after validation has already failed (expired vs. invalid) — never as a security decision.
     * <p>
     * Tokens WITHOUT an {@code exp} claim (or with an unparsable payload) count as NOT expired —
     * keeping the previous semantics — and therefore run into the invalid/revoked path.
     */
    private boolean isTokenExpired(String token) {
        Instant expiry = getTokenExpiry(token);
        return expiry != null && expiry.isBefore(Instant.now());
    }

    private Instant getTokenExpiry(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) return null;
            String payload = new String(Base64.getUrlDecoder().decode(parts[1]));
            int expIdx = payload.indexOf("\"exp\"");
            if (expIdx >= 0) {
                int colonIdx = payload.indexOf(":", expIdx);
                int endIdx = payload.indexOf(",", colonIdx);
                if (endIdx < 0) endIdx = payload.indexOf("}", colonIdx);
                if (colonIdx >= 0 && endIdx >= 0) {
                    String expStr = payload.substring(colonIdx + 1, endIdx).trim();
                    long expSeconds = Long.parseLong(expStr);
                    return Instant.ofEpochSecond(expSeconds);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private record TokenValidationOutcome(
            ResponseEntity<?> errorResponse,
            ApiTokenValidationResult validation
    ) implements ITokenValidationOutcome {

        @Override
        public boolean hasError() {
            return errorResponse != null;
        }

        @Override
        public ResponseEntity<?> getErrorResponse() {
            return errorResponse;
        }

        @Override
        public ApiTokenValidationResult getValidation() {
            return validation;
        }
    }
}
