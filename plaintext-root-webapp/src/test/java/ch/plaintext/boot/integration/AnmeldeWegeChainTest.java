/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.SystemMailSender;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.repository.SetupConfigRepository;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.List;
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
    @Autowired
    SetupConfigRepository zeilen;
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

    /**
     * Karte 3419: with the language cookie nothing creates a session before the form asks for the CSRF token. By then the
     * response was committed and the page ended without the form.
     */
    @ParameterizedTest
    @ValueSource(strings = {"/login.html?weg=passwort", "/login.xhtml", "/anmelden", "/register", "/password-reset"})
    void spracheGemerktOhneSitzung_seiteIstGanzUndHatDasFormular(String pfad) throws Exception {
        SetupConfig setupConfig = setup.getOrCreate("default");
        setupConfig.setSelfRegistrationEnabled(true);
        setup.save(setupConfig);
        for (String cookie : List.of("plaintext-lang=de", "plaintext-lang=fr", "anderes=1")) {
            HttpResponse<String> r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + pfad)).header("Cookie", cookie).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(r.statusCode()).as(cookie).isEqualTo(200);
            assertThat(r.body().strip()).as(cookie).endsWith("</html>");
            assertThat(r.body()).as(cookie).containsPattern(pfad.equals("/login.xhtml") // the choice of ways, without a form
                    ? "id=\"login-weg-passwort\"" : "name=\"_csrf\"\\s+value=\"[^\"]+\"");
            assertThat(r.headers().allValues("Set-Cookie")).as(cookie).anyMatch(c -> c.startsWith("JSESSIONID="));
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

    /** Karte 3393: an unknown provider in a link is the caller's mistake, not a failure of the instance (Spring answers 500). */
    @Test
    void oidcAn_unbekannterAnbieterIst400() throws Exception {
        assertThat(new Browser().get("/oauth2/authorization/irgendwer").statusCode()).isEqualTo(400);
    }

    @Test
    void oidcAus_anbieterAbgelehnt() throws Exception {
        schalter(true, true, false);
        Browser b = new Browser();
        assertThat(b.get("/oauth2/authorization/irgendwer").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.get("/login/oauth2/code/irgendwer?code=x&state=y").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.get("/login/ott?token=x").statusCode()).as("verschickte Links bleiben erreichbar").isNotEqualTo(302);
    }

    /**
     * Karte 3388 (29.12.2026): registration, password link and the mail are switches of the whole application now. Rows as
     * they stand on instances from before: what was closed stays closed, what one tenant had on is on. Old rows have no
     * value for the e-mail way yet, there the former magic-link switch of the row counts.
     */
    @Test
    void zugangAppweit_altbestand_keinWegGehtAuf() throws Exception {
        try {
            // several tenants, registration and password link off everywhere, the link only in one tenant
            altbestand("default", false, false, false);
            altbestand("zweit", false, false, true);
            altbestand("dritt", false, false, false);
            assertThat(setup.isSelfRegistrationEnabled("dritt")).isFalse();
            assertThat(setup.isPasswordResetLinkEnabled("zweit")).isFalse();
            assertThat(setup.isMagicLinkEnabled("dritt")).as("one tenant had the link on = mail for every tenant").isTrue();
            assertThat(setup.isSessionTrackingEnabled("zweit")).isTrue();
            String seite = new Browser().get("/login.xhtml").body();
            assertThat(seite).contains("id=\"login-weg-email\"").doesNotContain("id=\"register-link\"").doesNotContain("id=\"password-reset-link\"");

            // one tenant, everything off
            zeilen.deleteAll(zeilen.findAll().stream().filter(c -> !"default".equals(c.getMandat())).toList());
            assertThat(setup.isMagicLinkEnabled("default")).isFalse();
            Browser zu = new Browser();
            assertThat(zu.get("/anmelden").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
            assertThat(zu.get("/login.xhtml").body()).doesNotContain("id=\"login-weg-email\"").doesNotContain("id=\"register-link\"");

            // one tenant, registration and link on
            altbestand("default", true, false, true);
            seite = new Browser().get("/login.xhtml").body();
            assertThat(seite).contains("id=\"login-weg-email\"").contains("id=\"register-link\"").doesNotContain("id=\"password-reset-link\"");

            // one tenant, registration and password link on, link off
            altbestand("default", true, true, false);
            assertThat(setup.isMagicLinkEnabled("default")).isFalse();
            seite = new Browser().get("/login.xhtml?weg=passwort").body();
            assertThat(seite).contains("id=\"register-link\"").contains("id=\"password-reset-link\"");
            assertThat(new Browser().get("/login.xhtml").body()).doesNotContain("id=\"login-weg-email\"");

            // a tenant that switched recording off did so on purpose: off for all
            altbestand("zweit", false, false, false);
            zeilen.findByMandat("zweit").ifPresent(c -> { c.setSessionTrackingEnabled(false); zeilen.save(c); });
            assertThat(setup.isSessionTrackingEnabled("default")).isFalse();
        } finally {
            zeilen.deleteAll(zeilen.findAll().stream().filter(c -> !"default".equals(c.getMandat())).toList());
        }
    }

    /** A row as the update finds it: the e-mail way has no value yet, the rest as the tenant had it. */
    private void altbestand(String mandat, boolean registrierung, boolean passwortLink, boolean magicLink) {
        SetupConfig c = setup.getOrCreate(mandat);
        c.setPasswordManagementEnabled(true);
        c.setOidcLoginEnabled(true);
        c.setSystemMailAccountId(1L);
        c.setSelfRegistrationEnabled(registrierung);
        c.setPasswordResetLinkEnabled(passwortLink);
        c.setMagicLinkEnabled(magicLink);
        c.setEmailLoginEnabled(null);
        c.setSessionTrackingEnabled(true);
        setup.save(c);
    }

    /** Karte 3425: emergency access with a password that has to be changed: there is no form for it now, so no detour. */
    @Test
    void notzugang_erzwungenerWechselSperrtNichtAus() throws Exception {
        MyUserEntity root = konto("ROOT");
        root.setMustChangePassword(true);
        users.save(root);
        assertThat(new Browser().passwort(root.getUsername())).as("Weg an: zum Passwort").contains("myuser");
        schalter(false, true, true);
        assertThat(new Browser().passwort(root.getUsername())).doesNotContain("myuser").doesNotContain("error").doesNotContain("login");
        assertThat(users.findByUsername(root.getUsername()).isMustChangePassword()).as("gilt nach dem Einschalten wieder").isTrue();
    }

    /** Karte 3425: with both ways off registration and password link are closed on the server although they are stored as on. */
    @Test
    void unterpunkteOhneWegSindZu() throws Exception {
        try {
            altbestand("default", true, true, false);
            schalter(false, false, true);
            assertThat(setup.isSelfRegistrationEnabled("default")).isFalse();
            assertThat(setup.isPasswordResetLinkEnabled("default")).isFalse();
            assertThat(new Browser().get("/login.xhtml").body()).doesNotContain("id=\"register-link\"").doesNotContain("id=\"password-reset-link\"");
            assertThat(new Browser().get("/password-reset/confirm?token=x").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);

            schalter(true, false, true);
            String seite = new Browser().get("/login.xhtml").body();
            assertThat(seite).as("gespeichert, gilt wieder").contains("id=\"register-link\"").contains("id=\"password-reset-link\"");
        } finally {
            altbestand("default", false, false, false);
        }
    }
}
