/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.apitoken.ApiToken;
import ch.plaintext.apitoken.ApiTokenRepository;
import ch.plaintext.apitoken.ApiTokenService;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3448: the pages of the menus Admin and Root without JSF in the running application, one application for all of them:
 * use, roles, CSRF, foreign tenant, phone. Invented data only. Screenshots: {@code target/token-und-sitzung-seiten/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TokenUndSitzungSeitenPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "tokenundsitzungseitenplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired ApiTokenService service;
    @Autowired ApiTokenRepository tokens;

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

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void apiTokensInvalidieren(String modus, int breite) {
        jsFehler.clear();
        String mandat = "tokens" + modus + breite;
        Page seite = angemeldet("anna.muster@" + mandat + ".example.ch", modus, "de", breite, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/admin-api-token.xhtml"));
        assertTrue(seite.url().endsWith("/admin-api-token.html"), seite.url());
        assertThat(seite.locator(".pt-leer")).containsText("in diesem Mandat");
        assertEquals("admin-api-token.html", seite.locator(".layout-menu [aria-current=page]").getAttribute("href"));

        token(mandat, "Claude Laptop", 60);
        token(mandat, "Buchhaltung Export", 4);
        token(mandat, "Test Wetterstation", -12);
        token(mandat + "x", "Fremdes Mandat", 60);
        seite.navigate(url("/admin-api-token.html"));
        Locator zeilen = seite.locator("#pt-ts-adminApiToken tbody tr");
        assertThat(zeilen).hasCount(3);
        assertThat(zeilen.locator(".pt-chip-fehler")).hasText("Abgelaufen");
        assertThat(zeilen.locator(".pt-chip-warnung")).hasCount(1);
        assertThat(seite.locator("main")).not().containsText("Fremdes Mandat");
        ohneQuerscrollen(seite);
        bild(seite, "admin-api-token", modus, breite);

        Locator knopf = seite.getByLabel("Claude Laptop: Token invalidieren");
        knopf.click();
        assertThat(seite.locator("#pt-rueckfrage")).containsText("«Claude Laptop» von Benutzer beat@example.ch");
        seite.click("#pt-rueckfrage button[value=nein]");
        assertThat(zeilen).hasCount(3);
        knopf.click();
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Token wurde invalidiert.");
        assertThat(zeilen).hasCount(2);
        assertTrue(tokens.findByMandatAndDeletedOrderByCreatedAtDesc(mandat, false).stream().noneMatch(t -> "Claude Laptop".equals(t.getTokenName())));

        seite.navigate(url("/root-api-token.html"));
        assertThat(seite.locator("main")).containsText("Fremdes Mandat");
        assertThat(seite.locator("thead")).containsText("Mandat");
        ohneQuerscrollen(seite);
        bild(seite, "root-api-token", modus, breite);
        seite.getByLabel("Fremdes Mandat: Token invalidieren").first().click();
        assertThat(seite.locator("#pt-rueckfrage")).containsText("(Mandat: ");
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Token wurde invalidiert.");
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void apiTokensNurMitRolleCsrfUndImEigenenMandat() {
        long eigen = token("tokenrecht", "Eigenes", 60);
        long fremd = token("tokenfremd", "Fremdes", 60);
        Page admin = angemeldet("cora.muster@tokenrecht.example.ch", "light", "fr", 1440, "USER", "ADMIN");
        admin.navigate(url("/admin-api-token.html"));
        assertThat(admin.locator("h1")).hasText("Jetons API – aperçu du mandant");
        String csrf = csrf(admin);
        var http = admin.context().request();
        assertEquals(403, http.post(url("/admin-api-token.html"), formular("aktion", "invalidieren", "id", "" + eigen)).status());
        http.post(url("/admin-api-token.html"), formular("aktion", "invalidieren", "id", "" + fremd, "_csrf", csrf));
        assertFalse(http.get(url("/root-api-token.html")).text().contains("rootApiToken"));
        http.post(url("/root-api-token.html"), formular("aktion", "invalidieren", "id", "" + fremd, "_csrf", csrf));
        assertFalse(tokens.findById(fremd).orElseThrow().isInvalidated());
        assertFalse(tokens.findById(eigen).orElseThrow().isInvalidated());
        http.post(url("/admin-api-token.html"), formular("aktion", "invalidieren", "id", "" + eigen, "_csrf", csrf));
        assertTrue(tokens.findById(eigen).orElseThrow().isInvalidated(), "positive check");
        admin.context().close();

        Page ohne = angemeldet("dora.muster@tokenrecht.example.ch", "light", "de", 1440, "USER");
        assertFalse(ohne.context().request().get(url("/admin-api-token.html")).text().contains("adminApiToken"));
        ohne.context().close();
    }

    private long token(String mandat, String name, int tage) {
        service.createToken(4711L, mandat, name, "beat@example.ch", 90, "READ");
        ApiToken t = tokens.findByMandatAndDeletedOrderByCreatedAtDesc(mandat, false).stream()
                .filter(a -> name.equals(a.getTokenName())).findFirst().orElseThrow();
        t.setExpiresAt(LocalDateTime.now().plusDays(tage));
        return tokens.save(t).getId();
    }

    /** Neither the page nor a table: the buttons in the last column must be visible. */
    private static void ohneQuerscrollen(Page seite) {
        assertEquals("", seite.evaluate("[document.documentElement, ...document.querySelectorAll('.pt-ts-rahmen')].filter(e => e.scrollWidth > e.clientWidth)"
                + ".map(e => e.scrollWidth + ' > ' + e.clientWidth + ': ' + [...e.querySelectorAll('thead tr:first-child > *')].map(z => z.offsetWidth)).join()"), "kein Querscrollen");
    }

    private static String csrf(Page seite) {
        return (String) seite.evaluate("document.querySelector('main input[name=_csrf]').value");
    }

    private static RequestOptions formular(String... paare) {
        FormData daten = FormData.create();
        for (int i = 0; i < paare.length; i += 2) {
            daten.set(paare[i], paare[i + 1]);
        }
        return RequestOptions.create().setForm(daten);
    }

    private static void bild(Page seite, String name, String modus, int breite) {
        seite.waitForTimeout(400);
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/token-und-sitzung-seiten", name + "-" + modus + "-" + breite + ".png")));
    }

    /** The part after the @ decides the tenant, so that every test has its own. */
    private static String mandat(String name) {
        return name.substring(name.indexOf('@') + 1, name.indexOf(".example"));
    }

    private void benutzer(String name, String modus, String sprache, String... rollen) {
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setMandat(mandat(name));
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
        Page seite = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 900).setLocale("de-CH")
                .setPermissions(List.of("clipboard-read", "clipboard-write"))).newPage();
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
