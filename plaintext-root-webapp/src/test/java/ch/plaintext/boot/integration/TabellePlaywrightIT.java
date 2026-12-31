/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import beispiel.TabellenSeite;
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
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3446: the adjustable table without JSF in the running application, with 3000 rows: sort, filter, panel, drag, keyboard,
 * paging, phone. {@link TabellenSeite} is the page. Screenshots: {@code target/tabelle/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.menu.scan-package=ch.plaintext,beispiel",
        "server.servlet.session.cookie.secure=false", // WebKit drops secure cookies on http://localhost, Chromium does not
        "joinfaces.faces-servlet.url-mappings=*.jsf,*.xhtml,*.html"})
@ActiveProfiles("test")
@Import(TabellenSeite.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TabellePlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "tabelleplaywrightit");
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

    private Page offen(String name, String modus, int breite, String... rollen) {
        Page seite = angemeldet(browser, name, "default", modus, breite, rollen);
        seite.navigate(url("/beispieltabelle.html"));
        return seite;
    }

    private static Locator zeilen(Page seite) {
        return seite.locator(".pt-ts tbody tr");
    }

    private static List<String> koepfe(Page seite) {
        return seite.locator(".pt-ts thead th").evaluateAll("a => a.map(t => t.dataset.spalte)") instanceof List<?> l
                ? l.stream().map(String::valueOf).toList() : List.of();
    }

    @Test
    void sortierenFilternUndBlaetternOhneSpurenInDerAdresse() {
        Page seite = offen("tab-filter", "light", 1440, "USER", "BEISPIEL");
        assertThat(zeilen(seite)).hasCount(20);
        assertThat(seite.locator(".pt-blaettern")).hasCount(1);
        assertFalse(seite.content().contains("geheim-"), "Spalte ohne Recht steht nirgends");

        seite.locator("#beispieltabelle-name-filter").pressSequentially("zoë", new Locator.PressSequentiallyOptions().setDelay(120));
        assertThat(zeilen(seite)).hasCount(1);
        assertThat(seite.locator("#beispieltabelle-name-filter")).isFocused();
        assertThat(seite.locator("#beispieltabelle-name-filter")).hasValue("zoë");
        assertEquals(url("/beispieltabelle.html"), seite.url());
        seite.click("#beispieltabelle-filter-loeschen");
        assertThat(zeilen(seite)).hasCount(20);

        seite.click("#beispieltabelle-ort-filter-knopf");
        Locator liste = seite.locator("#beispieltabelle-ort-filter");
        assertThat(liste).isVisible();
        assertThat(liste.locator("input[type=search]")).isFocused();
        liste.getByText("Genf").click();
        bild(seite, "auswahl", "light", 1440);
        seite.keyboard().press("Escape");
        assertThat(seite.locator(".pt-ts-gefiltert")).containsText("1000");

        seite.click("#beispieltabelle-id-sort");
        assertThat(seite.locator("th[data-spalte=id]")).hasAttribute("aria-sort", "ascending");
        seite.click("#beispieltabelle-id-sort");
        assertThat(seite.locator("th[data-spalte=id]")).hasAttribute("aria-sort", "descending");
        assertThat(zeilen(seite).first().locator("td").first()).hasText("2999");
        seite.click("#beispieltabelle-unten-naechste");
        assertThat(seite.locator(".pt-blaettern span")).hasText("2 / 50 (1000)");
        seite.goBack();
        seite.waitForURL("**/beispieltabelle.html");
        seite.locator("#beispieltabelle-unten-zeilen").selectOption("50");
        assertThat(zeilen(seite)).hasCount(50);
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void einrichtenMitTastaturUndMausUeberlebtDieAnmeldung() {
        Page seite = offen("tab-einrichten", "light", 1440, "USER", "BEISPIEL");
        assertEquals(List.of("id", "name", "ort", "eintritt", "aktion"), koepfe(seite));
        seite.locator("#beispieltabelle-oeffnen").focus();
        seite.keyboard().press("Enter");
        seite.locator("#beispieltabelle-ort-vor").focus();
        seite.keyboard().press("Enter");
        assertThat(seite.locator("th").nth(1)).hasAttribute("data-spalte", "ort");
        assertThat(seite.locator("#beispieltabelle-ort-vor")).isFocused();
        assertThat(seite.locator(".pt-ts-panel")).hasAttribute("open", "open");

        seite.locator("#beispieltabelle-eintritt-an").press("Space");
        assertThat(seite.locator("th[data-spalte=eintritt]")).hasCount(0);
        assertThat(seite.locator("#beispieltabelle-name-an")).isDisabled();

        seite.fill("#beispieltabelle-name-breite", "300");
        seite.locator("#beispieltabelle-name-breite").press("Enter");
        assertThat(seite.locator("th[data-spalte=name]")).hasJSProperty("offsetWidth", 328);

        var griff = seite.locator("th[data-spalte=name] [data-pt-ts-griff]").boundingBox();
        seite.mouse().move(griff.x + 6, griff.y + 10);
        seite.mouse().down();
        seite.mouse().move(griff.x + 56, griff.y + 10);
        seite.waitForResponse(r -> r.url().endsWith("/beispieltabelle.html") && r.status() == 200, () -> seite.mouse().up());
        assertThat(seite.locator("#beispieltabelle-name-breite")).hasValue("350");
        assertThat(seite.locator("th[data-spalte=name]")).hasJSProperty("offsetWidth", 378);

        seite.locator("th[data-spalte=id] .pt-ts-sort span").dragTo(seite.locator("th[data-spalte=name] .pt-ts-sort span"));
        assertThat(seite.locator("th").nth(2)).hasAttribute("data-spalte", "id");
        bild(seite, "bereich", "light", 1440);

        seite.fill("#beispieltabelle-profil-name", "Kurz");
        seite.click("#beispieltabelle-profil-neu");
        assertThat(seite.locator(".pt-meldung strong")).hasText("Profil angelegt");
        assertThat(seite.locator("#beispieltabelle-profil")).hasValue("Kurz");
        seite.context().close();

        Page spaeter = offen("tab-einrichten", "light", 1440, "USER", "BEISPIEL");
        assertEquals(List.of("ort", "name", "id", "aktion"), koepfe(spaeter));
        assertThat(spaeter.locator("th[data-spalte=name]")).hasJSProperty("offsetWidth", 378);
        assertEquals(List.of(), jsFehler);
        spaeter.context().close();
    }

    @Test
    void schreibenNurMitCsrfTokenUndRolle() {
        Page seite = offen("tab-csrf", "light", 1440, "USER", "BEISPIEL");
        assertEquals(403, seite.context().request().post(url("/beispieltabelle.html"),
                formular("aktion", "tabelle", "tabelle", "beispieltabelle", "was", "alle-aus")).status());
        seite.reload();
        assertEquals(5, koepfe(seite).size());
        seite.context().close();
        Page root = offen("tab-root", "light", 1440, "ROOT", "BEISPIEL");
        assertTrue(koepfe(root).contains("lohn"));
        root.context().close();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void aussehen(String modus, int breite) {
        Page seite = offen("tab-" + modus + breite, modus, breite, "USER", "BEISPIEL");
        bild(seite, "liste", modus, breite);
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        seite.click("#beispieltabelle-oeffnen");
        assertThat(seite.locator("#beispieltabelle-name-sort")).isVisible();
        seite.click("#beispieltabelle-name-sort");
        assertThat(seite.locator("th[data-spalte=name]")).hasAttribute("aria-sort", "ascending");
        assertThat(seite.locator(".pt-ts-panel")).hasAttribute("open", "open");
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen mit Bereich");
        seite.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/tabelle", "offen-" + modus + "-" + breite + ".png")));
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @ParameterizedTest
    @CsvSource({"en, Set up table", "fr, Configurer le tableau", "it, Configura la tabella"})
    void sprachen(String sprache, String titel) {
        Page seite = offen("tab-" + sprache, "light", 1440, "USER", "BEISPIEL");
        seite.click("#i18n-lang-button");
        seite.locator("#i18n-lang-dropdown button[lang=" + sprache + "]").click();
        assertThat(seite.locator("#beispieltabelle-oeffnen")).hasAttribute("title", titel);
        seite.context().close();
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
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/tabelle", name + "-" + modus + "-" + breite + ".png")));
    }

    private void benutzer(String name, String mandat, String modus, String... rollen) {
        if (userRepository.findByUsername(name) != null) {
            return;
        }
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setMandat(mandat);
        List.of(rollen).forEach(user::addRole);
        userRepository.save(user);
        UserPreference wahl = new UserPreference();
        wahl.setUniqueId(name);
        wahl.setDarkMode(modus);
        einstellungen.save(wahl);
    }

    private Page angemeldet(Browser mit, String name, String mandat, String modus, int breite, String... rollen) {
        benutzer(name, mandat, modus, rollen);
        Page seite = mit.newContext(new Browser.NewContextOptions().setViewportSize(breite, 900).setLocale("en-US")).newPage();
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
