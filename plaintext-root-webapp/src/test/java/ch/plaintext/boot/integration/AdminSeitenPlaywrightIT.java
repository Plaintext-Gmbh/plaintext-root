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
import org.springframework.jdbc.core.JdbcTemplate;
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
import static org.junit.jupiter.api.Assertions.assertNull;

/** Karte 3448: small pages below Admin and Root without JSF. All names are invented. Screenshots: {@code target/adminseiten/}. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.baseurl=http://haupt.example", "plaintext.adressen.endung=-studio.example"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminSeitenPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "adminseitenplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired JdbcTemplate jdbc;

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

    private Page offen(String pfad, String name, String mandat, String modus, int breite, String... rollen) {
        Page seite = angemeldet(browser, name, mandat, modus, breite, rollen);
        seite.navigate(url(pfad));
        return seite;
    }

    private static void ja(Page seite) {
        seite.locator("#pt-rueckfrage button[value=ja]").click();
    }

    private void adresse(String adresse, String mandat, String status) {
        jdbc.update("INSERT INTO mandat_adresse (adresse, mandat, status, pruefwert, haupt, fehlversuche, erstellt_am) "
                + "VALUES (?, ?, ?, gen_random_uuid()::text, false, 0, now()) ON CONFLICT DO NOTHING", adresse, mandat, status);
    }

    private String status(String adresse) {
        return jdbc.queryForList("SELECT status FROM mandat_adresse WHERE adresse = ?", String.class, adresse).stream().findFirst().orElse(null);
    }

    private static Locator eintrag(Page seite, String name) {
        return seite.locator("#adressen details").filter(new Locator.FilterOptions().setHasText(name));
    }

    @Test
    void adressen_jedeAktionImEigenenMandat() {
        adresse("aktiv-studio.example", "alpha", "AKTIV");
        adresse("fremd-studio.example", "beta", "AKTIV");
        Page seite = offen("/mandat-adressen.html", "leitung-a@example.com", "alpha", "light", 1440, "ADMIN", "USER");
        assertThat(seite.locator("#adressen details")).hasCount(1);
        assertFalse(seite.content().contains("fremd-studio"));

        seite.fill("#name", "zwei--striche");
        seite.click("#hinzufuegen");
        assertThat(seite.locator("#inhalt .pt-meldung-fehler")).containsText("Erlaubt sind Kleinbuchstaben");
        assertThat(seite.locator("#name")).hasValue("zwei--striche");
        seite.fill("#name", "neu");
        seite.dblclick("#hinzufuegen"); // adds once
        assertThat(eintrag(seite, "neu-studio.example")).containsText("Wartet auf die Prüfung");
        assertThat(seite.locator("#name")).hasValue("");

        eintrag(seite, "aktiv-studio").locator("summary").click();
        eintrag(seite, "aktiv-studio").getByText("Als Hauptadresse").click();
        assertThat(eintrag(seite, "aktiv-studio").locator(".pt-chip-info")).hasText("Hauptadresse");

        eintrag(seite, "neu-studio").locator("summary").click();
        eintrag(seite, "neu-studio").getByText("Entfernen", new Locator.GetByTextOptions().setExact(true)).click();
        seite.locator("#pt-rueckfrage button[value=nein]").click();
        assertEquals("WARTET", status("neu-studio.example"));
        eintrag(seite, "neu-studio").getByText("Entfernen", new Locator.GetByTextOptions().setExact(true)).click();
        ja(seite);
        assertThat(eintrag(seite, "neu-studio")).hasCount(0);

        eintrag(seite, "aktiv-studio").locator("summary").click();
        eintrag(seite, "aktiv-studio").getByText("Entfernen", new Locator.GetByTextOptions().setExact(true)).click();
        ja(seite);
        assertThat(eintrag(seite, "aktiv-studio")).containsText("bleibt für Sie reserviert");
        assertThat(seite.locator("input[value=freigeben]")).hasCount(0);

        String token = seite.locator("input[name=_csrf]").first().inputValue();
        for (String aktion : List.of("pruefen", "hauptadresse", "entfernen", "freigeben")) {
            seite.context().request().post(url("/mandat-adressen.html"), formular("_csrf", token, "aktion", aktion, "name", "fremd-studio.example"));
            assertEquals("AKTIV", status("fremd-studio.example"), aktion);
        }
        seite.context().request().post(url("/mandat-adressen.html"), formular("_csrf", token, "aktion", "freigeben", "name", "aktiv-studio.example"));
        assertEquals("ENTFERNT", status("aktiv-studio.example"), "freigeben darf nur ROOT");
        assertEquals(403, seite.context().request().post(url("/mandat-adressen.html"), formular("aktion", "hinzufuegen", "name", "ohne")).status());
        assertEquals(List.of(), jsFehler);
        seite.context().close();

        Page root = offen("/mandat-adressen.html", "root-a@example.com", "alpha", "light", 1440, "ROOT", "USER");
        eintrag(root, "aktiv-studio").locator("summary").click();
        eintrag(root, "aktiv-studio").getByText("Reservierung aufheben").click();
        ja(root);
        assertThat(eintrag(root, "aktiv-studio")).hasCount(0);
        assertNull(status("aktiv-studio.example"));
        root.context().close();
    }

    @Test
    void deeplinks_tabelleUndErzeugen() {
        Page seite = offen("/deeplinks.html", "leitung-b@example.com", "default", "light", 1440, "ROOT", "USER");
        assertThat(seite.locator(".pt-ts tbody tr").first()).containsText("/deeplink?type=");
        String typ = seite.locator("#typ option").nth(1).getAttribute("value");
        seite.selectOption("#typ", typ);
        seite.selectOption("#mandat", "default");
        seite.fill("#id", "42");
        seite.click("#erzeugen button");
        assertThat(seite.locator("#link")).hasValue(java.util.regex.Pattern.compile("http://haupt\\.example/deeplink\\?type=" + typ + "&.*42.*"));
        assertThat(seite.locator("#typ")).hasValue(typ);
        seite.navigate(url("/deeplinks.html?typ=gibtsnicht&mandat=default&id=1"));
        assertThat(seite.locator("#inhalt .pt-meldung-fehler")).isVisible();
        assertThat(seite.locator("#link")).hasCount(0);
        seite.fill("#deeplinks-typ-filter", "gibtsnicht");
        assertThat(seite.locator(".pt-ts-gefiltert")).containsText(" 0 ");
        seite.context().close();
    }

    @Test
    void debug_verweistAufDieWerkzeuge() {
        Page seite = offen("/debug.html", "leitung-c@example.com", "default", "light", 1440, "ROOT", "USER");
        assertThat(seite.locator("#server")).hasText("http://haupt.example");
        // Four of the tools exist only with the profile dev, so the test checks the addresses and not the answers.
        assertEquals(List.of("/debug/menu-scan", "/debug/xhtml-resources", "/api-docs", "/debug/menu-registry-test", "/debug/mandate-menu-config"),
                seite.locator("#werkzeuge a").all().stream().map(a -> a.getAttribute("href")).toList());
        seite.context().close();
    }

    @Test
    void ohneRolleKeinZugriff_undAlteAdressenLeitenWeiter() {
        Page person = angemeldet(browser, "person-d@example.com", "default", "light", 1440, "USER");
        for (String pfad : List.of("/mandat-adressen.html", "/deeplinks.html", "/debug.html")) {
            person.navigate(url(pfad));
            assertThat(person.locator("#inhalt :is(#name, #typ, #werkzeuge)")).hasCount(0);
            assertEquals(403, person.context().request().get(url(pfad)).status(), pfad);
        }
        person.context().close();
        Page admin = angemeldet(browser, "admin-d@example.com", "default", "light", 1440, "ADMIN", "USER");
        assertEquals(403, admin.context().request().get(url("/deeplinks.html")).status());
        for (String name : List.of("mandat-adressen", "debug")) {
            admin.navigate(url("/" + name + ".xhtml"));
            assertEquals(url("/" + name + ".html"), admin.url());
        }
        admin.context().close();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void aussehen(String modus, int breite) {
        adresse("bild-studio.example", "bilder", "AKTIV");
        adresse("bild-zwei-studio.example", "bilder", "WARTET");
        Page seite = angemeldet(browser, "bild-" + modus + breite + "@example.com", "bilder", modus, breite, "ROOT", "ADMIN", "USER");
        for (String name : List.of("mandat-adressen", "deeplinks", "debug")) {
            seite.navigate(url("/" + name + ".html"));
            if (name.equals("mandat-adressen")) {
                seite.locator("#adressen summary").first().click();
            }
            bild(seite, name, modus, breite);
            assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), name + ": kein Querscrollen");
        }
        assertEquals(List.of(), jsFehler);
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
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/adminseiten", name + "-" + modus + "-" + breite + ".png")));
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
        seite.setDefaultTimeout(8_000);
        return seite;
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }
}
