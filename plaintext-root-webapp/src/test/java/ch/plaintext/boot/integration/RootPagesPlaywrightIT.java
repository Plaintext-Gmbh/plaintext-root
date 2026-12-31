/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.testsupport.EmbeddedPg;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.mailtemplate.entity.MailTemplate;
import ch.plaintext.mailtemplate.repository.MailTemplateRepository;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Download;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.WaitForSelectorState;
import ch.plaintext.sidecars.entity.AuthZustand;
import ch.plaintext.sidecars.entity.Sidecar;
import ch.plaintext.sidecars.entity.SidecarQuelle;
import ch.plaintext.sidecars.entity.SpeicherAblage;
import ch.plaintext.sidecars.repository.SidecarRepository;
import ch.plaintext.sidecars.repository.SpeicherAblageRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.settings.ISettingsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Assignment from Daniel, 29.08.2026: the root/admin pages in a real browser — exactly the four
 * findings from app.guild42.ch, so that they do not come back:
 *
 * <ol>
 *   <li>{@code menudiagnose.html} renders the table (record EL error),</li>
 *   <li>{@code rootentities.html}: the type selector shows the table (Ajax instead of {@code submit()}),</li>
 *   <li>"Swagger" is missing from the menu as long as springdoc is off,</li>
 *   <li>the menu control guide is reachable through the info button without a menu entry,</li>
 *   <li>mail texts are reachable for an ADMIN and linked in the menu.</li>
 * </ol>
 *
 * <p>Set up like {@link SelfServicePlaywrightIT}: embedded PostgreSQL, Chromium headless; without an
 * installed Chromium the class skips itself silently.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.docker.compose.enabled=false",
                // Karte 3403: der Fünf-Minuten-Takt von SidecarAbfrageCron überschrieb sonst den Teststand von sidecarCockpit
                "plaintext.cron.default-enabled=false",
                // Karte 3369: sonst fressen 60 s Verzoegerung die Haelfte der 120-s-Wartezeit von sidecarCockpit
                "plaintext.cron.startanstoss-verzoegerung-ms=0"
        }
)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RootPagesPlaywrightIT {

    private static final String ROOT_USER = "pw-root";
    private static final String ADMIN_USER = "pw-admin";
    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "rootpagesplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired MailTemplateRepository mailTemplateRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ISettingsService settingsService;
    @Autowired OidcConfigService oidcConfigService;
    @Autowired SidecarRepository sidecarRepository;
    @Autowired ch.plaintext.cron.CronController cronController;
    @Autowired SpeicherAblageRepository ablageRepository;

    private Playwright playwright;
    private Browser browser;
    private BrowserContext context;
    private Page page;

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    @BeforeAll
    void launchBrowserUndBenutzer() {
        try {
            playwright = Playwright.create();
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
        } catch (RuntimeException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Chromium not installed: " + e.getMessage());
        }
        // Roles WITHOUT the "ROLE_" prefix: MyUserDetailsService prepends it itself — out of
        // "ROLE_ROOT" would come "ROLE_ROLE_ROOT", and hasRole("ROOT") would see nothing (403).
        benutzerAnlegen(ROOT_USER, "ROOT", "ADMIN", "USER");
        benutzerAnlegen(ADMIN_USER, "ADMIN", "USER");
    }

    private void benutzerAnlegen(String name, String... rollen) {
        if (userRepository.findByUsername(name) != null) {
            return;
        }
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        for (String rolle : rollen) {
            user.addRole(rolle);
        }
        user.setMandat("default");
        userRepository.save(user);
    }

    @AfterAll
    void closeBrowser() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    @BeforeEach
    void newContext() {
        context = browser.newContext();
        page = context.newPage();
    }

    @AfterEach
    void closeContext() {
        if (context != null) context.close();
    }

    private void anmelden(String benutzer) {
        page.navigate(url("/login.html"));
        page.fill("#username", benutzer);
        page.fill("#password", PASSWORT);
        page.locator("#password").press("Enter");
        page.waitForLoadState();
        assertFalse(page.url().contains("login"), "Login als " + benutzer + " schlug fehl: " + page.url());
    }

    // ------------------------------------------------------------------ 1. menu diagnosis

    @Test
    @DisplayName("Menue-Diagnose rendert die Tabelle mit Menuepunkten (Record-EL)")
    void menueDiagnoseZeigtZeilen() {
        anmelden(ROOT_USER);
        page.navigate(url("/menudiagnose.html"));
        page.waitForLoadState();

        assertTrue(page.url().contains("menudiagnose"), "umgeleitet nach " + page.url());
        Locator tabelle = page.locator("#fm\\:tabelle");
        assertTrue(tabelle.count() > 0, "Diagnose-Tabelle fehlt: " + page.content());
        String text = tabelle.innerText();
        assertTrue(text.contains("Root | Menüsteuerung"), "Diagnose-Tabelle ohne Menuepunkte: " + text);
        assertFalse(page.content().contains("PropertyNotFoundException"));
    }

    // ------------------------------------------------------------------ 2. data administration

    @Test
    @DisplayName("Datenverwaltung: Typ-Auswahl zeigt die Tabelle")
    void datenverwaltungZeigtTabelleNachAuswahl() {
        anmelden(ROOT_USER);
        page.navigate(url("/rootentities.html"));
        page.waitForLoadState();
        assertTrue(page.url().contains("rootentities"), "umgeleitet nach " + page.url());
        assertEquals(0, page.locator("#listForm\\:entityTable").count(), "Tabelle darf vor der Auswahl fehlen");

        // PrimeFaces SelectOneMenu: click the label, then the first real entry in the panel.
        // Pipeline 651/666 (Karte 1548): on a loaded agent the click on the entry was lost once —
        // the server saw no Ajax request for 30 s, while the same test is green locally and on
        // master. So: wait until the page is quiet, make sure the panel is open, and repeat the
        // selection if no request follows within a few seconds. A real regression (the Ajax
        // never fires, the bug from 29 August 2026) still fails on the last attempt.
        Locator tabelle = page.locator("#listForm\\:entityTable");
        Locator panel = page.locator("#selectorForm\\:entityType_panel");
        Locator eintraege = panel.locator("li.ui-selectonemenu-item");
        String erwartet = null;
        for (int versuch = 1; versuch <= 3 && tabelle.count() == 0; versuch++) {
            ruhig();
            if (!panel.isVisible()) {
                page.click("#selectorForm\\:entityType_label");
            }
            panel.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE));
            eintraege.first().waitFor();
            assertTrue(eintraege.count() > 1, "keine Entitaeten zur Auswahl");
            Locator gewaehlt = eintraege.nth(1);
            erwartet = gewaehlt.innerText().trim();
            gewaehlt.click();
            try {
                tabelle.waitFor(new Locator.WaitForOptions().setTimeout(versuch < 3 ? 10_000 : 30_000));
            } catch (TimeoutError e) {
                if (versuch == 3) {
                    throw e;
                }
            }
        }
        assertTrue(tabelle.isVisible(), "Tabelle erschien nach der Auswahl nicht");
        String kopf = page.locator("#listForm .ui-panel-title").first().innerText().trim();
        assertEquals(erwartet, kopf, "Panel zeigt nicht den gewaehlten Typ");
    }

    /** Waehlt in der Datenverwaltung eine Art und wartet, bis die Liste sie zeigt. */
    private void waehleArt(Page seite, String art) {
        seite.locator("#selectorForm\\:entityType_label").click();
        seite.locator("#selectorForm\\:entityType_panel li.ui-selectonemenu-item[data-label='" + art + "']").click();
        seite.locator("#listForm .ui-panel-title").getByText(art, new Locator.GetByTextOptions().setExact(true)).waitFor();
        seite.waitForFunction("() => PrimeFaces.ajax.Queue.isEmpty()");
    }

    /** Sichtbar im Growl der Seite, nicht in einem Dialog, der sich gerade schliesst. */
    private static void warteAufMeldung(Page seite, String text) {
        seite.locator(".ui-growl-item").getByText(text).first().waitFor();
    }

    private void importiere(Page seite, Path datei) {
        seite.evaluate("() => PF('importDialog').show()");
        seite.locator("#importForm input[type=file]").setInputFiles(datei);
        seite.locator("#importForm button").getByText("Importieren").click();
    }

    @Test
    @DisplayName("Datenverwaltung: Import und Herunterladen gelten der gezeigten Art, nicht der des anderen Tabs (Karte 3252)")
    void importTrifftDieGezeigteArt() throws Exception {
        MailTemplate vorlage = new MailTemplate();
        vorlage.setMandat("pw-3252");
        vorlage.setTemplateKey("pw-3252");
        vorlage.setBetreff("vorher");
        vorlage.setBody("text");
        Long id = mailTemplateRepository.save(vorlage).getId();
        assertEquals(1, mailTemplateRepository.count(), "die Datei soll genau diesen Eintrag enthalten");
        java.util.function.Supplier<String> betreff = () -> mailTemplateRepository.findById(id).orElseThrow().getBetreff();
        long benutzer = userRepository.count();

        anmelden(ROOT_USER);
        page.navigate(url("/rootentities.html"));
        waehleArt(page, "MailTemplate");
        Download export = page.waitForDownload(() -> page.locator("#listForm").getByText("Herunterladen").click());
        assertTrue(export.suggestedFilename().startsWith("MailTemplate_export_"), export.suggestedFilename());
        // umbenannt: jetzt zaehlt nur noch der Inhalt
        Path datei = Files.createTempFile("daten", ".json");
        export.saveAs(datei);
        vorlage = mailTemplateRepository.findById(id).orElseThrow();
        vorlage.setBetreff("nachher");
        mailTemplateRepository.save(vorlage);

        // Tab 2 wechselt die Art, Tab 1 zeigt noch MailTemplate
        Page tab2 = context.newPage();
        tab2.navigate(url("/rootentities.html"));
        waehleArt(tab2, "MyUserEntity");
        importiere(page, datei);
        warteAufMeldung(page, "In einem anderen Tab");
        assertEquals("nachher", betreff.get(), "Import trotz fremder Art");

        // Benutzerkonten: der Export geht, der Import nicht einmal mit der eigenen Datei
        Download konten = tab2.waitForDownload(() -> tab2.locator("#listForm").getByText("Herunterladen").click());
        Path kontenDatei = Files.createTempFile("konten", ".json");
        konten.saveAs(kontenDatei);
        String kontenJson = Files.readString(kontenDatei);
        assertTrue(kontenJson.contains(ADMIN_USER), "Export ohne Konten");
        assertFalse(kontenJson.contains("\"password\""), "Export mit Feldern, welche die Seite nicht zeigt");
        // Nur lesen: auch mit gewaehlter Zeile bleiben die Knoepfe aus
        tab2.locator("#listForm\\:entityTable_data tr").first().click();
        tab2.waitForFunction("() => PrimeFaces.ajax.Queue.isEmpty()");
        for (String knopf : List.of("Neu", "Bearbeiten", "Löschen", "Import")) {
            assertTrue(tab2.locator("#listForm button").getByText(knopf, new Locator.GetByTextOptions().setExact(true))
                    .locator("xpath=..").isDisabled(), knopf);
        }
        MyUserEntity admin = userRepository.findByUsername(ADMIN_USER);
        admin.setVorname("nach dem Export");
        userRepository.save(admin);
        importiere(tab2, kontenDatei);
        warteAufMeldung(tab2, "Benutzerkonten lassen sich nicht importieren");
        assertEquals("nach dem Export", userRepository.findByUsername(ADMIN_USER).getVorname(), "Import hat ein Konto geschrieben");

        // Auch Arten mit eigener Verwaltung: Herunterladen ja, Import nein
        waehleArt(tab2, "UserMandate");
        assertTrue(tab2.locator("#listForm button").getByText("Import", new Locator.GetByTextOptions().setExact(true))
                .locator("xpath=..").isDisabled(), "Import bei UserMandate");

        // Tab 2 zeigt MandateMenuConfig, die Datei enthaelt aber MailTemplate
        waehleArt(tab2, "MandateMenuConfig");
        importiere(tab2, datei);
        warteAufMeldung(tab2, "Die Datei passt nicht zur gewählten Art");
        assertEquals(benutzer, userRepository.count(), "Import hat Benutzer angelegt");
        assertEquals("nachher", betreff.get());

        // Tab 1 laedt nichts herunter, solange Tab 2 eine andere Art zeigt
        page.navigate(url("/rootentities.html"));
        waehleArt(page, "MailTemplate");
        tab2.navigate(url("/rootentities.html"));
        waehleArt(tab2, "MyUserEntity");
        List<Download> downloads = new ArrayList<>();
        page.onDownload(downloads::add);
        page.locator("#listForm").getByText("Herunterladen").click();
        warteAufMeldung(page, "In einem anderen Tab");
        assertEquals(List.of(), downloads);

        // Ein Eintrag der Datei hat eine Id, die es nicht gibt: auch der andere wird nicht geschrieben, und die Seite sagt es
        waehleArt(page, "MailTemplate");
        Path halb = Files.createTempFile("halb", ".json");
        String eintrag = Files.readString(datei).strip().replace("\"vorher\"", "\"halb\"");
        eintrag = eintrag.substring(1, eintrag.length() - 1);
        String fremd = eintrag.replaceFirst("(\"id\"\\s*:\\s*)" + id, "$1987654321");
        assertNotEquals(eintrag, fremd);
        Files.writeString(halb, "[" + eintrag + "," + fremd + "]");
        importiere(page, halb);
        warteAufMeldung(page, "Fehler beim Import");
        assertEquals("nachher", betreff.get(), "halber Import blieb stehen");

        // Gegenprobe: richtige Datei
        importiere(page, datei);
        warteAufMeldung(page, "Import erfolgreich");
        assertEquals("vorher", betreff.get(), "Import hat nichts geschrieben");
        mailTemplateRepository.deleteById(id);
    }

    // ------------------------------------------------------------------ 3. Swagger

    @Test
    @DisplayName("Swagger fehlt im Menue, solange springdoc aus ist")
    void swaggerFehltImMenueWennSpringdocAus() {
        anmelden(ROOT_USER);
        page.navigate(url("/index.html"));
        page.waitForLoadState();

        assertEquals(0, page.locator("a[href*='swagger-ui']").count(),
                "Swagger-Link im Menue, obwohl springdoc.swagger-ui.enabled=false");
        // Counter-check: the root menu is there (otherwise the test would be trivially green).
        assertTrue(page.locator("a[href*='mandatemenu.html']").count() > 0, "Root-Menue fehlt");
    }

    // ------------------------------------------------------------------ 3b. Woche ab Montag (Karte 1421)

    @Test
    @DisplayName("Kalender beginnen in jeder Sprache am Montag (primefaces-fixes.js, Karte 1421)")
    void wocheBeginntAmMontag() {
        anmelden(ROOT_USER);
        page.navigate(url("/index.html"));
        page.waitForLoadState();

        assertEquals(Boolean.TRUE, page.evaluate("() => PrimeFaces.__ptMontag === true"),
                "Montag-Umschlag aus primefaces-fixes.js nicht aktiv");
        // Positivkontrolle: Die eingebaute Locale en_US steht roh auf Sonntag (0). Ohne den Umschlag
        // saehe jeder englische Kalender den Sonntag zuerst; sonst bewiese die 1 unten nichts.
        assertEquals(0, ((Number) page.evaluate("() => PrimeFaces.locales['en_US'].firstDayOfWeek")).intValue(),
                "Rohwert en_US ist nicht mehr Sonntag, die Probe sagt dann nichts");
        assertEquals(1, ((Number) page.evaluate("() => PrimeFaces.getLocaleSettings('en_US').firstDayOfWeek")).intValue(),
                "getLocaleSettings('en_US') liefert nicht Montag");
    }

    // ------------------------------------------------------------------ 4. guide

    @Test
    @DisplayName("Anleitung: kein Menuepunkt, aber Info-Knopf und direkt erreichbar")
    void anleitungOhneMenuepunktUeberInfoKnopf() {
        anmelden(ROOT_USER);
        page.navigate(url("/mandatemenu.html"));
        page.waitForLoadState();
        assertTrue(page.url().contains("mandatemenu"), "umgeleitet nach " + page.url() + ": " + page.title());

        assertEquals(0, page.locator("nav a[href*='menuesteuerung-anleitung'], .layout-menu a[href*='menuesteuerung-anleitung']").count(),
                "Anleitung haengt noch als Menuepunkt im Menue");
        Locator knopf = page.locator("#fm\\:anleitung");
        assertTrue(knopf.count() > 0, "Info-Knopf fehlt auf der Menuesteuerung");
        knopf.click();
        page.waitForLoadState();
        assertTrue(page.url().contains("menuesteuerung-anleitung"), "Info-Knopf fuehrt nicht zur Anleitung: " + page.url());
        assertTrue(page.content().contains("Anleitung"));
    }

    // ------------------------------------------------------------------ 6. language switch + setup

    @Test
    @DisplayName("Setup-Schalter Sprachwechsel blendet das Topbar-Symbol aus und wieder ein")
    void sprachwechselFolgtDemSetupSchalter() {
        anmelden(ROOT_USER);
        try {
            settingsService.setSetting("branding.i18n.enabled", "default", "false", "BOOLEAN", "IT");
            page.navigate(url("/index.html"));
            page.waitForLoadState();
            assertEquals(0, page.locator("#i18n-lang-button").count(),
                    "Sprachwechsel-Symbol trotz branding.i18n.enabled=false sichtbar");

            settingsService.setSetting("branding.i18n.enabled", "default", "true", "BOOLEAN", "IT");
            page.navigate(url("/index.html"));
            page.waitForLoadState();
            assertEquals(1, page.locator("#i18n-lang-button").count(),
                    "Sprachwechsel-Symbol fehlt trotz branding.i18n.enabled=true");
        } finally {
            settingsService.setSetting("branding.i18n.enabled", "default", "true", "BOOLEAN", "IT");
        }
    }

    /** Karte 3388: the block «Zugang» left the tenant page, its switches stand under Root → Einstellungen. */
    @Test
    @DisplayName("Setup-Seite rendert mit den responsiven Zeilen, der Zugang steht unter Root")
    void setupSeiteRendert() {
        anmelden(ROOT_USER);
        page.navigate(url("/admin-einstellungen.html"));
        page.waitForLoadState();
        assertTrue(page.url().contains("admin-einstellungen"), "umgeleitet nach " + page.url());
        assertTrue(page.locator(".setup-grid").count() >= 4, "responsive Setup-Zeilen fehlen");
        assertTrue(page.locator("#nurRoot\\:i18nEnabled").count() > 0, "Sprachwechsel-Schalter fehlt");
        assertEquals(0, page.locator("[id$=':selfRegistrationEnabled']").count(), "Zugang gehört nicht mehr auf die Seite des Mandats");

        page.navigate(url("/setup.html"));
        page.waitForLoadState();
        for (String schalter : List.of("selfRegistrationEnabled", "passwordResetLinkEnabled", "sessionTrackingEnabled")) {
            assertTrue(page.locator("#fm\\:" + schalter).count() > 0, schalter + " fehlt unter Root → Einstellungen");
        }
    }

    @Test
    @DisplayName("OIDC: Speichern mit leerem Passwortfeld behält das Secret, ein neues ersetzt es (Karte 3393)")
    void oidcSecretBleibtBeimSpeichern() {
        OidcConfig c = new OidcConfig();
        c.setName("pw-3393");
        c.setIssuerUrl("https://idp.example.com");
        c.setClientId("app");
        c.setClientSecret("altes-geheimnis");
        Long id = oidcConfigService.save(c).getId();
        java.util.function.Supplier<String> secret = () -> oidcConfigService.findAll().stream()
                .filter(o -> id.equals(o.getId())).findFirst().orElseThrow().getClientSecret();
        Locator dialog = page.locator("#fm\\:detailDialog");
        Locator feld = dialog.locator("input[type=password]");

        anmelden(ROOT_USER);
        page.navigate(url("/oidcconfig.html"));
        page.locator("#fm\\:tbl button").first().click();
        feld.waitFor();
        assertEquals("", feld.inputValue(), "das Secret steht nicht in der Seite");
        dialog.getByText("Speichern").click();
        warteAufMeldung(page, "OIDC-Konfiguration gespeichert.");
        assertEquals("altes-geheimnis", secret.get());

        page.navigate(url("/oidcconfig.html"));
        page.locator("#fm\\:tbl button").first().click();
        feld.fill("neues-geheimnis");
        dialog.getByText("Speichern").click();
        warteAufMeldung(page, "OIDC-Konfiguration gespeichert.");
        assertEquals("neues-geheimnis", secret.get());
    }

    // ------------------------------------------------------------------ 5. mail texts

    @Test
    @DisplayName("Mailtexte: fuer ADMIN erreichbar und im Menue verlinkt")
    void mailtexteFuerAdmin() {
        anmelden(ADMIN_USER);
        page.navigate(url("/index.html"));
        page.waitForLoadState();
        assertTrue(page.locator("a[href*='mailtemplates.html']").count() > 0, "Mailtexte nicht im Admin-Menue");

        page.navigate(url("/mailtemplates.html"));
        page.waitForLoadState();
        assertTrue(page.url().contains("mailtemplates"), "ADMIN wurde umgeleitet nach " + page.url());
        assertTrue(page.locator("h1").innerText().contains("Mailtexte"), "Mailtexte-Seite nicht gerendert");
    }

    // ------------------------------------------------------------------ 7. sidecar cockpit (Karte 1413)

    /**
     * Wartet, bis keine Ajax-Anfrage mehr läuft und keine Ein- oder Ausblendung mehr animiert wird.
     * In der CI ging ein Klick auf «Abbrechen» sonst in eine noch laufende Einblendung, und der
     * Dialog blieb über dem nächsten Knopf stehen.
     */
    private void ruhig() {
        page.waitForFunction("() => window.jQuery && jQuery.active === 0 && jQuery(':animated').length === 0"
                + " && (!window.PrimeFaces || PrimeFaces.ajax.Queue.isEmpty())");
    }

    @Test
    @DisplayName("Sidecars: Reiter mit Anzahl, Fehlerzeile offen mit Token-Feld, beide Dialoge gehen mit Feldern auf")
    void sidecarCockpit() throws InterruptedException {
        // Karte 2784: die Start-Crons laufen nach dem Start im Hintergrund; SidecarAbfrageCron wuerde
        // den festen Teststand unten sonst neu abfragen und ueberschreiben.
        long bis = System.currentTimeMillis() + 120_000;
        while (!cronController.isStartAnstoesseFertig() && System.currentTimeMillis() < bis) {
            Thread.sleep(200);
        }
        if (sidecarRepository.findFirstByNameAndDeletedFalse("pw-kaputt").isEmpty()) {
            Sidecar s = new Sidecar();
            s.setName("pw-kaputt");
            s.setMandat(Sidecar.MANDAT);
            s.setUrl("http://127.0.0.1:9");
            s.setQuelle(SidecarQuelle.HAND);
            s.setErreichbar(false);
            s.setFehler("Verbindung abgelehnt");
            s.setAuthZustand(AuthZustand.KEIN_TOKEN);
            // In der Zukunft: der Seitenaufruf fragt ihn dann nicht neu ab (FRISCH_SEKUNDEN), der Stand bleibt fest.
            s.setLetzteAbfrage(Instant.now().plusSeconds(3600));
            sidecarRepository.save(s);
        }
        if (ablageRepository.findFirstByNameAndDeletedFalse("pw-ablage").isEmpty()) {
            SpeicherAblage a = new SpeicherAblage();
            a.setName("pw-ablage");
            a.setMandat(Sidecar.MANDAT);
            a.setUrl("https://cloud.example.invalid");
            a.setBenutzer("pw");
            a.setPfad("Projekte/pw");
            a.setOk(false);
            a.setMeldung("pw-meldung: nicht erreichbar");
            ablageRepository.save(a);
        }

        // PrimeFaces liefert Fehler IN der Teilantwort mit HTTP 200 (siehe DialogeOeffnenPlaywrightIT).
        List<String> ajaxFehler = new ArrayList<>();
        page.onRequestFinished(anfrage -> {
            if (!"POST".equals(anfrage.method())) {
                return;
            }
            try {
                Response antwort = anfrage.response();
                String rumpf = antwort == null ? "" : antwort.text();
                if (rumpf.startsWith("<?xml") && (rumpf.contains("<error-name>") || rumpf.contains("Exception"))) {
                    ajaxFehler.add(rumpf.length() > 400 ? rumpf.substring(0, 400) : rumpf);
                }
            } catch (RuntimeException ignoriert) {
                // Rumpf nicht mehr abrufbar: kein Befund.
            }
        });

        anmelden(ROOT_USER);
        Response seite = page.navigate(url("/sidecars.html"));
        page.waitForLoadState();
        assertTrue(page.url().contains("sidecars"), "umgeleitet nach " + page.url());
        assertEquals(200, seite.status(), "sidecars.html antwortet nicht mit 200");

        Locator reiter = page.locator("#fm\\:reiter .ui-tabs-header");
        assertEquals(2, reiter.count(), "zwei Reiter erwartet");
        assertTrue(reiter.nth(0).innerText().matches("Sidecars \\(\\d+\\)"), "Reiter 1: " + reiter.nth(0).innerText());
        assertTrue(reiter.nth(1).innerText().matches("Speicher-Ablagen \\(\\d+\\)"), "Reiter 2: " + reiter.nth(1).innerText());

        // Die Fehlerzeile steht offen: Fehlertext und Token-Feld sind ohne Klick sichtbar.
        Locator tabelle = page.locator("#fm\\:reiter\\:sidecars");
        Locator offen = tabelle.locator("tr[data-rk='pw-kaputt'] + tr.ui-expanded-row-content");
        assertEquals(1, offen.count(), "Fehlerzeile ist nicht aufgeklappt: " + tabelle.innerText());
        Locator fehlerText = offen.locator(".sc-fehler");
        assertTrue(fehlerText.isVisible() && !fehlerText.innerText().isBlank(),
                "Fehlertext fehlt in der offenen Zeile: " + offen.innerText());
        Locator tokenFeld = offen.locator("input[type=password]");
        assertTrue(tokenFeld.isVisible(), "Token-Feld in der offenen Zeile fehlt");
        assertEquals("", tokenFeld.inputValue(), "Token-Feld darf nie vorbelegt sein");
        assertTrue(tabelle.locator("tr[data-rk='pw-kaputt']").innerText().contains("unbekannt"), "Spalte Zugang zeigt den Zustand nicht");

        // Zuklappen und wieder aufklappen über den rowToggler (Ajax-Nachladen der Zeile).
        Locator toggler = tabelle.locator("tr[data-rk='pw-kaputt'] .ui-row-toggler");
        toggler.click();
        page.waitForCondition(() -> !tabelle.locator("tr[data-rk='pw-kaputt']").getAttribute("class").contains("ui-expanded-row"));
        toggler.click();
        tabelle.locator("tr[data-rk='pw-kaputt'] + tr.ui-expanded-row-content input[type=password]").waitFor();

        // Dialog «Sidecar ergänzen»
        page.waitForResponse(r -> "POST".equals(r.request().method()), () -> page.click("#fm\\:reiter\\:ergaenzen"));
        Locator dlgErgaenzen = page.locator("#fm\\:dlgErgaenzen");
        dlgErgaenzen.waitFor();
        ruhig();
        assertTrue(page.locator("#fm\\:neueUrl").isVisible(), "Dialog «Sidecar ergänzen» ohne URL-Feld");
        page.fill("#fm\\:neueUrl", "ftp://nicht-erlaubt");
        page.waitForResponse(r -> "POST".equals(r.request().method()), () -> page.click("#fm\\:ergaenzenSpeichern"));
        page.locator(".ui-growl-message").first().waitFor();
        ruhig();
        assertTrue(dlgErgaenzen.isVisible(), "Dialog muss bei abgelehnter URL offen bleiben");
        dlgErgaenzen.locator("button:has-text('Abbrechen')").click();
        dlgErgaenzen.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN));

        // Reiter «Speicher-Ablagen»: Fehlerzeile offen, «Ablage einrichten» öffnet den Dialog
        reiter.nth(1).click();
        Locator ablagen = page.locator("#fm\\:reiter\\:ablagen");
        ablagen.waitFor();
        Locator ablageOffen = ablagen.locator("tr[data-rk='pw-ablage'] + tr.ui-expanded-row-content");
        assertEquals(1, ablageOffen.count(), "Ablage mit Fehler ist nicht aufgeklappt: " + ablagen.innerText());
        assertTrue(ablageOffen.innerText().contains("pw-meldung"), "Meldung fehlt: " + ablageOffen.innerText());
        page.waitForResponse(r -> "POST".equals(r.request().method()), () -> page.click("#fm\\:reiter\\:ablageEinrichten"));
        Locator dlgAblage = page.locator("#fm\\:dlgAblage");
        dlgAblage.waitFor();
        ruhig();
        for (String feld : List.of("abName", "abUrl", "abBenutzer", "abPasswort", "abPfad")) {
            assertTrue(page.locator("#fm\\:" + feld).isVisible(), "Feld " + feld + " fehlt im Ablage-Dialog");
        }
        assertTrue(dlgAblage.innerText().contains("Ablage einrichten"), "Kopf des Ablage-Dialogs: " + dlgAblage.innerText());
        dlgAblage.locator("button:has-text('Abbrechen')").click();
        dlgAblage.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN));

        // «Ändern» füllt den Dialog vor, der Name ist fest, das Passwort leer.
        ablageOffen.locator("button:has-text('Ändern')").click();
        page.waitForCondition(() -> "pw-ablage".equals(page.locator("#fm\\:abName").inputValue()));
        assertTrue(dlgAblage.isVisible(), "Ablage-Dialog ging für «Ändern» nicht auf");
        assertTrue(dlgAblage.innerText().contains("Ablage ändern"), "Kopf beim Ändern: " + dlgAblage.innerText());
        assertEquals("", page.locator("#fm\\:abPasswort").inputValue(), "Passwort darf nie vorbelegt sein");

        assertTrue(ajaxFehler.isEmpty(), "Fehler in Teilantworten: " + ajaxFehler);
        assertFalse(page.content().contains("PropertyNotFoundException"));
    }

    @Test
    @DisplayName("Karte 1560: Claude-API-Seite ohne Schlüssel — Knopf 'Jetzt prüfen' meldet ehrlich 'keine Verbindung', Guthaben-Hinweis steht da")
    void claudeApiOhneSchluessel() {
        anmelden(ROOT_USER);
        Response seite = page.navigate(url("/claude-api.html"));
        page.waitForLoadState();
        assertTrue(page.url().contains("claude-api"), "umgeleitet nach " + page.url());
        assertEquals(200, seite.status(), "claude-api.html: HTTP " + seite.status());
        assertTrue(page.content().contains("nicht gesetzt"), "Schlüsselzustand fehlt");
        assertTrue(page.content().contains("nicht abfragbar"), "Guthaben-Hinweis fehlt");

        page.locator("button:has-text('Jetzt prüfen')").click();
        page.waitForFunction("() => document.body.innerText.includes('keine Verbindung')");
        assertTrue(page.content().contains("Kein API-Schlüssel gesetzt"), "Fehlergrund fehlt: " + page.locator("#fm").innerText());
        assertTrue(page.locator("button:has-text('Testfrage')").isDisabled(), "Testfrage ohne Schlüssel muss gesperrt sein");
    }

    @Test
    @DisplayName("Karte 1422: Modulseite zeigt die Schnittstellen, Suche, Aufklappen mit Methoden, Filter DTO als Gegenprobe")
    void modulSchnittstellen() {
        List<String> ajaxFehler = new ArrayList<>();
        page.onRequestFinished(anfrage -> {
            if (!"POST".equals(anfrage.method())) {
                return;
            }
            try {
                Response antwort = anfrage.response();
                String rumpf = antwort == null ? "" : antwort.text();
                if (rumpf.startsWith("<?xml") && (rumpf.contains("<error-name>") || rumpf.contains("Exception"))) {
                    ajaxFehler.add(rumpf.length() > 400 ? rumpf.substring(0, 400) : rumpf);
                }
            } catch (RuntimeException ignoriert) {
                // Rumpf nicht mehr abrufbar: kein Befund.
            }
        });
        anmelden(ROOT_USER);
        Response seite = page.navigate(url("/module.html"));
        page.waitForLoadState();
        assertEquals(200, seite.status(), "module.html: HTTP " + seite.status());
        Locator tabelle = page.locator("#fm\\:schnittstellen");
        assertTrue(tabelle.count() > 0, "Schnittstellen-Tabelle fehlt");
        assertTrue(tabelle.locator("tbody tr").count() >= 20,
                "zu wenige Schnittstellen (plaintext-root-interfaces hat ueber 30): " + tabelle.innerText());

        page.locator("#fm\\:schnittstellenSuche").fill("secretresolver");
        page.locator("#fm\\:schnittstellenSuche").press("End");   // keyup loest die Suche aus
        page.waitForFunction("() => document.querySelectorAll('[id=\"fm:schnittstellen_data\"] > tr').length === 1");
        ruhig();
        assertTrue(tabelle.innerText().contains("SecretResolver"), "Suche findet SecretResolver nicht: " + tabelle.innerText());

        tabelle.locator(".ui-row-toggler").first().click();
        page.waitForSelector(".ui-expanded-row-content");
        ruhig();
        String details = page.locator(".ui-expanded-row-content").first().innerText();
        assertTrue(details.contains("Methoden") && details.contains("resolve"), "Aufgeklappt ohne Methoden: " + details);
        assertTrue(details.contains("Genutzt von") && details.contains("Umsetzer"), "Aufgeklappt ohne Nutzer/Umsetzer: " + details);

        // Filter DTO: genau die markierten DTOs aus root-interfaces (Etappe B: zwei; Karte 1476: FreigabeZugriff und FreigabeInhalt; das Enum FreigabeRecht fuehrt der Katalog nicht;
        // Karte 1504: IApiErrorResponse geloescht, MailAccountRef und MailAttachment mit dem MailSender-Vertrag dazu;
        // Karte 1525: PaperlessDokument mit IPaperlessAblage dazu; Karte 1560: ClaudeAnfrage und ClaudeAntwort;
        // Karte 1559: LinkToken und LinkTokenAntrag mit dem LinkTokenStore, das Enum LinkRecht fuehrt der Katalog nicht;
        // Karte 2377 ROOT-5: RollenBedarf, das Enum RollenArt fuehrt der Katalog nicht;
        // Karte 2987: McpAufruf; Karte 3117: DateiEintrag entfernt; Karte 3190: I18nSeedsRead;
        // Karte 3197: VerbindungsAngebot, VerbindungsKontext und VerbundenesElement; Karte 3222: SystemMail;
        // Karte 3195: ElementAenderung; Karte 3397: FreigabeLinkInfo)
        page.locator("#fm\\:schnittstellenSuche").fill("");
        page.locator("#fm\\:schnittstellenSuche").press("End");
        page.waitForFunction("() => document.querySelectorAll('[id=\"fm:schnittstellen_data\"] > tr').length >= 20");
        ruhig();
        page.locator("#fm\\:schnittstellenArt").getByText("DTOs").click();
        page.waitForFunction("() => document.querySelectorAll('[id=\"fm:schnittstellen_data\"] > tr').length === 19");
        ruhig();
        String dtos = tabelle.innerText();
        assertTrue(dtos.contains("MailAccountRef") && dtos.contains("MailAttachment") && dtos.contains("ITokenValidationOutcome")
                && dtos.contains("FreigabeZugriff") && dtos.contains("FreigabeInhalt") && dtos.contains("PaperlessDokument")
                && dtos.contains("ClaudeAnfrage") && dtos.contains("ClaudeAntwort")
                && dtos.contains("LinkToken") && dtos.contains("LinkTokenAntrag")
                && dtos.contains("RollenBedarf") && dtos.contains("McpAufruf") && dtos.contains("I18nSeedsRead")
                && dtos.contains("VerbindungsAngebot") && dtos.contains("VerbindungsKontext") && dtos.contains("VerbundenesElement")
                && dtos.contains("SystemMail") && dtos.contains("ElementAenderung")
                && dtos.contains("FreigabeLinkInfo"),
                "DTO-Filter: " + dtos);
        // Gegenprobe: ein Suchbegriff ohne Treffer leert die Liste
        page.locator("#fm\\:schnittstellenSuche").fill("gibtesnirgends");
        page.locator("#fm\\:schnittstellenSuche").press("End");
        page.waitForFunction("() => document.querySelector('[id=\"fm:schnittstellen\"]').innerText.includes('Keine Schnittstelle passt zur Suche.')");
        assertEquals(List.of(), ajaxFehler, "Fehler in den Ajax-Antworten");
        assertFalse(page.content().contains("PropertyNotFoundException"));
    }

    @Test
    @DisplayName("Karte 1438: Modul aufklappen zeigt bietet an/setzt um/nutzt mit Badge root; Filter Module leert beide Listen, root füllt sie wieder")
    void modulAufklappenUndEbene() {
        List<String> ajaxFehler = new ArrayList<>();
        page.onRequestFinished(anfrage -> {
            if (!"POST".equals(anfrage.method())) {
                return;
            }
            try {
                Response antwort = anfrage.response();
                String rumpf = antwort == null ? "" : antwort.text();
                if (rumpf.startsWith("<?xml") && (rumpf.contains("<error-name>") || rumpf.contains("Exception"))) {
                    ajaxFehler.add(rumpf.length() > 400 ? rumpf.substring(0, 400) : rumpf);
                }
            } catch (RuntimeException ignoriert) {
                // Rumpf nicht mehr abrufbar: kein Befund.
            }
        });
        anmelden(ROOT_USER);
        Response seite = page.navigate(url("/module.html"));
        page.waitForLoadState();
        assertEquals(200, seite.status(), "module.html: HTTP " + seite.status());
        // nur Datenzeilen: eine aufgeklappte Zeile bringt ein weiteres tr ohne data-ri, und PrimeFaces
        // haelt sie ueber rowKey auch nach dem Filtern offen
        String zeilen = "[id=\"fm:tbl_data\"] > tr[data-ri]";
        int module = page.locator(zeilen).count();
        assertTrue(module >= 5, "zu wenige Module in root: " + module);

        // Secrets (plaintext-modul-secrets, Karte 2621 aus root herausgeloest) setzt SecretResolver aus plaintext-root-interfaces um
        Locator secrets = page.locator(zeilen).filter(new Locator.FilterOptions().setHasText("plaintext-modul-secrets"));
        assertEquals(1, secrets.count(), "Zeile Secrets fehlt: " + page.locator("#fm\\:tbl").innerText());
        assertTrue(secrets.innerText().contains("root"), "Badge root fehlt an der Modulzeile: " + secrets.innerText());
        secrets.locator(".ui-row-toggler").click();
        page.waitForSelector("[id=\"fm:tbl\"] .ui-expanded-row-content");
        ruhig();
        String bild = page.locator("[id=\"fm:tbl\"] .ui-expanded-row-content").first().innerText();
        assertTrue(bild.contains("Bietet an") && bild.contains("Setzt um") && bild.contains("Nutzt"), "Listen fehlen: " + bild);
        assertTrue(bild.contains("SecretResolver"), "SecretResolver fehlt unter «Setzt um»: " + bild);
        assertTrue(bild.contains("root"), "Badge root fehlt im aufgeklappten Modul: " + bild);

        // Gegenprobe: in root gibt es keine Fachmodule, «Module» leert beide Listen
        page.locator("#fm\\:ebene").getByText("Module").click();
        page.waitForFunction("() => document.querySelector('[id=\"fm:schnittstellen\"]').innerText.includes('Keine Schnittstelle passt zur Suche.')");
        ruhig();
        assertTrue(page.locator("#fm\\:tbl").innerText().contains("Keine Module gemeldet"),
                "Filter Module zeigt root-Module: " + page.locator("#fm\\:tbl").innerText());

        page.locator("#fm\\:ebene").getByText("root").click();
        page.waitForFunction("n => document.querySelectorAll('[id=\"fm:tbl_data\"] > tr[data-ri]').length === n", module);
        ruhig();
        assertTrue(page.locator("[id=\"fm:schnittstellen_data\"] > tr").count() >= 20, "Filter root leert die Schnittstellen");
        assertEquals(List.of(), ajaxFehler, "Fehler in den Ajax-Antworten");
        assertFalse(page.content().contains("PropertyNotFoundException"));
    }

    // ------------------------------------------------------------------ module.html bleibt ROOT-only (Karte 1515)
    // Karte 1612: die Laufzeit-Ansicht (Konfig im PV) ist abgebaut; ersetzt durch modulauswahl.html (Karte 1608).

    @Test
    @DisplayName("module.html (Karte 1515): ADMIN kommt nicht an die Seite")
    void moduleAdminKommtNichtAnDieSeite() {
        anmelden(ADMIN_USER);
        Response r = page.navigate(url("/module.html"));
        page.waitForLoadState();
        boolean gesperrt = r.status() != 200 || !page.url().contains("module");
        assertTrue(gesperrt, "ADMIN sieht module.html: " + page.url());
    }
}
