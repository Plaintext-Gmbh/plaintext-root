/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3360: login.html with the password of a known account. The pages themselves: {@link AllPagesSmokePlaywrightIT}. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false",
        "plaintext.cron.default-enabled=false",
        "plaintext.cron.default-startup=false"})
@ActiveProfiles("test")
class PasswortAnmeldungPlaywrightIT {

    private static final String BENUTZER = "pw-anmeldung";
    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "passwortanmeldungplaywrightit");
    }

    @LocalServerPort
    int port;
    @Autowired
    MyUserRepository userRepository;
    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void falschesKennwortBleibtDraussen_richtigesKommtHinein() {
        if (userRepository.findByUsername(BENUTZER) == null) {
            MyUserEntity user = new MyUserEntity();
            user.setUsername(BENUTZER);
            user.setMandat("default");
            user.setPassword(passwordEncoder.encode(PASSWORT));
            user.addRole("USER");
            userRepository.save(user);
        }
        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true))) {
            Page page = browser.newPage();

            anmelden(page, "falsch-" + PASSWORT);
            page.waitForURL("**/login.html?error=true");
            page.navigate(url("/myuser.html"));
            assertTrue(page.url().contains("login"), "falsches Kennwort öffnete " + page.url());

            anmelden(page, PASSWORT);
            page.waitForURL(u -> !u.contains("login"));
            assertEquals(200, page.navigate(url("/myuser.html")).status());
            assertTrue(page.url().contains("/myuser.html"), "angemeldet, aber umgeleitet nach " + page.url());
        }
    }

    private void anmelden(Page page, String passwort) {
        page.navigate(url("/login.html"));
        page.fill("#username", BENUTZER);
        page.fill("#password", passwort);
        page.locator("#password").press("Enter");
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }
}
