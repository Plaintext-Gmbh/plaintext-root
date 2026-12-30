/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.SystemMailSender;
import ch.plaintext.boot.plugins.security.PasskeyKonten;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.totp.TotpService;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.webauthn4j.data.AttestationConveyancePreference;
import com.webauthn4j.data.AuthenticatorAssertionResponse;
import com.webauthn4j.data.AuthenticatorAttestationResponse;
import com.webauthn4j.data.AuthenticatorSelectionCriteria;
import com.webauthn4j.data.PublicKeyCredential;
import com.webauthn4j.data.PublicKeyCredentialCreationOptions;
import com.webauthn4j.data.PublicKeyCredentialParameters;
import com.webauthn4j.data.PublicKeyCredentialRequestOptions;
import com.webauthn4j.data.PublicKeyCredentialRpEntity;
import com.webauthn4j.data.PublicKeyCredentialType;
import com.webauthn4j.data.PublicKeyCredentialUserEntity;
import com.webauthn4j.data.ResidentKeyRequirement;
import com.webauthn4j.data.UserVerificationRequirement;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.test.authenticator.webauthn.NoneAttestationAuthenticator;
import com.webauthn4j.test.authenticator.webauthn.WebAuthnAuthenticatorAdaptor;
import com.webauthn4j.test.client.ClientPlatform;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 3388 (Teil 2): passkeys through the real chain with the webauthn4j emulator as the browser's authenticator.
 * Proves: a passkey with user verification signs in without a second factor while the password still asks for it,
 * an assertion without user verification is refused, the way can be switched off (server and page), the emergency
 * access of part 1 stays, the remembered view appears only with the cookie, and passkeys die with the account.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "plaintext.rate-limit.login.max-requests=1000", "plaintext.login.notzugang=true",
        "plaintext.security.totp.enabled=true", "plaintext.login.passkey.adresse=http://localhost",
        "PLAINTEXT_COOKIE_SECURE=false"}) // the Java client sends no secure cookie over http
@ActiveProfiles("test")
@Timeout(120)
class PasskeyChainTest {

