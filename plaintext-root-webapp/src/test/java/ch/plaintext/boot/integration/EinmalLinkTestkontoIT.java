/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.magiclink.MagicLinkToken;
import ch.plaintext.boot.plugins.security.magiclink.MagicLinkTokenRepository;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 2622: Testkonto mit Einmal-Link, ueber die echte Filterkette.
 * Belegt: Konto und Mandant entstehen aus der Konfiguration, nur mit Rolle user; Link nur gegen den
 * Schluessel; einmal gueltig; abgelaufen abgelehnt; ein fremder Benutzer im Mandanten schaltet ab.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
// Name bewusst nicht "Test*": sonst nimmt Surefire die Klasse mit (CI-Lauf 520, "too many clients").
// Eigener Kontext mit eigener DB, darum nach der Klasse schliessen (wie StartseitenSchleifeChainTest).
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class EinmalLinkTestkontoIT {

    private static final String BENUTZER = "testkonto@example.invalid";
    private static final String MANDAT = "testkonto-it";
    private static final String SCHLUESSEL = "nur-im-test-bekannter-schluessel";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws Exception {
        EmbeddedPg.registrieren(registry, "einmallinktestkontoit");
        // Der Test-Client spricht http; ein secure-Cookie schickte er nicht zurueck (wie Profil dev).
        registry.add("server.servlet.session.cookie.secure", () -> "false");
        registry.add("plaintext.testkonto.benutzer", () -> BENUTZER);
        registry.add("plaintext.testkonto.mandat", () -> MANDAT);
        String hash = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(SCHLUESSEL.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        registry.add("plaintext.testkonto.schluessel-sha256", () -> hash);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MyUserRepository userRepository;

    @Autowired
    private MandateMenuConfigRepository mandateRepository;

    @Autowired
    private MagicLinkTokenRepository tokenRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Test
    void kontoUndMandantEntstehenNurMitRolleUser() {
        MyUserEntity konto = userRepository.findByUsername(BENUTZER);
        assertThat(konto).isNotNull();
        assertThat(konto.getMandat()).isEqualTo(MANDAT);
        assertThat(konto.getRoles()).containsExactlyInAnyOrder("user", "PROPERTY_MANDAT_" + MANDAT.toUpperCase());
        assertThat(mandateRepository.existsByMandateName(MANDAT)).isTrue();
    }

    @Test
    void linkNurMitSchluessel() throws Exception {
        assertThat(link(null).statusCode()).isEqualTo(403);
        assertThat(link("falsch").statusCode()).isEqualTo(403);
        HttpResponse<String> ok = link(SCHLUESSEL);
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(ok.body()).startsWith("/nosec/testkonto/anmelden?t=");
    }

    @Test
    void einmalGueltigUndDanachAngemeldet() throws Exception {
        String pfad = link(SCHLUESSEL).body();

        HttpResponse<String> erst = get(pfad);
        assertThat(erst.statusCode()).isEqualTo(302);
        assertThat(erst.headers().firstValue("Location").orElse("")).doesNotContain("login");

        // Mit derselben Sitzung ist eine geschuetzte Seite erreichbar (kein Umweg ueber den Login).
        HttpResponse<String> seite = get("/myuser.html");
        assertThat(seite.headers().firstValue("Location").orElse("")).doesNotContain("login");

        assertThat(get(pfad).statusCode()).isEqualTo(403);
    }

    @Test
    void abgelaufenAbgelehnt() throws Exception {
        String pfad = link(SCHLUESSEL).body();
        String roh = pfad.substring(pfad.indexOf("t=") + 2);
        String hash = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(roh.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        MagicLinkToken token = tokenRepository.findByTokenHash(hash).orElseThrow();
        token.setExpiresAt(Instant.now().minusSeconds(1));
        tokenRepository.save(token);

        assertThat(get(pfad).statusCode()).isEqualTo(403);
    }

    /** Karte 3243 */
    @Test
    void gesperrtesTestkontoBekommtKeinenLink() throws Exception {
        String vorher = link(SCHLUESSEL).body();
        jdbc.update("UPDATE my_user_entity SET gesperrt = TRUE WHERE username = ?", BENUTZER);
        try {
            assertThat(link(SCHLUESSEL).statusCode()).isEqualTo(403);
            assertThat(get(vorher).statusCode()).isEqualTo(403);
        } finally {
            jdbc.update("UPDATE my_user_entity SET gesperrt = FALSE WHERE username = ?", BENUTZER);
        }
    }

    @Test
    void fremderBenutzerImMandantSchaltetAb() throws Exception {
        MyUserEntity fremd = new MyUserEntity();
        fremd.setUsername("fremd@example.invalid");
        fremd.setPassword("");
        fremd.addRole("user");
        fremd.setMandat(MANDAT);
        fremd = userRepository.save(fremd);
        try {
            assertThat(link(SCHLUESSEL).statusCode()).isEqualTo(403);
        } finally {
            userRepository.delete(fremd);
        }
        assertThat(link(SCHLUESSEL).statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> link(String schluessel) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/nosec/testkonto/link"))
                .POST(HttpRequest.BodyPublishers.noBody());
        if (schluessel != null) {
            b.header("Authorization", "Bearer " + schluessel);
        }
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String pfad) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + pfad)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
