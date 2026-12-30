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
import ch.plaintext.mcpfreigabe.McpWerkzeugVerzeichnis;
import ch.plaintext.testsupport.EmbeddedPg;
import ch.plaintext.verbindung.Verbindungen;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;

/**
 * Karte 3403: {@code api-token.html} in the running application: create, one-time display, renew, revoke, old address,
 * CSRF, foreign token, French. Invented data only. Screenshots: {@code target/api-token-seite/}, never with a token in them.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.mcp.bearer-filter.enabled=true", "plaintext.mcp.bearer-filter.validation=DATABASE"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiTokenSeitePlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";
    private static final DateTimeFormatter TAG = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "apitokenseiteplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired ApiTokenService service;
    @Autowired ApiTokenRepository tokens;
    @MockitoSpyBean McpWerkzeugVerzeichnis verzeichnis;
    @MockitoBean Verbindungen verbindungen;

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
    void erstellenErneuernWiderrufen(String modus, int breite) {
        doReturn(Map.of("anwendung", List.of(), "modul-kalender", List.of())).when(verzeichnis).werkzeugeJeGruppe();
        jsFehler.clear();
        String name = "anna.muster." + modus + breite + "@example.ch";
        Page seite = angemeldet(name, modus, "de", breite, "USER", "ADMIN");
        seite.navigate(url("/api-token.xhtml?a=b"));
        assertTrue(seite.url().endsWith("/api-token.html?a=b"), seite.url());
        assertThat(seite.locator(".pt-leer")).isVisible();
        assertThat(seite.locator("#kalender")).isVisible();
        assertEquals("api-token.html", seite.locator(".layout-menu [aria-current=page]").getAttribute("href"));

        beispiele(name);
        seite.navigate(url("/api-token.html"));
        Locator zeilen = seite.locator("#tokens > details");
        assertThat(zeilen.locator("strong")).hasText(new String[]{"Buchhaltung Export", "Claude Laptop", "Test Wetterstation"});
        assertThat(zeilen.locator(".pt-chip")).hasText(new String[]{"läuft in 4 Tagen ab", "noch 60 Tage", "abgelaufen"});
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        bild(seite, "liste", modus, breite);

        // create
        seite.click("#neu");
        Locator dialog = seite.locator("dialog[data-pt-dialog]");
        assertThat(seite.locator("#name")).isFocused();
        assertThat(seite.locator("[data-pt-ablauf]")).hasText("Läuft ab am " + TAG.format(LocalDate.now().plusDays(90)) + ".");
        assertThat(seite.locator("#tage")).isHidden();
        assertEquals(true, seite.evaluate("""
                () => { const d = document.querySelector('.pt-dialog'), r = d.querySelector('#formular > .pt-reihe:last-child').getBoundingClientRect();
                    return r.top > 0 && r.bottom <= innerHeight; }"""), "buttons visible without scrolling");
        bild(seite, "neu", modus, breite);
        seite.fill("#name", "Test Wetterstation");
        dialog.locator("label", new Locator.LocatorOptions().setHasText("Andere")).click();
        seite.fill("#tage", "400");
        dialog.locator("button[value=erstellen]").click();
        assertThat(seite.locator("#jwt")).hasCount(0);
        dialog.locator("label", new Locator.LocatorOptions().setHasText("1 Jahr")).click(); // the hidden invalid field must not hold the form back
        dialog.locator("button[value=erstellen]").click();
        assertThat(dialog.locator(".pt-feldfehler")).containsText("Diesen Namen hat schon eines Ihrer Tokens");
        assertThat(dialog.locator("input[value='365']")).isChecked();

        seite.fill("#name", "Wetterstation");
        dialog.locator("label", new Locator.LocatorOptions().setHasText("Lesen und ändern")).click();
        dialog.locator("label", new Locator.LocatorOptions().setHasText("Andere")).click();
        seite.fill("#tage", "10");
        assertThat(seite.locator("[data-pt-ablauf]")).hasText("Läuft ab am " + TAG.format(LocalDate.now().plusDays(10)) + ".");
        seite.click("#module > summary");
        seite.fill("[data-pt-filter]", "kal");
        assertThat(seite.locator(".pt-haken:visible")).hasText("modul-kalender");
        seite.locator(".pt-haken:visible").click();
        assertThat(seite.locator("#module .pt-mit-wahl")).isVisible();
        dialog.locator("button[value=erstellen]").click();

        // one-time display
        assertThat(seite.locator("#jwt")).isVisible();
        String jwt = seite.locator("#jwt").inputValue();
        assertTrue(service.validateToken(jwt).isPresent(), "the shown token works");
        ApiToken neu = nachName(name, "Wetterstation");
        assertEquals("WRITE", neu.getScope());
        assertEquals("modul-kalender", neu.getMcpModule());
        assertEquals(LocalDate.now().plusDays(10), neu.getExpiresAt().toLocalDate());
        seite.click("[data-pt-kopie=jwt]");
        assertThat(seite.locator("[data-pt-kopie=jwt]")).hasText("Kopiert");
        assertEquals(jwt, seite.evaluate("navigator.clipboard.readText()"));
        seite.locator("#einmal summary").click();
        assertThat(seite.locator("#curl")).containsText(jwt);
        seite.evaluate("() => { document.querySelector('#jwt').value = 'eyJ-BEISPIEL-kein-echtes-Token'; document.querySelector('#curl').textContent = 'curl -H \"Authorization: Bearer eyJ-BEISPIEL\" …'; }");
        bild(seite, "einmal", modus, breite);
        seite.reload();
        assertThat(seite.locator("#jwt")).hasCount(0);
        assertFalse(seite.content().contains(jwt), "gone after F5");
        seite.goBack();
        assertThat(seite.locator("#tokens")).isVisible();
        assertThat(seite.locator("body")).not().containsText(jwt); // gone after going back; waits while the page is loading

        // renew: same rights, the old one stops
        seite.navigate(url("/api-token.html"));
        Locator zeile = zeilen.filter(new Locator.FilterOptions().setHas(seite.locator("strong", new Page.LocatorOptions().setHasText("Wetterstation")))).first();
        zeile.locator("summary").click();
        assertThat(zeile.locator(".pt-daten")).containsText("Lesen und ändern (WRITE)");
        bild(seite, "offen", modus, breite);
        zeile.locator("button", new Locator.LocatorOptions().setHasText("Erneuern")).click();
        bild(seite, "rueckfrage", modus, breite);
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator("#pt-dialog-titel")).hasText("Ihr Token ist erneuert");
        String zweites = seite.locator("#jwt").inputValue();
        assertTrue(service.validateToken(jwt).isEmpty(), "old token refused");
        assertTrue(service.validateToken(zweites).isPresent());
        assertEquals("modul-kalender", nachName(name, "Wetterstation").getMcpModule());
        dialog.locator("[data-pt-schliessen]").last().click();
        assertThat(seite.locator("#jwt")).hasCount(0);

        // revoke
        zeile.locator("summary").click();
        zeile.locator("button", new Locator.LocatorOptions().setHasText("Widerrufen")).click();
        seite.click("#pt-rueckfrage button[value=nein]");
        assertThat(zeilen).hasCount(4);
        zeile.locator("button", new Locator.LocatorOptions().setHasText("Widerrufen")).click();
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Token widerrufen");
        assertThat(zeilen).hasCount(3);
        assertTrue(service.validateToken(zweites).isEmpty(), "revoked");
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void nurMitCsrfNurEigeneUndNurErlaubteStufen() {
        String fremd = "beat.beispiel@example.ch";
        benutzer(fremd, "light", "de", "USER");
        beispiele(fremd);
        Page seite = angemeldet("cora.muster@example.ch", "light", "fr", 390, "USER");
        var http = seite.context().request();
        seite.navigate(url("/api-token.html?aktion=neu"));
        assertThat(seite.locator("h1")).hasText("Jetons API");
        assertThat(seite.locator("input[name=scope]")).hasCount(1);
        String csrf = (String) seite.evaluate("document.querySelector('#formular input[name=_csrf]').value");
        long id = nachName(fremd, "Claude Laptop").getId();

        assertEquals(403, http.post(url("/api-token.html"), formular("aktion", "erstellen", "name", "x")).status());
        assertEquals(404, http.post(url("/api-token.html"), formular("aktion", "widerrufen", "id", "" + id, "_csrf", csrf)).status());
        assertEquals(404, http.post(url("/api-token.html"), formular("aktion", "erneuern", "id", "" + id, "_csrf", csrf)).status());
        assertFalse(nachName(fremd, "Claude Laptop").isInvalidated());

        var antwort = http.post(url("/api-token.html"), formular("aktion", "erstellen", "name", "x", "scope", "ADMIN", "_csrf", csrf));
        assertFalse(antwort.text().contains("id=\"jwt\""));
        antwort = http.post(url("/api-token.html"), formular("aktion", "erstellen", "name", "x", "scope", "READ", "_csrf", csrf));
        assertTrue(antwort.text().contains("id=\"jwt\""), "positive check");
        assertEquals("no-store", antwort.headers().get("cache-control"));
        seite.context().close();

        Page anonym = browser.newPage();
        anonym.navigate(url("/api-token.html"));
        assertTrue(anonym.url().contains("login"), anonym.url());
        anonym.close();
    }

    private void beispiele(String benutzer) {
        beispiel(benutzer, "Claude Laptop", "ADMIN", 60);
        beispiel(benutzer, "Buchhaltung Export", "WRITE", 4);
        beispiel(benutzer, "Test Wetterstation", "READ", -12);
    }

    private void beispiel(String benutzer, String name, String scope, int tage) {
        service.createToken(userRepository.findByUsername(benutzer).getId(), "default", name, benutzer, 90, scope);
        ApiToken t = nachName(benutzer, name);
        t.setExpiresAt(LocalDateTime.now().plusDays(tage));
        tokens.save(t);
    }

    private ApiToken nachName(String benutzer, String name) {
        return service.getAllTokens(userRepository.findByUsername(benutzer).getId(), "default").stream()
                .filter(t -> name.equals(t.getTokenName())).findFirst().orElseThrow();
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
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/api-token-seite", name + "-" + modus + "-" + breite + ".png")));
    }

    private void benutzer(String name, String modus, String sprache, String... rollen) {
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setMandat("default");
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
