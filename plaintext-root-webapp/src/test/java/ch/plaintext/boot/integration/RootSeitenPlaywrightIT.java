/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.options.RequestOptions;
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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3448: the pages of the menus Admin and Root that left JSF, in the running application. Invented data only.
 * Screenshots: {@code target/root-seiten/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RootSeitenPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "rootseitenplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;

    private Playwright playwright;
    private Browser browser;
    private final List<String> jsFehler = new ArrayList<>();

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
    void leeren() {
        jsFehler.clear();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390"})
    void menuDiagnose(String modus, int breite) {
        Page seite = angemeldet("diagnose-" + modus + breite, modus, breite, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/menudiagnose.xhtml")); // the old address leads on
        assertTrue(seite.url().endsWith("/menudiagnose.html"), seite.url());
        assertEquals("menudiagnose.html", seite.locator(".layout-menu [aria-current=page]").getAttribute("href"));
        assertThat(seite.locator("#mandant")).hasText("default");
        assertThat(seite.locator("#anzahl")).hasText(java.util.regex.Pattern.compile("\\d+ / \\d+"));
        assertThat(seite.locator("#impersonate")).hasCount(0);
        assertThat(seite.locator(".pt-blaettern")).hasCount(2);
        ohneQuerscrollen(seite);
        bild(seite, "menudiagnose", modus, breite);

        Locator zeilen = seite.locator(".pt-ts tbody tr");
        if (breite > 640) { // the cards of a phone have no filter row
            seite.locator("#menudiagnose-menuepunkt-filter").fill("Root | Menüsteuerung");
            assertThat(zeilen).hasCount(1);
            assertThat(zeilen.first()).containsText("mandatemenu.html");
            assertThat(zeilen.first()).containsText("Root-Zweig");
            seite.click("#menudiagnose-filter-loeschen");
            assertThat(seite.locator(".pt-ts-gefiltert")).hasCount(0);
        }
        seite.click("#nurAusgeblendete");
        assertThat(seite.locator("#nurAusgeblendete")).isChecked();
        assertThat(zeilen.locator("td:last-of-type .pt-chip-ok")).hasCount(0);
        seite.click("#neuAuswerten");
        assertThat(seite.locator("#nurAusgeblendete")).isChecked();
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void menuDiagnoseNurFuerRootUndNurMitCsrf() {
        nurFuerRoot("/menudiagnose.html", "nur-ausgeblendete");
    }

    /** ADMIN gets neither the page nor the action, ROOT the action only with the CSRF token. */
    private void nurFuerRoot(String adresse, String aktion) {
        Page admin = angemeldet("admin" + adresse.replaceAll("\\W", "-"), "light", 1440, "USER", "ADMIN");
        String csrf = csrf(admin, "/api-token.html?aktion=neu");
        admin.navigate(url(adresse));
        assertThat(admin.locator(".pt-ts")).hasCount(0);
        assertEquals(403, admin.context().request().post(url(adresse), formular("aktion", aktion, "_csrf", csrf)).status());
        admin.context().close();

        Page root = angemeldet("root" + adresse.replaceAll("\\W", "-"), "light", 1440, "USER", "ADMIN", "ROOT");
        String eigenes = csrf(root, adresse);
        assertEquals(403, root.context().request().post(url(adresse), formular("aktion", aktion)).status());
        assertEquals(200, root.context().request().post(url(adresse), formular("aktion", aktion, "_csrf", eigenes)).status(), "positive check");
        root.context().close();
    }

    private String csrf(Page seite, String adresse) {
        seite.navigate(url(adresse));
        return (String) seite.evaluate("document.querySelector('#inhalt input[name=_csrf]').value");
    }

    private static RequestOptions formular(String... paare) {
        FormData daten = FormData.create();
        for (int i = 0; i < paare.length; i += 2) {
            daten.set(paare[i], paare[i + 1]);
        }
        return RequestOptions.create().setForm(daten);
    }

    private static void ohneQuerscrollen(Page seite) {
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
    }

    private static void bild(Page seite, String name, String modus, int breite) {
        seite.waitForTimeout(400);
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/root-seiten", name + "-" + modus + "-" + breite + ".png")));
    }

    private Page angemeldet(String name, String modus, int breite, String... rollen) {
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setMandat("default");
        List.of(rollen).forEach(user::addRole);
        userRepository.save(user);
        UserPreference wahl = new UserPreference();
        wahl.setUniqueId(name);
        wahl.setDarkMode(modus);
        wahl.setLanguage("de");
        einstellungen.save(wahl);
        Page seite = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 900).setLocale("de-CH")).newPage();
        seite.navigate(url("/login.html"));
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
