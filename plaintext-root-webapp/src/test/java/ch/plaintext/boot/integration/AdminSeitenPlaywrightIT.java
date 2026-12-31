/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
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

import static org.junit.jupiter.api.Assertions.assertTrue;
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

    private static final String MANDATE = "/mandate.html";
    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "adminseitenplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MandateMenuConfigRepository menueKonfigurationen;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired JdbcTemplate jdbc;
    @Autowired ch.plaintext.settings.ISettingsService settings;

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

    /** A secret is in no answer of the page, stays with an empty field and can be emptied on purpose; the dialog opens for shown entries only. */
    @Test
    void setup_geheimerWertBleibtVerborgen() {
        String wert = "streng-geheim-4711";
        settings.setSetting("probe.API-Token", "alpha", wert, "STRING", "Probe");
        settings.setSetting("probe.fremd", "beta", "von beta", "STRING", "Probe");
        Page seite = offen("/setup.html", "leitung-e@example.com", "alpha", "light", 1440, "ROOT", "USER");
        List<String> antworten = new ArrayList<>();
        seite.onResponse(r -> {
            if (r.url().contains("/setup.html") && r.status() == 200) {
                antworten.add(r.text());
            }
        });
        seite.locator("#erweitert > summary").click();
        seite.fill("#suche", "probe.");
        seite.click("#suchen");
        assertThat(seite.locator(".htmx-request")).hasCount(0);
        Locator zeile = seite.locator("#schluessel tbody tr");
        assertThat(zeile).hasCount(1);
        assertThat(zeile).containsText("gesetzt, verborgen");
        zeile.locator("a").first().click();
        assertThat(seite.locator("#wert")).hasValue("");
        seite.fill("#beschreibung", "Neuer Text");
        seite.click("#eintragSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("Einstellung gespeichert");
        assertEquals(wert, settings.getString("probe.API-Token", "alpha"), "leeres Feld lässt ihn stehen");
        assertThat(seite.locator("dialog[open]")).hasCount(0);
        zeile.locator("a").first().click();
        seite.check("#leeren");
        seite.dblclick("#eintragSpeichern"); // counts once
        assertThat(seite.locator("dialog[open]")).hasCount(0);
        assertThat(zeile).containsText("(leer)");
        assertThat(seite.locator("#einst-hinweis .pt-meldung-fehler")).hasCount(0);
        assertFalse(antworten.isEmpty());
        assertFalse(String.join("", antworten).contains(wert));

        seite.navigate(url("/setup.html?eintrag=beta%7Cprobe.fremd"));
        assertThat(seite.locator("dialog[open]")).hasCount(0);
        String token = seite.locator("input[name=_csrf]").first().inputValue();
        seite.context().request().post(url("/setup.html"), formular("_csrf", token, "aktion", "eintrag-loeschen", "key", "probe.fremd", "mandat", "beta"));
        assertEquals("von beta", settings.getString("probe.fremd", "beta"));
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void einstellungen_ohneRolleOderCsrfGehtNichts() {
        Page admin = offen("/admin-einstellungen.html", "admin-f@example.com", "alpha", "light", 1440, "ADMIN", "USER");
        String token = admin.locator("input[name=_csrf]").first().inputValue();
        for (String aktion : List.of("logo", "logo-entfernen", "sprache", "fusszeile")) {
            assertEquals(403, admin.context().request().post(url("/admin-einstellungen.html"), formular("_csrf", token, "aktion", aktion,
                    "thema", "light", "breite", "100", "hoehe", "40", "footerText", "x", "war_footerText", "")).status(), aktion);
        }
        for (String aktion : List.of("menue", "sitzungen", "anmeldung", "schalten", "eintrag", "eintrag-loeschen", "geheimnis", "startseite", "startseite-zuruecksetzen")) {
            assertEquals(403, admin.context().request().post(url("/setup.html"), formular("_csrf", token, "aktion", aktion, "schalter", "PASSWORT",
                    "key", "x", "mandat", "alpha")).status(), aktion);
        }
        assertNull(settings.getString("branding.footer.text", "alpha"));
        admin.context().close();

        Page person = angemeldet(browser, "person-f@example.com", "alpha", "light", 1440, "USER");
        assertEquals(403, person.context().request().get(url("/admin-einstellungen.html")).status());
        person.context().close();
        Page root = offen("/setup.html", "leitung-f@example.com", "alpha", "light", 1440, "ROOT", "USER");
        for (String pfad : List.of("/setup.html", "/admin-einstellungen.html")) {
            assertEquals(403, root.context().request().post(url(pfad), formular("aktion", "menue", "menueAlphabetisch", "true")).status(), pfad);
        }
        for (String alt : List.of("setup.xhtml", "settings.xhtml", "startseite-setup.xhtml", "startseite-setup.html")) {
            root.navigate(url("/" + alt));
            assertEquals(url("/setup.html"), root.url(), alt);
        }
        root.context().close();
    }

    /** What stands unsaved in another section stays; an expired session leads to the login and not into the section. */
    @Test
    void setup_abschnitteFuerSich() {
        Page seite = offen("/setup.html", "leitung-g@example.com", "alpha", "light", 1440, "ROOT", "USER");
        seite.locator("#erweitert > summary").click();
        seite.fill("#speicher", "angefangen");
        seite.click("#menueSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("Gespeichert");
        assertThat(seite.locator("#speicher")).hasValue("angefangen");
        seite.context().clearCookies();
        seite.click("#neuerEintrag");
        seite.waitForURL(u -> !u.contains("setup"));
        seite.context().close();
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

    private Page mandate(String name, String modus, int breite, String... rollen) {
        Page seite = angemeldet(browser, name, "default", modus, breite, rollen);
        seite.navigate(url(MANDATE));
        return seite;
    }

    private static Locator mandatEintrag(Page seite, String mandat) {
        return seite.locator("#mandate details").filter(new Locator.FilterOptions().setHasText(mandat));
    }

    private String mandat(String konto) {
        return userRepository.findByUsername(konto).getMandat();
    }

    @Test
    void mandate_erstellenZuordnenEntfernen() {
        benutzer("person-a@example.com", "default", "light", "USER");
        long id = userRepository.findByUsername("person-a@example.com").getId();
        Page seite = mandate("m-leitung-a@example.com", "light", 1440, "ROOT", "USER");
        assertThat(mandatEintrag(seite, "default").locator(".pt-chip-ok")).isVisible();
        assertThat(mandatEintrag(seite, "default").locator("button")).isDisabled();
        seite.fill("#name", "Neuland");
        seite.dblclick("#erstellen");
        assertThat(mandatEintrag(seite, "neuland")).hasCount(1);
        assertThat(seite.locator("#inhalt .pt-meldung-fehler")).hasCount(0); // a double click creates once

        seite.selectOption("#mandat-" + id, "neuland");
        assertThat(seite.locator("#inhalt .pt-meldung")).containsText("person-a@example.com");
        assertEquals("neuland", mandat("person-a@example.com"));
        mandatEintrag(seite, "neuland").locator("summary").click();
        mandatEintrag(seite, "neuland").locator("button").click();
        seite.locator("#pt-rueckfrage button[value=ja]").click();
        assertThat(seite.locator("#inhalt .pt-meldung-fehler")).containsText("1 Benutzer");

        seite.selectOption("#mandat-" + id, "");
        assertThat(seite.locator("#inhalt .pt-meldung")).containsText("aktualisiert"); // the answer closes the entry
        assertThat(seite.locator("#mandat-" + id)).hasValue("");
        mandatEintrag(seite, "neuland").locator("summary").click();
        mandatEintrag(seite, "neuland").locator("button").click();
        seite.locator("#pt-rueckfrage button[value=nein]").click();
        assertTrue(menueKonfigurationen.existsByMandateName("neuland"), "«Nein» entfernt nichts");
        mandatEintrag(seite, "neuland").locator("button").click();
        seite.locator("#pt-rueckfrage button[value=ja]").click();
        assertThat(mandatEintrag(seite, "neuland")).hasCount(0);
        assertFalse(menueKonfigurationen.existsByMandateName("neuland"));

        seite.fill("#mandate-username-filter", "person-a");
        assertThat(seite.locator(".pt-ts tbody tr")).hasCount(1);
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void mandate_zweiTabs_dieSpaetereWahlUeberschreibtNichts() {
        benutzer("person-b@example.com", "default", "light", "USER");
        benutzer("person-b2@example.com", "drittes", "light", "USER");
        long id = userRepository.findByUsername("person-b@example.com").getId();
        Page a = mandate("m-leitung-b@example.com", "light", 1440, "ROOT", "USER");
        Page b = a.context().newPage();
        b.navigate(url(MANDATE));
        a.selectOption("#mandat-" + id, "drittes");
        assertThat(a.locator("#inhalt .pt-meldung")).containsText("person-b@example.com");
        b.selectOption("#mandat-" + id, "");
        assertThat(b.locator("#inhalt .pt-meldung-fehler")).isVisible();
        assertThat(b.locator("#mandat-" + id)).hasValue("drittes");
        assertEquals("drittes", mandat("person-b@example.com"));
        a.context().close();
    }

    @Test
    void mandate_nurRootUndNurMitCsrfToken() {
        benutzer("person-c@example.com", "default", "light", "USER");
        String id = String.valueOf(userRepository.findByUsername("person-c@example.com").getId());
        Page admin = angemeldet(browser, "m-admin-c@example.com", "default", "light", 1440, "ADMIN", "USER");
        String token = admin.locator("input[name=_csrf]").first().inputValue();
        assertEquals(403, admin.context().request().get(url(MANDATE)).status());
        assertEquals(403, admin.context().request().post(url(MANDATE),
                formular("_csrf", token, "aktion", "zuordnen", "id", id, "mandat", "", "bisher", "default")).status());
        admin.context().close();
        Page root = mandate("m-leitung-c@example.com", "light", 1440, "ROOT", "USER");
        assertEquals(403, root.context().request().post(url(MANDATE),
                formular("aktion", "zuordnen", "id", id, "mandat", "", "bisher", "default")).status());
        assertEquals("default", mandat("person-c@example.com"));
        root.navigate(url("/mandate.xhtml"));
        assertEquals(url(MANDATE), root.url());
        root.context().close();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void mandate_aussehen(String modus, int breite) {
        benutzer("anna.muster@example.com", "muster", "light", "USER");
        Page seite = mandate("m-bild-" + modus + breite + "@example.com", modus, breite, "ROOT", "USER");
        mandatEintrag(seite, "muster").locator("summary").click();
        bild(seite, "mandate", modus, breite);
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        seite.locator("#benutzer").scrollIntoViewIfNeeded();
        bild(seite, "mandate-benutzer", modus, breite);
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
