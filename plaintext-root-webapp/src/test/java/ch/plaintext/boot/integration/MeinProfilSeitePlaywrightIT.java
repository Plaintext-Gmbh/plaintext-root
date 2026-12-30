/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.apitoken.ApiTokenService;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.google.gson.JsonObject;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.options.RequestOptions;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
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
import org.springframework.test.util.TestSocketUtils;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3403: {@code myuser.html} in the running application: passkey with a virtual authenticator, two-factor setup,
 * tours, technical details, old address, forced password change. Password change with token question:
 * {@link PasswortwechselPlaywrightIT}. Invented data only. Screenshots: {@code target/mein-profil/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.security.totp.enabled=true", "PLAINTEXT_COOKIE_SECURE=false"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MeinProfilSeitePlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "meinprofilseiteplaywrightit");
        // A passkey belongs to an origin with its port, so the port must be known before the start.
        int frei = TestSocketUtils.findAvailableTcpPort();
        registry.add("server.port", () -> frei);
        registry.add("plaintext.login.passkey.adresse", () -> "http://localhost:" + frei);
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired ApiTokenService tokens;
    @Autowired SetupConfigService setup;

    private Playwright playwright;
    private Browser browser;
    private final List<String> jsFehler = new ArrayList<>();

    @BeforeAll
    void start() {
        SetupConfig c = setup.getOrCreate("default");
        c.setPasskeyLoginEnabled(true);
        c.setEmailLoginEnabled(true);
        setup.save(c);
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

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void profil(String modus, int breite) throws Exception {
        jsFehler.clear();
        String name = "anna.muster." + modus + breite + "@example.ch";
        Page seite = angemeldet(name, modus, "de", breite, "USER", "ADMIN");
        tokens.createToken(userRepository.findByUsername(name).getId(), "default", "Claude Laptop", name, 7, "READ");
        CDPSession cdp = seite.context().newCDPSession(seite);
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

        seite.navigate(url("/myuser.xhtml?a=b"));
        assertTrue(seite.url().endsWith("/myuser.html?a=b"), seite.url());
        assertThat(seite.locator("h1")).hasText("Anna Muster");
        assertThat(seite.locator("#rollen")).containsText("ADMIN");
        assertThat(seite.locator("#zeile-link")).hasCount(0); // Karte 3425
        assertThat(seite.locator("#zeile-tokens")).containsText("1 gültig, 0 abgelaufen");
        assertThat(seite.locator("#zeile-tokens .pt-chip")).hasText("läuft bald ab");
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        bild(seite, "profil", modus, breite);
        seite.click("#technik > summary");
        assertThat(seite.locator("#technik")).containsText("Account nicht gesperrt");
        assertThat(seite.locator("#technik")).containsText("PROPERTY_MANDAT_");
        seite.click("#technik > summary");

        // tours: saved at once
        assertThat(seite.locator("#tourAn")).isChecked();
        seite.click("#tourAn");
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Gespeichert");
        seite.reload();
        assertThat(seite.locator("#tourAn")).not().isChecked();

        passwortDialog(seite, modus, breite);
        passkey(seite, modus, breite);
        zweiFaktor(seite, modus, breite);
        assertFalse(userRepository.findByUsername(name).isTotpEnabled());
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    /** Eye and strength. */
    private static void passwortDialog(Page seite, String modus, int breite) {
        seite.click("#zeile-passwort");
        assertThat(seite.locator("#aktuell")).isFocused();
        seite.fill("#neu", "abc");
        assertThat(seite.locator(".pt-staerke small")).hasText("Schwach");
        seite.fill("#neu", "Ein-langes-Passwort-2026");
        assertThat(seite.locator(".pt-staerke small")).hasText("Stark");
        seite.click("[data-pt-auge=neu]");
        assertThat(seite.locator("#neu")).hasAttribute("type", "text");
        seite.click("[data-pt-auge=neu]");
        assertThat(seite.locator("#neu")).hasAttribute("type", "password");
        bild(seite, "passwort", modus, breite);
        seite.locator("#passwort [data-pt-schliessen]").click();
        assertThat(seite.locator("dialog[data-pt-dialog]")).hasCount(0);
    }

    /** The dialog arrives through htmx, opened twice; one click asks the device once. */
    private static void passkey(Page seite, String modus, int breite) {
        for (int i = 0; i < 2; i++) {
            seite.click("#zeile-passkeys");
            assertThat(seite.locator("#passkeys")).containsText("Noch kein Passkey.");
            seite.keyboard().press("Escape");
            assertThat(seite.locator("dialog[data-pt-dialog]")).hasCount(0);
        }
        seite.click("#zeile-passkeys");
        seite.fill("#passkeyName", "MacBook Büro");
        seite.click("#passkeyErstellen");
        assertThat(seite.locator("#passkeys form strong")).hasText(new String[]{"MacBook Büro"});
        bild(seite, "passkeys", modus, breite);
        seite.locator("#passkeys form button").click();
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator("#passkeys form")).hasCount(0);
        seite.keyboard().press("Escape");
    }

    /** Setup, wrong and right code, recovery codes, switching off. */
    private static void zweiFaktor(Page seite, String modus, int breite) throws Exception {
        seite.click("#zeile-zweifaktor");
        seite.click("button[value=zweifaktor-einrichten]");
        assertThat(seite.locator(".pt-qr")).isVisible();
        assertTrue((Boolean) seite.evaluate("document.querySelector('.pt-qr').naturalWidth > 0"), "QR code is drawn");
        assertThat(seite.locator(".pt-dialog > form > .pt-reihe:last-child")).isVisible(); // stays visible on the phone
        String schluessel = seite.locator("#schluessel").textContent();
        seite.fill("#code", "000000");
        seite.locator("#code").press("Enter");
        assertThat(seite.locator("dialog .pt-feldfehler")).containsText("Der Code ist nicht korrekt");
        assertThat(seite.locator("#schluessel")).hasText(schluessel);
        seite.fill("#code", new DefaultCodeGenerator().generate(schluessel, System.currentTimeMillis() / 1000 / 30));
        seite.click("button[value=zweifaktor-aktivieren]");
        assertThat(seite.locator("#codes")).isVisible();
        String codes = seite.locator("#codes").textContent();
        assertEquals(10, codes.lines().filter(z -> !z.isBlank()).count(), "one recovery code per line");
        seite.click("[data-pt-kopie=codes]");
        assertEquals(codes, seite.evaluate("navigator.clipboard.readText()"));
        seite.evaluate("document.querySelector('#codes').textContent = 'BSP0-CODE0\\nBSP1-CODE1\\nBSP2-CODE2'");
        bild(seite, "codes", modus, breite);
        seite.reload();
        assertThat(seite.locator("#codes")).hasCount(0);
        assertThat(seite.locator("#zeile-zweifaktor .pt-chip")).hasText("Aktiviert");
        seite.click("#zeile-zweifaktor");
        seite.fill("#aktuell", PASSWORT);
        seite.click("button[value=zweifaktor-deaktivieren]");
        assertThat(seite.locator("#zeile-zweifaktor .pt-chip")).hasText("Nicht aktiviert");
    }

    /** Card 306: the target of a forced change is the password dialog itself. */
    @Test
    void erzwungenerWechselOeffnetDasPasswortfeld() {
        String name = "beat.beispiel@example.ch";
        benutzer(name, "light", "fr", "USER");
        MyUserEntity beat = userRepository.findByUsername(name);
        beat.setMustChangePassword(true);
        userRepository.save(beat);
        Page seite = anmelden(name, 390);
        assertTrue(seite.url().endsWith("/myuser.html?dialog=passwort"), seite.url());
        assertThat(seite.locator("#passwort #aktuell")).isVisible();
        assertEquals(403, seite.context().request().post(url("/myuser.html"),
                RequestOptions.create().setForm(FormData.create().set("aktion", "touren"))).status(), "without CSRF token");
        seite.context().close();
    }

    private static void bild(Page seite, String name, String modus, int breite) {
        seite.waitForTimeout(400);
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/mein-profil", name + "-" + modus + "-" + breite + ".png")));
    }

    private void benutzer(String name, String modus, String sprache, String... rollen) {
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setMandat("default");
        user.setVorname("Anna");
        user.setNachname("Muster");
        List.of(rollen).forEach(user::addRole);
        userRepository.save(user);
        UserPreference wahl = new UserPreference();
        wahl.setUniqueId(name);
        wahl.setDarkMode(modus);
        wahl.setLanguage(sprache);
        einstellungen.save(wahl);
    }

    private Page angemeldet(String name, String modus, String sprache, int breite, String... rollen) {
        benutzer(name, modus, sprache, rollen);
        return anmelden(name, breite);
    }

    private Page anmelden(String name, int breite) {
        Page seite = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 900).setLocale("de-CH")
                .setPermissions(List.of("clipboard-read", "clipboard-write"))).newPage();
        seite.navigate(url("/login.html?weg=passwort")); // several ways are on: the page would ask first
        seite.fill("#username", name);
        seite.fill("#password", PASSWORT);
        seite.locator("#password").press("Enter");
        seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
        seite.waitForLoadState();
        seite.onConsoleMessage(m -> {
            if ("error".equals(m.type())) {
                jsFehler.add(m.text());
            }
        });
        seite.onPageError(jsFehler::add);
        return seite;
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }
}
