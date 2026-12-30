/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.repository.OidcConfigRepository;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeRahmen;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ColorScheme;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Karte 3156: the sign-in by e-mail as a customer on a phone uses it. Rules and limits: {@link EmailAnmeldungIT}. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.login.art=email-code", "plaintext.baseurl=http://eigene.example",
        "plaintext.rate-limit.login.max-requests=1000", "plaintext.oberflaeche.farbwahl=false", "plaintext.email-anmeldung.anbieter=google,microsoft",
        "plaintext.oberflaeche.links[0].text=Datenschutz", "plaintext.oberflaeche.links[0].url=/datenschutz.html"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EmailAnmeldungPlaywrightIT {

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "emailanmeldungplaywrightit");
    }

    @LocalServerPort
    int port;
    @Autowired
    SetupConfigService setup;
    @Autowired
    ch.plaintext.boot.plugins.security.persistence.MyUserRepository konten;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    OidcConfigRepository oidc;
    @MockitoBean
    SystemMailSender sender;
    @MockitoBean
    AnmeldeRahmen rahmen;

    private final BlockingQueue<String> post = new LinkedBlockingQueue<>();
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
        SetupConfig c = setup.getOrCreate("default");
        c.setSelfRegistrationEnabled(true);
        c.setEmailLoginEnabled(true); // Karte 3388: the one switch «E-Mail-Adresse»
        c.setSystemMailAccountId(1L);
        setup.save(c);
        when(sender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean())).thenAnswer(a -> post.add(a.getArgument(3)));
        when(rahmen.anbieter()).thenReturn(new AnmeldeRahmen.Anbieter("Studio Muster", "Musterweg 1", "000 000 00 00"));
        when(rahmen.vorhaben()).thenReturn(Optional.of(new AnmeldeRahmen.Vorhaben("Schneiden und Föhnen",
                List.of("Freitag, 8. Januar, 14.30 Uhr", "75 Minuten bei Mara, CHF 95.00"), "/myuser.html?wahl=7")));
    }

    private Page handy(String sprache, ColorScheme schema) {
        BrowserContext c = browser.newContext(new Browser.NewContextOptions().setLocale(sprache).setViewportSize(390, 844)
                .setHasTouch(true).setColorScheme(schema));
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

    private String mail(String muster) throws InterruptedException {
        String text = post.poll(5, TimeUnit.SECONDS);
        assertNotNull(text, "keine Mail");
        Matcher m = Pattern.compile(muster).matcher(text);
        assertTrue(m.find(), text);
        return m.group(1);
    }

    private static void titel(Page p, String text) {
        assertThat(p.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(1))).hasText(text);
        assertEquals(0, ((Number) p.evaluate("document.documentElement.scrollWidth - innerWidth")).intValue(), "läuft über: " + text);
        p.screenshot(new Page.ScreenshotOptions().setFullPage(true)
                .setPath(Path.of("target/bilder/" + text.replaceAll("[^A-Za-z]+", "-") + "-" + p.viewportSize().width + ".png")));
    }

    @Test
    void neueKundin_nurMitTastatur_falscherCodeDannRichtiger() throws Exception {
        Page p = handy("de-CH", ColorScheme.LIGHT);
        p.navigate(url("/login.html"));
        titel(p, "Ihre E-Mail");
        assertThat(p.locator("aside")).containsText("Schneiden und Föhnen");
        assertThat(p.locator("#email")).isFocused();
        p.keyboard().type("halb@");
        p.keyboard().press("Enter");
        assertThat(p.getByRole(AriaRole.ALERT)).containsText("nicht vollständig");
        assertThat(p.locator("#email")).hasAttribute("aria-invalid", "true");
        p.locator("#email").fill("neu@example.com");
        p.keyboard().press("Enter");
        titel(p, "Schauen Sie in Ihr Postfach");
        assertThat(p.locator("#nochmals")).isDisabled();
        assertThat(p.locator("#code")).isFocused();
        String code = mail("([0-9]{3} [0-9]{3})</p>");
        p.keyboard().type(code.equals("111 111") ? "222222" : "111111"); // sends itself after six digits
        assertThat(p.getByRole(AriaRole.ALERT)).containsText("Verbleibende Versuche: 4");
        assertEquals(1, jdbc.queryForObject("SELECT VERSUCHE FROM EMAIL_ANMELDUNG WHERE EMAIL='neu@example.com'", Integer.class));
        p.locator("#code").fill(code);
        p.waitForURL("**/myuser.html?wahl=7");
        // no password anybody knows: the profile sets one without asking for the old one
        p.click("#zeile-passwort");
        assertThat(p.locator("#neu")).isVisible();
        assertThat(p.locator("#aktuell")).hasCount(0);
    }

    @Test
    void bekanntesHandy_adresseAusgefuellt_undAnbieterZurWahl() throws Exception {
        OidcConfig c = new OidcConfig();
        c.setName("coiffeur");
        c.setIssuerUrl("http://localhost:1/realms/x");
        c.setClientId("x");
        c.setEnabled(true);
        c = oidc.save(c);
        try {
            Page p = handy("de-CH", ColorScheme.LIGHT);
            p.navigate(url("/anmelden"));
            assertThat(p.locator("#email")).hasValue("");
            assertThat(p.getByText("Andere E-Mail verwenden")).hasCount(0);
            p.locator("#email").fill("wieder@example.com");
            p.keyboard().press("Enter");
            p.locator("#code").fill(mail("([0-9]{3} [0-9]{3})</p>"));
            p.waitForURL("**/myuser.html?wahl=7");
            assertEquals(false, p.evaluate("document.cookie.includes('plaintext-anmeldung-email')"));
            p.context().clearCookies(new BrowserContext.ClearCookiesOptions().setName("JSESSIONID"));

            p.navigate(url("/anmelden"));
            titel(p, "Ihre E-Mail");
            assertThat(p.locator("#email")).hasValue("wieder@example.com");
            assertThat(p.getByText("Weiter mit Google")).isVisible();
            assertThat(p.getByText("Weiter mit Microsoft")).isVisible();
            p.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/bilder/bekannt-hell.png")));
            p.setViewportSize(320, 640);
            titel(p, "Ihre E-Mail");
            p.setViewportSize(1200, 800);
            p.locator("#pt-modus").click();
            p.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/bilder/bekannt-dunkel.png")));

            p.getByText("Andere E-Mail verwenden").click();
            assertThat(p.locator("#email")).hasValue("");
            p.reload();
            assertThat(p.locator("#email")).hasValue("");
            p.navigate(url("/login.html?error=oidc"));
            assertThat(p.getByRole(AriaRole.ALERT)).containsText("hat nicht geklappt");
        } finally {
            oidc.delete(c);
        }
    }

    @Test
    void knopfDerMailInEinemAnderenBrowser() throws Exception {
        Page pc = handy("de-CH", ColorScheme.LIGHT);
        pc.navigate(url("/anmelden"));
        pc.locator("#email").fill("zwei@example.com");
        pc.keyboard().press("Enter");
        titel(pc, "Schauen Sie in Ihr Postfach");
        String token = mail("token=([A-Za-z0-9_-]+)");
        when(rahmen.vorhaben()).thenReturn(Optional.empty());
        Page handy = handy("de-CH", ColorScheme.LIGHT);
        handy.navigate(url("/anmelden/link?token=" + token));
        titel(handy, "Willkommen");
        assertThat(handy.locator("aside")).containsText("Schneiden und Föhnen");
        handy.waitForTimeout(500);
        assertThat(handy).hasURL(Pattern.compile("/anmelden/link")); // Karte 3276: another browser never submits by itself
        handy.locator(".haupt").click();
        handy.waitForURL("**/myuser.html?wahl=7");
        handy.context().clearCookies();
        handy.navigate(url("/anmelden/link?token=" + token));
        titel(handy, "Dieser Code wurde schon benutzt");
    }

    /** Karte 3276: in the browser that asked for the mail the link needs no second click. */
    @Test
    void linkImGleichenBrowser_meldetDirektAn() throws Exception {
        Page p = codeAnfordern("gleich@example.com");
        String token = mail("token=([A-Za-z0-9_-]+)");
        codeAnfordern("fremd@example.com");
        p.navigate(url("/anmelden/link?token=" + mail("token=([A-Za-z0-9_-]+)"))); // somebody else's link
        titel(p, "Willkommen");
        p.waitForTimeout(500);
        assertThat(p.locator(".adresse")).hasText("fremd@example.com");
        p.navigate(url("/anmelden/link?token=" + token));
        p.waitForURL("**/myuser.html?wahl=7");
    }

    @Test
    void linkOhneJavaScript_knopfMeldetAn() throws Exception {
        try (BrowserContext c = browser.newContext(new Browser.NewContextOptions().setLocale("de-CH").setJavaScriptEnabled(false))) {
            Page p = c.newPage();
            p.navigate(url("/anmelden"));
            p.locator("#email").fill("ohne-js@example.com");
            p.locator("form[action='/anmelden'] .haupt").click();
            p.navigate(url("/anmelden/link?token=" + mail("token=([A-Za-z0-9_-]+)")));
            assertThat(p.getByRole(AriaRole.HEADING)).hasText("Willkommen");
            p.locator(".haupt").click();
            p.waitForURL("**/myuser.html?wahl=7");
        }
    }

    /** Karte 3276: pasted with the spaces around it, or filled in by the phone, the code signs in without «Weiter». */
    @Test
    void codeEingefuegtOderAusgefuellt_meldetDirektAn() throws Exception {
        Page p = codeAnfordern("einfuegen@example.com");
        p.locator("#code").focus();
        p.keyboard().insertText("  " + mail("([0-9]{3} [0-9]{3})</p>") + " ");
        p.waitForURL("**/myuser.html?wahl=7");
        for (String ereignis : List.of("input", "change")) {
            p = codeAnfordern(ereignis + "@example.com");
            p.locator("#code").evaluate("(e, w) => { e.value = w[0]; e.dispatchEvent(new Event(w[1], {bubbles: true})); }",
                    List.of(mail("([0-9]{3} [0-9]{3})</p>").replace(" ", ""), ereignis));
            p.waitForURL("**/myuser.html?wahl=7");
        }
    }

    private Page codeAnfordern(String email) {
        Page p = handy("de-CH", ColorScheme.LIGHT);
        p.navigate(url("/anmelden"));
        p.locator("#email").fill(email);
        p.keyboard().press("Enter");
        titel(p, "Schauen Sie in Ihr Postfach");
        return p;
    }

    /** Karte 3236: phone put away on the code page, session gone, then «Nochmals senden». */
    @Test
    void sitzungAbgelaufen_nochmalsSendenFuehrtZurueckZurAdresse() throws Exception {
        Page p = handy("de-CH", ColorScheme.LIGHT);
        p.navigate(url("/anmelden"));
        p.locator("#email").fill("weg@example.com");
        p.keyboard().press("Enter");
        titel(p, "Schauen Sie in Ihr Postfach");
        mail("(token)=");
        p.context().clearCookies();
        p.evaluate("document.querySelector('form[action=\"/anmelden/nochmals\"]').submit()");
        assertThat(p.getByRole(AriaRole.ALERT)).containsText("zu lange offen");
        titel(p, "Ihre E-Mail");
        p.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/bilder/abgelaufen.png")));
        p.navigate(url("/login.html?modus=lokal&pt-abgelaufen=1"));
        assertThat(p.getByText("zu lange offen")).isVisible();
        p.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/bilder/abgelaufen-login.png")));
        p.navigate(url("/password-reset/confirm")); // 400
        titel(p, "Das hat nicht geklappt");
    }

    @Test
    void sprachenUndDunkel_ohneDeutscheReste() throws Exception {
        for (String[] s : new String[][]{{"en-GB", "Your e-mail", "Check your inbox"}, {"fr-CH", "Votre e-mail", "Consultez votre boîte de réception"},
                {"it-CH", "La Sua e-mail", "Controlli la Sua casella di posta"}}) {
            Page p = handy(s[0], ColorScheme.DARK);
            p.navigate(url("/anmelden"));
            titel(p, s[1]);
            p.locator("#pt-modus").click();
            assertThat(p.locator("html")).hasAttribute("data-theme", "dark");
            p.locator("#email").fill(s[0].substring(0, 2) + "@example.com");
            p.keyboard().press("Enter");
            titel(p, s[2]);
            mail("(token)="); // take it out of the queue of the other tests
            p.locator("summary").click();
            assertTrue(p.locator("main section").innerText().matches("(?s)(?!.*(\\bSie\\b|\\bE-Mail\\b|\\bund\\b)).*"), p.locator("main section").innerText());
        }
    }

    /** Karte 3425: password off on such an instance: registration stands below «E-Mail-Adresse», shown and in effect. */
    @Test
    void passwortAus_selbstRegistrierungStehtBeiEmailUndWirkt() throws Exception {
        setup.speichereAppweit("default", c -> c.setPasswordResetLinkEnabled(true));
        try {
            MyUserEntity root = new MyUserEntity();
            root.setUsername("as-root@example.com");
            root.setPassword("");
            root.setMandat("default");
            root.addRole("ROOT");
            konten.save(root);
            Page p = handy("de-CH", ColorScheme.LIGHT);
            meldeAn(p, "as-root@example.com");
            p.navigate(url("/setup.html"));
            p.locator("summary").getByText("Anmeldung", new com.microsoft.playwright.Locator.GetByTextOptions().setExact(true)).click();
            assertThat(p.locator("#fm\\:selfRegistrationEnabled_input")).isChecked();
            assertThat(p.locator("#fm\\:passwordResetLinkEnabled_input")).isChecked();
            assertThat(p.locator("#fm\\:registrierungEmail")).hasCount(0);
            // no reload: the page follows the switch
            p.click("#fm\\:passwordManagementEnabled .ui-toggleswitch-slider");
            assertThat(p.locator("#fm\\:registrierungEmail_input")).isChecked();
            assertThat(p.locator("#fm\\:selfRegistrationEnabled")).hasCount(0);
            assertThat(p.locator("#fm\\:passwordResetLinkEnabled")).hasCount(0);
            meldeAn(handy("de-CH", ColorScheme.LIGHT), "neu3425@example.com");
            assertNotNull(konten.findByUsername("neu3425@example.com"));

            p.click("#fm\\:registrierungEmail .ui-toggleswitch-slider");
            assertThat(p.locator("#fm\\:registrierungEmail_input")).not().isChecked();
            p.waitForCondition(() -> !setup.isSelfRegistrationEnabled("default"));
            p.waitForFunction("() => PrimeFaces.ajax.Queue.isEmpty()"); // stored is earlier than answered, and the answer draws the switches anew

            assertFalse(setup.isPasswordResetLinkEnabled("default"));
            p.click("#fm\\:passwordManagementEnabled .ui-toggleswitch-slider");
            assertThat(p.locator("#fm\\:passwordResetLinkEnabled_input")).isChecked(); // stored, shown again
            assertThat(p.locator("#fm\\:selfRegistrationEnabled_input")).not().isChecked();
        } finally {
            setup.speichereAppweit("default", c -> {
                c.setPasswordManagementEnabled(true);
                c.setPasswordResetLinkEnabled(false);
            });
        }
    }

    private void meldeAn(Page p, String adresse) throws Exception {
        p.navigate(url("/login.html"));
        p.locator("#email").fill(adresse);
        p.keyboard().press("Enter");
        p.locator("#code").fill(mail("([0-9]{3} [0-9]{3})</p>"));
        p.waitForURL("**/myuser.html?wahl=7");
    }
}
