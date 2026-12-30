/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.SystemMailSender;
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
import org.mockito.InjectMocks;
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
class RegistrationServiceTest {

    @Mock RegistrationTokenRepository tokenRepository;
    @Mock MyUserRepository userRepository;
    @Mock ISetupConfigService setupConfigService;
    @Mock ObjectProvider<SystemMailSender> systemMailSenderProvider;
    @Mock SystemMailSender systemMailSender;
    @Mock PasswordEncoder passwordEncoder;
    @Mock ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository mandateMenuConfigRepository;

    private final IMailTemplateProvider mailTemplateProvider = new MailTemplateService(mock(MailTemplateRepository.class));

    private SelfServiceProperties properties;
    private RegistrationService service;

    @BeforeEach
    void setUp() {
        properties = new SelfServiceProperties();
        properties.setRegistrationTokenTtl(Duration.ofHours(24));
        properties.setDefaultMandat("default");
        service = new RegistrationService(
                tokenRepository, userRepository, setupConfigService,
                systemMailSenderProvider, passwordEncoder, properties, mailTemplateProvider, mandateMenuConfigRepository);

        when(userRepository.neuesKonto(anyString())).thenAnswer(inv -> {
            MyUserEntity neu = new MyUserEntity();
            neu.setUsername(inv.getArgument(0));
            return neu;
        });
        when(systemMailSenderProvider.getIfAvailable()).thenReturn(systemMailSender);
        when(setupConfigService.getSystemMailAccountId()).thenReturn(1L);
        when(systemMailSender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenReturn(true);
        when(setupConfigService.isPasswordManagementEnabled(any())).thenReturn(true);
        when(setupConfigService.isSelfRegistrationEnabled(anyString())).thenReturn(true); // Karte 3393: the switch counts at redemption too
    }

    @Test
    void startRegistration_returnsDisabledWhenMandantOptedOut() {
        when(setupConfigService.isSelfRegistrationEnabled("default")).thenReturn(false);

        RegistrationService.RegistrationOutcome outcome = service.startRegistration(
                "user@example.com", "default", "https://example.com");

        assertEquals(RegistrationService.RegistrationOutcome.DISABLED, outcome);
        verify(tokenRepository, never()).save(any());
        verify(systemMailSender, never()).sendSystemMail(any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void startRegistration_acceptedWhenAddressAlreadyTaken_butCreatesNoToken() {
        when(setupConfigService.isSelfRegistrationEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("taken@example.com")).thenReturn(new MyUserEntity());

        RegistrationService.RegistrationOutcome outcome = service.startRegistration(
                "TAKEN@example.com", "default", "https://example.com");

        // Same outcome as "accepted" so the form does not leak account presence.
        assertEquals(RegistrationService.RegistrationOutcome.ACCEPTED, outcome);
        verify(tokenRepository, never()).save(any());
        // Karte 3083: the owner learns about it, with the way to sign in and without a token.
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(systemMailSender).sendSystemMail(eq(1L), eq("taken@example.com"), anyString(), text.capture(), eq(false));
        assertTrue(text.getValue().contains("https://example.com/login.html"));
        assertTrue(text.getValue().contains("https://example.com/password-reset"));
        assertFalse(text.getValue().contains("token="));
    }

    /** Karte 3083: whatever the mail server does, a known and an unknown address get the same outcome in about the same time. */
    @Test
    void startRegistration_verraetKeinKonto() {
        when(setupConfigService.isSelfRegistrationEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("taken@example.com")).thenReturn(new MyUserEntity());
        for (boolean gesendet : new boolean[]{true, false}) {
            when(systemMailSender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                    .thenAnswer(inv -> {
                        Thread.sleep(200);
                        return gesendet;
                    });
            long t0 = System.nanoTime();
            RegistrationService.RegistrationOutcome bekannt = service.startRegistration("taken@example.com", "default", "https://example.com");
            long t1 = System.nanoTime();
            RegistrationService.RegistrationOutcome neu = service.startRegistration("neu@example.com", "default", "https://example.com");
            long t2 = System.nanoTime();
            assertEquals(neu, bekannt);
            assertTrue(Math.abs((t2 - t1) - (t1 - t0)) < 150_000_000L, "Dauer unterscheidet sich");
        }
    }

    @Test
    void startRegistration_persistsTokenAndQueuesEmail() {
        when(setupConfigService.isSelfRegistrationEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("new@example.com")).thenReturn(null);
        when(tokenRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RegistrationService.RegistrationOutcome outcome = service.startRegistration(
                "new@example.com", "default", "https://example.com");

        assertEquals(RegistrationService.RegistrationOutcome.ACCEPTED, outcome);
        ArgumentCaptor<RegistrationToken> tokenCaptor = ArgumentCaptor.forClass(RegistrationToken.class);
        verify(tokenRepository).save(tokenCaptor.capture());
        RegistrationToken saved = tokenCaptor.getValue();
        assertEquals("new@example.com", saved.getEmail());
        assertEquals("default", saved.getMandat());
        // Card 307, K2.3: the DB holds the 64-character SHA-256 hex, not the plain-text token.
        assertNotNull(saved.getTokenHash());
        assertEquals(64, saved.getTokenHash().length());
        assertTrue(saved.getTokenHash().matches("[0-9a-f]{64}"));
        assertTrue(saved.getExpiresAt().isAfter(Instant.now()));
        verify(systemMailSender).sendSystemMail(eq(1L), eq("new@example.com"), anyString(), anyString(), eq(false));
    }

    @Test
    void completeRegistration_rejectsShortPassword() {
        RegistrationService.RegistrationResult result = service.completeRegistration("any-token", "short");
        assertFalse(result.ok());
        verify(userRepository, never()).save(any());
    }

    @Test
    void completeRegistration_rejectsExpiredToken() {
        RegistrationToken expired = newToken("u@x", "default", Duration.ofHours(-1));
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(expired));
        // Expired -> the conditional UPDATE hits 0 rows (card 307, K2.3).
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(0);

        RegistrationService.RegistrationResult result = service.completeRegistration("expired", "long-enough-1");

        assertFalse(result.ok());
        verify(userRepository, never()).save(any());
    }

    @Test
    void completeRegistration_rejectsAlreadyConsumedToken() {
        RegistrationToken consumed = newToken("u@x", "default", Duration.ofHours(1));
        consumed.setConsumedAt(Instant.now());
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(consumed));
        // Already consumed -> the conditional UPDATE hits 0 rows.
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(0);

        RegistrationService.RegistrationResult result = service.completeRegistration("consumed", "long-enough-1");

        assertFalse(result.ok());
        verify(userRepository, never()).save(any());
    }

    /** Karte 3393: the switch counts when the link is redeemed as well, 24 h after the mail; an invitation is the admin's decision. */
    @Test
    void completeRegistration_schalterAus_nurEinladungenKommenDurch() {
        when(setupConfigService.isSelfRegistrationEnabled("default")).thenReturn(false);
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        when(passwordEncoder.encode(anyString())).thenReturn("BCRYPT");
        RegistrationToken selbst = newToken("u@x", "default", Duration.ofHours(1));
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(selbst));
        assertFalse(service.completeRegistration("selbst", "long-enough-1").ok());
        assertFalse(service.tokenGueltig("selbst"));
        verify(tokenRepository, never()).consumeToken(anyString(), any(Instant.class));
        verify(userRepository, never()).save(any());

        RegistrationToken einladung = newToken("e@x", "default", Duration.ofHours(1));
        einladung.setEinladung(true);
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(einladung));
        assertTrue(service.tokenGueltig("einladung"));
        assertTrue(service.completeRegistration("einladung", "long-enough-1").ok());
    }

    @Test
    void completeRegistration_createsUserAndConsumesToken() {
        RegistrationToken token = newToken("u@example.com", "tenantA", Duration.ofHours(1));
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        when(userRepository.findByUsername("u@example.com")).thenReturn(null);
        when(passwordEncoder.encode("hunter2-strong")).thenReturn("BCRYPT::hunter2-strong");

        RegistrationService.RegistrationResult result = service.completeRegistration("good", "hunter2-strong");

        assertTrue(result.ok());
        assertEquals("u@example.com", result.username());
        ArgumentCaptor<MyUserEntity> userCaptor = ArgumentCaptor.forClass(MyUserEntity.class);
        verify(userRepository).save(userCaptor.capture());
        MyUserEntity user = userCaptor.getValue();
        assertEquals("u@example.com", user.getUsername());
        assertEquals("BCRYPT::hunter2-strong", user.getPassword());
        // Card 306: bare role name "user" (MyUserDetailsService prefixes it to ROLE_USER on login);
        // previously wrongly "ROLE_USER" -> authority "ROLE_ROLE_USER" (without effect).
        assertTrue(user.getRoles().contains("user"));
        assertFalse(user.getRoles().contains("ROLE_USER"),
                "Der praefixte Name darf NICHT gespeichert werden (sonst entsteht ROLE_ROLE_USER)");
        assertTrue(user.getRoles().contains("PROPERTY_MANDAT_tenanta"));
        // Redeemed atomically (consumeToken == 1) — no manual setConsumedAt any more.
        verify(tokenRepository).consumeToken(anyString(), any(Instant.class));
    }

    /** Karte 2554: Versandfehler wird gemeldet statt verschluckt. */
    @Test
    void startRegistration_meldetVersandfehler() {
        when(setupConfigService.isSelfRegistrationEnabled("default")).thenReturn(true);
        when(userRepository.findByUsername("neu@example.com")).thenReturn(null);
        when(systemMailSender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenReturn(false);

        assertEquals(RegistrationService.RegistrationOutcome.VERSAND_FEHLER,
                service.startRegistration("neu@example.com", "default", "https://example.com"));
    }

    /** Karte 2554: ohne Mailkonto ebenfalls Versandfehler. */
    @Test
    void startRegistration_ohneMailkontoIstVersandfehler() {
        when(setupConfigService.isSelfRegistrationEnabled("default")).thenReturn(true);
        when(setupConfigService.getSystemMailAccountId()).thenReturn(null);

        assertEquals(RegistrationService.RegistrationOutcome.VERSAND_FEHLER,
                service.startRegistration("neu@example.com", "default", "https://example.com"));
    }

    /** Karte 2554: mit Schalter bekommt jede Registrierung einen eigenen Mandanten und die Standardrollen. */
    @Test
    void completeRegistration_mitEigenemMandantenUndStandardrollen() {
        properties.setMandantJeRegistrierung(true);
        properties.setStandardRollen(java.util.List.of("praesentation", " ", "drawio"));
        RegistrationToken token = newToken("u@example.com", "default", Duration.ofHours(1));
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        when(userRepository.findByUsername("u@example.com")).thenReturn(null);
        when(mandateMenuConfigRepository.existsByMandateName(anyString())).thenReturn(true, false);

        assertTrue(service.completeRegistration("good", "hunter2-strong").ok());

        ArgumentCaptor<ch.plaintext.menuesteuerung.model.MandateMenuConfig> cfg =
                ArgumentCaptor.forClass(ch.plaintext.menuesteuerung.model.MandateMenuConfig.class);
        verify(mandateMenuConfigRepository).save(cfg.capture());
        String mandat = cfg.getValue().getMandateName();
        assertEquals("u-example-com-2", mandat); // Karte 2596: E-Mail im Namen, erster Name belegt
        ArgumentCaptor<MyUserEntity> userCaptor = ArgumentCaptor.forClass(MyUserEntity.class);
        verify(userRepository).save(userCaptor.capture());
        MyUserEntity user = userCaptor.getValue();
        assertTrue(user.getRoles().contains("PROPERTY_MANDAT_" + mandat));
        assertFalse(user.getRoles().contains("PROPERTY_MANDAT_default"));
        assertTrue(user.getRoles().contains("praesentation"));
        assertTrue(user.getRoles().contains("drawio"));
        assertFalse(user.getRoles().contains(" "));
    }

    /** Karte 2560: Einladung legt ein Token im Mandanten des Einladenden an und schickt die Mail. */
    @Test
    void einladenLegtEinladungsTokenAn() {
        when(userRepository.findByUsername("neu@verein.ch")).thenReturn(null);
        when(tokenRepository.countByMandatAndEinladungTrueAndConsumedAtIsNullAndExpiresAtAfter(eq("kverein"), any(Instant.class))).thenReturn(0L);

        assertEquals(RegistrationService.EinladungOutcome.GESENDET,
                service.einladen(" Neu@Verein.ch ", "kverein", "chef@verein.ch", "https://folien.example"));

        ArgumentCaptor<RegistrationToken> c = ArgumentCaptor.forClass(RegistrationToken.class);
        verify(tokenRepository).save(c.capture());
        assertTrue(c.getValue().isEinladung());
        assertEquals("kverein", c.getValue().getMandat());
        assertEquals("neu@verein.ch", c.getValue().getEmail());
        verify(systemMailSender).sendSystemMail(eq(1L), eq("neu@verein.ch"), anyString(),
                org.mockito.ArgumentMatchers.contains("chef@verein.ch"), eq(false));
    }

    /** Karte 2560: ungueltige Adresse, bestehendes Konto und zu viele offene Einladungen. */
    @Test
    void einladenGrenzen() {
        assertEquals(RegistrationService.EinladungOutcome.UNGUELTIG, service.einladen("kein-mail", "k", "x", ""));
        // Karte 2675 (Sonar S5852): possessive Quantoren, kein Backtracking bei langer Eingabe ohne Punkt
        assertEquals(RegistrationService.EinladungOutcome.UNGUELTIG, service.einladen("a@" + "b".repeat(50_000), "k", "x", ""));
        assertEquals(RegistrationService.EinladungOutcome.UNGUELTIG, service.einladen("a@b..ch", "k", "x", ""));
        when(userRepository.findByUsername("da@x.ch")).thenReturn(new MyUserEntity());
        assertEquals(RegistrationService.EinladungOutcome.HAT_KONTO, service.einladen("da@x.ch", "k", "x", ""));
        when(tokenRepository.countByMandatAndEinladungTrueAndConsumedAtIsNullAndExpiresAtAfter(eq("k"), any(Instant.class))).thenReturn(30L);
        assertEquals(RegistrationService.EinladungOutcome.ZU_VIELE, service.einladen("neu@x.ch", "k", "x", ""));
        verify(tokenRepository, never()).save(any());
    }

    /** Karte 2560: ein Einladungstoken bleibt im Mandanten, auch wenn sonst jede Registrierung einen eigenen bekommt. */
    @Test
    void einladungBleibtImMandanten() {
        properties.setMandantJeRegistrierung(true);
        properties.setStandardRollen(java.util.List.of("praesentation"));
        RegistrationToken token = newToken("neu@verein.ch", "kverein", Duration.ofHours(1));
        token.setEinladung(true);
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        when(userRepository.findByUsername("neu@verein.ch")).thenReturn(null);

        assertTrue(service.completeRegistration("good", "hunter2-strong").ok());

        verify(mandateMenuConfigRepository, never()).save(any());
        ArgumentCaptor<MyUserEntity> u = ArgumentCaptor.forClass(MyUserEntity.class);
        verify(userRepository).save(u.capture());
        assertTrue(u.getValue().getRoles().contains("PROPERTY_MANDAT_kverein"));
        assertTrue(u.getValue().getRoles().contains("praesentation"));
    }

    /** Karte 2410: lesende Prüfung wie consumeToken, verbraucht nichts. */
    @Test
    void tokenGueltigNurUnverbrauchtUndNichtAbgelaufen() {
        RegistrationToken frisch = newToken("u@x", "default", Duration.ofHours(1));
        RegistrationToken alt = newToken("u@x", "default", Duration.ofHours(-1));
        RegistrationToken verbraucht = newToken("u@x", "default", Duration.ofHours(1));
        verbraucht.setConsumedAt(Instant.now());
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("frisch"))).thenReturn(Optional.of(frisch));
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("alt"))).thenReturn(Optional.of(alt));
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("verbraucht"))).thenReturn(Optional.of(verbraucht));
        when(tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex("unbekannt"))).thenReturn(Optional.empty());

        assertTrue(service.tokenGueltig("frisch"));
        assertFalse(service.tokenGueltig("alt"));
        assertFalse(service.tokenGueltig("verbraucht"));
        assertFalse(service.tokenGueltig("unbekannt"));
        assertFalse(service.tokenGueltig(" "));
        assertFalse(service.tokenGueltig(null));
        verify(tokenRepository, never()).consumeToken(anyString(), any(Instant.class));
    }

    private static RegistrationToken newToken(String email, String mandat, Duration ttl) {
        RegistrationToken t = new RegistrationToken();
        t.setTokenHash("anyhash");
        t.setEmail(email);
        t.setMandat(mandat);
        t.setIssuedAt(Instant.now());
        t.setExpiresAt(Instant.now().plus(ttl));
        return t;
    }

    // Karte 2566: Neuanlage ueber OIDC bekommt dieselben Rollen wie die Registrierung.
    @Test
    void rollenFuerNeuesKonto_eigenerMandantUndStandardrollen() {
        properties.setMandantJeRegistrierung(true);
        properties.setStandardRollen(java.util.List.of("praesentation", " einladen "));
        when(mandateMenuConfigRepository.existsByMandateName(anyString())).thenReturn(false);

        java.util.Set<String> rollen = service.rollenFuerNeuesKonto("Max.Muster@Example.ch");

        assertTrue(rollen.contains("user"));
        assertTrue(rollen.contains("praesentation"));
        assertTrue(rollen.contains("einladen"));
        assertTrue(rollen.contains("PROPERTY_MANDAT_max-muster-example-ch"));
        verify(mandateMenuConfigRepository).save(any());
    }

    @Test
    void rollenFuerNeuesKonto_ohneMandantJeRegistrierung_leer() {
        assertTrue(service.rollenFuerNeuesKonto("u@example.com").isEmpty());
        verify(mandateMenuConfigRepository, never()).save(any());
    }

    // Karte 2596: Mandantname aus der E-Mail, nur Zeichen von DeepLinkFormat.MANDAT
    @Test
    void mandantAusEmail_lesbarUndGueltig() {
        assertEquals("daniel-marthaler-io", RegistrationService.mandantAusEmail("daniel@marthaler.io"));
        assertEquals("a-b-c-d-ch", RegistrationService.mandantAusEmail("A+b_c@d.CH"));
        assertNull(RegistrationService.mandantAusEmail("@@"));
        assertNull(RegistrationService.mandantAusEmail(null));
        String lang = RegistrationService.mandantAusEmail("x".repeat(80) + "@example.com");
        assertEquals(60, lang.length());
        assertTrue(ch.plaintext.boot.deeplink.DeepLinkFormat.MANDAT.matcher(lang + "-9").matches());
    }

    @Test
    void rollenFuerNeuesKonto_alleNamenBelegt_zufall() {
        properties.setMandantJeRegistrierung(true);
        when(mandateMenuConfigRepository.existsByMandateName(anyString())).thenReturn(true, true, true, true, true, true, true, true, true, false);
        assertTrue(service.rollenFuerNeuesKonto("u@example.com").stream().anyMatch(r -> r.matches("PROPERTY_MANDAT_k[a-z2-9]{10}")));
    }

    @Test
    void mandantAusEmail_reservierterNameWirdNichtUebernommen() {
        assertNull(RegistrationService.mandantAusEmail("MyUserId1@example.org"));
    }

    /** Karte 3425: password way off: the link of the mail creates the account, nobody chooses a password. */
    @Test
    void completeRegistration_passwortWegAus_ohnePasswort() {
        when(setupConfigService.isPasswordManagementEnabled(any())).thenReturn(false);
        RegistrationToken t = new RegistrationToken();
        t.setEmail("neu@example.com");
        t.setMandat("default");
        t.setExpiresAt(Instant.now().plusSeconds(60));
        when(tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(t));
        when(tokenRepository.consumeToken(anyString(), any(Instant.class))).thenReturn(1);
        assertTrue(service.completeRegistration("egal", null).ok());
        verify(passwordEncoder).encode(org.mockito.ArgumentMatchers.argThat(p -> p != null && p.length() > 20));
    }
}
