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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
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
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3042: page «Startseite» in the browser — type per language, preview, choose, save, «Home» shows the same,
 * reset. Screenshots (light, dark, phone) go to {@code target/startseite-setup/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StartseiteSetupPlaywrightIT {

    private static final String ROOT = "pw-startseite-root";
    private static final String PASSWORT = "Playwright-2026!";
    private static final String TEXT = """
            <section class="pt-start-held"><div><h1>Willkommen</h1><p>Ein Satz zum Nutzen.</p>
            <div class="pt-start-knoepfe"><a class="pt-start-knopf" href="myuser.html">Loslegen</a></div></div></section>
            <script>boese()</script><form action="/x"><input name="boese"></form><img src="https://boese.example/x.png">""";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "startseitesetupplaywrightit");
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
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Chromium not installed: " + e.getMessage());
        }
        MyUserEntity user = new MyUserEntity();
        user.setUsername(ROOT);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.addRole("ROOT");
        user.setMandat("default");
        userRepository.save(user);
    }

    @AfterAll
    void ende() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    @Test
    @DisplayName("Schreiben, Vorschau, Speichern, Home zeigt dasselbe; Zuruecksetzen fuehrt zum Dashboard")
    void gestaltenUndZuruecksetzen() {
        Page seite = angemeldet("light", 1440);
        seite.navigate(url("/setup.html"));
        assertThat(seite.locator(".pt-auswahl:has(#seite) input")).hasAttribute("placeholder", "Wie konfiguriert (index.html)");
        oeffne(seite);
        seite.fill(id("text_de"), TEXT);
        seite.click(id("zeigen_de"));
        seite.locator(id("vorschau_de") + " h1").waitFor();
        assertEquals(TEXT, seite.locator(id("text_de")).inputValue(), "der getippte Text bleibt stehen");
        String vorschau = seite.locator(id("vorschau_de")).innerHTML().strip();
        assertTrue(vorschau.contains("pt-start-knopf") && !vorschau.contains("boese"), vorschau);
        // Ein Tab ohne eigene Vorschau: der Text muss beim Speichern trotzdem mitkommen.
        seite.click("#sprache_en > summary");
        seite.fill(id("text_en"), "<h1>Welcome</h1>");

        waehle(seite, "home.html");
        seite.click(id("startseiteSpeichern"));
        assertThat(seite.locator("#einst-hinweis")).containsText("gespeichert");
        bild(seite, "hell-1440");

        seite.navigate(url("/setup.html"));
        oeffne(seite);
        assertEquals("<h1>Welcome</h1>", seite.locator(id("text_en")).inputValue());
        assertEquals("home.html", seite.locator(id("seite")).inputValue());

        seite.navigate(url("/"));
        assertTrue(seite.url().endsWith("/home.html"), seite.url());
        assertEquals(vorschau, seite.locator(".card.pt-start").innerHTML().strip(), "Vorschau gleich wie die Anzeige");

        Page handy = angemeldet("light", 390);
        handy.navigate(url("/setup.html"));
        oeffne(handy);
        bild(handy, "handy-390");
        assertEquals("", handy.evaluate("""
                [...document.querySelectorAll('.pt-einst, .pt-einst *')]
                    .filter(e => e.checkVisibility() && e.getBoundingClientRect().right > window.innerWidth + 1)
                    .map(e => e.tagName + '.' + e.className).join(' ')"""), "Handy: kein Querlaufen");
        Page dunkel = angemeldet("dark", 1440);
        dunkel.navigate(url("/setup.html"));
        oeffne(dunkel);
        assertEquals("dark", dunkel.locator("html").getAttribute("data-theme"));
        bild(dunkel, "dunkel-1440");

        seite.navigate(url("/setup.html"));
        oeffne(seite);

        seite.click(id("zuruecksetzen"));
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator("#einst-hinweis")).containsText("Zurückgesetzt");
        assertEquals("", seite.locator(id("text_de")).inputValue());
        seite.navigate(url("/"));
        assertTrue(seite.url().endsWith("/index.html"), seite.url());
    }

    /** The field with search hides the selection it belongs to. */
    private static void waehle(Page seite, String wert) {
        seite.locator("#seite").evaluate("(s, w) => { s.value = w; s.dispatchEvent(new Event('change', {bubbles: true})); }", wert);
    }

    private static void oeffne(Page seite) {
        seite.click("#inhaltBereich > summary");
    }

    private Page angemeldet(String modus, int breite) {
        BrowserContext kontext = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 1000));
        kontext.addCookies(List.of(new Cookie("plaintext-theme", modus).setUrl(url("/"))));
        Page seite = kontext.newPage();
        seite.navigate(url("/login.html"));
        seite.fill("#username", ROOT);
        seite.fill("#password", PASSWORT);
        seite.locator("#password").press("Enter");
        seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
        return seite;
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }

    private static String id(String id) {
        return "#" + id;
    }

    private static void bild(Page seite, String name) {
        seite.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/startseite-setup", name + ".png")));
    }
}
