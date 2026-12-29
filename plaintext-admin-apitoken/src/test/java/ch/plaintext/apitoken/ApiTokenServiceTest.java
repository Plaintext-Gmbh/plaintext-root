/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.apitoken;

import ch.plaintext.apitoken.JwtTokenService.JwtValidationResult;
import ch.plaintext.apitoken.IApiTokenService.ApiTokenValidationResult;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for {@link ApiTokenService#validateToken(String)} — the path that runs from servlet
 * filters / MCP contexts. Secures the validation behaviour (valid / revoked / deleted / invalidated)
 * and, as a regression, that the method is <b>not</b> {@code @Transactional} (otherwise it leaks
 * Hikari connections out of the filter/reactive context until the pool is empty).
 */
import org.mockito.ArgumentCaptor;

class ApiTokenServiceTest {

    private final ApiTokenRepository repo = mock(ApiTokenRepository.class);
    private final JwtTokenService jwt = mock(JwtTokenService.class);
    private final ApiTokenRevocationLookup lookup = mock(ApiTokenRevocationLookup.class);
    private final ApiTokenService service = new ApiTokenService(repo, jwt, lookup);

    private static final String TOKEN = "eyJ.header.sig";

    /** Card 1449 S-7: a mock answers false for the default method; the owner normally has access. */
    @org.junit.jupiter.api.BeforeEach
    void mandatZugangVorhanden() {
        when(lookup.hasMandatAccess(anyLong(), any())).thenReturn(true);
    }

    /**
     * Card 1449 S-7: a token whose tenant was withdrawn from its owner is rejected. Positive
     * control is {@link #gueltigerTokenGibtResultUndAktualisiertLastUsed()} — same token with access.
     */
    @Test
    void tokenOhneMandatZugangGibtEmpty() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));
        when(lookup.hasMandatAccess(7L, "plaintext")).thenReturn(false);

        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup).hasMandatAccess(7L, "plaintext");
        verify(lookup, never()).markUsed(anyLong());
    }

    /** Card 1449 S-7: the tenant check fails CLOSED, like the user check. */
    @Test
    void fehlerBeiDerMandatpruefungWeistAb() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));
        when(lookup.hasMandatAccess(7L, "plaintext"))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("DB weg"));

        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup, never()).markUsed(anyLong());
    }

    private JwtValidationResult jwtOk() {
        return new JwtValidationResult(7L, "plaintext", "u@x.ch", "cli", Instant.now().plusSeconds(3600), null, null);
    }

    /**
     * The state that the revocation lookup returns (card 659) — since the switch to JDBC this one
     * path no longer goes through the JPA repository.
     */
    private ApiTokenRevocationLookup.TokenZustand storedToken() {
        return new ApiTokenRevocationLookup.TokenZustand(42L, false, false, "u@x.ch");
    }

    @Test
    void gueltigerTokenGibtResultUndAktualisiertLastUsed() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));

        Optional<ApiTokenValidationResult> res = service.validateToken(TOKEN);

        assertTrue(res.isPresent());
        assertEquals(7L, res.get().userId());
        assertEquals("plaintext", res.get().mandat());
        assertEquals("u@x.ch", res.get().email());
        verify(lookup).markUsed(42L);               // last-used updated on a best-effort basis
        verify(repo, never()).save(any());          // and that WITHOUT JPA in the filter path
    }

    @Test
    void nullTokenGibtEmptyOhneDbZugriff() {
        assertTrue(service.validateToken(null).isEmpty());
        assertTrue(service.validateToken("").isEmpty());
        verify(jwt, never()).validateToken(any());
        verify(lookup, never()).findForValidation(any());
    }

    @Test
    void ungueltigeJwtSignaturGibtEmpty() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.empty());
        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup, never()).findForValidation(any());
    }

    @Test
    void hashNichtInDbRevoktGibtEmpty() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.empty());
        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup, never()).markUsed(anyLong());
    }

    @Test
    void geloeschterTokenGibtEmpty() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString()))
                .thenReturn(Optional.of(new ApiTokenRevocationLookup.TokenZustand(42L, true, false, "u@x.ch")));
        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup, never()).markUsed(anyLong());
    }

    @Test
    void invalidierterTokenGibtEmpty() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString()))
                .thenReturn(Optional.of(new ApiTokenRevocationLookup.TokenZustand(42L, false, true, "u@x.ch")));
        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup, never()).markUsed(anyLong());
    }

    /**
     * Card 1359: a token must not outlive its owner. Positive control is
     * {@link #gueltigerTokenGibtResultUndAktualisiertLastUsed()} — the same token with an existing user.
     */
    @Test
    void tokenEinesGeloeschtenBenutzersGibtEmpty() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));
        when(lookup.isUserDeleted(7L)).thenReturn(true);

        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup).isUserDeleted(7L);
        verify(lookup, never()).markUsed(anyLong());
    }

    /** Card 1359: the user check fails CLOSED — the database has just answered the hash lookup. */
    @Test
    void fehlerBeiDerBenutzerpruefungWeistAb() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));
        when(lookup.isUserDeleted(7L))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("DB weg"));

        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup, never()).markUsed(anyLong());
    }

    /** Card 1359: without a user id there is no owner to check — rejected. */
    @Test
    void tokenOhneUserIdGibtEmpty() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(
                new JwtValidationResult(null, "plaintext", "u@x.ch", "cli", Instant.now().plusSeconds(3600), null, null)));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));

        assertTrue(service.validateToken(TOKEN).isEmpty());
        verify(lookup, never()).isUserDeleted(anyLong());
    }

    /**
     * Card 1484: the page path of a {@code ui:} token (watch link via WatchTokenAnmeldeController /
     * WatchTokenSitzungFilter, Bieler viewer page) validates with {@code validateToken} and must keep
     * working. Only the REST validator ({@code ApiTokenValidatorServiceImpl}) and /mcp reject it.
     */
    @Test
    void uiTokenGiltAufSeinerSeiteWeiter() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(new JwtValidationResult(
                7L, "plaintext", "u@x.ch", "ui:watch-handy-link", Instant.now().plusSeconds(3600), "READ", null)));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));

        Optional<ApiTokenValidationResult> res = service.validateToken(TOKEN);

        assertTrue(res.isPresent());
        assertEquals("ui:watch-handy-link", res.get().tokenName());
    }

    /**
     * The usage statistic is explicitly <b>best effort</b> (card 659): if the counter update fails,
     * the access stays valid. Otherwise a blocked write access to
     * {@code api_token} would reject every bearer call — an outage caused by a statistics row.
     */
    @Test
    void fehlerBeimNutzungszaehlerKipptDieEntscheidungNicht() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(storedToken()));
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("DB weg"))
                .when(lookup).markUsed(42L);

        Optional<ApiTokenValidationResult> res = service.validateToken(TOKEN);

        assertTrue(res.isPresent(), "ein fehlgeschlagener Statistik-Update darf den Token nicht entwerten");
        assertEquals(7L, res.get().userId());
    }

    /**
     * Regression against the Hikari connection leak: {@code validateToken} is called from servlet
     * filters / reactive MCP contexts; a {@code @Transactional} bound there never returns its
     * connection to the pool. The method must therefore stay free of transactions.
     */
    @Test
    void validateTokenIstNichtTransactional() throws NoSuchMethodException {
        Method m = ApiTokenService.class.getMethod("validateToken", String.class);
        assertFalse(m.isAnnotationPresent(Transactional.class),
                "validateToken darf NICHT @Transactional sein — leakt sonst Hikari-Connections aus Filter/Reactive-Kontext");
    }

    // ── Service tokens for machine issuers (card 349) ──────────────────────────────────

    /**
     * The Juriwagen mints a token EVERY time the SPA is opened. The duplicate-name check of
     * createToken() would throw on the second open — that must not happen for a machine-driven
     * flow, otherwise operations come to a standstill on tournament day.
     */
    @Test
    void serviceToken_darfMehrfachMitGleichemNamenAusgestelltWerden() {
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(7L, "plaintext", false))
                .thenReturn(List.of());
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertDoesNotThrow(() -> service.createServiceToken(7L, "plaintext", "Turnier-UI", "u@x.ch", 90, "EINTRAGEN"));
        assertDoesNotThrow(() -> service.createServiceToken(7L, "plaintext", "Turnier-UI", "u@x.ch", 90, "EINTRAGEN"));

        verify(repo, times(2)).save(any(ApiToken.class));
    }

    /** Every service token gets a DB row with a hash — exactly what validation=DATABASE needs. */
    @Test
    void serviceToken_persistiertHashUndScope() {
        when(jwt.generateToken(eq(7L), eq("plaintext"), eq("u@x.ch"), eq("Zeiterfassung-Uhr"), eq(90), eq("READ")))
                .thenReturn(TOKEN);
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(7L, "plaintext", false))
                .thenReturn(List.of());
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        String ausgegeben = service.createServiceToken(7L, "plaintext", "Zeiterfassung-Uhr", "u@x.ch", 90, "READ");

        ArgumentCaptor<ApiToken> captor = ArgumentCaptor.forClass(ApiToken.class);
        verify(repo).save(captor.capture());
        ApiToken gespeichert = captor.getValue();
        assertEquals(TOKEN, ausgegeben);
        assertNotNull(gespeichert.getTokenHash());
        assertFalse(gespeichert.getTokenHash().isBlank());
        assertNotEquals(TOKEN, gespeichert.getTokenHash(), "es darf nur der Hash gespeichert werden");
        assertEquals("Zeiterfassung-Uhr", gespeichert.getTokenName());
        assertNotNull(gespeichert.getExpiresAt());
    }

    /**
     * Expired tokens of the same flow are cleaned up, a still VALID one is kept —
     * otherwise a second device of the same user would be locked out mid-operation.
     */
    @Test
    void serviceToken_raeumtNurAbgelaufeneAufUndLaesstAktiveBestehen() {
        ApiToken abgelaufen = new ApiToken();
        abgelaufen.setTokenName("Turnier-UI");
        abgelaufen.setDeleted(false);
        abgelaufen.setExpiresAt(LocalDateTime.now().minusDays(1));
        ApiToken aktiv = new ApiToken();
        aktiv.setTokenName("Turnier-UI");
        aktiv.setDeleted(false);
        aktiv.setExpiresAt(LocalDateTime.now().plusDays(30));
        ApiToken andererFlow = new ApiToken();
        andererFlow.setTokenName("cli");
        andererFlow.setDeleted(false);
        andererFlow.setExpiresAt(LocalDateTime.now().minusDays(5));

        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(7L, "plaintext", false))
                .thenReturn(List.of(abgelaufen, aktiv, andererFlow));
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.createServiceToken(7L, "plaintext", "Turnier-UI", "u@x.ch", 90, "EINTRAGEN");

        assertTrue(abgelaufen.getDeleted(), "abgelaufenes Token desselben Flows muss weg");
        assertFalse(aktiv.getDeleted(), "noch gueltiges Token darf NICHT entfernt werden");
        assertFalse(andererFlow.getDeleted(), "anderer Flow darf nicht angetastet werden");
    }

    // -------------------------------------------------- Scope pass-through (card 504)

    /**
     * Card 504 demands the counter-check in <b>both</b> directions: a selected scope must
     * arrive — the wide one just as much as the narrow one. A test that only checks ADMIN would be
     * green even if the service stubbornly set ADMIN.
     *
     * <p>What is checked is the path the form takes: {@code createToken(..., scope)}.</p>
     */
    @Test
    void gewaehlterScopeKommtBeiDerJwtErzeugungAn() {
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        ArgumentCaptor<String> scope = ArgumentCaptor.forClass(String.class);

        service.createToken(7L, "plaintext", "adminToken", "u@x.ch", 365, "ADMIN");
        service.createToken(7L, "plaintext", "leseToken", "u@x.ch", 90, "READ");
        service.createToken(7L, "plaintext", "erfassToken", "u@x.ch", 90, "EINTRAGEN");

        verify(jwt, times(3)).generateToken(anyLong(), anyString(), anyString(), anyString(),
                anyInt(), scope.capture());
        assertEquals(List.of("ADMIN", "READ", "EINTRAGEN"), scope.getAllValues(),
                "Der gewaehlte Scope muss unveraendert im JWT landen — in beide Richtungen. "
                        + "Am 03.08.2026 kam er gar nicht erst in der Bean an (Karte 504); die Ursache "
                        + "lag in der Maske, dieser Test sichert die Java-Seite dahinter.");
    }

    /** Old row for the renewal tests: created 30 days ago, valid for 365 days. */
    private ApiToken alteZeile(String scope) {
        ApiToken alt = new ApiToken();
        alt.setId(42L);
        alt.setUserId(7L);
        alt.setMandat("plaintext");
        alt.setTokenName("schreibToken");
        alt.setDeleted(false);
        alt.setScope(scope);
        java.time.LocalDateTime erstellt = java.time.LocalDateTime.now().minusDays(30);
        alt.setCreatedAt(erstellt);
        alt.setExpiresAt(erstellt.plusDays(365).plusSeconds(1));
        when(repo.findById(42L)).thenReturn(Optional.of(alt));
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);
        return alt;
    }

    /**
     * Karte 2992, positive check: a WRITE token stays WRITE after renewing, with its lifetime of
     * 365 days (before: no scope claim = READ only, and the default 90 days). The new row stores
     * the scope too, so the next renewal keeps it again.
     */
    @Test
    void erneuernBehaeltScopeUndLaufzeit() {
        alteZeile("WRITE");
        ArgumentCaptor<String> scope = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Integer> tage = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<ApiToken> zeile = ArgumentCaptor.forClass(ApiToken.class);

        service.regenerateToken(42L, 7L, "plaintext", "u@x.ch");

        verify(jwt).generateToken(anyLong(), anyString(), anyString(), anyString(), tage.capture(),
                scope.capture());
        assertEquals("WRITE", scope.getValue());
        assertEquals(365, tage.getValue());
        verify(repo, times(2)).save(zeile.capture());
        assertEquals("WRITE", zeile.getAllValues().get(1).getScope(), "neue Zeile speichert den Scope");
        assertTrue(zeile.getAllValues().get(0).isInvalidated(), "alte Zeile ist widerrufen");
    }

    /**
     * Karte 2992, counter-check: a row from before the scope column (scope null) is not upgraded
     * on renewal — it stays without claim, the filter keeps granting READ only.
     */
    @Test
    void erneuernOhneScopeBleibtOhneScope() {
        alteZeile(null);
        ArgumentCaptor<String> scope = ArgumentCaptor.forClass(String.class);

        service.regenerateToken(42L, 7L, "plaintext", "u@x.ch");

        verify(jwt).generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(),
                scope.capture());
        assertEquals(null, scope.getValue());
    }

    /** An explicit lifetime still wins over the old one; the scope is kept. */
    @Test
    void erneuernMitExpliziterLaufzeit() {
        alteZeile("ADMIN");
        service.regenerateToken(42L, 7L, "plaintext", "u@x.ch", 7);
        verify(jwt).generateToken(anyLong(), anyString(), anyString(), anyString(),
                org.mockito.ArgumentMatchers.eq(7), org.mockito.ArgumentMatchers.eq("ADMIN"));
    }

    @Test
    void laufzeitOhneZeitstempelIstDieVorgabe() {
        assertEquals(JwtTokenService.DEFAULT_VALIDITY_DAYS, ApiTokenService.laufzeitTage(new ApiToken()));
    }

    /**
     * Card 664: Without the {@code jti} in the row, the filter cannot match an incoming token to
     * its row — {@code revoke_api_token} then reports success while the token
     * keeps working. This test pins down that link.
     */
    @Test
    void createTokenSchreibtDenJtiInDieZeile() {
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(anyLong(), anyString(), any()))
                .thenReturn(List.of());
        when(repo.findByUserIdAndMandatAndTokenNameAndDeleted(anyLong(), anyString(), anyString(), any()))
                .thenReturn(Optional.empty());
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);
        when(jwt.extractJti(TOKEN)).thenReturn(Optional.of("jti-4711"));
        ArgumentCaptor<ApiToken> gespeichert = ArgumentCaptor.forClass(ApiToken.class);

        service.createToken(7L, "plaintext", "cli", "u@x.ch", 90, "READ");

        verify(repo).save(gespeichert.capture());
        assertEquals("jti-4711", gespeichert.getValue().getJti());
    }

    /**
     * Card 664: Service tokens (clock, Juriwagen) must be revocable as well — they run
     * through their own issuing path, which is otherwise easily forgotten.
     */
    @Test
    void createServiceTokenSchreibtDenJtiEbenfalls() {
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(anyLong(), anyString(), any()))
                .thenReturn(List.of());
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);
        when(jwt.extractJti(TOKEN)).thenReturn(Optional.of("jti-uhr"));
        ArgumentCaptor<ApiToken> gespeichert = ArgumentCaptor.forClass(ApiToken.class);

        service.createServiceToken(7L, "plaintext", "uhr", "u@x.ch", 90, "EINTRAGEN");

        verify(repo).save(gespeichert.capture());
        assertEquals("jti-uhr", gespeichert.getValue().getJti());
    }

    /**
     * Card 664: An unreadable jti must not make the issuing fail. The row then
     * gets {@code null} — which means "unknown", not "revoked", and the token
     * behaves like one from before this card.
     */
    @Test
    void createTokenBleibtErfolgreichWennDerJtiNichtLesbarIst() {
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(anyLong(), anyString(), any()))
                .thenReturn(List.of());
        when(repo.findByUserIdAndMandatAndTokenNameAndDeleted(anyLong(), anyString(), anyString(), any()))
                .thenReturn(Optional.empty());
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);
        when(jwt.extractJti(TOKEN)).thenReturn(Optional.empty());
        ArgumentCaptor<ApiToken> gespeichert = ArgumentCaptor.forClass(ApiToken.class);

        String ausgestellt = service.createToken(7L, "plaintext", "cli", "u@x.ch", 90, "READ");

        assertEquals(TOKEN, ausgestellt);
        verify(repo).save(gespeichert.capture());
        assertEquals(null, gespeichert.getValue().getJti());
    }

    /** Karte 3059: after a password change the user reviews the tokens of all tenants, without dead ones. */
    @Test
    void aktiveTokensAllerMandate_ohneAbgelaufeneUndUngueltige() {
        ApiToken aktiv = new ApiToken();
        aktiv.setExpiresAt(LocalDateTime.now().plusDays(1));
        ApiToken abgelaufen = new ApiToken();
        abgelaufen.setExpiresAt(LocalDateTime.now().minusDays(1));
        ApiToken ungueltig = new ApiToken();
        ungueltig.setExpiresAt(LocalDateTime.now().plusDays(1));
        ungueltig.setInvalidated(true);
        when(repo.findByUserIdAndDeletedOrderByCreatedAtDesc(7L, false))
                .thenReturn(List.of(aktiv, abgelaufen, ungueltig));

        assertEquals(List.of(aktiv), service.getAktiveTokensAllerMandate(7L));
    }

    /** Karte 3380: the budget counts only usable tokens — at exactly 20 valid ones, issuing stops. */
    @Test
    void limitGreiftBeiZwanzigGueltigenTokens() {
        List<ApiToken> tokens = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            tokens.add(gueltigerToken());
        }
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(anyLong(), anyString(), any()))
                .thenReturn(tokens);

        assertThrows(IllegalStateException.class,
                () -> service.createToken(7L, "m", "cli", "u@x.ch", 90, "READ"));
    }

    /** Karte 3380: expired rows no longer block issuing — a lapsed token frees its budget slot again. */
    @Test
    void abgelaufeneTokensZaehlenNichtGegenDasLimit() {
        List<ApiToken> tokens = new ArrayList<>();
        for (int i = 0; i < 19; i++) {
            tokens.add(gueltigerToken());
        }
        ApiToken abgelaufen = gueltigerToken();
        abgelaufen.setExpiresAt(LocalDateTime.now().minusDays(1));
        tokens.add(abgelaufen);
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(anyLong(), anyString(), any()))
                .thenReturn(tokens);
        when(repo.findByUserIdAndMandatAndTokenNameAndDeleted(anyLong(), anyString(), anyString(), any()))
                .thenReturn(Optional.empty());
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenReturn(TOKEN);

        service.createToken(7L, "m", "cli", "u@x.ch", 90, "READ");

        verify(repo).save(org.mockito.ArgumentMatchers.any(ApiToken.class));
    }

    /** Karte 3380: 20 valid tokens plus an expired one still hit the limit — the count is validity, not rows. */
    @Test
    void zwanzigGueltigePlusAbgelaufenerWerfenWeiter() {
        List<ApiToken> tokens = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            tokens.add(gueltigerToken());
        }
        ApiToken abgelaufen = gueltigerToken();
        abgelaufen.setExpiresAt(LocalDateTime.now().minusDays(1));
        tokens.add(abgelaufen);
        when(repo.findByUserIdAndMandatAndDeletedOrderByCreatedAtDesc(anyLong(), anyString(), any()))
                .thenReturn(tokens);

        assertThrows(IllegalStateException.class,
                () -> service.createToken(7L, "m", "cli", "u@x.ch", 90, "READ"));
    }

    private ApiToken gueltigerToken() {
        ApiToken t = new ApiToken();
        t.setExpiresAt(LocalDateTime.now().plusDays(30));
        return t;
    }

    /** Karte 3385: the bearer filter of this application reads the token row ({@code validation: DATABASE}). */
    private void pruefmodus(McpBearerTokenFilterProperties.Validation modus) {
        McpBearerTokenFilterProperties p = new McpBearerTokenFilterProperties();
        p.setEnabled(true);
        p.setValidation(modus);
        service.setBearerFilter(p);
    }

    /** Karte 3385: the new overload opens a transaction like its siblings. */
    @Test
    void createTokenMitModullisteIstTransactional() throws NoSuchMethodException {
        Method m = ApiTokenService.class.getMethod("createToken", Long.class, String.class, String.class, String.class,
                int.class, String.class, java.util.Collection.class);
        assertTrue(m.isAnnotationPresent(Transactional.class));
    }

    /** Karte 3385: a browser credential ({@code ui:}) never reaches /mcp, so a module list on it is refused. */
    @Test
    void uiTokenMitModullisteWirdAbgelehnt() {
        pruefmodus(McpBearerTokenFilterProperties.Validation.DATABASE);
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any())).thenReturn(TOKEN);

        assertThrows(IllegalStateException.class,
                () -> service.createToken(7L, "plaintext", "ui:uhr", "u@x.ch", 30, "READ", List.of("modul-kalender")));
        verify(repo, never()).save(any());

        // positive control: the same list on an API token is stored
        service.createToken(7L, "plaintext", "skript", "u@x.ch", 30, "READ", List.of("modul-mail", "modul-kalender"));
        ArgumentCaptor<ApiToken> zeile = ArgumentCaptor.forClass(ApiToken.class);
        verify(repo).save(zeile.capture());
        assertEquals("modul-kalender,modul-mail", zeile.getValue().getMcpModule());
    }

    /** Karte 3385: where the filter never reads the row ({@code JWT}, or no filter), a list is refused instead of stored unread. */
    @Test
    void modullisteOhnePruefmodusDatabaseWirdAbgelehnt() {
        when(jwt.generateToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), any())).thenReturn(TOKEN);
        assertFalse(service.istModulbegrenzungMoeglich(), "ohne Filter keine Liste");
        assertThrows(IllegalStateException.class,
                () -> service.createToken(7L, "plaintext", "skript", "u@x.ch", 30, "READ", List.of("modul-kalender")));

        pruefmodus(McpBearerTokenFilterProperties.Validation.JWT);
        assertFalse(service.istModulbegrenzungMoeglich());
        assertThrows(IllegalStateException.class,
                () -> service.createToken(7L, "plaintext", "skript", "u@x.ch", 30, "READ", List.of("modul-kalender")));
        verify(repo, never()).save(any());

        // without a list nothing changes in either mode
        service.createToken(7L, "plaintext", "skript", "u@x.ch", 30, "READ", List.of());
        verify(repo).save(any());
    }

    /** Karte 3385: renewing keeps the module list of the token. */
    @Test
    void erneuernBehaeltModulliste() {
        pruefmodus(McpBearerTokenFilterProperties.Validation.DATABASE);
        alteZeile("WRITE").setMcpModule("modul-kalender,modul-mail");
        ArgumentCaptor<ApiToken> zeile = ArgumentCaptor.forClass(ApiToken.class);

        service.regenerateToken(42L, 7L, "plaintext", "u@x.ch");

        verify(repo, times(2)).save(zeile.capture());
        assertEquals("modul-kalender,modul-mail", zeile.getAllValues().get(1).getMcpModule());
    }

    /** Karte 3385: the module list of the row reaches the validation result; a row without one yields an empty set. */
    @Test
    void modullisteDerZeileKommtImErgebnisAn() {
        when(jwt.validateToken(TOKEN)).thenReturn(Optional.of(jwtOk()));
        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(
                new ApiTokenRevocationLookup.TokenZustand(42L, false, false, "u@x.ch", " modul-kalender, modul-mail,")));
        assertEquals(java.util.Set.of("modul-kalender", "modul-mail"), service.validateToken(TOKEN).orElseThrow().mcpModule());

        when(lookup.findForValidation(anyString())).thenReturn(Optional.of(
                new ApiTokenRevocationLookup.TokenZustand(42L, false, false, "u@x.ch")));
        assertEquals(java.util.Set.of(), service.validateToken(TOKEN).orElseThrow().mcpModule());
    }
}
