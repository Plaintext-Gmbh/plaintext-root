/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.oidc.PlaintextOidcUserService;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldung;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService;
import ch.plaintext.boot.plugins.security.selfservice.RegistrationService;
import ch.plaintext.boot.plugins.security.selfservice.RegistrationToken;
import ch.plaintext.boot.plugins.security.selfservice.RegistrationTokenRepository;
import ch.plaintext.boot.plugins.security.selfservice.SelfServiceProperties;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 3184: kommt eine neue Adresse zweimal gleichzeitig zum ersten Mal, entsteht genau ein Konto. Mit zweien scheitert
 * danach jede Suche nach dem Benutzernamen, das Konto kommt nicht mehr hinein.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = "plaintext.login.art=email-code")
@ActiveProfiles("test")
class KontoEntstehtNurEinmalIT {

    private static final int RUNDEN = 10;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "kontoentstehtnureinmalit");
    }

    @Autowired
    private EmailAnmeldungService emailAnmeldung;

    @Autowired
    private EmailAnmeldungRepository anmeldungen;

    @Autowired
    private RegistrationService registrierung;

    @Autowired
    private RegistrationTokenRepository registrierungen;

    @Autowired
    private PlaintextOidcUserService oidc;

    @Autowired
    private OidcConfigService oidcConfig;

    @Autowired
    private SetupConfigService setup;

    @Autowired
    private SelfServiceProperties properties;

    @Autowired
    private MyUserRepository konten;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void selbstregistrierungAn() {
        properties.setMandantJeRegistrierung(false);
        SetupConfig c = setup.getOrCreate(properties.getDefaultMandat());
        c.setSelfRegistrationEnabled(true);
        setup.save(c);
    }

    @Test
    void zweiAnmeldeLinks() throws Exception {
        for (int i = 0; i < RUNDEN; i++) {
            String mail = "link" + i + "@example.invalid";
            assertThat(gleichzeitig(anmeldeLink(mail, "a"), anmeldeLink(mail, "b"))).containsExactly("OK", "OK");
            einKonto(mail);
        }
    }

    @Test
    void zweiRegistrierungen() throws Exception {
        for (int i = 0; i < RUNDEN; i++) {
            String mail = "reg" + i + "@example.invalid";
            assertThat(gleichzeitig(registrierung(mail, "a"), registrierung(mail, "b")))
                    .containsExactlyInAnyOrder("true", "false"); // der zweite Link ist verbraucht, wie bei bestehendem Konto
            einKonto(mail);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void zweiOidcAnmeldungen(boolean eigenerMandant) throws Exception {
        properties.setMandantJeRegistrierung(eigenerMandant);
        // with the code this service creates no account; the race exists in applications without it
        ReflectionTestUtils.setField(AopTestUtils.<Object>getUltimateTargetObject(oidc), "verknuepfenNurMitCode", false);
        oidcEinrichten();
        for (int i = 0; i < RUNDEN; i++) {
            String mail = "oidc" + eigenerMandant + i + "@example.invalid";
            assertThat(gleichzeitig(() -> oidc.loadUser(oidcAnfrage(mail)).getName(),
                    () -> oidc.loadUser(oidcAnfrage(mail)).getName())).containsExactly(mail, mail);
            MyUserEntity konto = einKonto(mail);
            assertThat(konto.getOidcSubject()).isEqualTo("sub-" + mail);
        }
    }

    private MyUserEntity einKonto(String mail) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM my_user_entity WHERE username = ?", Integer.class, mail)).isEqualTo(1);
        MyUserEntity konto = konten.findByUsername(mail);
        assertThat(konto.getRoles()).contains("user").anyMatch(r -> r.startsWith("PROPERTY_MANDAT_"));
        assertThat(konto.getStartpage()).isEmpty();
        return konto;
    }

    private Callable<String> anmeldeLink(String mail, String browser) throws Exception {
        String token = mail + browser;
        EmailAnmeldung a = new EmailAnmeldung();
        a.setVorgangHash(sha256("vorgang" + token));
        a.setCodeHash("x");
        a.setLinkHash(sha256(token));
        a.setEmail(mail);
        a.setIssuedAt(Instant.now());
        a.setExpiresAt(Instant.now().plusSeconds(600));
        anmeldungen.save(a);
        return () -> emailAnmeldung.mitLink(token).pruefung().name();
    }

    private Callable<String> registrierung(String mail, String browser) throws Exception {
        String token = mail + browser;
        RegistrationToken t = new RegistrationToken();
        t.setTokenHash(sha256(token));
        t.setEmail(mail);
        t.setMandat("default");
        t.setIssuedAt(Instant.now());
        t.setExpiresAt(Instant.now().plusSeconds(600));
        registrierungen.save(t);
        return () -> String.valueOf(registrierung.completeRegistration(token, "geheim-geheim").ok());
    }

    private void oidcEinrichten() {
        if (oidcConfig.getActiveConfig().isPresent()) {
            return;
        }
        OidcConfig c = new OidcConfig();
        c.setName("test");
        c.setEnabled(true);
        c.setIssuerUrl("https://idp.example.invalid");
        c.setClientId("test");
        c.setClientSecret("test");
        c.setAutoCreateUsers(true);
        oidcConfig.save(c);
    }

    /** Ohne UserInfo-Adresse nimmt Spring Security nur das ID-Token, es geht kein Aufruf hinaus. */
    private static OidcUserRequest oidcAnfrage(String mail) {
        ClientRegistration client = ClientRegistration.withRegistrationId("test").clientId("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("http://localhost/login")
                .authorizationUri("https://idp.example.invalid/auth").tokenUri("https://idp.example.invalid/token").build();
        Instant jetzt = Instant.now();
        OidcIdToken id = OidcIdToken.withTokenValue("id").subject("sub-" + mail).claim("email", mail)
                .claim("email_verified", true).issuedAt(jetzt).expiresAt(jetzt.plusSeconds(600)).build();
        return new OidcUserRequest(client,
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "zugriff", jetzt, jetzt.plusSeconds(600)), id);
    }

    /** Führt beide gleichzeitig aus; eine Ausnahme steht mit ihrem Namen im Ergebnis. */
    private static List<String> gleichzeitig(Callable<String> eins, Callable<String> zwei) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<String>> laeufe = new ArrayList<>();
            for (Callable<String> aufruf : List.of(eins, zwei)) {
                laeufe.add(pool.submit(() -> {
                    start.await();
                    try {
                        return aufruf.call();
                    } catch (Exception e) {
                        return e.getClass().getSimpleName();
                    }
                }));
            }
            return List.of(laeufe.get(0).get(), laeufe.get(1).get());
        }
    }

    private static String sha256(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    }
}
