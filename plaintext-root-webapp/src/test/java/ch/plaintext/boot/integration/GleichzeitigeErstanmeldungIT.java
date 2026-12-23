/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 3097: melden sich mehrere Browser gleichzeitig zum ersten Mal mit demselben Konto an, entsteht nur ein Datensatz
 * Einstellungen, und das Konto kommt danach weiter auf die Seiten (vorher HTTP 500 auf jeder Seite).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GleichzeitigeErstanmeldungIT {

    private static final int BROWSER = 4;
    private static final int KONTEN = 5;
    private static final String MANDAT = "erstanmeldung";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "gleichzeitigeerstanmeldungit");
        registry.add("server.servlet.session.cookie.secure", () -> "false"); // der Test-Client spricht http
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MyUserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private MandateMenuVisibilityService menu;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void einDatensatzUndKeinFehler500() throws Exception {
        menu.getOrCreateConfig(MANDAT); // der Wettlauf ums Menü ist Karte 3054, hier zählen nur die Einstellungen
        List<String> befund = new ArrayList<>();
        for (int k = 0; k < KONTEN; k++) {
            String konto = "erst" + k + "@example.invalid";
            anlegen(konto);
            CyclicBarrier start = new CyclicBarrier(BROWSER);
            try (var pool = Executors.newFixedThreadPool(BROWSER)) {
                List<Future<String>> laeufe = new ArrayList<>();
                for (int b = 0; b < BROWSER; b++) {
                    laeufe.add(pool.submit(() -> anmelden(konto, start)));
                }
                for (Future<String> l : laeufe) {
                    l.get();
                }
            }
            befund.add(jdbc.queryForObject("SELECT count(*) FROM simple_storable_entity WHERE unique_id = ?", Integer.class, konto)
                    + " Zeile, danach " + anmelden(konto, new CyclicBarrier(1)));
        }
        assertThat(befund).hasSize(KONTEN).containsOnly("1 Zeile, danach 200 /index.html");
    }

    private void anlegen(String konto) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername(konto);
        u.setPassword(passwordEncoder.encode("geheim"));
        u.addRole("user");
        u.setMandat(MANDAT);
        userRepository.save(u);
    }

    /** Meldet sich in einem eigenen Browser an und gibt Status und Pfad der Startseite zurück. */
    private String anmelden(String konto, CyclicBarrier start) throws Exception {
        try (HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager())
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            Matcher csrf = CSRF.matcher(senden(browser, HttpRequest.newBuilder(uri("/login.html"))).body());
            assertThat(csrf.find()).as("CSRF-Feld auf der Anmeldeseite").isTrue();
            String formular = "username=" + kodiert(konto) + "&password=geheim&_csrf=" + kodiert(csrf.group(1));
            HttpResponse<String> login = senden(browser, HttpRequest.newBuilder(uri("/login"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(formular)));
            assertThat(login.statusCode()).isEqualTo(302);
            assertThat(login.headers().firstValue("Location").orElse("")).doesNotContain("login");
            start.await(1, TimeUnit.MINUTES); // scheitert eine Anmeldung, hängen die anderen nicht
            HttpResponse<String> seite = senden(browser, HttpRequest.newBuilder(uri("/index.html")));
            return seite.statusCode() + " " + seite.uri().getPath();
        }
    }

    private static HttpResponse<String> senden(HttpClient browser, HttpRequest.Builder anfrage) throws Exception {
        return browser.send(anfrage.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String pfad) {
        return URI.create("http://localhost:" + port + pfad);
    }

    private static String kodiert(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
