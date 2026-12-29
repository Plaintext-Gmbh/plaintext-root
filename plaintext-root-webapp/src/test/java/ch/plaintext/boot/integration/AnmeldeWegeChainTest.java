/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.SystemMailSender;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 3388: a way that ROOT switched off is refused by the server, not only missing on the page. Through the real
 * chain, because the refusal sits between CSRF and the sign-in filters of Spring Security. The emergency access is on
 * for the whole class: it must let a ROOT account through and nobody else.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "plaintext.rate-limit.login.max-requests=1000", "plaintext.login.notzugang=true",
        "PLAINTEXT_COOKIE_SECURE=false"}) // the Java client sends no secure cookie over http
@ActiveProfiles("test")
@Timeout(60)
class AnmeldeWegeChainTest {

    private static final String PASSWORT = "ein-test-passwort";
    private static final String ABGELEHNT = "/login.html?error=weg";

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "anmeldewegechaintest");
    }

    @LocalServerPort
    int port;
    @Autowired
    MyUserRepository users;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    SetupConfigService setup;
    @MockitoBean
    SystemMailSender sender;

    @BeforeEach
    void alleWegeAn() {
        schalter(true, true, true);
    }

    private void schalter(boolean passwort, boolean email, boolean oidc) {
        SetupConfig c = setup.getOrCreate("default");
        c.setPasswordManagementEnabled(passwort);
        c.setEmailLoginEnabled(email);
        c.setOidcLoginEnabled(oidc);
        c.setSystemMailAccountId(1L);
        setup.save(c);
    }

    private MyUserEntity konto(String rolle) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername("wege-" + rolle + "-" + System.nanoTime() + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORT));
        u.addRole(rolle);
        u.setMandat("default");
        return users.save(u);
    }

    private final class Browser {
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

        String passwort(String benutzer) throws Exception {
            return passwort(benutzer, "/login");
        }

        String passwort(String benutzer, String pfad) throws Exception {
            // the token comes from any page with a form: the e-mail page is on in every test
            Matcher m = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(get("/anmelden").body());
            assertThat(m.find()).isTrue();
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri(pfad))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("username=" + URLEncoder.encode(benutzer, StandardCharsets.UTF_8)
                            + "&password=" + PASSWORT + "&_csrf=" + m.group(1))).build(), HttpResponse.BodyHandlers.ofString());
            return r.headers().firstValue("Location").orElse("");
        }

        HttpResponse<String> get(String pfad) throws Exception {
            return http.send(HttpRequest.newBuilder(uri(pfad)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        boolean angemeldet() throws Exception {
            return get("/access-denied.xhtml").statusCode() == 200;
        }

        private URI uri(String pfad) {
            return URI.create("http://localhost:" + port + pfad);
        }
    }

    @Test
    void passwortAus_serverLehntAb_notzugangNurFuerRoot() throws Exception {
        MyUserEntity user = konto("USER");
        MyUserEntity root = konto("ROOT");
        Browser b = new Browser();
        assertThat(b.passwort(user.getUsername())).doesNotContain("error");
        assertThat(b.angemeldet()).isTrue();

        schalter(false, true, true);
        Browser u = new Browser();
        assertThat(u.passwort(user.getUsername())).endsWith(ABGELEHNT);
        assertThat(u.angemeldet()).isFalse();
        assertThat(u.get("/password-reset").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);

        String seite = u.get("/login.xhtml").body();
        assertThat(seite).doesNotContain("id=\"username\"").contains("id=\"login-weg-email\"").doesNotContain("id=\"login-weg-passwort\"");
        assertThat(u.get("/login.xhtml?error=weg").body()).contains("Dieser Anmeldeweg ist ausgeschaltet");

        Browser r = new Browser();
        assertThat(r.passwort(root.getUsername())).doesNotContain("error");
        assertThat(r.angemeldet()).as("Notzugang fuer ROOT").isTrue();
    }

    @Test
    void emailAus_seitenAbgelehnt_anImLookDerLoginKarte() throws Exception {
        Browser b = new Browser();
        HttpResponse<String> an = b.get("/anmelden");
        assertThat(an.statusCode()).isEqualTo(200);
        assertThat(an.body()).contains("class=\"pt-hell karte\"").contains("Andere Anmeldung");
        assertThat(b.get("/login.xhtml").body()).contains("id=\"login-weg-email\"").contains("id=\"login-weg-passwort\"");

        schalter(true, false, true);
        assertThat(b.get("/anmelden").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.get("/anmelden/code").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.get("/login.xhtml").body()).doesNotContain("id=\"login-weg-email\"").contains("id=\"username\"");
    }

    /**
     * Spring Security matches the decoded path, so {@code /%6Cogin} is the login for it. The refusal has to see the
     * same path, or an encoded letter walks past a switch that is off.
     */
    @Test
    void kodiertePfade_werdenWieKlartextAbgelehnt() throws Exception {
        MyUserEntity user = konto("USER");
        Browser an = new Browser();
        assertThat(an.passwort(user.getUsername(), "/%6Cogin")).as("encoded path is the login for Spring Security").doesNotContain("error");
        assertThat(an.angemeldet()).isTrue();

        schalter(false, true, true);
        Browser p = new Browser();
        assertThat(p.passwort(user.getUsername(), "/%6Cogin")).endsWith(ABGELEHNT);
        assertThat(p.angemeldet()).isFalse();
        assertThat(p.get("/password-%72eset").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);

        schalter(true, false, true);
        Browser e = new Browser();
        assertThat(e.get("/%61nmelden").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(e.get("/%61nmelden/code").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);

        schalter(true, true, false);
        Browser o = new Browser();
        assertThat(o.get("/oauth2/%61uthorization/x").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(o.get("/login/oauth2/%63ode/x?code=x&state=y").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
    }

    @Test
    void oidcAus_anbieterAbgelehnt() throws Exception {
        schalter(true, true, false);
        Browser b = new Browser();
        assertThat(b.get("/oauth2/authorization/irgendwer").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.get("/login/oauth2/code/irgendwer?code=x&state=y").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.get("/login/ott?token=x").statusCode()).as("verschickte Links bleiben erreichbar").isNotEqualTo(302);
    }
}
