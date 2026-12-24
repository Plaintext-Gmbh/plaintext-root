/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.apitoken.ApiTokenService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3059: after a password change «Mein Konto» lists the API tokens of all tenants of the account, revokes only the
 * chosen one and closes the question with «Übrige Tokens behalten». Screenshot: {@code target/passwortwechsel/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PasswortwechselPlaywrightIT {

    private static final String BENUTZER = "pw-wechsel@example.invalid";
    private static final String ALT = "Playwright-2026!";
    private static final String NEU = "Playwright-2027!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "passwortwechselplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ApiTokenService tokens;

    private Playwright playwright;
    private Browser browser;
    private Long userId;

    @BeforeAll
    void start() {
        try {
            playwright = Playwright.create();
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
        } catch (RuntimeException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Chromium not installed: " + e.getMessage());
        }
        MyUserEntity user = new MyUserEntity();
        user.setUsername(BENUTZER);
        user.setPassword(passwordEncoder.encode(ALT));
        user.addRole("USER");
        user.setMandat("default");
        userId = userRepository.save(user).getId();
        tokens.createToken(userId, "default", "bleibt", BENUTZER, 30, "READ");
        tokens.createToken(userId, "zweiter", "unbekannt", BENUTZER, 30, "READ");
    }

    @AfterAll
    void ende() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    @Test
    void zeigtTokensUndWiderruftNurDasGewaehlte() {
        Page seite = browser.newPage();
        seite.navigate(url("/login.html"));
        seite.fill("#username", BENUTZER);
        seite.fill("#password", ALT);
        seite.locator("#password").press("Enter");
        seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
        seite.navigate(url("/myuser.html"));
        Locator frage = seite.locator("#fm\\:tokenFrage");
        assertEquals(0, frage.count(), "ohne Passwortwechsel keine Frage");

        seite.fill("#fm\\:currentPassword", ALT);
        seite.fill("#fm\\:newPassword", NEU);
        seite.fill("#fm\\:confirmPassword", NEU);
        seite.click("button:has-text('Passwort ändern')");
        frage.waitFor();
        Locator zeilen = seite.locator("#fm\\:tokenListe_data > tr");
        assertEquals(2, zeilen.count());
        seite.screenshot(new Page.ScreenshotOptions().setFullPage(true)
                .setPath(Path.of("target/passwortwechsel", "tokenfrage.png")));

        zeilen.filter(new Locator.FilterOptions().setHasText("zweiter")).locator("button").click();
        seite.locator(".ui-confirmdialog-yes").first().click();
        seite.waitForCondition(() -> zeilen.count() == 1);
        assertTrue(zeilen.first().innerText().contains("bleibt"));

        seite.click("button:has-text('Übrige Tokens behalten')");
        frage.waitFor(new Locator.WaitForOptions().setState(com.microsoft.playwright.options.WaitForSelectorState.DETACHED));
        assertEquals(java.util.List.of("bleibt"), tokens.getAktiveTokensAllerMandate(userId).stream()
                .map(ch.plaintext.apitoken.ApiToken::getTokenName).toList());
    }

    /** Karte 3189: die Meldung aus der Backing Bean erscheint in der Sprache des Benutzers. */
    @Test
    void meldungErscheintAufFranzoesisch() {
        MyUserEntity user = new MyUserEntity();
        user.setUsername("meldung-fr@example.ch");
        user.setPassword(passwordEncoder.encode(ALT));
        user.addRole("USER");
        user.setMandat("default");
        userRepository.save(user);
        try (var kontext = browser.newContext()) {
            Page seite = kontext.newPage();
            seite.navigate(url("/login.html"));
            seite.fill("#username", user.getUsername());
            seite.fill("#password", ALT);
            seite.locator("#password").press("Enter");
            seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
            seite.click("#i18n-lang-button");
            seite.locator("#i18n-lang-dropdown a").filter(new Locator.FilterOptions().setHasText("FR")).click();
            seite.locator("#i18n-lang-button:not([title='Sprache wechseln'])").waitFor();
            seite.navigate(url("/myuser.html"));

            seite.fill("#fm\\:currentPassword", "falsch-" + ALT);
            seite.fill("#fm\\:newPassword", NEU);
            seite.fill("#fm\\:confirmPassword", NEU);
            seite.click("button:has-text('Changer le mot de passe')");
            Locator meldung = seite.locator(".ui-growl-item").first();
            meldung.waitFor();
            seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/passwortwechsel", "meldung-fr.png")));
            assertTrue(meldung.innerText().replaceAll("\\s+", " ").contains("Erreur Le mot de passe actuel n'est pas correct."), meldung.innerText());
        }
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }
}