    private static final String PASSWORT = "ein-test-passwort";
    private static final String ABGELEHNT = "/login.html?error=weg";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "passkeychaintest");
    }

    @LocalServerPort
    int port;
    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired
    ch.plaintext.boot.plugins.security.PasskeyAdresse adresse;
    @Autowired
    MyUserRepository users;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    SetupConfigService setup;
    @Autowired
    UserCredentialRepository passkeys;
    @Autowired
    PasskeyKonten passkeyKonten;
    @Autowired
    TotpService totpService;
    @MockitoBean
    SystemMailSender sender;

    @BeforeEach
    void alleWegeAn() {
        schalter(true, true);
    }

    private void schalter(boolean passwort, boolean passkey) {
        SetupConfig c = setup.getOrCreate("default");
        c.setPasswordManagementEnabled(passwort);
        c.setEmailLoginEnabled(true);
        c.setOidcLoginEnabled(true);
        c.setPasskeyLoginEnabled(passkey);
        c.setSystemMailAccountId(1L);
        setup.save(c);
    }

    private MyUserEntity konto(String rolle) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername("passkey-" + rolle + "-" + System.nanoTime() + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORT));
        u.addRole(rolle);
        u.setMandat("default");
        return users.save(u);
    }

    private static byte[] bytes(JsonNode b64url) {
        return Base64.getUrlDecoder().decode(b64url.asString());
    }

    /** The browser: cookies, CSRF token from the e-mail page, and the two passkey calls of js/passkey.js. */
    private final class Browser {
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        private final ClientPlatform geraet;

        Browser(ClientPlatform geraet) {
            this.geraet = geraet;
        }

        String csrf() throws Exception {
            Matcher m = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(get("/anmelden").body());
            assertThat(m.find()).isTrue();
            return m.group(1);
        }

        String passwort(String benutzer) throws Exception {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri("/login"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("username=" + URLEncoder.encode(benutzer, StandardCharsets.UTF_8)
                            + "&password=" + PASSWORT + "&_csrf=" + csrf())).build(), HttpResponse.BodyHandlers.ofString());
            return r.headers().firstValue("Location").orElse("");
        }

        HttpResponse<String> get(String pfad, String... kopf) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(uri(pfad)).GET();
            for (int i = 0; i < kopf.length; i += 2) {
                b.header(kopf[i], kopf[i + 1]);
            }
            return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> post(String pfad, String json) throws Exception {
            return http.send(HttpRequest.newBuilder(uri(pfad)).header("Content-Type", "application/json")
                    .header("X-CSRF-TOKEN", csrf())
                    .POST(json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        boolean angemeldet() throws Exception {
            return get("/access-denied.xhtml").statusCode() == 200;
        }

        /** js/passkey.js «erstellen»: options from the server, the emulator creates, the server stores. */
        HttpResponse<String> passkeyErstellen(String name) throws Exception {
            HttpResponse<String> optionen = post("/webauthn/register/options", null);
            if (optionen.statusCode() != 200) {
                return optionen;
            }
            JsonNode o = JSON.readTree(optionen.body());
            assertThat(o.get("authenticatorSelection").get("userVerification").asString()).isEqualTo("required");
            PublicKeyCredentialCreationOptions anfrage = new PublicKeyCredentialCreationOptions(
                    new PublicKeyCredentialRpEntity(o.get("rp").get("id").asString(), o.get("rp").get("name").asString()),
                    new PublicKeyCredentialUserEntity(bytes(o.get("user").get("id")), o.get("user").get("name").asString(),
                            o.get("user").get("displayName").asString()),
                    new DefaultChallenge(bytes(o.get("challenge"))),
                    List.of(new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.ES256)),
                    300_000L, List.of(),
                    new AuthenticatorSelectionCriteria(null, ResidentKeyRequirement.REQUIRED, UserVerificationRequirement.REQUIRED),
                    AttestationConveyancePreference.NONE, null);
            PublicKeyCredential<AuthenticatorAttestationResponse, ?> cred = geraet.create(anfrage);
            Map<String, Object> antwort = new LinkedHashMap<>();
            antwort.put("clientDataJSON", B64.encodeToString(cred.getResponse().getClientDataJSON()));
            antwort.put("attestationObject", B64.encodeToString(cred.getResponse().getAttestationObject()));
            antwort.put("transports", List.of("internal"));
            Map<String, Object> body = Map.of("publicKey", Map.of("credential", credential(cred.getRawId(), antwort), "label", name));
            return post("/webauthn/register", JSON.writeValueAsString(body));
        }

        /** js/passkey.js «anmelden»; {@code uv} is what the emulator does, the server always demands {@code required}. */
        HttpResponse<String> passkeyAnmelden(UserVerificationRequirement uv) throws Exception {
            HttpResponse<String> optionen = post("/webauthn/authenticate/options", null);
            if (optionen.statusCode() != 200) {
                return optionen;
            }
            JsonNode o = JSON.readTree(optionen.body());
            assertThat(o.get("userVerification").asString()).isEqualTo("required");
            assertThat(o.get("rpId").asString()).isEqualTo("localhost");
            PublicKeyCredentialRequestOptions anfrage = new PublicKeyCredentialRequestOptions(
                    new DefaultChallenge(bytes(o.get("challenge"))), 300_000L, "localhost", List.of(), uv, null);
            PublicKeyCredential<AuthenticatorAssertionResponse, ?> cred = geraet.get(anfrage);
            Map<String, Object> antwort = new LinkedHashMap<>();
            antwort.put("clientDataJSON", B64.encodeToString(cred.getResponse().getClientDataJSON()));
            antwort.put("authenticatorData", B64.encodeToString(cred.getResponse().getAuthenticatorData()));
            antwort.put("signature", B64.encodeToString(cred.getResponse().getSignature()));
            antwort.put("userHandle", cred.getResponse().getUserHandle() == null ? null : B64.encodeToString(cred.getResponse().getUserHandle()));
            return post("/login/webauthn", JSON.writeValueAsString(credential(cred.getRawId(), antwort)));
        }

        private Map<String, Object> credential(byte[] rawId, Map<String, Object> antwort) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("id", B64.encodeToString(rawId));
            c.put("rawId", B64.encodeToString(rawId));
            c.put("type", "public-key");
            c.put("authenticatorAttachment", "platform");
            c.put("clientExtensionResults", Map.of());
            c.put("response", antwort);
            return c;
        }

        private URI uri(String pfad) {
            return URI.create("http://localhost:" + port + pfad);
        }
    }

    /** The emulator claims the origin of the passkey address; the test server's port plays no role for the protocol. */
    private static ClientPlatform geraet() {
        return new ClientPlatform(new Origin("http://localhost"), new WebAuthnAuthenticatorAdaptor(new NoneAttestationAuthenticator()));
    }

    private static String cookie(HttpResponse<String> r) {
        return r.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("plaintext-anmeldung=")).findFirst().orElse("");
    }

    @Test
    void passkeyMitUvOhneZweitenFaktor_ohneUvAbgelehnt_passwortFragtWeiter() throws Exception {
        MyUserEntity user = konto("USER");
        ClientPlatform geraet = geraet();
        Browser frisch = new Browser(geraet);
        assertThat(frisch.passwort(user.getUsername())).doesNotContain("error");
        assertThat(frisch.passkeyErstellen("Testgeraet").statusCode()).isEqualTo(200);
        Bytes kennung = passkeyKonten.kennung(user.getUsername());
        assertThat(kennung).isNotNull();
        assertThat(passkeys.findByUserId(kennung)).hasSize(1).first().satisfies(r -> assertThat(r.getLabel()).isEqualTo("Testgeraet"));

        // second factor on: the password asks for it, the passkey does not (user verification was required)
        user = users.findByUsername(user.getUsername());
        user.setTotpSecret(totpService.generateSecret());
        user.setTotpEnabled(true);
        users.save(user);
        assertThat(new Browser(geraet).passwort(user.getUsername())).contains("/login/totp");

        Browser passkey = new Browser(geraet);
        HttpResponse<String> drin = passkey.passkeyAnmelden(UserVerificationRequirement.REQUIRED);
        assertThat(drin.statusCode()).isEqualTo(302);
        assertThat(drin.headers().firstValue("Location").orElse("")).doesNotContain("totp").doesNotContain("error");
        assertThat(cookie(drin)).startsWith("plaintext-anmeldung=passkey").contains("HttpOnly").contains("Secure").contains("SameSite=Lax");
        assertThat(passkey.angemeldet()).isTrue();

        Browser ohneUv = new Browser(geraet);
        HttpResponse<String> abgelehnt = ohneUv.passkeyAnmelden(UserVerificationRequirement.DISCOURAGED);
        assertThat(abgelehnt.statusCode()).isEqualTo(401);
        assertThat(cookie(abgelehnt)).as("der Merker kommt nur nach Erfolg").isEmpty();
        assertThat(ohneUv.angemeldet()).isFalse();

        // passkeys die with the account
        users.delete(users.findByUsername(user.getUsername()));
        assertThat(passkeys.findByUserId(kennung)).isEmpty();
    }

    @Test
    void schalterAus_serverLehntAb_knopfZuoberstWennAn_notzugangBleibt() throws Exception {
        Browser b = new Browser(geraet());
        String seite = b.get("/login.xhtml").body();
        assertThat(seite).contains("id=\"login-weg-passkey\"").contains("id=\"login-weg-email\"");
        assertThat(seite.indexOf("login-weg-passkey")).as("Passkey zuoberst").isLessThan(seite.indexOf("login-weg-email"));

        schalter(true, false);
        assertThat(b.get("/login.xhtml").body()).doesNotContain("login-weg-passkey");
        assertThat(b.post("/webauthn/authenticate/options", null).headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.post("/login/webauthn", "{}").headers().firstValue("Location").orElse("")).endsWith(ABGELEHNT);
        assertThat(b.get("/login.xhtml", "Cookie", "plaintext-anmeldung=passkey").body()).as("gemerkt, aber aus: die Wahl")
                .doesNotContain("id=\"login-passkey\"");

        // emergency access of part 1: password off, passkey on, ROOT still gets in with the password
        schalter(false, true);
        MyUserEntity root = konto("ROOT");
        MyUserEntity user = konto("USER");
        Browser r = new Browser(geraet());
        assertThat(r.passwort(root.getUsername())).doesNotContain("error");
        assertThat(r.angemeldet()).isTrue();
        Browser u = new Browser(geraet());
        assertThat(u.passwort(user.getUsername())).endsWith(ABGELEHNT);
        assertThat(u.angemeldet()).isFalse();
    }

    @Test
    void gemerkterWeg_nurMitCookie_nieNachFehlerOderAbmelden() throws Exception {
        Browser b = new Browser(geraet());
        assertThat(b.get("/login.xhtml").body()).doesNotContain("id=\"login-passkey\"");
        String gemerkt = b.get("/login.xhtml", "Cookie", "plaintext-anmeldung=passkey").body();
        assertThat(gemerkt).contains("id=\"login-passkey\"").contains("data-pt-auto=\"true\"").contains("Willkommen zur");
        assertThat(gemerkt).contains("id=\"login-andere\"").doesNotContain("id=\"login-weg-email\"");
        for (String pfad : List.of("/login.xhtml?error=passkey", "/login.xhtml?logout", "/login.xhtml?weg=wahl")) {
            assertThat(b.get(pfad, "Cookie", "plaintext-anmeldung=passkey").body()).as(pfad)
                    .doesNotContain("id=\"login-passkey\"").contains("id=\"login-weg-passkey\"");
        }
        assertThat(b.get("/login.xhtml?error=passkey").body()).contains("Die Anmeldung mit dem Passkey hat nicht geklappt");
    }

    @Test
    void verwaltung_nurAngemeldet() throws Exception {
        Browser anonym = new Browser(geraet());
        assertThat(anonym.post("/webauthn/register/options", null).statusCode()).isEqualTo(403);
        assertThat(anonym.get("/myuser.html").statusCode()).isNotEqualTo(200);

        MyUserEntity user = konto("USER");
        Browser b = new Browser(geraet());
        assertThat(b.passwort(user.getUsername())).doesNotContain("error");
        String profil = b.get("/myuser.html?dialog=passkeys").body();
        assertThat(profil).contains("id=\"passkeyErstellen\"").contains("Noch kein Passkey");
        assertThat(b.passkeyErstellen("Handy").statusCode()).isEqualTo(200);
        assertThat(b.get("/myuser.html?dialog=passkeys").body()).contains(">Handy<");

        schalter(true, false);
        assertThat(b.get("/myuser.html?dialog=passkeys").body()).as("Weg aus: kein Bereich").doesNotContain("id=\"passkeyErstellen\"");
    }

    /** Karte 3425 (Daniel, 30.12.2026): «OpenID only» accounts use their own passkeys, still no password; locked means locked. */
    @Test
    void nurOpenIdKonto_mitPasskeyHerein_gesperrtNicht() throws Exception {
        MyUserEntity user = konto("USER");
        ClientPlatform geraet = geraet();
        Browser b = new Browser(geraet);
        assertThat(b.passwort(user.getUsername())).doesNotContain("error");
        user = users.findByUsername(user.getUsername());
        user.setPasswordless(true);
        user.setPassword(null);
        user.setMustChangePassword(true);
        users.save(user);
        assertThat(b.passkeyErstellen("Nur OpenID").statusCode()).as("auch als OpenID-only erstellen").isEqualTo(200);

        Browser passkey = new Browser(geraet);
        HttpResponse<String> drin = passkey.passkeyAnmelden(UserVerificationRequirement.REQUIRED);
        assertThat(drin.statusCode()).isEqualTo(302);
        assertThat(passkey.angemeldet()).isTrue();
        Browser passwort = new Browser(geraet);
        passwort.passwort(user.getUsername());
        assertThat(passwort.angemeldet()).as("weiterhin kein Passwort").isFalse();

        // the entity field is read-only, save() would lock nothing
        assertThat(jdbc.update("UPDATE my_user_entity SET gesperrt = true WHERE username = ?", user.getUsername())).isEqualTo(1);
        Browser gesperrt = new Browser(geraet);
        assertThat(gesperrt.passkeyAnmelden(UserVerificationRequirement.REQUIRED).statusCode()).isEqualTo(401);
        assertThat(gesperrt.angemeldet()).isFalse();
        assertThat(users.anzahlPasskeys(users.findByUsername(user.getUsername()).getPasskeyKennung())).isEqualTo(1);
    }

    /**
     * Karte 3425: an address in the configuration wins over one stored in the settings: passkeys in use keep working, the way is
     * open without a confirmation, and the switch only shows the address.
     */
    @Test
    void konfigurationGewinntGegenGespeicherteAdresse() throws Exception {
        String schluessel = ch.plaintext.settings.SettingsKeys.LOGIN_PASSKEY_ADRESSE;
        MyUserEntity root = konto("ROOT");
        ClientPlatform geraet = geraet();
        Browser b = new Browser(geraet);
        assertThat(b.passwort(root.getUsername())).doesNotContain("error");
        assertThat(b.passkeyErstellen("Vorher").statusCode()).isEqualTo(200);
        jdbc.update("DELETE FROM setting WHERE setting_key = ?", schluessel);
        try {
            assertThat(jdbc.update("INSERT INTO setting (setting_key, mandat, setting_value, value_type, created_date) VALUES (?, 'global', 'https://andere.example.com', 'STRING', now())",
                    schluessel)).isEqualTo(1);
            assertThat(adresse.vorschlag()).as("the stored one is there and readable").isEqualTo("https://andere.example.com");
            assertThat(adresse.origin()).isEqualTo("http://localhost");
            assertThat(adresse.rpId()).isEqualTo("localhost");

            Browser passkey = new Browser(geraet); // asks for rpId localhost
            assertThat(passkey.passkeyAnmelden(UserVerificationRequirement.REQUIRED).statusCode()).isEqualTo(302);
            assertThat(passkey.angemeldet()).isTrue();

            String seite = passkey.get("/setup.xhtml").body(); // the area of the ways; further down all settings are listed
            seite = seite.substring(seite.indexOf("id=\"fm:wege\""), seite.indexOf("id=\"fm:anmeldungSpeichern\""));
            assertThat(seite).contains("Gilt nur unter der Adresse localhost").contains("id=\"fm:passkeyLoginEnabled\"")
                    .doesNotContain("andere.example.com").doesNotContain("id=\"fm:passkeyHinweis\"")
                    .doesNotContain("id=\"fm:passkeyAendern\"").doesNotContain("id=\"fm:passkeyAdresse\"");
            assertThat(seite).containsPattern("id=\"fm:passkeyLoginEnabled_input\"[^>]*checked");
        } finally {
            jdbc.update("DELETE FROM setting WHERE setting_key = ?", schluessel);
        }
    }
}
