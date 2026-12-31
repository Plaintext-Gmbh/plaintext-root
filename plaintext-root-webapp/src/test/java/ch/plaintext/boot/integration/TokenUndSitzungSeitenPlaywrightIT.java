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
import ch.plaintext.mailtemplate.service.MailTemplateService;
import ch.plaintext.oidc.service.OidcConfigService;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.FilePayload;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.assertions.LocatorAssertions;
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
import org.springframework.jdbc.core.JdbcTemplate;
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
    @Autowired JdbcTemplate jdbc;
    @Autowired OidcConfigService anbieter;
    @Autowired MailTemplateService mailtexte;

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

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void sitzungenAnsehenUndBeenden(String modus, int breite) {
        jsFehler.clear();
        String mandat = "sitzung" + modus + breite;
        String kollege = "beat.beispiel@" + mandat + ".example.ch";
        Page anderer = angemeldet(kollege, "light", "de", 1440, "USER");
        Page seite = angemeldet("anna.muster@" + mandat + ".example.ch", modus, "de", breite, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/sessions.xhtml"));
        assertTrue(seite.url().endsWith("/sessions.html"), seite.url());
        assertEquals("sessions.html", seite.locator(".layout-menu [aria-current=page]").getAttribute("href"));
        ohneQuerscrollen(seite);
        bild(seite, "sessions", modus, breite);
        seite.getByLabel(kollege + ": Details anzeigen").click();
        assertThat(seite.locator("#sitzung .pt-daten")).containsText(kollege);
        assertThat(seite.locator("#sitzung .pt-daten")).containsText("HeadlessChrome");
        bild(seite, "sessions-details", modus, breite);

        // what the colleague's session holds: names and sizes, the choice survives a filter
        seite.navigate(url("/sessioninsights.html"));
        assertThat(seite.locator("#sitzung option:checked")).containsText("anna.muster@" + mandat);
        String wert = (String) seite.evaluate("k => [...document.querySelectorAll('#sitzung option')].find(o => o.textContent.includes(k)).value", kollege);
        seite.selectOption("#sitzung", wert);
        assertThat(seite.locator("#sitzung option:checked")).containsText(kollege);
        ohneQuerscrollen(seite);
        bild(seite, "sessioninsights", modus, breite);
        if (breite > 640) {
            seite.fill("#sitzungsInhalt-name-filter", "spring_security_con");
            assertThat(seite.locator("#pt-ts-sitzungsInhalt tbody tr")).hasCount(1);
            assertThat(seite.locator("#pt-ts-sitzungsInhalt tbody")).containsText("SPRING_SECURITY_CONTEXT");
            assertThat(seite.locator("#sitzung option:checked")).containsText(kollege);
        }

        seite.navigate(url("/sessions.html"));
        seite.getByLabel(kollege + ": Abmelden").click();
        seite.click("#pt-rueckfrage button[value=nein]");
        seite.getByLabel(kollege + ": Abmelden").click();
        assertThat(seite.locator("#pt-rueckfrage")).containsText(kollege + ": Benutzer wirklich abmelden?");
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Benutzer wurde abgemeldet");
        assertThat(seite.getByLabel(kollege + ": Abmelden")).hasCount(0);
        anderer.navigate(url("/index.html"));
        assertTrue(anderer.url().contains("login"), anderer.url());
        anderer.context().close();

        // the own session: straight to the sign-in
        seite.getByLabel("anna.muster@" + mandat + ".example.ch: Abmelden").click();
        seite.click("#pt-rueckfrage button[value=ja]");
        seite.waitForURL(u -> u.contains("/login"));
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void sitzungenNurMitRolleCsrfUndImEigenenMandat() {
        Page fremd = angemeldet("emil.beispiel@sitzungfremd.example.ch", "light", "de", 1440, "USER");
        Page root = angemeldet("rosa.muster@sitzungrecht.example.ch", "light", "de", 1440, "USER", "ROOT");
        Page admin = angemeldet("cora.muster@sitzungrecht.example.ch", "light", "en", 1440, "USER", "ADMIN");
        admin.navigate(url("/sessions.html"));
        assertThat(admin.locator("h1")).hasText("Active Sessions");
        assertThat(admin.locator("#inhalt")).not().containsText("emil.beispiel");
        assertThat(admin.locator("#inhalt")).not().containsText("rosa.muster");
        root.navigate(url("/sessions.html"));
        String id = root.locator("form", new Page.LocatorOptions().setHas(root.getByLabel("emil.beispiel@sitzungfremd.example.ch: Abmelden"))).locator("input[name=id]").inputValue();
        var http = admin.context().request();
        assertEquals(403, http.post(url("/sessions.html"), formular("aktion", "abmelden", "id", id)).status());
        http.post(url("/sessions.html"), formular("aktion", "abmelden", "id", id, "_csrf", csrf(admin)));
        assertFalse(http.get(url("/sessioninsights.html")).text().contains("sitzungsInhalt"));
        assertFalse(fremd.context().request().get(url("/sessions.html")).text().contains("sitzungen"));
        fremd.navigate(url("/index.html"));
        assertFalse(fremd.url().contains("login"), "die fremde Sitzung lebt weiter");
        for (Page p : List.of(fremd, root, admin)) {
            p.context().close();
        }
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void flywayEintragLoeschen(String modus, int breite) {
        jsFehler.clear();
        jdbc.update("DELETE FROM flyway_schema_history WHERE installed_rank = 999999");
        jdbc.update("INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, installed_on, execution_time, success)"
                + " VALUES (999999, '9999999999', 'beispiel eintrag', 'SQL', 'V9999999999__beispiel_eintrag.sql', 1, 'test', now(), 1, false)");
        Page seite = angemeldet("rosa.muster@flyway" + modus + breite + ".example.ch", modus, "de", breite, "USER", "ROOT");
        seite.navigate(url("/flyway.xhtml"));
        assertTrue(seite.url().endsWith("/flyway.html"), seite.url());
        ohneQuerscrollen(seite);
        bild(seite, "flyway", modus, breite);
        if (breite > 640) {
            seite.fill("#flyway-beschreibung-filter", "beispiel ein");
            assertThat(seite.locator("#pt-ts-flyway tbody tr")).hasCount(1);
            assertThat(seite.locator("#pt-ts-flyway tbody .pt-chip-fehler")).hasText("Nein");
        } else {
            seite.navigate(url("/flyway.html?tabelle=flyway&seite=99"));
        }
        Locator knopf = seite.locator("#loeschen-999999");
        knopf.click();
        assertThat(seite.locator("#pt-rueckfrage")).containsText("Migrationseintrag der Version 9999999999 wirklich löschen?");
        seite.click("#pt-rueckfrage button[value=nein]");
        assertThat(knopf).hasCount(1);
        knopf.click();
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Migrationseintrag gelöscht");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE installed_rank = 999999", Integer.class));
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void loeschLebenszyklus(String modus, int breite) {
        jsFehler.clear();
        String kunde = "kunde-beispiel-" + modus + breite;
        jdbc.update("INSERT INTO mandate_menu_config (mandate_name) VALUES (?)", kunde);
        Page seite = angemeldet("rosa.muster@loeschung" + modus + breite + ".example.ch", modus, "de", breite, "USER", "ROOT");
        seite.navigate(url("/loeschung.xhtml"));
        assertTrue(seite.url().endsWith("/loeschung.html"), seite.url());
        assertThat(seite.locator("#probelauf")).containsText("plaintext.loeschung.aktiv ist aus.");
        Locator zeile = seite.locator("#kunden > details").filter(new Locator.FilterOptions().setHas(seite.getByText(kunde, new Page.GetByTextOptions().setExact(true))));
        assertThat(zeile.locator(".pt-chip")).hasText("aktiv");
        klick(zeile, "Kündigung erfassen");
        assertThat(seite.locator(".pt-meldung").first()).containsText("Kündigung erfasst");
        klick(zeile, "Ausnehmen");
        assertThat(zeile.locator(".pt-chip")).hasText("ausgenommen");
        klick(zeile, "Nicht mehr ausnehmen");
        assertThat(zeile.locator(".pt-chip")).hasText("aktiv");
        klick(zeile, "Kündigung zurück");
        assertThat(seite.locator(".pt-meldung").first()).containsText("Kündigung zurückgenommen");
        zeile.locator("summary").click();
        assertThat(zeile.locator("pre")).containsText("Kündigung zurückgenommen");
        ohneQuerscrollen(seite);
        bild(seite, "loeschung", modus, breite);
        zeile.locator("input[name=bestaetigung]").fill("falsch");
        zeile.locator("button.pt-knopf-gefahr").click();
        assertThat(seite.locator(".pt-meldung-fehler").first()).containsText("Der eingetippte Mandant stimmt nicht überein");
        assertThat(zeile.locator(".pt-chip")).hasText("aktiv");
        seite.click("#lauf button");
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Probelauf, nichts verschickt");
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    private static void klick(Locator zeile, String knopf) {
        zeile.locator("summary").click();
        zeile.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName(knopf).setExact(true)).click();
    }

    @Test
    void rootSeitenNurFuerRootUndMitCsrf() {
        Page admin = angemeldet("cora.muster@rootseiten.example.ch", "light", "de", 1440, "USER", "ADMIN");
        for (String seite : List.of("/flyway.html", "/loeschung.html")) {
            String text = admin.context().request().get(url(seite)).text();
            assertFalse(text.contains("pt-ts-flyway") || text.contains("id=\"lauf\""), seite);
        }
        admin.context().close();
        Page root = angemeldet("rosa.muster@rootseiten.example.ch", "light", "en", 1440, "USER", "ROOT");
        root.navigate(url("/loeschung.html"));
        assertThat(root.locator("h1")).hasText("Deletion life cycle");
        var http = root.context().request();
        assertEquals(403, http.post(url("/loeschung.html"), formular("aktion", "lauf")).status());
        assertEquals(403, http.post(url("/flyway.html"), formular("aktion", "loeschen", "rang", "1")).status());
        root.context().close();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void mailtexte(String modus, int breite) {
        jsFehler.clear();
        String mandat = "mailtexte" + modus + breite;
        mailtexte.save("fremd" + mandat, "fremder.key", "Fremd", "Fremd", false);
        Page seite = angemeldet("cora.muster@" + mandat + ".example.ch", modus, "de", breite, "USER", "ADMIN");
        seite.navigate(url("/mailtemplates.xhtml"));
        assertTrue(seite.url().endsWith("/mailtemplates.html"), seite.url());
        assertThat(seite.locator(".pt-leer")).containsText("Noch keine eigenen Texte");
        seite.click("#anlegen");
        seite.fill("#key", "auth.registration");
        seite.fill("#betreff", "Willkommen bei Beispiel");
        seite.fill("#body", " ");
        seite.click("#formular button.pt-knopf:not(.pt-knopf-leise)");
        assertThat(seite.locator("#formular [role=alert]")).hasText("Betreff und Body erforderlich.");
        assertThat(seite.locator("#key")).hasValue("auth.registration");
        bild(seite, "mailtexte-dialog", modus, breite);
        seite.fill("#body", "Hallo {name}\nIhr Konto ist bereit.");
        seite.click("#formular button.pt-knopf:not(.pt-knopf-leise)");
        assertThat(seite.locator(".pt-meldung").first()).containsText("Mailtext gespeichert");
        long a = mailtexte.save(mandat, "a.erster", "Betreff A", "Body A", true).getId();
        long b = mailtexte.save(mandat, "b.zweiter", "Betreff B", "Body B", false).getId();
        seite.navigate(url("/mailtemplates.html"));
        assertThat(seite.locator("#pt-ts-mailtemplates tbody tr")).hasCount(3);
        assertThat(seite.locator("#pt-ts-mailtemplates")).not().containsText("fremder.key");
        ohneQuerscrollen(seite);
        bild(seite, "mailtexte", modus, breite);
        // Karte 3448: an empty value disappears with its title on the phone, the column stays on the desktop.
        seite.evaluate("() => { document.querySelector('#pt-ts-mailtemplates tbody td').textContent = ' '; document.dispatchEvent(new Event('htmx:afterSettle')); }");
        assertThat(seite.locator("#pt-ts-mailtemplates tbody td").first()).isVisible(new LocatorAssertions.IsVisibleOptions().setVisible(breite > 640));
        assertThat(seite.locator("#pt-ts-mailtemplates tbody tr").first().locator("a.pt-knopf")).isVisible();

        // Karte 3173: another tab removes a; this tab still shows it and has to hit the row it shows.
        mailtexte.deleteOverride(a);
        seite.click("a[href*='id=" + b + "']");
        assertThat(seite.locator("#key")).hasValue("b.zweiter");
        seite.fill("#betreff", "Betreff B2");
        seite.click("#formular button.pt-knopf:not(.pt-knopf-leise)");
        Locator zeile = seite.locator("#pt-ts-mailtemplates tbody tr").filter(new Locator.FilterOptions().setHasText("b.zweiter"));
        assertThat(zeile).containsText("Betreff B2");
        zeile.locator("button.pt-knopf-gefahr").click();
        assertThat(seite.locator("#pt-rueckfrage")).containsText("Eigenen Text «b.zweiter» entfernen");
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator(".pt-meldung").first()).containsText("Eigener Text entfernt");
        assertThat(seite.locator("#pt-ts-mailtemplates tbody tr")).hasCount(1);
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void mailtexteNurMitRolleCsrfUndImEigenenMandat() {
        long fremd = mailtexte.save("mailandere", "geheim.key", "Fremd", "Fremd", false).getId();
        Page ohne = angemeldet("ida.muster@mailrechte.example.ch", "light", "de", 1440, "USER");
        assertFalse(ohne.context().request().get(url("/mailtemplates.html")).text().contains("id=\"anlegen\""));
        ohne.context().close();
        Page admin = angemeldet("cora.muster@mailrechte.example.ch", "light", "en", 1440, "USER", "ADMIN");
        admin.navigate(url("/mailtemplates.html?aktion=bearbeiten&id=" + fremd));
        assertThat(admin.locator("h1")).hasText("Mail Texts");
        assertThat(admin.locator("#formular")).hasCount(0);
        admin.navigate(url("/mailtemplates.html?aktion=neu"));
        var http = admin.context().request();
        assertEquals(403, http.post(url("/mailtemplates.html"), formular("aktion", "entfernen", "id", "" + fremd)).status());
        http.post(url("/mailtemplates.html"), formular("aktion", "entfernen", "id", "" + fremd, "_csrf", csrf(admin)));
        assertEquals(1, mailtexte.getOverrides("mailandere").size());
        admin.context().close();
    }

    /** Karte 3393: the secret stays when the field is empty, and it is never part of a page. */
    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void oidcAnbieter(String modus, int breite) {
        jsFehler.clear();
        anbieter.findAll().forEach(anbieter::delete);
        Page seite = angemeldet("rosa.muster@oidc" + modus + breite + ".example.ch", modus, "de", breite, "USER", "ROOT");
        List<String> antworten = new java.util.concurrent.CopyOnWriteArrayList<>();
        seite.navigate(url("/oidcconfig.xhtml"));
        assertTrue(seite.url().endsWith("/oidcconfig.html"), seite.url());
        seite.click("#neu");
        seite.fill("#name", "beispiel");
        seite.fill("#issuerUrl", url(""));
        seite.fill("#clientId", "beispiel-app");
        seite.fill("#neuesSecret", "erstes-geheimnis");
        seite.click("#testen"); // the test server itself, no sign-in service
        assertThat(seite.locator("#hinweis")).containsText("Verbindung fehlgeschlagen");
        assertThat(seite.locator("#neuesSecret")).hasValue("");
        assertThat(seite.locator("#secret-stand")).containsText("Secret gesetzt");
        antworten.add(seite.content());
        bild(seite, "oidc-dialog", modus, breite);
        seite.click("#speichern");
        assertThat(seite.locator(".pt-meldung").first()).containsText("OIDC-Konfiguration gespeichert.");
        assertEquals("erstes-geheimnis", anbieter.findAll().getFirst().getClientSecret());
        ohneQuerscrollen(seite);

        seite.click("a[href*='aktion=bearbeiten']");
        assertThat(seite.locator("#neuesSecret")).hasValue("");
        antworten.add(seite.content());
        seite.fill("#clientId", "andere-app");
        seite.click("#speichern");
        assertThat(seite.locator("dialog[open]")).hasCount(0);
        assertEquals("andere-app", anbieter.findAll().getFirst().getClientId());
        assertEquals("erstes-geheimnis", anbieter.findAll().getFirst().getClientSecret());

        seite.click("a[href*='aktion=bearbeiten']");
        var datei = seite.waitForDownload(() -> seite.click("#download button"));
        assertEquals("oidc-beispiel.json", datei.suggestedFilename());
        seite.click("#import summary");
        seite.setInputFiles("#datei", new FilePayload("neu.json", "application/json",
                "{\"clientId\":\"aus-datei\",\"clientSecret\":\"zweites-geheimnis\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        seite.click("#import button");
        assertThat(seite.locator("#hinweis")).containsText("JSON importiert");
        assertThat(seite.locator("#clientId")).hasValue("aus-datei");
        antworten.add(seite.content());
        seite.click("#speichern");
        assertThat(seite.locator("dialog[open]")).hasCount(0);
        assertEquals("zweites-geheimnis", anbieter.findAll().getFirst().getClientSecret());
        assertTrue(antworten.stream().noneMatch(a -> a.contains("-geheimnis")), "Secret in der Seite");

        seite.selectOption("#modus", "oidc");
        assertThat(seite.locator("#login-link")).containsText("/login.html?modus=oidc");
        seite.fill("#idp", "google");
        seite.locator("#idp").press("Tab");
        assertThat(seite.locator("#login-link")).containsText("modus=oidc&idp=google");
        seite.waitForTimeout(100);
        bild(seite, "oidc", modus, breite);

        seite.click("a[href*='aktion=bearbeiten']");
        seite.click("#loeschen button");
        assertThat(seite.locator("#pt-rueckfrage")).containsText("OIDC-Konfiguration wirklich löschen?");
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator(".pt-leer")).containsText("Keine OIDC-Konfiguration vorhanden");
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void oidcNurFuerRootUndMitCsrf() {
        Page admin = angemeldet("cora.muster@oidcrechte.example.ch", "light", "de", 1440, "USER", "ADMIN");
        assertFalse(admin.context().request().get(url("/oidcconfig.html")).text().contains("id=\"login-links\""));
        admin.context().close();
        Page root = angemeldet("rosa.muster@oidcrechte.example.ch", "light", "en", 1440, "USER", "ROOT");
        root.navigate(url("/oidcconfig.html"));
        assertThat(root.locator("#neu")).hasText("New Configuration");
        assertEquals(403, root.context().request().post(url("/oidcconfig.html"), formular("aktion", "speichern", "name", "x", "issuerUrl", "x", "clientId", "x")).status());
        root.context().close();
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
        return (String) seite.evaluate("document.querySelector('#inhalt input[name=_csrf]').value");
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
