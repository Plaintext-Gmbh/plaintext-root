/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.helpers.TotpSecretCrypto;
import ch.plaintext.boot.plugins.security.oidc.JdbcClientRegistrationRepository;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 3393: the client secret at rest with the real database, and the sign-in when its key is gone. Invented data only. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "plaintext.oidc.secret-verschluesseln=true")
@ActiveProfiles("test")
class OidcSecretIT {

    private static final String GEHEIM = "erfundenes-geheimnis";

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "oidcsecretit");
    }

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    OidcConfigService dienst;
    @Autowired
    JdbcClientRegistrationRepository anbieter;

    @BeforeEach
    void vorbereiten() {
        TotpSecretCrypto.configure("test-schluessel");
        jdbc.update("DELETE FROM oidc_config");
    }

    /** The key is static: other contexts of this JVM run without one. */
    @AfterEach
    void ohneSchluessel() {
        TotpSecretCrypto.configure(null);
    }

    private void anlegen(String name, String secret) {
        jdbc.update("INSERT INTO oidc_config (name, enabled, issuer_url, client_id, client_secret) VALUES (?, TRUE, 'https://idp.example.com', 'app', ?)",
                name, secret);
    }

    private String spalte(String name) {
        return jdbc.queryForObject("SELECT client_secret FROM oidc_config WHERE name = ?", String.class, name);
    }

    private OidcConfig lies(String name) {
        return dienst.findAll().stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
    }

    @Test
    void klartextBleibtLesbarUndSpeichernVerschluesselt() {
        anlegen("a", GEHEIM);
        assertThat(anbieter.findByRegistrationId("a").getClientSecret()).isEqualTo(GEHEIM);

        dienst.save(lies("a")); // nothing changed on the page

        assertThat(spalte("a")).startsWith("enc1:").doesNotContain(GEHEIM);
        assertThat(anbieter.findByRegistrationId("a").getClientSecret()).isEqualTo(GEHEIM);
    }

    @Test
    void ohneSecretBleibtLeer() {
        anlegen("a", "");
        dienst.save(lies("a"));
        assertThat(spalte("a")).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "anderer-schluessel")
    void ohneDenSchluesselFehltNurDieserAnbieter(String schluessel) throws Exception {
        String verschluesselt = TotpSecretCrypto.encrypt(GEHEIM);
        anlegen("a", verschluesselt);
        anlegen("b", GEHEIM);
        TotpSecretCrypto.configure(schluessel);

        HttpResponse<String> seite = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/login.html")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(seite.statusCode()).isEqualTo(200);
        assertThat(seite.body()).contains("/oauth2/authorization/b").doesNotContain("/oauth2/authorization/a");
        assertThat(anbieter.findByRegistrationId("a")).as("der verschluesselte Wert geht nie an den Anbieter").isNull();
        assertThat(anbieter.findByRegistrationId("b").getClientSecret()).isEqualTo(GEHEIM);

        OidcConfig a = lies("a");
        a.setButtonLabel("Neu");
        dienst.save(a);
        assertThat(spalte("a")).as("nicht verloren, nicht doppelt verschluesselt").isEqualTo(verschluesselt);
    }
}
