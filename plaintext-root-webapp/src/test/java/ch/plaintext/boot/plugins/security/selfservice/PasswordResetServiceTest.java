/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.SystemMailSender;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyRememberMeRepository;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.mailtemplate.IMailTemplateProvider;
import ch.plaintext.mailtemplate.repository.MailTemplateRepository;
import ch.plaintext.mailtemplate.service.MailTemplateService;
import ch.plaintext.settings.ISetupConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PasswordResetServiceTest {

    @Mock PasswordResetTokenRepository tokenRepository;
    @Mock MyUserRepository userRepository;
    @Mock MyRememberMeRepository rememberMeRepository;
    @Mock ISetupConfigService setupConfigService;
    @Mock ObjectProvider<SystemMailSender> systemMailSenderProvider;
    @Mock SystemMailSender systemMailSender;
    @Mock PasswordEncoder passwordEncoder;

    private final IMailTemplateProvider mailTemplateProvider = new MailTemplateService(mock(MailTemplateRepository.class));

    private SelfServiceProperties properties;
    /** SECURITY (card 314, item 9): registry for terminating active sessions after the reset. */
    @Mock
    private ObjectProvider<ch.plaintext.sessions.service.HttpSessionRegistry> sessionRegistryProvider;

    @Mock
    private ch.plaintext.sessions.service.HttpSessionRegistry sessionRegistry;

    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        properties = new SelfServiceProperties();
        properties.setPasswordResetTokenTtl(Duration.ofHours(1));
        properties.setDefaultMandat("default");
        service = new PasswordResetService(
                tokenRepository, userRepository, setupConfigService,
                systemMailSenderProvider, passwordEncoder, properties, mailTemplateProvider,
                new ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf(
                        rememberMeRepository, sessionRegistryProvider,
                        mock(org.springframework.context.ApplicationEventPublisher.class)));

        when(systemMailSenderProvider.getIfAvailable()).thenReturn(systemMailSender);
        when(setupConfigService.getSystemMailAccountId()).thenReturn(1L);
        when(setupConfigService.isPasswordResetLinkEnabled(anyString())).thenReturn(true);
        when(systemMailSender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenReturn(true);
    }

    @Test
    void startReset_returnsDisabledWhenMandantOptedOut() {
        when(setupConfigService.isPasswordResetLinkEnabled("default")).thenReturn(false);

        PasswordResetService.ResetOutcome outcome = service.startReset(
                "user@example.com", "default", "https://example.com");

        assertEquals(PasswordResetService.ResetOutcome.DISABLED, outcome);
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void startReset_acceptedForUnknownUser_butCreatesNoToken() {
        when(setupConfigService.isPasswordResetLinkEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("ghost@example.com")).thenReturn(null);

        PasswordResetService.ResetOutcome outcome = service.startReset(
                "ghost@example.com", "default", "https://example.com");

        assertEquals(PasswordResetService.ResetOutcome.ACCEPTED, outcome);
        verify(tokenRepository, never()).save(any());
    }

    /** Karte 3243 */
    @Test
    void gesperrtesKonto_gleicheAntwortAberKeinTokenUndKeinNeuesPasswort() {
        MyUserEntity konto = new MyUserEntity();
        konto.setGesperrt(true);
        when(setupConfigService.isPasswordResetLinkEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("u@x")).thenReturn(konto);
        assertEquals(PasswordResetService.ResetOutcome.ACCEPTED, service.startReset("u@x", "default", "https://example.com"));
        verify(tokenRepository, never()).save(any());

        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("alt")))
                .thenReturn(Optional.of(newToken("u@x", "default", Duration.ofHours(1))));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        service.completeReset("alt", "ein-neues-passwort");
        verify(userRepository, never()).save(any());
    }

    @Test
    void startReset_persistsTokenAndQueuesEmail() {
        when(setupConfigService.isPasswordResetLinkEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("u@example.com")).thenReturn(new MyUserEntity());
        when(tokenRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PasswordResetService.ResetOutcome outcome = service.startReset(
                "u@example.com", "default", "https://example.com");

        assertEquals(PasswordResetService.ResetOutcome.ACCEPTED, outcome);
        ArgumentCaptor<PasswordResetToken> tokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(tokenCaptor.capture());
        assertEquals("u@example.com", tokenCaptor.getValue().getUsername());
        assertEquals("default", tokenCaptor.getValue().getMandat());
        verify(systemMailSender, timeout(5000)).sendSystemMail(eq(1L), eq("u@example.com"), anyString(), anyString(), eq(false));
    }

    /** Karte 3083: the response must not wait for the mail server, its duration would tell that the account exists. */
    @Test
    void startReset_wartetNichtAufDenMailserver() throws Exception {
        java.util.concurrent.CountDownLatch mailserver = new java.util.concurrent.CountDownLatch(1);
        when(setupConfigService.isPasswordResetLinkEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("u@example.com")).thenReturn(new MyUserEntity());
        when(systemMailSender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenAnswer(inv -> mailserver.await(5, java.util.concurrent.TimeUnit.SECONDS));

        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> service.startReset("u@example.com", "default", "https://example.com"));
        mailserver.countDown();
    }

    @Test
    void completeReset_rejectsShortPassword() {
        PasswordResetService.ResetResult result = service.completeReset("any", "short");
        assertFalse(result.ok());
    }

    @Test
    void completeReset_updatesPasswordAndConsumesToken() {
        PasswordResetToken token = newToken("u@example.com", "default", Duration.ofHours(1));
        MyUserEntity user = new MyUserEntity();
        user.setUsername("u@example.com");
        user.setPassword("OLD");
        // Card 307, K2.3: lookup by hash + ATOMIC redemption (consumeToken == 1).
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        when(userRepository.findByUsername("u@example.com")).thenReturn(user);
        when(passwordEncoder.encode("new-strong-pw")).thenReturn("BCRYPT::new-strong-pw");

        PasswordResetService.ResetResult result = service.completeReset("good", "new-strong-pw");

        assertTrue(result.ok());
        assertEquals("BCRYPT::new-strong-pw", user.getPassword());
        verify(tokenRepository).consumeToken(anyString(), any(Instant.class));
        verify(userRepository).save(user);
        // The user's remember-me / PERSISTENT_LOGINS have to be invalidated.
        verify(rememberMeRepository).deleteAllByUsername("u@example.com");
    }

    /**
     * SECURITY (card 314, item 9): the reset also has to terminate the still ACTIVE HTTP sessions.
     * Previously only the persistent remember-me tokens were deleted — whoever already had an open
     * session (exactly the case in which somebody resets their password) kept their
     * access until the session timeout.
     */
    @Test
    void completeReset_invalidatesActiveSessions() {
        PasswordResetToken token = newToken("u@example.com", "default", Duration.ofHours(1));
        MyUserEntity user = new MyUserEntity();
        user.setUsername("u@example.com");
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        when(userRepository.findByUsername("u@example.com")).thenReturn(user);
        when(passwordEncoder.encode(anyString())).thenReturn("BCRYPT::x");
        when(sessionRegistryProvider.getIfAvailable()).thenReturn(sessionRegistry);

        assertTrue(service.completeReset("good", "new-strong-pw").ok());

        verify(sessionRegistry).invalidateSessionsOfUser("u@example.com", null);
    }

    /**
     * SECURITY (card 314, item 9): if the optional sessions module is missing, the reset still has to
     * run through — a missing building block must not block the recovery path.
     */
    @Test
    void completeReset_worksWithoutSessionRegistry() {
        PasswordResetToken token = newToken("u@example.com", "default", Duration.ofHours(1));
        MyUserEntity user = new MyUserEntity();
        user.setUsername("u@example.com");
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        when(userRepository.findByUsername("u@example.com")).thenReturn(user);
        when(passwordEncoder.encode(anyString())).thenReturn("BCRYPT::x");
        when(sessionRegistryProvider.getIfAvailable()).thenReturn(null);

        assertTrue(service.completeReset("good", "new-strong-pw").ok());

        verify(rememberMeRepository).deleteAllByUsername("u@example.com");
    }

    @Test
    void completeReset_rejectsExpiredToken() {
        PasswordResetToken expired = newToken("u@example.com", "default", Duration.ofHours(-1));
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(expired));
        // Expired/consumed -> the conditional UPDATE hits 0 rows.
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(0);

        PasswordResetService.ResetResult result = service.completeReset("expired", "new-strong-pw");

        assertFalse(result.ok());
        verify(userRepository, never()).save(any());
        verify(rememberMeRepository, never()).deleteAllByUsername(anyString());
    }

    @Test
    void startReset_speichertNurHash_nichtDenKlartextToken() {
        when(setupConfigService.isPasswordResetLinkEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("u@example.com")).thenReturn(new MyUserEntity());
        when(tokenRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.startReset("u@example.com", "default", "https://example.com");

        ArgumentCaptor<PasswordResetToken> captor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(captor.capture());
        String stored = captor.getValue().getTokenHash();
        assertNotNull(stored);
        assertEquals(64, stored.length(), "In der DB liegt der 64-stellige SHA-256-Hex, nicht der Klartext-Token");
        assertTrue(stored.matches("[0-9a-f]{64}"));
    }

    /** Karte 2410: lesende Prüfung wie consumeToken, verbraucht nichts. */
    @Test
    void tokenGueltigNurUnverbrauchtUndNichtAbgelaufen() {
        PasswordResetToken frisch = newToken("u@x", "default", Duration.ofHours(1));
        PasswordResetToken alt = newToken("u@x", "default", Duration.ofHours(-1));
        PasswordResetToken verbraucht = newToken("u@x", "default", Duration.ofHours(1));
        verbraucht.setConsumedAt(Instant.now());
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("frisch"))).thenReturn(Optional.of(frisch));
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("alt"))).thenReturn(Optional.of(alt));
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("verbraucht"))).thenReturn(Optional.of(verbraucht));
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("unbekannt"))).thenReturn(Optional.empty());

        MyUserEntity konto = new MyUserEntity();
        when(userRepository.findByUsername("u@x")).thenReturn(konto);

        assertTrue(service.tokenGueltig("frisch"));
        konto.setGesperrt(true); // Karte 3243
        assertFalse(service.tokenGueltig("frisch"));
        konto.setGesperrt(false);
        assertFalse(service.tokenGueltig("alt"));
        assertFalse(service.tokenGueltig("verbraucht"));
        assertFalse(service.tokenGueltig("unbekannt"));
        assertFalse(service.tokenGueltig(" "));
        assertFalse(service.tokenGueltig(null));
        verify(tokenRepository, never()).consumeToken(anyString(), any(Instant.class));
    }

    private static PasswordResetToken newToken(String username, String mandat, Duration ttl) {
        PasswordResetToken t = new PasswordResetToken();
        t.setTokenHash("anyhash");
        t.setUsername(username);
        t.setMandat(mandat);
        t.setIssuedAt(Instant.now());
        t.setExpiresAt(Instant.now().plus(ttl));
        return t;
    }

    /** Karte 3425: a link sent before the switch (or the password way) went off sets no password any more, and stays unused. */
    @Test
    void schalterAus_verschickterLinkSetztNichts() {
        when(setupConfigService.isPasswordResetLinkEnabled("default")).thenReturn(false);
        when(userRepository.findByUsername("u@x")).thenReturn(new MyUserEntity());
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("alt")))
                .thenReturn(Optional.of(newToken("u@x", "default", Duration.ofHours(1))));
        assertFalse(service.tokenGueltig("alt"));
        assertFalse(service.completeReset("alt", "ein-neues-passwort").ok());
        verify(tokenRepository, never()).consumeToken(anyString(), any(Instant.class));
        verify(userRepository, never()).save(any());
    }
}
