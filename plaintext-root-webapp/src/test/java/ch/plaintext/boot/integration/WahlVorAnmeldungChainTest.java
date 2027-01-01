/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 3450: login and the first page after it both come from controllers; the choices made before must still count. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "plaintext.oberflaeche.standard-modus=light", "plaintext.oberflaeche.modus-umschalter=true",
        "PLAINTEXT_COOKIE_SECURE=false"}) // the Java client sends no secure cookie over http
@ActiveProfiles("test")
@Timeout(60)
class WahlVorAnmeldungChainTest {

    private static final String PASSWORT = "ein-test-passwort";

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "wahlvoranmeldungchaintest");
    }

    @LocalServerPort
    int port;
    @Autowired
    MyUserRepository users;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    UserPrefsSimpleStorage storage;

    private final CookieManager cookies = new CookieManager();
    private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();

    private String konto() {
        MyUserEntity u = new MyUserEntity();
        u.setUsername("wahl-" + System.nanoTime() + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORT));
        u.addRole("USER");
        u.setMandat("default");
        return users.save(u).getUsername();
    }

    private String ersteSeite(String wer, String... wahl) throws Exception {
        for (int i = 0; i < wahl.length; i += 2) {
            HttpCookie c = new HttpCookie(wahl[i], wahl[i + 1]);
            c.setPath("/");
            c.setVersion(0);
            cookies.getCookieStore().add(uri("/"), c);
        }
        Matcher m = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(get("/login.html?weg=passwort"));
        assertThat(m.find()).isTrue();
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri("/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("username=" + URLEncoder.encode(wer, StandardCharsets.UTF_8)
                        + "&password=" + PASSWORT + "&_csrf=" + m.group(1))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.headers().firstValue("Location").orElse("")).isNotEmpty().doesNotContain("error");
        return get("/myuser.html");
    }

    private String get(String pfad) throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri(pfad)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as(pfad).isEqualTo(200);
        return r.body();
    }

    private URI uri(String pfad) {
        return URI.create("http://localhost:" + port + pfad);
    }

    private static List<String> modus(String html) {
        return Pattern.compile("data-theme=\"(\\w+)\"").matcher(html).results().map(t -> t.group(1)).distinct().toList();
    }

    @Test
    void neuesKontoUebernimmtModusUndSprache() throws Exception {
        String wer = konto();
        String seite = ersteSeite(wer, "plaintext-theme", "dark", "plaintext-lang", "fr");
        assertThat(storage.findByUniqueId(wer).getLanguage()).isEqualTo("fr");
        assertThat(storage.findByUniqueId(wer).getDarkMode()).isEqualTo("dark");
        assertThat(modus(seite)).containsExactly("dark");
    }

    @Test
    void neuesKontoOhneWahlBekommtDieVorgabe() throws Exception {
        String wer = konto();
        assertThat(modus(ersteSeite(wer))).containsExactly("light");
        assertThat(storage.findByUniqueId(wer).getLanguage()).isEqualTo("de");
    }

    @Test
    void bestehendesKontoBehaeltFarbeUndSprache() throws Exception {
        String wer = konto();
        UserPreference p = new UserPreference();
        p.setUniqueId(wer);
        p.setLanguage("it");
        p.setComponentTheme("orange");
        p.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        storage.save(p);

        String seite = ersteSeite(wer, "plaintext-theme", "dark", "plaintext-lang", "fr", "plaintext-color", "green");

        assertThat(modus(seite)).containsExactly("dark");
        assertThat(storage.findByUniqueId(wer).getLanguage()).isEqualTo("it");
        assertThat(storage.findByUniqueId(wer).getComponentTheme()).isEqualTo("orange");
        // secure, so the cookie store keeps it but the Java client would not send it over http
        assertThat(cookies.getCookieStore().getCookies()).anyMatch(c -> "plaintext-color".equals(c.getName()) && "orange".equals(c.getValue()));
    }
}
