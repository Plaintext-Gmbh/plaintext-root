/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeRahmen;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.ratelimit.RateLimitFilter;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungProperties;
import ch.plaintext.boot.plugins.security.totp.TotpService;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.repository.OidcConfigRepository;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.google.gson.JsonObject;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.Cookie;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.util.TestSocketUtils;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Karte 3453: the link «Admin» from the own sign-in pages to the usual login card, and back again. The card keeps every
 * switch, lock and counter. Invented data only. Screenshots: {@code target/admin-link/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.login.art=email-code", "plaintext.email-anmeldung.admin-link=true",
        "plaintext.rate-limit.login.max-requests=1000", "plaintext.security.totp.enabled=true", "plaintext.oberflaeche.farbwahl=false",
        "plaintext.oberflaeche.links[0].text=Datenschutz", "plaintext.oberflaeche.links[0].url=/datenschutz.html"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminLinkPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";
    private static final String MERKER = "plaintext-anmeldung-admin";

    @DynamicPropertySource
    static void eigenschaften(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "adminlinkplaywrightit");
        // A passkey belongs to an origin with its port, so the port must be known before the start.
        int frei = TestSocketUtils.findAvailableTcpPort();
        registry.add("server.port", () -> frei);
        registry.add("plaintext.login.passkey.adresse", () -> "http://localhost:" + frei);
    }

    @LocalServerPort
    int port;
    @Autowired
    SetupConfigService setup;
    @Autowired
    MyUserRepository konten;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    TotpService totp;
    @Autowired
    OidcConfigRepository oidc;
    @Autowired
    EmailAnmeldungProperties anmeldung;
    @Autowired
    RateLimitFilter zaehler;
    @MockitoBean
    SystemMailSender sender;
    @MockitoBean
    AnmeldeRahmen rahmen;

    private Playwright playwright;
    private Browser browser;

    @BeforeAll
    void start() {
        try {
            playwright = Playwright.create();
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
        } catch (RuntimeException e) {
            Assumptions.assumeTrue(false, "Chromium not installed: " + e.getMessage());
        }
    }

    @AfterAll
    void ende() {
        if (playwright != null) {
            playwright.close();
        }
    }

    @BeforeEach
    void vorbereiten() {
        anmeldung.setAdminLink(true);
        SetupConfig c = setup.getOrCreate("default");
        c.setPasswordManagementEnabled(true);
        c.setEmailLoginEnabled(true);
        c.setPasskeyLoginEnabled(true);
        c.setOidcLoginEnabled(false);
        c.setSelfRegistrationEnabled(true);
        c.setSystemMailAccountId(1L);
        setup.save(c);
        when(rahmen.anbieter()).thenReturn(new AnmeldeRahmen.Anbieter("Studio Muster", "Musterweg 1", "000 000 00 00"));
        when(rahmen.vorhaben()).thenReturn(Optional.empty());
    }

    private Page seite(String sprache, int breite) {
        BrowserContext c = browser.newContext(new Browser.NewContextOptions().setLocale(sprache).setViewportSize(breite, 844));
        Page p = c.newPage();
        p.setDefaultTimeout(10_000);
        p.onPageError(e -> {
            throw new AssertionError(e);
        });
        return p;
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }

    private MyUserEntity konto(String name) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername(name + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORT));
        u.setMandat("default");
        u.addRole("USER");
        return konten.save(u);
    }

    private static boolean gemerkt(Page p) {
        return p.context().cookies().stream().anyMatch(c -> c.name.equals(MERKER));
    }

    private static void istKarte(Page p) {
        assertThat(p).hasURL(Pattern.compile("/login\\.html"));
        assertThat(p.locator(".login-panel")).isVisible();
    }

    private static void istKundenseite(Page p) {
        assertThat(p).hasURL(Pattern.compile("/anmelden(\\?|$)"));
        assertThat(p.locator("h1")).hasText("Ihre E-Mail");
    }

    private static void passwort(Page p, String name, String passwort) {
        p.fill("#username", name + "@example.com");
        p.fill("#password", passwort);
        p.keyboard().press("Enter");
    }

    /** The browser reaches localhost by IPv4 or IPv6. */
    private int uebrig() {
        Object limiter = ReflectionTestUtils.getField(zaehler, "loginLimiter");
        return Stream.of("127.0.0.1", "0:0:0:0:0:0:0:1").mapToInt(ip -> (int) ReflectionTestUtils.invokeMethod(limiter, "getRemainingRequests", ip)).sum();
    }

    private static void bild(Page p, String name) {
        assertEquals(0, ((Number) p.evaluate("document.documentElement.scrollWidth - innerWidth")).intValue(), "läuft über: " + name);
        p.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/admin-link/" + name + ".png")));
    }

    @ParameterizedTest(name = "{0} {1} {2}px")
    @CsvSource({"de-CH, light, 390, Willkommen", "de-CH, dark, 390, Willkommen", "de-CH, light, 1440, Willkommen", "de-CH, dark, 1440, Willkommen",
            "en-GB, light, 390, Welcome", "fr-CH, light, 390, Bienvenue", "it-CH, light, 390, Benvenuto"})
    void linkInDerFusszeile_mitDerTastaturZurKarte(String sprache, String modus, int breite, String titel) {
        Page p = seite(sprache, breite);
        p.context().addCookies(List.of(new Cookie("plaintext-theme", modus).setUrl(url("/"))));
        p.navigate(url("/anmelden"));
        assertThat(p.locator("html")).hasAttribute("data-theme", modus);
        assertThat(p.locator("footer a")).hasCount(2);
        assertThat(p.locator("a[href='/anmelden/passwort']")).hasCount(0);
        bild(p, "kunde-" + sprache + "-" + modus + "-" + breite);

        p.locator("footer a").first().focus();
        p.keyboard().press("Tab");
        assertThat(p.locator("footer .admin")).isFocused();
        assertThat(p.locator("footer .admin")).hasText("Admin");
        p.keyboard().press("Enter");

        istKarte(p);
        assertThat(p.locator("h1")).hasText(titel);
        for (String weg : List.of("passkey", "email", "passwort")) {
            assertThat(p.locator("#login-weg-" + weg)).isVisible();
        }
        assertThat(p.locator("#register-link")).hasCount(0); // new accounts come from the customer side
        bild(p, "karte-" + sprache + "-" + modus + "-" + breite);
        Cookie merker = p.context().cookies().stream().filter(c -> c.name.equals(MERKER)).findFirst().orElseThrow();
        assertEquals(-1.0, merker.expires, "endet mit dem Browser");
        assertTrue(merker.httpOnly && merker.secure);
    }

    /** One bucket for both sides, and a locked account reads like a wrong password. */
    @Test
    void falschesPasswortUndGesperrt_bleibenAufIhrerSeite_mitGemeinsamemZaehler() {
        konto("offen");
        MyUserEntity gesperrt = konto("gesperrt");
        jdbc.update("UPDATE my_user_entity SET gesperrt = TRUE WHERE id = ?", gesperrt.getId());
        int vorher = uebrig();
        List<String> karte = new ArrayList<>();
        List<String> kunde = new ArrayList<>();
        for (String[] fall : new String[][]{{"offen", "falsch"}, {"gesperrt", PASSWORT}}) {
            Page p = seite("de-CH", 1440);
            p.navigate(url("/login.html?admin=1"));
            p.click("#login-weg-passwort");
            passwort(p, fall[0], fall[1]);
            assertThat(p).hasURL(Pattern.compile("/login\\.html\\?error=true"));
            assertThat(p.locator("#password")).isVisible();
            karte.add(p.locator("[role=alert]").innerText().strip());
            p.click("#login-andere");
            istKarte(p);
            assertThat(p.locator("#login-wahl")).isVisible();

            Page q = seite("de-CH", 1440);
            q.navigate(url("/anmelden/passwort"));
            passwort(q, fall[0], fall[1]);
            assertThat(q).hasURL(Pattern.compile("/anmelden/passwort\\?fehler=1"));
            kunde.add(q.locator("[role=alert]").innerText().strip());
        }
        assertEquals(karte.get(0), karte.get(1));
        assertEquals(kunde.get(0), kunde.get(1));
        assertEquals(vorher - 4, uebrig(), "vier Versuche im selben Zähler");
    }

    @Test
    void passwortZweiterFaktorUndPasskey_fuehrenZumGemerktenZiel_abmeldenZurKarte() throws Exception {
        MyUserEntity konto = konto("anna");
        Page p = seite("de-CH", 1440);
        CDPSession cdp = p.context().newCDPSession(p);
        cdp.send("WebAuthn.enable");
        JsonObject geraet = new JsonObject();
        geraet.addProperty("protocol", "ctap2");
        geraet.addProperty("transport", "internal");
        for (String kann : List.of("hasResidentKey", "hasUserVerification", "isUserVerified", "automaticPresenceSimulation")) {
            geraet.addProperty(kann, true);
        }
        JsonObject wahl = new JsonObject();
        wahl.add("options", geraet);
        cdp.send("WebAuthn.addVirtualAuthenticator", wahl);

        // password
        zurKarteMitZiel(p);
        p.click("#login-weg-passwort");
        zumZiel(p, () -> passwort(p, "anna", PASSWORT));
        p.navigate(url("/myuser.html"));
        p.click("#zeile-passkeys");
        p.fill("#passkeyName", "Testgerät");
        p.click("#passkeyErstellen");
        assertThat(p.locator("#passkeys form strong")).hasText("Testgerät");
        abmelden(p);

        // password and second factor
        konto = konten.findByUsername(konto.getUsername());
        String schluessel = totp.generateSecret();
        konto.setTotpSecret(schluessel);
        konto.setTotpEnabled(true);
        konten.save(konto);
        zurKarteMitZiel(p);
        p.click("#login-weg-passwort");
        passwort(p, "anna", PASSWORT);
        assertThat(p).hasURL(Pattern.compile("/login/totp"));
        String code = new DefaultCodeGenerator().generate(schluessel, System.currentTimeMillis() / 1000 / 30);
        zumZiel(p, () -> {
            p.fill("#code", code);
            p.keyboard().press("Enter");
        });
        abmelden(p);

        // passkey, no second factor
        zurKarteMitZiel(p);
        zumZiel(p, () -> p.click("#login-weg-passkey"));
        abmelden(p);
    }

    /** A deep link of a mail, opened without a session: customer page first, then «Admin»; the target lies in the session. */
    private void zurKarteMitZiel(Page p) {
        p.navigate(url("/anmelden")); // customer side again
        assertEquals(false, gemerkt(p));
        p.navigate(url("/deeplink?type=termin&mandat=default&id=7"));
        istKundenseite(p);
        p.click("footer .admin");
        istKarte(p);
    }

    /** There is no such record here, so the check behind the link ends on the refusal; that the link is opened is the point. */
    private void zumZiel(Page p, Runnable anmelden) {
        p.waitForRequest(r -> r.url().endsWith("/deeplink?type=termin&mandat=default&id=7"), anmelden);
        p.waitForURL("**/access-denied.html");
    }

    private void abmelden(Page p) {
        p.navigate(url("/myuser.html"));
        p.click("#logoutLink");
        istKarte(p);
    }

    @Test
    void abgelaufeneSitzung_bleibtAufDerKarte_undAnmeldenFuehrtZurueckZuDenKunden() {
        Page p = seite("de-CH", 1440);
        p.navigate(url("/login.html?admin=1"));
        p.click("#login-weg-passwort");
        p.context().clearCookies(new BrowserContext.ClearCookiesOptions().setName(Pattern.compile("JSESSIONID|SESSION")));
        passwort(p, "niemand", "egal");
        assertThat(p).hasURL(Pattern.compile("/login\\.html\\?.*pt-abgelaufen=1"));
        assertThat(p.locator("[role=alert]")).containsText("zu lange offen");
        p.navigate(url("/myuser.html")); // protected page without a session
        istKarte(p);

        p.click("#login-weg-email");
        istKundenseite(p);
        assertEquals(false, gemerkt(p));
        for (String pfad : List.of("/login.html", "/login.html?logout", "/login.html?weg=passwort", "/login.html?pt-abgelaufen=1")) {
            p.navigate(url(pfad));
            istKundenseite(p);
        }
    }

    @Test
    void ausgeschalteteWegeFehlenAufDerKarte() {
        OidcConfig c = new OidcConfig();
        c.setName("anbieter");
        c.setIssuerUrl("http://localhost:1/realms/x");
        c.setClientId("x");
        c.setEnabled(true);
        c = oidc.save(c);
        try {
            Page p = seite("de-CH", 1440);
            p.navigate(url("/login.html?admin=1"));
            assertThat(p.locator("#login-weg-passwort")).isVisible();
            assertThat(p.locator("#login-weg-oidc")).hasCount(0);
            SetupConfig s = setup.getOrCreate("default");
            s.setPasswordManagementEnabled(false);
            s.setPasskeyLoginEnabled(false);
            s.setOidcLoginEnabled(true);
            setup.save(s);
            p.navigate(url("/login.html"));
            assertThat(p.locator("#login-weg-oidc")).isVisible();
            assertThat(p.locator("#login-weg-passwort")).hasCount(0);
            assertThat(p.locator("#login-weg-passkey")).hasCount(0);
            p.navigate(url("/anmelden"));
            assertThat(p.getByText("Weiter mit")).hasCount(0);
        } finally {
            oidc.delete(c);
        }
    }

    /** Switched off again, an old cookie changes nothing. */
    @Test
    void ohneDieEinstellung_bleibtAllesWieVorher() {
        Page p = seite("de-CH", 1440);
        p.navigate(url("/login.html?admin=1"));
        istKarte(p);
        anmeldung.setAdminLink(false);
        for (String pfad : List.of("/login.html", "/login.html?admin=1", "/login.html?weg=passwort")) {
            p.navigate(url(pfad));
            istKundenseite(p);
        }
        assertEquals(true, gemerkt(p));
        assertThat(p.locator("footer .admin")).hasCount(0);
        assertThat(p.locator("a[href='/anmelden/passwort']")).hasText("Mit Passwort anmelden");
        p.navigate(url("/login.html?error=true"));
        assertThat(p).hasURL(Pattern.compile("/anmelden/passwort\\?fehler=1"));
    }
}
