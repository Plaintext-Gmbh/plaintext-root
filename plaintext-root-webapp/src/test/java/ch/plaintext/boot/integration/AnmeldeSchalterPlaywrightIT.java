/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.SystemMailAccount;
import ch.plaintext.SystemMailSender;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.google.gson.JsonObject;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Path;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

/**
 * Karte 3425: the switches of the ways count at once, and what a way lacks is asked for at its switch. One browser as ROOT,
 * a second one without a session that only looks at the login page. Screenshots in {@code target/anmeldeschalter/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.rate-limit.login.max-requests=1000", "plaintext.baseurl=https://vorschlag.example.com", "PLAINTEXT_COOKIE_SECURE=false"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AnmeldeSchalterPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "anmeldeschalterit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository konten;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired SetupConfigService setup;
    @Autowired ISettingsService settings;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoBean SystemMailSender sender;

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
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    @BeforeEach
    void nachDemUpdate() {
        jdbc.update("DELETE FROM user_credentials");
        jdbc.update("DELETE FROM setting WHERE setting_key = ?", SettingsKeys.LOGIN_PASSKEY_ADRESSE);
        setup.speichereAppweit("default", c -> {
            c.setPasswordManagementEnabled(true);
            c.setOidcLoginEnabled(false);
            c.setEmailLoginEnabled(false);
            c.setPasskeyLoginEnabled(false);
            c.setSystemMailAccountId(null);
            c.setSelfRegistrationEnabled(false);
            c.setPasswordResetLinkEnabled(false);
        });
    }

    @Test
    void passkeyVomSchalterBisZurAnmeldung() {
        Page root = einstellungen("as-root", "light", 1440);
        Page gast = browser.newContext().newPage();
        gast.navigate(url("/login.html"));
        assertThat(gast.locator("#login-weg-passkey")).hasCount(0);

        root.click(schalter("passkeyLoginEnabled"));
        assertThat(root.locator("#fm\\:passkeyHinweis")).isVisible();
        assertThat(root.locator("#fm\\:passkeyAdresse")).hasValue("https://vorschlag.example.com");
        assertThat(root.locator("#fm\\:passkeyLoginEnabled_input")).not().isChecked();
        root.fill("#fm\\:passkeyAdresse", "http://192.0.2.7");
        root.click("#fm\\:passkeySpeichern");
        assertThat(root.locator(".ui-growl-item").first()).containsText("öffentliche Adresse");
        assertNull(settings.getString(SettingsKeys.LOGIN_PASSKEY_ADRESSE, "global"));

        root.fill("#fm\\:passkeyAdresse", "http://localhost:" + port);
        root.click("#fm\\:passkeySpeichern");
        assertThat(root.locator("#fm\\:passkeyLoginEnabled_input")).isChecked();
        assertEquals("http://localhost:" + port, settings.getString(SettingsKeys.LOGIN_PASSKEY_ADRESSE, "global"));
        gast.navigate(url("/login.html"));
        assertThat(gast.locator("#login-weg-passkey")).isVisible();

        // the profile offers it at once; created and used in the browser's own authenticator
        CDPSession cdp = root.context().newCDPSession(root);
        cdp.send("WebAuthn.enable");
        JsonObject geraet = new JsonObject();
        geraet.addProperty("protocol", "ctap2");
        geraet.addProperty("transport", "internal");
        geraet.addProperty("hasResidentKey", true);
        geraet.addProperty("hasUserVerification", true);
        geraet.addProperty("isUserVerified", true);
        geraet.addProperty("automaticPresenceSimulation", true);
        JsonObject optionen = new JsonObject();
        optionen.add("options", geraet);
        cdp.send("WebAuthn.addVirtualAuthenticator", optionen);
        passkeyImProfil(root);
        root.context().clearCookies();
        root.navigate(url("/login.html"));
        root.click("#login-weg-passkey");
        root.waitForURL(u -> !u.contains("login"));

        // another address: the page names the passkeys that die and the other host, nothing is saved before «Trotzdem»
        root.navigate(url("/setup.html"));
        root.locator("summary").getByText("Anmeldung", new com.microsoft.playwright.Locator.GetByTextOptions().setExact(true)).click();
        root.click("#fm\\:passkeyAendern");
        root.fill("#fm\\:passkeyNeueAdresse", "https://app.example.com");
        root.click("#fm\\:passkeyNeueSpeichern");
        assertThat(root.locator("#fm\\:passkeyNeu")).containsText("nicht mehr funktionieren: 1");
        assertThat(root.locator("#fm\\:passkeyNeu")).containsText("unter einer anderen Adresse");
        bild(root, "passkey-rueckfrage", "light", 1440);
        assertEquals("http://localhost:" + port, settings.getString(SettingsKeys.LOGIN_PASSKEY_ADRESSE, "global"));
        root.click("#fm\\:passkeyNeueTrotzdem");
        assertThat(root.locator("#fm\\:wege")).containsText("Gilt nur unter der Adresse app.example.com");
        assertEquals("https://app.example.com", settings.getString(SettingsKeys.LOGIN_PASSKEY_ADRESSE, "global"));
    }

    @Test
    void emailOhneUndMitMailkonto() {
        when(sender.listGlobalAccounts()).thenReturn(List.of());
        Page root = einstellungen("as-root-mail", "light", 1440);
        root.click(schalter("emailLoginEnabled"));
        assertThat(root.locator("#fm\\:mailKontoHinweis_emailLogin a[href='mailbox-konten.html']")).isVisible();
        assertThat(root.locator("#fm\\:emailLoginEnabled_input")).not().isChecked();

        when(sender.listGlobalAccounts()).thenReturn(List.of(new SystemMailAccount(7L, "Versand", "post@example.com")));
        root.click(schalter("emailLoginEnabled"));
        root.click("#fm\\:mailkontoWahl_emailLogin");
        root.locator("#fm\\:mailkontoWahl_emailLogin_panel li").getByText("Versand").click();
        root.click("#fm\\:mailkontoSpeichern_emailLogin");
        assertThat(root.locator("#fm\\:emailLoginEnabled_input")).isChecked();
        assertThat(root.locator("#fm\\:systemMailAccountId")).containsText("Versand");
        Page gast = browser.newContext().newPage();
        gast.navigate(url("/login.html"));
        assertThat(gast.locator("#login-weg-email")).isVisible();
        root.click(schalter("emailLoginEnabled"));
        assertThat(root.locator(".ui-growl-item").last()).containsText("Ausgeschaltet");
        gast.navigate(url("/login.html"));
        assertThat(gast.locator("#login-weg-email")).hasCount(0);
    }

    /** Karte 3426: a link brings the account along; the section is open, and only «Speichern» stores it. */
    @Test
    void adresseBringtDasMailkontoMit() {
        when(sender.listGlobalAccounts()).thenReturn(List.of(new SystemMailAccount(7L, "Versand", "post@example.com")));
        Page root = einstellungen("as-root-vorwahl", "light", 1440);
        for (String adresse : List.of("/setup.html", "/setup.html?mailkonto=8")) {
            root.navigate(url(adresse));
            assertThat(root.locator("#fm\\:systemMailAccountId")).not().isVisible();
            assertThat(root.locator("#fm\\:systemMailAccountId_label")).hasText("-- Auswählen --");   // the box itself also holds the text of all options
        }
        root.navigate(url("/setup.html?mailkonto=7"));
        assertThat(root.locator("#fm\\:systemMailAccountId")).isVisible();
        assertThat(root.locator("#fm\\:systemMailAccountId_label")).hasText("Versand (post@example.com)");
        assertThat(root.locator("#fm\\:anmeldung")).containsText("Es gilt erst nach «Speichern»");
        assertNull(setup.getSystemMailAccountId());

        root.click("#fm\\:anmeldungSpeichern");
        assertThat(root.locator("#fm\\:anmeldung")).not().containsText("Es gilt erst nach «Speichern»");
        assertEquals(7L, setup.getSystemMailAccountId());
    }

    /** The two switches below the password count at once. That they come and go with it: {@link EmailAnmeldungPlaywrightIT}. */
    @Test
    void unterpunkteWirkenSofort() {
        when(sender.listGlobalAccounts()).thenReturn(List.of(new SystemMailAccount(7L, "Versand", "post@example.com")));
        setup.speichereAppweit("default", c -> {
            c.setSystemMailAccountId(7L);
            c.setEmailLoginEnabled(true);
        });
        Page root = einstellungen("as-unter@example.com", "light", 1440);
        root.click(schalter("selfRegistrationEnabled"));
        assertThat(root.locator(".ui-growl-item").last()).containsText("Eingeschaltet");
        root.click(schalter("passwordResetLinkEnabled"));
        root.waitForCondition(() -> setup.isPasswordResetLinkEnabled("default"));
        bild(root, "unterpunkte-passwort", "light", 1440);
        assertThat(root.locator("#fm\\:registrierungEmail")).hasCount(0);
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void hinweiseAnJedemSchalter(String modus, int breite) {
        when(sender.listGlobalAccounts()).thenReturn(List.of(new SystemMailAccount(7L, "Versand", "post@example.com")));
        Page root = einstellungen("as-" + modus + breite, modus, breite);
        for (String weg : List.of("passkey", "email", "oidc")) {
            root.click(schalter(weg + "LoginEnabled"));
            String hinweis = "email".equals(weg) ? "mailKontoHinweis_emailLogin" : weg + "Hinweis";
            assertThat(root.locator("#fm\\:" + hinweis)).isVisible();
            assertThat(root.locator("#fm\\:" + weg + "LoginEnabled_input")).not().isChecked();
            assertEquals("", root.evaluate("""
                    [...document.querySelectorAll('.pt-einst, .pt-einst *')]
                        .filter(e => e.checkVisibility() && !e.closest('.ui-datatable') && e.getBoundingClientRect().right > innerWidth + 1)
                        .map(e => e.tagName + '.' + e.className).join(' ')"""), weg);
            bild(root, weg, modus, breite);
        }
    }

    /** Karte 3425: who the e-mail way does not count for, with the way to the account; a locked one is not listed. */
    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 390"})
    void kontenNurUeberOpenIdStehenAmSchalter(String modus, int breite) {
        when(sender.listGlobalAccounts()).thenReturn(List.of(new SystemMailAccount(7L, "Versand", "post@example.com")));
        setup.speichereAppweit("default", c -> c.setSystemMailAccountId(7L));
        jdbc.update("INSERT INTO setting (setting_key, mandat, setting_value, value_type, created_date) VALUES (?, 'global', 'https://app.example.com', 'STRING', now())",
                SettingsKeys.LOGIN_PASSKEY_ADRESSE);
        jdbc.update("DELETE FROM my_user_entity WHERE passwordless = TRUE");
        nurOpenId("nur-openid@example.com");
        jdbc.update("UPDATE my_user_entity SET gesperrt = TRUE WHERE id = ?", nurOpenId("zu@example.com").getId());
        Page root = einstellungen("as-nur-" + modus + breite, modus, breite);
        assertThat(root.locator("#fm\\:ausgenommen_email")).hasCount(0);
        root.click(schalter("passkeyLoginEnabled"));
        assertThat(root.locator(".ui-growl-item").last()).containsText("Eingeschaltet"); // the answer draws the switches anew
        root.click(schalter("emailLoginEnabled"));
        assertThat(root.locator("#fm\\:ausgenommen_email strong")).containsText(": 1");
        assertThat(root.locator("#fm\\:ausgenommen_email li")).hasText("nur-openid@example.com (alpha)");
        assertThat(root.locator("#fm\\:ausgenommen_passkey")).hasCount(0);
        bild(root, "ausgenommen", modus, breite);

        root.click("#fm\\:ausgenommen_email a");
        assertThat(root.locator("#fm\\:username")).isVisible();
        assertThat(root.locator("#fm\\:username")).hasValue("nur-openid@example.com");
        assertThat(root.locator("#fm\\:passwordlessChk_input")).isChecked();
        assertThat(root.locator("#fm\\:dlg")).containsText("Passwort und Anmeldung per E-Mail gehen nicht");
        assertThat(root.locator("#fm\\:dlg")).not().containsText("Link senden");
        root.waitForTimeout(400);
        root.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/anmeldeschalter", "benutzer-" + modus + "-" + breite + ".png")));
        root.navigate(url("/useradmin.html?id=999999999"));
        assertThat(root.locator("#fm\\:username")).not().isVisible();
    }

    private MyUserEntity nurOpenId(String name) {
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword("");
        user.setPasswordless(true);
        user.setMandat("alpha");
        user.addRole("USER");
        return konten.save(user);
    }

    /** Creates a passkey on the own profile. */
    private void passkeyImProfil(Page seite) {
        seite.navigate(url("/myuser.html?dialog=passkeys"));
        seite.click("#passkeyErstellen");
        assertThat(seite.locator("#passkeys")).containsText("Zuletzt benutzt");
        seite.waitForCondition(() -> konten.anzahlPasskeys() == 1);
    }

    private Page einstellungen(String name, String modus, int breite) {
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setMandat("alpha");
        user.addRole("USER");
        user.addRole("ROOT");
        konten.save(user);
        UserPreference wahl = new UserPreference();
        wahl.setUniqueId(name);
        wahl.setDarkMode(modus);
        einstellungen.save(wahl);
        Page seite = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 900).setLocale("de-CH")).newPage();
        seite.navigate(url("/login.html?weg=passwort"));
        seite.fill("#username", name);
        seite.fill("#password", PASSWORT);
        seite.locator("#password").press("Enter");
        seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
        seite.navigate(url("/setup.html"));
        seite.locator("summary").getByText("Anmeldung", new com.microsoft.playwright.Locator.GetByTextOptions().setExact(true)).click();
        return seite;
    }

    private static String schalter(String id) {
        return "#fm\\:" + id + " .ui-toggleswitch-slider";
    }

    private static void bild(Page seite, String name, String modus, int breite) {
        seite.waitForTimeout(400);
        seite.locator("#fm\\:wege").screenshot(new com.microsoft.playwright.Locator.ScreenshotOptions()
                .setPath(Path.of("target/anmeldeschalter", name + "-" + modus + "-" + breite + ".png")));
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }
}
