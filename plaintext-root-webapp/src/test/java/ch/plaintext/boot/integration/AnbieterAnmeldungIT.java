/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.anmeldung.AnmeldeRahmen;
import ch.plaintext.SystemMailSender;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.repository.OidcConfigRepository;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Karte 3156: «Weiter mit Google» through the real filter chain, a small server plays Keycloak. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.login.art=email-code", "plaintext.email-anmeldung.anbieter=google",
        "plaintext.baseurl=http://eigene.example", "plaintext.rate-limit.login.max-requests=1000",
        "plaintext.selfservice.default-mandat=default", "plaintext.selfservice.standard-rollen=terminbuchung", "PLAINTEXT_COOKIE_SECURE=false"})
@ActiveProfiles("test")
class AnbieterAnmeldungIT {

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "anbieteranmeldungit");
    }

    @LocalServerPort
    int port;
    @Autowired
    SetupConfigService setup;
    @Autowired
    MyUserRepository users;
    @Autowired
    OidcConfigRepository oidc;
    @MockitoBean
    SystemMailSender sender;
    @MockitoBean
    AnmeldeRahmen rahmen;

    private final BlockingQueue<String> post = new LinkedBlockingQueue<>();
    private HttpServer keycloak;
    private RSAKey schluessel;
    private OidcConfig config;
    private volatile JWTClaimsSet.Builder ausweis;

    @BeforeEach
    void vorbereiten() throws Exception {
        SetupConfig c = setup.getOrCreate("default");
        c.setSelfRegistrationEnabled(true);
        c.setEmailLoginEnabled(true); // Karte 3388: the one switch «E-Mail-Adresse»
        c.setSystemMailAccountId(1L);
        setup.save(c);
        when(sender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean())).thenAnswer(a -> post.add(a.getArgument(3)));
        when(rahmen.anbieter()).thenReturn(new AnmeldeRahmen.Anbieter("Studio Muster", null, null));
        when(rahmen.vorhaben()).thenReturn(Optional.of(new AnmeldeRahmen.Vorhaben("Schneiden", List.of("Freitag"), "/myuser.html?wahl=7")));

        schluessel = new RSAKeyGenerator(2048).keyID("k").generate();
        keycloak = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        String aussteller = "http://localhost:" + keycloak.getAddress().getPort();
        keycloak.createContext("/protocol/openid-connect/certs", x -> antwort(x, new JWKSet(schluessel.toPublicJWK()).toString()));
        keycloak.createContext("/protocol/openid-connect/token", x -> antwort(x, "{\"access_token\":\"a\",\"token_type\":\"Bearer\",\"expires_in\":60,"
                + "\"id_token\":\"" + unterschrieben(aussteller) + "\"}"));
        keycloak.createContext("/protocol/openid-connect/userinfo", x -> antwort(x, "{\"sub\":\"" + ausweis.build().getSubject()
                + "\",\"preferred_username\":\"x\"}"));
        keycloak.start();
        config = new OidcConfig();
        config.setName("coiffeur");
        config.setEnabled(true);
        config.setIssuerUrl(aussteller);
        config.setClientId("plaintext-coiffeur");
        config.setAutoCreateUsers(true);
        config.setDefaultRoles("user,terminbuchung");
        config = oidc.save(config);
    }

    @AfterEach
    void aufraeumen() {
        oidc.delete(config);
        keycloak.stop(0);
    }

    private static void antwort(HttpExchange x, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(200, b.length);
        x.getResponseBody().write(b);
        x.close();
    }

    private String unterschrieben(String aussteller) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k").build(), ausweis.issuer(aussteller)
                    .audience("plaintext-coiffeur").issueTime(new Date()).expirationTime(new Date(System.currentTimeMillis() + 60_000)).build());
            jwt.sign(new RSASSASigner(schluessel));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private final class Browser {
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        private String csrf;

        HttpResponse<String> get(String pfad) throws Exception {
            return senden(HttpRequest.newBuilder(URI.create("http://localhost:" + port + pfad)).GET());
        }

        HttpResponse<String> post(String pfad, String feld, String wert) throws Exception {
            return senden(HttpRequest.newBuilder(URI.create("http://localhost:" + port + pfad)).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(feld + "=" + URLEncoder.encode(wert, StandardCharsets.UTF_8) + "&_csrf=" + csrf)));
        }

        private HttpResponse<String> senden(HttpRequest.Builder b) throws Exception {
            HttpResponse<String> r = http.send(b.header("Accept-Language", "de").build(), HttpResponse.BodyHandlers.ofString());
            Matcher m = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(r.body());
            csrf = m.find() ? m.group(1) : csrf;
            return r;
        }

        /** «Weiter mit Google», the provider answers with this identity; returns where the browser ends up. */
        String weiterMitGoogle(String sub, String email, Boolean bestaetigt) throws Exception {
            String hin = get("/oauth2/authorization/coiffeur?idp=google").headers().firstValue("Location").orElseThrow();
            assertThat(hin).contains("kc_idp_hint=google", "code_challenge_method=S256");
            ausweis = new JWTClaimsSet.Builder().subject(sub).claim("preferred_username", "x").claim("email", email)
                    .claim("email_verified", bestaetigt).claim("nonce", parameter(hin, "nonce"));
            String ziel = ziel(get("/login/oauth2/code/coiffeur?code=c&state=" + URLEncoder.encode(parameter(hin, "state"), StandardCharsets.UTF_8)));
            return ziel.startsWith("/login.html") ? ziel(get(ziel)) : ziel;
        }

        String mitCode(String email) throws Exception {
            String code = mail(email, "([0-9]{3} [0-9]{3})</p>");
            get("/anmelden/code");
            return ziel(post("/anmelden/code", "code", code));
        }

        /** Asks for the mail in this browser; returns what the pattern finds in it. */
        String mail(String email, String muster) throws Exception {
            AnbieterAnmeldungIT.this.post.clear();
            get("/anmelden");
            post("/anmelden", "email", email);
            Matcher m = Pattern.compile(muster).matcher(AnbieterAnmeldungIT.this.post.poll(5, TimeUnit.SECONDS));
            assertThat(m.find()).isTrue();
            return m.group(1);
        }

        boolean angemeldet() throws Exception {
            return get("/myuser.html").statusCode() == 200;
        }
    }

    private static String parameter(String url, String name) {
        Matcher m = Pattern.compile("[?&]" + name + "=([^&]+)").matcher(url);
        assertThat(m.find()).as(name).isTrue();
        return URLDecoder.decode(m.group(1), StandardCharsets.UTF_8);
    }

    private static String ziel(HttpResponse<String> r) {
        return r.headers().firstValue("Location").orElse("").replaceFirst("^http://[^/]+", "");
    }

    private void konto(String email) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername(email);
        u.setPassword("");
        u.addRole("user");
        u.addRole("PROPERTY_MANDAT_default");
        users.save(u);
    }

    @Test
    void neueKundin_kontoMitDenRollenDerInstanz_undZurueckZurAuswahl() throws Exception {
        Browser b = new Browser();
        assertThat(b.weiterMitGoogle("sub-neu", "neu@example.com", true)).isEqualTo("/anmelden?anbieter=fehler");
        assertThat(b.get("/anmelden?anbieter=fehler").body()).contains("einmal mit einem Code", "value=\"neu@example.com\"");
        assertThat(b.angemeldet()).isFalse();
        assertThat(users.findByUsername("neu@example.com")).isNull();

        assertThat(b.mitCode("neu@example.com")).isEqualTo("/myuser.html?wahl=7");
        assertThat(users.findByUsername("neu@example.com").getOidcSubject()).isEqualTo("sub-neu");
        assertThat(users.findByUsername("neu@example.com").getRoles()).containsExactlyInAnyOrder("user", "terminbuchung", "PROPERTY_MANDAT_default");
        Browser spaeter = new Browser();
        assertThat(spaeter.weiterMitGoogle("sub-neu", "neu@example.com", true)).isEqualTo("/myuser.html?wahl=7");
        assertThat(spaeter.angemeldet()).isTrue();
    }

    /** The code counts in the browser of the provider sign-in only, whatever happens in any other one. */
    @Test
    void neueAdresse_mailInAnderemBrowserEingeloest_verknuepftNichts() throws Exception {
        String email = "frei@example.com";
        Browser erster = new Browser();
        assertThat(erster.weiterMitGoogle("sub-a", email, true)).isEqualTo("/anmelden?anbieter=fehler");
        String token = erster.mail(email, "/anmelden/link\\?token=([A-Za-z0-9_-]+)");
        assertThat(users.findByUsername(email)).isNull();

        Browser anderer = new Browser();
        anderer.get("/anmelden/link?token=" + token);
        anderer.post("/anmelden/link", "token", token);
        assertThat(anderer.angemeldet()).isTrue();
        assertThat(users.findByUsername(email).getOidcSubject()).isNull();
        assertThat(erster.angemeldet()).isFalse();

        assertThat(erster.weiterMitGoogle("sub-a", email, true)).isEqualTo("/anmelden?anbieter=fehler");
        assertThat(new Browser().mitCode(email)).isEqualTo("/myuser.html?wahl=7");
        assertThat(erster.angemeldet()).isFalse();
        assertThat(users.findByUsername(email).getOidcSubject()).isNull();

        Browser eigener = new Browser();
        eigener.weiterMitGoogle("sub-b", email, true);
        eigener.mitCode(email);
        assertThat(users.findByUsername(email).getOidcSubject()).isEqualTo("sub-b");
        assertThat(erster.weiterMitGoogle("sub-a", email, true)).isEqualTo("/anmelden?anbieter=fehler");
        assertThat(erster.angemeldet()).isFalse();
    }

    /** The provider does not vouch for the address: our code is the proof anyway, the same way as always, and the only mail. */
    @Test
    void unbestaetigteAdresse_verlangtUnserenCode_kontoErstDanach() throws Exception {
        for (Boolean bestaetigt : new Boolean[]{false, null}) {
            Browser b = new Browser();
            assertThat(b.weiterMitGoogle("sub-u", "unbestaetigt@example.com", bestaetigt)).isEqualTo("/anmelden?anbieter=fehler");
            assertThat(b.get("/anmelden?anbieter=fehler").body()).contains("einmal mit einem Code", "value=\"unbestaetigt@example.com\"");
            assertThat(b.angemeldet()).isFalse();
        }
        assertThat(users.findByUsername("unbestaetigt@example.com")).isNull();

        Browser b = new Browser();
        b.weiterMitGoogle("sub-u", "unbestaetigt@example.com", false);
        assertThat(b.mitCode("unbestaetigt@example.com")).isEqualTo("/myuser.html?wahl=7");
        assertThat(users.findByUsername("unbestaetigt@example.com").getOidcSubject()).isEqualTo("sub-u");
        assertThat(post).isEmpty();
        assertThat(new Browser().weiterMitGoogle("sub-u", "unbestaetigt@example.com", false)).isEqualTo("/myuser.html?wahl=7");

        konto("bekannt@example.com");
        Browser k = new Browser();
        assertThat(k.weiterMitGoogle("sub-k", "bekannt@example.com", false)).isEqualTo("/anmelden?anbieter=fehler");
        assertThat(k.get("/anmelden?anbieter=fehler").body()).contains("einmal mit einem Code");
        assertThat(users.findByUsername("bekannt@example.com").getOidcSubject()).isNull();
        assertThat(k.mitCode("bekannt@example.com")).isEqualTo("/myuser.html?wahl=7");
        assertThat(users.findByUsername("bekannt@example.com").getOidcSubject()).isEqualTo("sub-k");
    }

    @Test
    void bestehendesKonto_wirdErstNachUnseremCodeImSelbenBrowserVerknuepft() throws Exception {
        konto("kundin@example.com");
        Browser fremder = new Browser();
        assertThat(fremder.weiterMitGoogle("sub-fremd", "kundin@example.com", true)).isEqualTo("/anmelden?anbieter=fehler");
        assertThat(fremder.angemeldet()).isFalse();

        // the owner signs in with a code in her own browser: that must not complete the link of the stranger
        Browser kundin = new Browser();
        assertThat(kundin.mitCode("kundin@example.com")).isEqualTo("/myuser.html?wahl=7");
        assertThat(users.findByUsername("kundin@example.com").getOidcSubject()).isNull();
        assertThat(fremder.weiterMitGoogle("sub-fremd", "kundin@example.com", true)).isEqualTo("/anmelden?anbieter=fehler");
        assertThat(fremder.angemeldet()).isFalse();

        // a code for another address links nothing either
        Browser andere = new Browser();
        andere.weiterMitGoogle("sub-andere", "kundin@example.com", true);
        andere.mitCode("andere@example.com");
        assertThat(users.findByUsername("kundin@example.com").getOidcSubject()).isNull();
        assertThat(users.findByUsername("andere@example.com").getOidcSubject()).isNull();

        Browser b = new Browser();
        b.weiterMitGoogle("sub-kundin", "kundin@example.com", true);
        assertThat(b.get("/anmelden?anbieter=fehler").body()).contains("einmal mit einem Code", "value=\"kundin@example.com\"");
        assertThat(b.mitCode("kundin@example.com")).isEqualTo("/myuser.html?wahl=7");
        assertThat(users.findByUsername("kundin@example.com").getOidcSubject()).isEqualTo("sub-kundin");
        Browser spaeter = new Browser();
        assertThat(spaeter.weiterMitGoogle("sub-kundin", "kundin@example.com", true)).isEqualTo("/myuser.html?wahl=7");
        assertThat(spaeter.angemeldet()).isTrue();
    }
}
