/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.service.MyUserDetailsService;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.repository.OidcConfigRepository;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeRahmen;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungProperties;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Karte 3156: sign-in by e-mail code through the real filter chain, mails caught. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.login.art=email-code",
        "plaintext.email-anmeldung.anbieter=google,microsoft", "plaintext.baseurl=http://eigene.example",
        "plaintext.rate-limit.login.max-requests=1000", "plaintext.selfservice.default-mandat=default",
        "PLAINTEXT_COOKIE_SECURE=false"}) // the Java client sends no secure cookie over http
@ActiveProfiles("test")
class EmailAnmeldungIT {

    private record Mail(String an, String betreff, String text) {
        String code() {
            return finde("([0-9]{3} [0-9]{3})</p>");
        }

        String token() {
            return finde("/anmelden/link\\?token=([A-Za-z0-9_-]+)");
        }

        private String finde(String muster) {
            Matcher m = Pattern.compile(muster).matcher(text);
            assertThat(m.find()).as(muster + " in " + text).isTrue();
            return m.group(1);
        }
    }

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "emailanmeldungit");
    }

    @LocalServerPort
    int port;
    @Autowired
    SetupConfigService setup;
    @Autowired
    MyUserRepository users;
    @Autowired
    EmailAnmeldungService service;
    @Autowired
    OidcConfigRepository oidc;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EmailAnmeldungProperties anmeldung;
    @Value("${server.servlet.session.timeout}")
    Duration sitzungsdauer;
    @MockitoBean
    SystemMailSender sender;
    @MockitoBean
    AnmeldeRahmen rahmen;

    private final BlockingQueue<Mail> post = new LinkedBlockingQueue<>();

    @BeforeEach
    void vorbereiten() {
        jdbc.update("DELETE FROM EMAIL_ANMELDUNG");
        schalter(true, true);
        when(sender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean())).thenAnswer(a -> {
            post.add(new Mail(a.getArgument(1), a.getArgument(2), a.getArgument(3)));
            return true;
        });
        when(rahmen.anbieter()).thenReturn(new AnmeldeRahmen.Anbieter("Studio <Muster>", "Musterweg 1", "000 000 00 00"));
        when(rahmen.vorhaben()).thenReturn(Optional.of(
                new AnmeldeRahmen.Vorhaben("Schneiden & Föhnen", List.of("Freitag, 14.30 Uhr"), "/myuser.html?wahl=7")));
    }

    private void schalter(boolean registrierung, boolean link) {
        SetupConfig c = setup.getOrCreate("default");
        c.setSelfRegistrationEnabled(registrierung);
        c.setEmailLoginEnabled(link); // Karte 3388: the one switch «E-Mail-Adresse»
        c.setSystemMailAccountId(1L);
        setup.save(c);
    }

    private MyUserEntity konto(String email) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername(email);
        u.setPassword(passwordEncoder.encode("ein-altes-passwort"));
        u.addRole("user");
        u.addRole("PROPERTY_MANDAT_default");
        return users.save(u);
    }

    /** One browser: its own cookies, redirects are not followed. */
    private final class Browser {
        private final CookieManager cookies = new CookieManager();
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        private String csrf;

        HttpResponse<String> get(String pfad) {
            return senden(HttpRequest.newBuilder(uri(pfad)).header("Accept-Language", "de").GET());
        }

        HttpResponse<String> post(String pfad, Map<String, String> felder) {
            String koerper = felder.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                    .collect(Collectors.joining("&")) + "&_csrf=" + csrf;
            return senden(HttpRequest.newBuilder(uri(pfad)).header("Accept-Language", "de")
                    .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(koerper)));
        }

        /** As after the timeout or a restart: the server does not know the session of the open page any more. */
        void sitzungVerlieren() {
            cookies.getCookieStore().removeAll();
        }

        /** The form of the open page as a browser sends it. */
        HttpResponse<String> formular(String pfad) {
            return senden(HttpRequest.newBuilder(uri(pfad)).header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                    .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("_csrf=" + csrf)));
        }

        /** Address entered, mail awaited. */
        Mail anfordern(String email) throws InterruptedException {
            get("/anmelden");
            HttpResponse<String> r = post("/anmelden", Map.of("email", email));
            assertThat(r.statusCode()).isEqualTo(303);
            assertThat(ziel(r)).isEqualTo("/anmelden/code");
            get("/anmelden/code");
            Mail m = post.poll(5, TimeUnit.SECONDS);
            while (m != null && !m.an().equals(email)) { // left over from another test, sent in the background
                m = post.poll(5, TimeUnit.SECONDS);
            }
            assertThat(m).as("Mail an " + email).isNotNull();
            return m;
        }

        boolean angemeldet() {
            return get("/myuser.html").statusCode() == 200;
        }

        private URI uri(String pfad) {
            return URI.create("http://localhost:" + port + pfad);
        }

        private HttpResponse<String> senden(HttpRequest.Builder b) {
            try {
                HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                Matcher m = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(r.body());
                csrf = m.find() ? m.group(1) : csrf;
                return r;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static String ziel(HttpResponse<String> r) {
        return r.headers().firstValue("Location").orElse("").replaceFirst("^http://[^/]+", "");
    }

    @Test
    void neueAdresseMitCode_legtKontoAnUndKehrtZurAuswahlZurueck() throws Exception {
        Browser b = new Browser();
        Mail mail = b.anfordern("neu@example.com");
        assertThat(mail.betreff()).isEqualTo("Ihre Anmeldung bei Studio <Muster>").doesNotContain(mail.code());
        assertThat(mail.text()).contains("Studio &lt;Muster&gt;", "Schneiden &amp; F", "http://eigene.example/anmelden/link").doesNotContain("{");
        assertThat(users.findByUsername("neu@example.com")).as("noch kein Konto vor dem Beweis").isNull();

        HttpResponse<String> r = b.post("/anmelden/code", Map.of("code", mail.code()));

        assertThat(ziel(r)).isEqualTo("/myuser.html?wahl=7");
        assertThat(b.angemeldet()).isTrue();
        assertThat(users.findByUsername("neu@example.com").getMandat()).isEqualTo("default");
        assertThat(jdbc.queryForObject("SELECT CODE_HASH || LINK_HASH || VORGANG_HASH FROM EMAIL_ANMELDUNG", String.class))
                .doesNotContain(mail.token()).hasSize(192);
    }

    @Test
    void linkImAnderenBrowser_erstDerKlickMeldetAnUndNurEinmal() throws Exception {
        konto("bekannt@example.com");
        Mail mail = new Browser().anfordern("bekannt@example.com");
        String pfad = "/anmelden/link?token=" + mail.token();
        when(rahmen.vorhaben()).thenReturn(Optional.empty()); // the other browser has no choice in its session
        new Browser().get(pfad); // a scanner opens the link first
        Browser anderer = new Browser();
        assertThat(anderer.get(pfad).body()).contains("bekannt@example.com", "Schneiden &amp; ");
        assertThat(anderer.angemeldet()).isFalse();

        assertThat(ziel(anderer.post("/anmelden/link", Map.of("token", mail.token())))).isEqualTo("/myuser.html?wahl=7");

        assertThat(anderer.angemeldet()).isTrue();
        Browser dritter = new Browser();
        assertThat(dritter.get(pfad).statusCode()).isEqualTo(410);
        dritter.post("/anmelden/link", Map.of("token", mail.token()));
        assertThat(dritter.angemeldet()).isFalse();
    }

    /** Karte 3243: locked after the mail left; a new request gets the same page but no mail. */
    @Test
    void gesperrtesKonto_wederCodeNochLinkNochNeueMail() throws Exception {
        MyUserEntity konto = konto("gesperrt@example.com");
        Browser b = new Browser();
        Mail mail = b.anfordern("gesperrt@example.com");
        jdbc.update("UPDATE my_user_entity SET gesperrt = TRUE WHERE id = ?", konto.getId());

        b.post("/anmelden/code", Map.of("code", mail.code()));
        assertThat(b.angemeldet()).isFalse();
        Browser anderer = new Browser();
        anderer.get("/anmelden");
        anderer.post("/anmelden/link", Map.of("token", mail.token()));
        assertThat(anderer.angemeldet()).isFalse();

        Browser neu = new Browser();
        neu.get("/anmelden");
        assertThat(ziel(neu.post("/anmelden", Map.of("email", "gesperrt@example.com")))).isEqualTo("/anmelden/code");
        assertThat(post.poll(2, TimeUnit.SECONDS)).isNull();
    }

    /** Karte 3425: «OpenID only» set after the mail left; in or out by the one rule, and never the advice to try again. */
    @Test
    void nurOpenIdNachDemVersand_gleicheRegelUndKeinRatZumWiederholen() throws Exception {
        MyUserEntity konto = konto("nuropenid@example.com");
        Browser b = new Browser();
        Mail mail = b.anfordern("nuropenid@example.com");
        jdbc.update("UPDATE my_user_entity SET passwordless = TRUE WHERE id = ?", konto.getId());
        boolean darf = MyUserDetailsService.darf(users.findByUsername("nuropenid@example.com"), Weg.EMAIL);

        HttpResponse<String> r = b.post("/anmelden/code", Map.of("code", mail.code()));

        assertThat(b.angemeldet()).isEqualTo(darf);
        if (!darf) {
            assertThat(r.statusCode()).isEqualTo(403);
            assertThat(r.body()).contains("Dieses Konto kann sich nicht per E-Mail anmelden").doesNotContain("in ein paar Minuten");
        }
    }

    @Test
    void codeGiltNurImBrowserDerIhnAngefordertHat() throws Exception {
        Mail mail = new Browser().anfordern("fremd@example.com");
        Browser anderer = new Browser();
        anderer.get("/anmelden");
        assertThat(ziel(anderer.post("/anmelden/code", Map.of("code", mail.code())))).isEqualTo("/anmelden?pt-abgelaufen=1");
        assertThat(anderer.angemeldet()).isFalse();
    }

    @Test
    void fuenfFalscheCodes_sperrenAuchDenRichtigen() throws Exception {
        Browser b = new Browser();
        Mail mail = b.anfordern("raten@example.com");
        String falsch = mail.code().equals("111 111") ? "222222" : "111111";
        assertThat(b.post("/anmelden/code", Map.of("code", falsch)).body()).contains("Verbleibende Versuche: 4");
        for (int i = 0; i < 4; i++) {
            b.post("/anmelden/code", Map.of("code", falsch));
        }
        assertThat(b.post("/anmelden/code", Map.of("code", mail.code())).body()).contains("Neuer Code nötig");
        assertThat(b.angemeldet()).isFalse();
    }

    @Test
    void neuerCodeMachtDenAltenWertlos() throws Exception {
        Browser b = new Browser();
        Mail alt = b.anfordern("zweimal@example.com");
        assertThat(ziel(b.post("/anmelden/nochmals", Map.of()))).isEqualTo("/anmelden/code?neu=1");
        Mail neu = post.poll(5, TimeUnit.SECONDS);
        assertThat(new Browser().get("/anmelden/link?token=" + alt.token()).statusCode()).isEqualTo(410);
        assertThat(ziel(b.post("/anmelden/code", Map.of("code", neu.code())))).isEqualTo("/myuser.html?wahl=7");
    }

    @Test
    void abgelaufen_bietetNeuenCode() throws Exception {
        Browser b = new Browser();
        Mail mail = b.anfordern("spaet@example.com");
        jdbc.update("UPDATE EMAIL_ANMELDUNG SET EXPIRES_AT = ISSUED_AT");
        HttpResponse<String> r = b.post("/anmelden/code", Map.of("code", mail.code()));
        assertThat(r.statusCode()).isEqualTo(410);
        assertThat(r.body()).contains("Der Code ist abgelaufen", "Neuen Code senden");
    }

    @Test
    void gleicheAntwortFuerJedeAdresse_auchWennNurBekannteEineMailBekommen() throws Exception {
        konto("kundin@example.com");
        schalter(false, true); // registration closed, as on an instance not yet opened
        Browser bekannt = new Browser();
        Browser unbekannt = new Browser();
        bekannt.anfordern("kundin@example.com");
        unbekannt.get("/anmelden");
        HttpResponse<String> r = unbekannt.post("/anmelden", Map.of("email", "niemand@example.com"));
        assertThat(r.statusCode()).isEqualTo(303);
        assertThat(ziel(r)).isEqualTo("/anmelden/code");
        assertThat(ohneGeheimnis(unbekannt.get("/anmelden/code").body()).replace("niemand@", "X@"))
                .isEqualTo(ohneGeheimnis(bekannt.get("/anmelden/code").body()).replace("kundin@", "X@"));
        assertThat(ohneGeheimnis(unbekannt.post("/anmelden/code", Map.of("code", "1")).body()).replace("niemand@", "X@"))
                .isEqualTo(ohneGeheimnis(bekannt.post("/anmelden/code", Map.of("code", "1")).body()).replace("kundin@", "X@"));
        assertThat(post.poll(500, TimeUnit.MILLISECONDS)).as("keine Mail an Unbekannte").isNull();
        // the limit per address must not differ either
        for (String email : List.of("kundin@example.com", "niemand@example.com")) {
            Browser b = new Browser();
            b.get("/anmelden");
            for (int i = 0; i < 4; i++) {
                assertThat(b.post("/anmelden", Map.of("email", email)).statusCode()).as(email).isEqualTo(303);
            }
            assertThat(b.post("/anmelden", Map.of("email", email)).statusCode()).as(email).isEqualTo(429);
        }
        assertThat(users.findByUsername("niemand@example.com")).isNull();
    }

    @Test
    void zwanzigMailsAmTag_dannErstMorgenWieder_auchNachDemAufraeumen() {
        konto("vielfach@example.com");
        for (String email : List.of("vielfach@example.com", "unbekannt@example.com")) {
            jdbc.update("INSERT INTO EMAIL_ANMELDUNG (VORGANG_HASH, CODE_HASH, LINK_HASH, EMAIL, ISSUED_AT, EXPIRES_AT, VERSUCHE) "
                    + "SELECT md5(? || 'v' || i), md5(? || 'c' || i), md5(? || 'l' || i), ?, now() - interval '12 hours', now() - interval '12 hours', 0 "
                    + "FROM generate_series(1, 20) i", email, email, email, email);
            service.aufraeumen();
            Browser b = new Browser();
            b.get("/anmelden");
            HttpResponse<String> r = b.post("/anmelden", Map.of("email", email));
            assertThat(r.statusCode()).as(email).isEqualTo(429);
            assertThat(r.body()).contains("Heute senden wir keine weiteren Codes");
            jdbc.update("UPDATE EMAIL_ANMELDUNG SET ISSUED_AT = ISSUED_AT - interval '20 hours', EXPIRES_AT = EXPIRES_AT - interval '20 hours'");
            assertThat(b.post("/anmelden", Map.of("email", email)).statusCode()).as(email).isEqualTo(303);
            service.aufraeumen();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM EMAIL_ANMELDUNG WHERE EMAIL = ?", Integer.class, email)).isEqualTo(1);
        }
    }

    private static String ohneGeheimnis(String html) {
        return html.replaceAll("name=\"_csrf\" value=\"[^\"]+\"", "");
    }

    @Test
    void ohneMailversand_sagtEsJedem() {
        SetupConfig c = setup.getOrCreate("default");
        c.setSystemMailAccountId(null);
        setup.save(c);
        Browser b = new Browser();
        b.get("/anmelden");
        HttpResponse<String> r = b.post("/anmelden", Map.of("email", "irgendwer@example.com"));
        assertThat(r.statusCode()).isEqualTo(503);
        assertThat(r.body()).contains("Wir können gerade keine E-Mail senden", "tel:0000000000");
    }

    @Test
    void loginAdresseFuehrtHin_undPasswortBleibtMoeglich() {
        konto("studio");
        Browser b = new Browser();
        assertThat(ziel(b.get("/login.html"))).isEqualTo("/anmelden");
        assertThat(ziel(b.get("/login.html?logout"))).isEqualTo("/anmelden?abgemeldet=1");
        assertThat(b.get("/login.html?modus=lokal").statusCode()).isEqualTo(200);
        b.get("/anmelden/passwort");
        assertThat(ziel(b.get(ziel(b.post("/login", Map.of("username", "studio", "password", "falsch"))))))
                .isEqualTo("/anmelden/passwort?fehler=1");
        b.get("/anmelden/passwort?fehler=1");
        assertThat(ziel(b.post("/login", Map.of("username", "studio", "password", "ein-altes-passwort")))).isEqualTo("/myuser.html?wahl=7");
        assertThat(b.angemeldet()).isTrue();
    }

    @Test
    void bekanntesGeraet_adresseIstAusgefuellt_undLaesstSichVergessen() throws Exception {
        Browser b = new Browser();
        Mail mail = b.anfordern("wieder@example.com");
        String gesetzt = b.post("/anmelden/code", Map.of("code", mail.code())).headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("plaintext-anmeldung-email=")).findFirst().orElseThrow();
        assertThat(gesetzt).contains("Path=/anmelden;", "HttpOnly", "Secure", "SameSite=Lax").doesNotContain("wieder@");

        String cookie = gesetzt.substring(0, gesetzt.indexOf(';'));
        HttpResponse<String> seite = mitCookie(cookie);
        assertThat(seite.body()).contains("value=\"wieder@example.com\"", "Andere E-Mail verwenden");
        assertThat(mitCookie("plaintext-anmeldung-email=kein~base64").body()).contains("value=\"\"").doesNotContain("Andere E-Mail");
        String html = java.util.Base64.getUrlEncoder().encodeToString("\"><script>x</script>".getBytes(StandardCharsets.UTF_8));
        assertThat(mitCookie("plaintext-anmeldung-email=" + html).body()).doesNotContain("<script>x");

        Browser neu = new Browser();
        neu.anfordern("vertippt@example.com");
        assertThat(neu.get("/anmelden").body()).contains("value=\"vertippt@example.com\"");
        HttpResponse<String> weg = neu.post("/anmelden/andere", Map.of());
        assertThat(ziel(weg)).isEqualTo("/anmelden");
        assertThat(weg.headers().allValues("Set-Cookie")).anyMatch(c -> c.startsWith("plaintext-anmeldung-email=;") && c.contains("Max-Age=0"));
        assertThat(neu.get("/anmelden").body()).contains("value=\"\"");
    }

    /** The Java client sends no secure cookie over http, therefore by hand. */
    private HttpResponse<String> mitCookie(String cookie) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/anmelden"))
                .header("Accept-Language", "de").header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void anbieterErscheinenErstMitAktiverKonfiguration_undEinFehlerFuehrtZurueck() {
        Browser b = new Browser();
        assertThat(b.get("/anmelden").body()).doesNotContain("Weiter mit");
        OidcConfig c = new OidcConfig();
        c.setName("coiffeur");
        c.setIssuerUrl("http://localhost:1/realms/x");
        c.setClientId("x");
        c.setEnabled(true);
        c = oidc.save(c);
        try {
            assertThat(b.get("/anmelden").body()).contains("Weiter mit Google", "Weiter mit Microsoft",
                    "href=\"/oauth2/authorization/coiffeur?idp=google&amp;lang=de\"");
        } finally {
            oidc.delete(c);
        }
        assertThat(ziel(b.get("/login.html?error=oidc"))).isEqualTo("/anmelden?anbieter=fehler");
        assertThat(b.get("/anmelden?anbieter=fehler").body()).contains("role=\"alert\"", "hat nicht geklappt");
    }

    /** Karte 3236: the page was open longer than the session lived; a browser asks for text/html. */
    @Test
    void sitzungAbgelaufen_fuehrtMitHinweisZurAnmeldungStattZu403() throws Exception {
        for (String pfad : List.of("/anmelden/nochmals", "/anmelden/code", "/anmelden", "/login")) {
            Browser b = new Browser();
            b.anfordern("abgelaufen@example.com");
            jdbc.update("DELETE FROM EMAIL_ANMELDUNG"); // the limit of mails per address is not the subject here
            b.sitzungVerlieren();
            HttpResponse<String> r = b.formular(pfad);
            assertThat(r.statusCode()).as(pfad).isEqualTo(303);
            assertThat(ziel(r)).as(pfad).isEqualTo("/login.html?pt-abgelaufen=1");
            assertThat(ziel(b.get(ziel(r)))).isEqualTo("/anmelden?pt-abgelaufen=1");
            assertThat(b.get("/anmelden?pt-abgelaufen=1").body()).contains("role=\"alert\"", "zu lange offen", "name=\"_csrf\"");
        }
        assertThat(post.poll(500, TimeUnit.MILLISECONDS)).as("die abgewiesene Anfrage wird nicht wiederholt").isNull();
    }

    @Test
    void ohneBrowserBleibtDieAbweisung403() {
        Browser b = new Browser();
        b.get("/anmelden");
        b.sitzungVerlieren();
        assertThat(b.post("/anmelden/nochmals", Map.of()).statusCode()).isEqualTo(403);
    }

    @Test
    void codeseiteOhneSitzung_sagtWarumDieAnmeldungVonVorneBeginnt() {
        assertThat(ziel(new Browser().get("/anmelden/code?neu=1"))).isEqualTo("/anmelden?pt-abgelaufen=1");
    }

    @Test
    void dieSitzungLebtMindestensSoLangeWieDerCode() {
        assertThat(sitzungsdauer).isGreaterThanOrEqualTo(anmeldung.getGueltig());
    }

    @Test
    void eingabeWirdNieAlsHtmlAusgegeben() {
        Browser b = new Browser();
        b.get("/anmelden");
        assertThat(b.post("/anmelden", Map.of("email", "\"><script>x</script>")).body()).doesNotContain("<script>x").contains("nicht vollständig");
    }
}
