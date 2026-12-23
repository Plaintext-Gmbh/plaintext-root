/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Karte 3086: Wahl des Benutzers vor Farbe der Instanz vor Vorgabe, gemessen im Browser gegen ein Instanz-Stylesheet,
 * das die Farbe wie slides mit {@code :root:root} und {@code !important} setzt; dazu die einmalige Auswahl.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false",
        "plaintext.cron.default-enabled=false",
        "plaintext.cron.default-startup=false",
        "plaintext.oberflaeche.farbwahl=true",
        "plaintext.oberflaeche.stylesheets[0]=/jakarta.faces.resource/instanz/farbe.css.xhtml"
})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FarbwahlPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";
    private static final String INSTANZ = "#2d2bfe";
    private static final String ORANGE = "#ff9800";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "farbwahlplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;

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
        for (String name : List.of("pw-farbe-wahl", "pw-farbe-ohne")) {
            MyUserEntity user = new MyUserEntity();
            user.setUsername(name);
            user.setPassword(passwordEncoder.encode(PASSWORT));
            user.addRole("ADMIN");
            user.addRole("USER");
            user.setMandat("default");
            userRepository.save(user);
        }
    }

    @AfterAll
    void ende() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }

    private void anmelden(Page page, String benutzer) {
        page.navigate(url("/login.html"));
        page.fill("#username", benutzer);
        page.fill("#password", PASSWORT);
        page.click("form.login-form button[type=submit]");
        page.waitForSelector("#layout-config", new Page.WaitForSelectorOptions()
                .setState(com.microsoft.playwright.options.WaitForSelectorState.ATTACHED));
    }

    private static String farbe(Page page) {
        return ((String) page.evaluate(
                "getComputedStyle(document.documentElement).getPropertyValue('--pt-primary-color').trim()")).toLowerCase();
    }

    @Test
    void wahlBleibtNachNeuladenSeitenwechselAnmeldenUndAmZweitenGeraet() {
        try (BrowserContext erstes = browser.newContext(); BrowserContext zweites = browser.newContext()) {
            Page page = erstes.newPage();
            anmelden(page, "pw-farbe-wahl");
            assertEquals(INSTANZ, farbe(page), "ohne Wahl gilt die Instanz");
            assertEquals(1, page.locator("#pt-farbwahl").count());

            assertEquals("rgb(255, 152, 0)", page.evaluate(
                    "getComputedStyle(document.querySelector('input[value=orange] + .pt-farbwahl-muster')).backgroundColor"));

            // nur Tastatur: Fokus liegt auf der ersten Farbe, zweimal Pfeil = Orange, Tab bis Übernehmen
            page.waitForFunction("document.activeElement && document.activeElement.name === 'pt-farbwahl'");
            page.keyboard().press("ArrowDown");
            page.keyboard().press("ArrowDown");
            assertEquals(ORANGE, farbe(page), "Vorschau");
            page.waitForResponse("**/api/preferences/save", () -> {
                page.keyboard().press("Tab");
                page.keyboard().press("Tab");
                page.keyboard().press("Enter");
            });
            assertEquals(0, page.locator("#pt-farbwahl").count());

            page.reload();
            assertEquals(ORANGE, farbe(page), "nach Neuladen");
            assertEquals(0, page.locator("#pt-farbwahl").count(), "nur einmal gefragt");
            page.navigate(url("/myuser.html"));
            assertEquals(ORANGE, farbe(page), "nach Seitenwechsel");

            page.evaluate("document.getElementById('logoutForm').submit()");
            page.waitForURL("**/login.html**");
            assertEquals("rgb(255, 152, 0)", page.evaluate(
                    "getComputedStyle(document.querySelector('form.login-form button[type=submit]')).backgroundColor"));
            anmelden(page, "pw-farbe-wahl");
            assertEquals(ORANGE, farbe(page), "nach erneutem Anmelden");

            // zweites Gerät mit altem Cookie: die gespeicherte Wahl gilt, das Cookie zieht nach
            zweites.addCookies(List.of(new Cookie("plaintext-color", "green").setUrl(url("/"))));
            Page seite2 = zweites.newPage();
            anmelden(seite2, "pw-farbe-wahl");
            assertEquals(ORANGE, farbe(seite2), "am zweiten Gerät");
            assertEquals("orange", zweites.cookies().stream().filter(c -> "plaintext-color".equals(c.name))
                    .findFirst().orElseThrow().value);
        }
    }

    @Test
    void ueberspringenLaesstDieInstanzfarbeAuchBeimWechselAufDunkel() {
        try (BrowserContext context = browser.newContext()) {
            Page page = context.newPage();
            anmelden(page, "pw-farbe-ohne");
            page.waitForResponse("**/api/preferences/farbwahl-ueberspringen", () -> page.keyboard().press("Escape"));
            page.reload();
            assertEquals(0, page.locator("#pt-farbwahl").count(), "nur einmal gefragt");
            assertEquals(INSTANZ, farbe(page));
            page.evaluate("changeDarkMode('dark')");
            assertEquals("#7271ff", farbe(page), "dunkle Instanzfarbe, nicht das Vorgabegrün");
        }
    }
}
