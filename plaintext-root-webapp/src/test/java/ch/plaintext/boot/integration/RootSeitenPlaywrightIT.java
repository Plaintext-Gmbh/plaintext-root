/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.cron.CronConfigEntity;
import ch.plaintext.cron.CronConfigRepository;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import ch.plaintext.mailtemplate.entity.MailTemplate;
import ch.plaintext.mailtemplate.repository.MailTemplateRepository;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Download;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
    @Autowired MailTemplateRepository vorlagen;
    @Autowired CronConfigRepository cronZeilen;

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

    // ---------- data management ----------

    /** Chooses a type through the search field of the selection. */
    private static void waehleArt(Page seite, String art) {
        seite.click("[aria-controls^=art-suche]");
        seite.fill("[aria-controls^=art-suche]", art);
        seite.locator("[role=option]").getByText(art, new Locator.GetByTextOptions().setExact(true)).click();
        assertThat(seite.locator("#gewaehlt")).hasText(art);
    }

    private static void meldung(Page seite, String text) {
        assertThat(seite.locator(".pt-meldung").first()).containsText(text);
    }

    private static void importiere(Page seite, Path datei) {
        seite.click("#import");
        seite.setInputFiles("#datei", datei);
        seite.click("#importdatei button[value=import]");
    }

    private MailTemplate vorlage(String key, String mandat) {
        MailTemplate vorlage = new MailTemplate();
        vorlage.setMandat(mandat);
        vorlage.setTemplateKey(key);
        vorlage.setBetreff("vorher");
        vorlage.setBody("erste Zeile\nzweite Zeile");
        return vorlagen.save(vorlage);
    }

    private CronConfigEntity cronZeile(String name, String mandat) {
        CronConfigEntity zeile = new CronConfigEntity();
        zeile.setCronName(name);
        zeile.setMandat(mandat);
        zeile.setCronExpression("1 2 * * *");
        zeile.setCounter(7);
        return cronZeilen.save(zeile);
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390"})
    void datenverwaltung(String modus, int breite) {
        String key = "daten-" + modus + breite;
        CronConfigEntity eigen = cronZeile(key, "default"); // a type ADMIN is offered: its repository can limit to the tenant
        CronConfigEntity fremd = cronZeile(key + "-fremd", "anderes");
        Page seite = angemeldet(key, modus, breite, "USER", "ADMIN");
        seite.navigate(url("/adminentities.xhtml")); // the old address leads on
        assertTrue(seite.url().endsWith("/adminentities.html"), seite.url());
        assertThat(seite.locator(".pt-ts")).hasCount(0);
        waehleArt(seite, "CronConfigEntity");
        assertThat(seite.locator(".pt-ts")).containsText(key);
        assertThat(seite.locator(".pt-ts")).not().containsText(key + "-fremd");
        assertThat(seite.locator("#export, #import")).hasCount(0);
        assertThat(seite.locator(".pt-leer")).hasCount(0); // th:replace ignores a th:if on the same element
        ohneQuerscrollen(seite);
        bild(seite, "datenverwaltung", modus, breite);

        seite.click("[aria-label='Bearbeiten " + eigen.getId() + "']");
        assertThat(seite.locator("#feld_cronExpression")).hasValue("1 2 * * *");
        bild(seite, "datenverwaltung-dialog", modus, breite);
        seite.fill("#feld_cronExpression", "3 4 * * *");
        seite.click("#eintrag button[value=speichern]");
        meldung(seite, "Daten wurden gespeichert.");
        assertThat(seite.locator("dialog[data-pt-dialog]")).hasCount(0);
        CronConfigEntity danach = cronZeilen.findById(eigen.getId()).orElseThrow();
        assertEquals("3 4 * * *", danach.getCronExpression());
        assertEquals(7, danach.getCounter(), "untouched");

        // the record of another tenant: neither shown nor deleted
        String csrf = (String) seite.evaluate("document.querySelector('#inhalt input[name=_csrf]').value");
        assertEquals(404, seite.context().request().get(url("/adminentities.html?art=CronConfigEntity&bearbeiten=" + fremd.getId())).status());
        assertEquals(404, seite.context().request().post(url("/adminentities.html"), formular("aktion", "loeschen", "art", "CronConfigEntity",
                "id", String.valueOf(fremd.getId()), "_csrf", csrf)).status());
        assertTrue(cronZeilen.existsById(fremd.getId()));

        seite.click("[aria-label='Löschen " + eigen.getId() + "']");
        assertTrue(cronZeilen.existsById(eigen.getId()), "not before the answer");
        seite.locator("#pt-rueckfrage button[value=ja]").click();
        meldung(seite, "Daten wurden gelöscht.");
        assertFalse(cronZeilen.existsById(eigen.getId()));
        cronZeilen.deleteById(fremd.getId());
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void datenverwaltungLegtGenauEinenEintragAn() {
        Page seite = angemeldet("daten-neu", "light", 1440, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/rootentities.html?art=MailTemplate"));
        long vorher = vorlagen.count();
        seite.click("#neu");
        assertThat(seite.locator("#feld_mandat")).hasValue("default");
        seite.fill("#feld_templateKey", "daten-neu");
        seite.fill("#feld_betreff", "Neu");
        seite.fill("#feld_body", "Text");
        seite.dblclick("#eintrag button[value=speichern]");
        meldung(seite, "Daten wurden gespeichert.");
        assertEquals(vorher + 1, vorlagen.count(), "double click");
        vorlagen.findAll().stream().filter(v -> "daten-neu".equals(v.getTemplateKey())).forEach(vorlagen::delete);
        seite.context().close();
    }

    /** Karte 3252: every action goes to the type its tab shows, whatever another tab has chosen since. */
    @Test
    void datenverwaltungExportUndImportTreffenDieGezeigteArt() throws Exception {
        MailTemplate vorlage = vorlage("daten-export", "default");
        Page seite = angemeldet("daten-root", "light", 1440, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/rootentities.html"));
        waehleArt(seite, "MailTemplate");
        Page tab2 = seite.context().newPage();
        tab2.navigate(url("/rootentities.html"));
        waehleArt(tab2, "MyUserEntity");

        Download export = seite.waitForDownload(() -> seite.click("#export"));
        assertTrue(export.suggestedFilename().startsWith("MailTemplate_export_"), export.suggestedFilename());
        Path datei = Files.createTempFile("daten", ".json"); // renamed: only the content counts now
        export.saveAs(datei);
        vorlage = vorlagen.findById(vorlage.getId()).orElseThrow();
        vorlage.setBetreff("nachher");
        vorlagen.save(vorlage);

        // accounts: export yes, without what the page hides; everything else no
        assertThat(tab2.locator("#neu, #import, [aria-label^=Bearbeiten], [aria-label^=Löschen]")).hasCount(0);
        Download konten = tab2.waitForDownload(() -> tab2.click("#export"));
        Path kontenDatei = Files.createTempFile("konten", ".json");
        konten.saveAs(kontenDatei);
        String kontenJson = Files.readString(kontenDatei);
        assertTrue(kontenJson.contains("daten-root"), "export without accounts");
        assertFalse(kontenJson.contains("\"password\""), "export with fields the page does not show");
        waehleArt(tab2, "UserMandate");
        assertThat(tab2.locator("#import")).hasCount(0);

        waehleArt(tab2, "MandateMenuConfig");
        importiere(tab2, datei);
        meldung(tab2, "Die Datei passt nicht zur gewählten Art");

        // one entry has an id that does not exist: the other one is not written either
        String eintrag = Files.readString(datei).strip().replace("\"vorher\"", "\"halb\"");
        eintrag = eintrag.substring(1, eintrag.length() - 1);
        String fremd = eintrag.replaceFirst("(\"id\"\\s*:\\s*)" + vorlage.getId(), "$1987654321");
        assertNotEquals(eintrag, fremd);
        Path halb = Files.createTempFile("halb", ".json");
        Files.writeString(halb, "[" + eintrag + "," + fremd + "]");
        importiere(seite, halb);
        meldung(seite, "Fehler beim Import");
        assertEquals("nachher", vorlagen.findById(vorlage.getId()).orElseThrow().getBetreff());

        importiere(seite, datei);
        meldung(seite, "Import erfolgreich");
        assertEquals("vorher", vorlagen.findById(vorlage.getId()).orElseThrow().getBetreff());
        assertThat(seite.locator("#gewaehlt")).hasText("MailTemplate");
        vorlagen.deleteById(vorlage.getId());
        seite.context().close();
    }

    @Test
    void datenverwaltungNurFuerRootUndNurMitCsrf() {
        nurFuerRoot("/rootentities.html", "export", "art", "MyUserEntity");
        Page benutzer = angemeldet("daten-user", "light", 1440, "USER");
        benutzer.navigate(url("/adminentities.html?art=MailTemplate"));
        assertThat(benutzer.locator("#art, .pt-ts")).hasCount(0);
        benutzer.context().close();
    }

    // ---------- scheduled jobs ----------

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390"})
    void cron(String modus, int breite) {
        Page seite = angemeldet("cron-" + modus + breite, modus, breite, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/cron.xhtml")); // the old address leads on
        assertTrue(seite.url().endsWith("/cron.html"), seite.url());
        Locator zeilen = seite.locator(".pt-ts tbody tr");
        assertThat(zeilen.first()).isVisible();
        ohneQuerscrollen(seite);
        bild(seite, "cron", modus, breite);

        // the switch, and the rows keep renewing themselves while a filter stands
        Locator aktiv = seite.locator(".pt-ts tbody input[id^=aktiv-]").first();
        String id = "#" + ((String) aktiv.getAttribute("id")).replace("$", "\\$");
        boolean an = aktiv.isChecked();
        for (boolean soll : new boolean[]{!an, an}) {
            // #inhalt drops a click while an earlier one is under way, so wait for the page behind the redirect
            seite.waitForResponse(r -> r.url().endsWith("/cron.html") && "GET".equals(r.request().method()), () -> seite.locator(id).click());
            seite.navigate(url("/cron.html"));
            assertThat(seite.locator(id)).isChecked(new LocatorAssertions.IsCheckedOptions().setChecked(soll));
        }

        seite.locator(".pt-ts tbody a[id^=ausdruck-]").first().click();
        assertThat(seite.locator("#vorschau li").first()).isVisible();
        seite.fill("#ausdruck", "0 0 31 2 *"); // never: must answer, not search for ever
        assertThat(seite.locator("#vorschau")).containsText("Keine Ausführung in den nächsten zehn Jahren");
        seite.fill("#ausdruck", "jeden Tag");
        assertThat(seite.locator("#vorschau")).containsText("Wert ist nicht gültig");
        seite.fill("#ausdruck", "7 3 * * *");
        assertThat(seite.locator("#vorschau li").first()).containsText("03:07");
        assertThat(seite.locator("#vorschau li")).hasCount(5);
        bild(seite, "cron-dialog", modus, breite);
        seite.waitForResponse(r -> r.url().endsWith("/cron.html") && "GET".equals(r.request().method()),
                new Page.WaitForResponseOptions().setTimeout(20_000), () -> { });
        assertThat(seite.locator("#ausdruck")).hasValue("7 3 * * *"); // the dialog outlives the renewal
        seite.click("#ausfuehrungszeit button[value=speichern]");
        meldung(seite, "Cron wurde gespeichert und neu geplant");
        assertThat(seite.locator(".pt-ts tbody a[id^=ausdruck-]").first()).containsText("7 3 * * *");
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    /** The rows renew themselves; without a session the whole page goes to the login instead of losing its rows. */
    @Test
    void cronGehtNachAbgelaufenerSitzungZurAnmeldung() {
        Page seite = angemeldet("cron-ablauf", "light", 1440, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/cron.html"));
        assertThat(seite.locator(".pt-ts tbody tr").first()).isVisible();
        seite.context().clearCookies();
        seite.waitForURL(u -> u.contains("login"), new Page.WaitForURLOptions().setTimeout(20_000));
        seite.context().close();
    }

    @Test
    void cronNurMitRolleUndNurMitCsrf() {
        Page benutzer = angemeldet("cron-user", "light", 1440, "USER");
        benutzer.navigate(url("/cron.html"));
        assertThat(benutzer.locator(".pt-ts")).hasCount(0);
        benutzer.context().close();
        Page admin = angemeldet("cron-admin", "light", 1440, "USER", "ADMIN");
        String csrf = csrf(admin, "/cron.html");
        assertEquals(403, admin.context().request().post(url("/cron.html"), formular("aktion", "verwaiste")).status());
        assertEquals(200, admin.context().request().post(url("/cron.html"), formular("aktion", "verwaiste", "_csrf", csrf)).status(), "positive check");
        assertThat(admin.locator("#cron-mandat-filter")).hasCount(0);
        assertEquals(404, admin.context().request().post(url("/cron.html"), formular("aktion", "starten", "name", "DemoPersonalCron", "mandat", "anderes", "_csrf", csrf)).status());
        admin.context().close();
    }

    // ---------- translations ----------

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390"})
    void uebersetzungen(String modus, int breite) throws Exception {
        Page seite = angemeldet("texte-" + modus + breite, modus, breite, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/i18n-translations.xhtml")); // the old address leads on
        assertTrue(seite.url().endsWith("/i18n-translations.html"), seite.url());
        assertThat(seite.locator(".pt-ts tbody tr")).hasCount(20);
        ohneQuerscrollen(seite);
        bild(seite, "uebersetzungen", modus, breite);

        String label = " Probe " + modus + breite; // sorts to the front
        seite.click("#neu");
        seite.fill("#label", label);
        seite.selectOption("#neueSprache", "en");
        seite.fill("#uebersetzung", "first");
        bild(seite, "uebersetzungen-dialog", modus, breite);
        seite.dblclick("#neuerEintrag button[value=neu]");
        meldung(seite, "Übersetzung gespeichert");

        Path csv = Files.createTempFile("texte", ".csv");
        Files.writeString(csv, "defaultLabel;languageCode;translatedText\n" + label.trim() + ";fr;=premier\nonly;two\n");
        seite.click("#import");
        seite.setInputFiles("#datei", csv);
        seite.click("#importdatei button[value=import]");
        meldung(seite, "1 importiert, 1 übersprungen");

        if (breite > 640) { // the cards of a phone have no filter row
            Locator zeilen = seite.locator(".pt-ts tbody tr");
            seite.fill("#i18n-translations-defaultLabel-filter", label.trim());
            assertThat(zeilen).hasCount(2);
            seite.selectOption("#sprache", "en");
            assertThat(zeilen).hasCount(1);
            zeilen.locator("a[href*=bearbeiten]").click();
            seite.fill("#uebersetzung", "second");
            seite.click("#eintrag button[value=aendern]");
            meldung(seite, "Übersetzung aktualisiert");
            assertThat(zeilen).containsText("second");
            zeilen.locator(".pt-knopf-gefahr").click();
            assertThat(seite.locator("#pt-frage")).containsText("Übersetzung «" + label.trim() + "» (en) wirklich löschen?");
            seite.locator("#pt-rueckfrage button[value=ja]").click();
            meldung(seite, "Übersetzung gelöscht");
            Download export = seite.waitForDownload(() -> seite.click("#export"));
            assertEquals("i18n-translations.csv", export.suggestedFilename());
            Path datei = Files.createTempFile("export", ".csv");
            export.saveAs(datei);
            assertTrue(Files.readString(datei).contains(label.trim() + ";fr;'=premier"), "import and formula protection");
        }
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void uebersetzungenNurFuerRootUndNurMitCsrf() {
        nurFuerRoot("/i18n-translations.html", "cache");
    }

    // ---------- menu control ----------

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390"})
    void menuesteuerung(String modus, int breite) {
        Page seite = angemeldet("menue-" + modus + breite, modus, breite, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/mandatemenu.xhtml")); // the old address leads on
        assertTrue(seite.url().endsWith("/mandatemenu.html"), seite.url());
        ohneQuerscrollen(seite);
        bild(seite, "menuesteuerung", modus, breite);
        seite.click("#anleitung");
        seite.waitForURL(u -> u.endsWith("/menuesteuerung-anleitung.html"));
        assertThat(seite.locator("article h2")).hasCount(9);
        assertFalse(seite.locator("article").innerText().matches("(?s).*%\\d.*"), "unfilled place in a sentence");
        ohneQuerscrollen(seite);
        bild(seite, "menue-anleitung", modus, breite);

        String mandat = "probe-" + modus + breite;
        seite.navigate(url("/mandatemenu.html"));
        seite.click("#neu");
        seite.fill("#mandat", mandat.toUpperCase(java.util.Locale.ROOT));
        seite.click("button[value=alle]");
        assertThat(seite.locator("#menuepunkte input:not(:checked)")).hasCount(0);
        assertThat(seite.locator("#mandat")).hasValue(mandat);
        seite.click("button[value=modus]");
        assertThat(seite.locator("#modus")).containsText("(Whitelist)");
        assertThat(seite.locator("#menueliste input:checked")).hasCount(0);
        seite.locator("#menuepunkte input").first().check();
        ohneQuerscrollen(seite);
        bild(seite, "menue-detail", modus, breite);
        seite.dblclick("#menueliste button[value=speichern]:visible");
        meldung(seite, "Menükonfiguration gespeichert.");
        if (breite > 640) { // the cards of a phone have no filter row
            seite.fill("#mandatemenu-mandat-filter", mandat);
            assertThat(seite.locator(".pt-ts tbody tr")).hasCount(1);
            assertThat(seite.locator(".pt-ts tbody tr")).containsText("Whitelist");
        }
        seite.navigate(url("/mandatemenudetail.html?mandat=" + mandat));
        assertThat(seite.locator("#menueliste input:checked")).hasCount(1);
        seite.click("#loeschen button");
        seite.locator("#pt-rueckfrage button[value=ja]").click();
        meldung(seite, "Menükonfiguration gelöscht.");
        assertEquals(404, seite.context().request().get(url("/mandatemenudetail.html?mandat=" + mandat)).status());
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void menuesteuerungNurFuerRootUndNurMitCsrf() {
        nurFuerRoot("/mandatemenudetail.html", "keine", "neu", "true");
        nurFuerRoot("/mandatemenu.html", "tabelle", "tabelle", "mandatemenu", "was", "filter-loeschen");
    }

    /** ADMIN gets neither the page nor the action, ROOT the action only with the CSRF token. */
    private void nurFuerRoot(String adresse, String aktion, String... felder) {
        Page admin = angemeldet("admin" + adresse.replaceAll("\\W", "-"), "light", 1440, "USER", "ADMIN");
        String csrf = csrf(admin, "/api-token.html?aktion=neu");
        admin.navigate(url(adresse));
        assertThat(admin.locator(".pt-ts")).hasCount(0);
        assertEquals(403, admin.context().request().post(url(adresse), formular(mit(felder, "aktion", aktion, "_csrf", csrf))).status());
        admin.context().close();

        Page root = angemeldet("root" + adresse.replaceAll("\\W", "-"), "light", 1440, "USER", "ADMIN", "ROOT");
        String eigenes = csrf(root, felder.length == 0 ? adresse : adresse + "?" + felder[0] + "=" + felder[1]);
        assertEquals(403, root.context().request().post(url(adresse), formular(mit(felder, "aktion", aktion))).status());
        assertEquals(200, root.context().request().post(url(adresse), formular(mit(felder, "aktion", aktion, "_csrf", eigenes))).status(), "positive check");
        root.context().close();
    }

    private static String[] mit(String[] felder, String... weitere) {
        return Stream.concat(Stream.of(felder), Stream.of(weitere)).toArray(String[]::new);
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
