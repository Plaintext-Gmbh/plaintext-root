/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import beispiel.TabellenProbe;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3446: the user administration in the running application: every action, two tabs, requests built by hand, the settings of the
 * former JSF table, phone and desktop. All names are invented. Screenshots: {@code target/useradmin/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "server.servlet.session.cookie.secure=false"})
@ActiveProfiles("test")
@Import(TabellenProbe.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BenutzerSeitePlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";
    private static final String SEITE = "/useradmin.html";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "benutzerseiteplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired UserMandateRepository zusatzMandate;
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

    private Page offen(String name, String mandat, String modus, int breite, String... rollen) {
        Page seite = angemeldet(browser, name, mandat, modus, breite, rollen);
        seite.navigate(url(SEITE));
        return seite;
    }

    private static Locator zeile(Page seite, String benutzer) {
        return seite.locator(".pt-ts tbody tr").filter(new Locator.FilterOptions().setHasText(benutzer));
    }

    private static void ja(Page seite) {
        seite.locator("#pt-rueckfrage button[value=ja]").click();
    }

    private static void meldung(Page seite, String text) {
        assertThat(seite.locator("#inhalt .pt-meldung span")).hasText(text);
    }

    private MyUserEntity stand(MyUserEntity konto) {
        return userRepository.findById(konto.getId()).orElse(null);
    }

    @Test
    void anlegenAendernLoeschen() {
        Page seite = offen("leitung-a@example.com", "default", "light", 1440, "ROOT", "USER");
        seite.click("#neuerBenutzer");
        assertThat(seite.locator("dialog h2").first()).hasText("Neuer Benutzer");
        assertThat(seite.locator("#username")).isFocused();
        seite.fill("#username", "neu-a@example.com");
        seite.fill("#vorname", "Nora");
        seite.locator("#rollen .pt-haken").getByText("user", new Locator.GetByTextOptions().setExact(false)).first().click();
        seite.click("dialog button[form=kontoForm]");
        assertThat(seite.locator("#fehler")).isVisible();
        assertThat(seite.locator("#vorname")).hasValue("Nora");
        assertNull(userRepository.findByUsername("neu-a@example.com"), "ohne Passwort entsteht nichts");
        seite.fill("#passwort", "geheim-geheim-1");
        seite.fill("#mandat", "neuland");
        seite.click("dialog button[form=kontoForm]");
        assertThat(seite.locator("dialog[data-pt-dialog]")).hasCount(0);
        MyUserEntity neu = userRepository.findByUsername("neu-a@example.com");
        assertEquals("neuland", neu.getMandat());
        assertTrue(passwordEncoder.matches("geheim-geheim-1", neu.getPassword()));

        seite.click("#bearbeiten-" + neu.getId());
        seite.waitForURL(url(SEITE + "?id=" + neu.getId()));
        seite.fill("#nachname", "Neumann");
        seite.locator("#passwordless").check();
        assertThat(seite.locator("#passwort")).isHidden();
        seite.locator("#passwordless").uncheck();
        seite.locator("#zusatz summary").click();
        seite.locator("#zusatz input[value=default]").check();
        seite.click("dialog button[form=kontoForm]");
        assertThat(zeile(seite, "neu-a@example.com")).containsText("Neumann");
        assertTrue(passwordEncoder.matches("geheim-geheim-1", stand(neu).getPassword()), "leeres Feld behält das Passwort");
        assertEquals(List.of("default"), zusatzMandate.findByUsername("neu-a@example.com").stream().map(UserMandate::getMandat).toList());

        seite.click("#bearbeiten-" + neu.getId());
        seite.click("dialog button[form=loeschen]");
        seite.locator("#pt-rueckfrage button[value=nein]").click();
        assertNotNull(stand(neu), "«Nein» löscht nicht");
        seite.click("dialog button[form=loeschen]");
        ja(seite);
        assertThat(zeile(seite, "neu-a@example.com")).hasCount(0);
        assertNull(stand(neu));
        assertEquals(List.of(), zusatzMandate.findByUsername("neu-a@example.com"));
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @Test
    void privilegierteRollenEntziehen_fragtNach() {
        MyUserEntity zwei = benutzer("zweite-b@example.com", "default", "light", "ROOT", "ADMIN", "USER");
        Page seite = offen("leitung-b@example.com", "default", "light", 1440, "ROOT", "USER");
        seite.click("#bearbeiten-" + zwei.getId());
        seite.locator("#rollen summary").click();
        seite.locator("#rollen input[value=ROOT]").uncheck();
        seite.locator("#rollen input[value=ADMIN]").uncheck();
        seite.fill("#passwort", "geheim-geheim-1");
        seite.click("dialog button[form=kontoForm]");
        assertThat(seite.locator("#entzug")).containsText("ADMIN, ROOT");
        assertThat(seite.locator("#entzug")).isFocused();
        assertThat(seite.locator("#passwort")).hasValue("");
        bild(seite, "entzug", "light", 1440);
        assertTrue(stand(zwei).getRoles().containsAll(List.of("ROOT", "ADMIN")), "noch nichts gespeichert");
        seite.click("dialog button[name=bestaetigt]");
        assertThat(seite.locator("dialog[data-pt-dialog]")).hasCount(0);
        assertEquals(java.util.Set.of("USER", "PROPERTY_MANDAT_DEFAULT"), stand(zwei).getRoles());
        seite.context().close();
    }

    @Test
    void sperrenMitRueckfrage_undEinAlterTabHebtSieNichtAuf() {
        MyUserEntity k = benutzer("sperre-c@example.com", "default", "light", "USER");
        Page a = offen("leitung-c@example.com", "default", "light", 1440, "ROOT", "USER");
        long eigene = userRepository.findByUsername("leitung-c@example.com").getId();
        assertThat(a.locator("#sperren-" + eigene)).isDisabled();
        assertThat(a.locator("#wechseln-" + eigene)).isDisabled();
        assertThat(a.locator("#vergessen-" + k.getId())).isDisabled();
        Page b = a.context().newPage();
        b.navigate(url(SEITE));

        a.click("#sperren-" + k.getId());
        assertThat(a.locator("#pt-frage")).containsText("CalDAV");
        a.keyboard().press("Enter");
        assertThat(a.locator("#pt-rueckfrage")).isHidden();
        assertFalse(stand(k).isGesperrt(), "«Nein» ist vorgewählt");
        a.click("#sperren-" + k.getId());
        ja(a);
        assertThat(zeile(a, "sperre-c@example.com").locator(".pt-chip-fehler")).isVisible();
        assertTrue(stand(k).isGesperrt());

        b.click("#sperren-" + k.getId());
        ja(b);
        assertThat(b.locator("#entsperren-" + k.getId())).isVisible();
        assertTrue(stand(k).isGesperrt(), "der alte Tab entsperrt nicht");
        a.click("#entsperren-" + k.getId());
        ja(a);
        assertThat(a.locator("#sperren-" + k.getId())).isVisible();
        assertFalse(stand(k).isGesperrt());
        a.context().close();
    }

    @Test
    void zweiTabs_derSpaetereUeberschreibtNichts() {
        MyUserEntity k = benutzer("tabs-d@example.com", "default", "light", "USER");
        Page a = offen("leitung-d@example.com", "default", "light", 1440, "ADMIN", "USER");
        Page b = a.context().newPage();
        a.navigate(url(SEITE + "?id=" + k.getId()));
        b.navigate(url(SEITE + "?id=" + k.getId()));
        a.fill("#vorname", "aus Tab 1");
        a.click("dialog button[form=kontoForm]");
        assertThat(a.locator("dialog[data-pt-dialog]")).hasCount(0);
        b.fill("#nachname", "aus Tab 2");
        b.click("dialog button[form=kontoForm]");
        assertThat(b.locator("#fehler")).isVisible();
        assertThat(b.locator("#nachname")).hasValue("aus Tab 2");
        assertEquals("aus Tab 1", stand(k).getVorname());
        assertEquals("Muster", stand(k).getNachname());
        a.context().close();
    }

    @Test
    void wechselUndZurueck() {
        MyUserEntity k = benutzer("wechsel-e@example.com", "default", "light", "USER");
        Page seite = offen("leitung-e@example.com", "default", "light", 1440, "ROOT", "USER");
        seite.click("#wechseln-" + k.getId());
        ja(seite);
        assertThat(seite.locator(".pt-wechsel")).isVisible();
        assertFalse(seite.url().contains("useradmin"), seite.url());
        assertEquals(403, seite.navigate(url(SEITE)).status());
        seite.context().close();
    }

    /** What the page does not offer, sent by hand with a valid token. */
    @Test
    void vonHandGebauteAnfragen() {
        MyUserEntity fremd = benutzer("fremd-f@example.com", "beta", "light", "USER");
        MyUserEntity root = benutzer("root-f@example.com", "alpha", "light", "ROOT", "USER");
        MyUserEntity eigen = benutzer("eigen-f@example.com", "alpha", "light", "USER");
        Page seite = offen("leitung-f@example.com", "alpha", "light", 1440, "ADMIN", "USER");
        assertThat(zeile(seite, "eigen-f@example.com")).hasCount(1);
        assertFalse(seite.content().contains("fremd-f@example.com"));
        assertThat(seite.locator("th[data-spalte=impersonate]")).hasCount(0);
        assertFalse(seite.content().contains("Impersonate"), "die Spalte steht nirgends");
        seite.navigate(url(SEITE + "?id=" + fremd.getId()));
        assertThat(seite.locator("dialog[data-pt-dialog]")).hasCount(0);
        assertFalse(seite.content().contains("fremd-f@example.com"));

        String token = seite.locator("input[name=_csrf]").first().inputValue();
        String vorher = userRepository.findAll().toString();
        for (MyUserEntity ziel : List.of(fremd, root)) {
            for (String aktion : List.of("speichern", "loeschen", "sperren", "entsperren", "wechseln")) {
                sende(seite, "_csrf", token, "aktion", aktion, "id", "" + ziel.getId(), "username", "uebernommen@example.com", "passwort", "x", "rollen", "user");
                assertEquals(vorher, userRepository.findAll().toString(), aktion + " " + ziel.getUsername());
            }
        }
        seite.navigate(url(SEITE + "?id=" + eigen.getId()));
        String stand = seite.locator("input[name=stand]").inputValue();
        for (String rolle : List.of("root", "admin", "system", "PROPERTY_MANDAT_BETA", "PROPERTY_ALLES")) {
            sende(seite, "_csrf", token, "aktion", "speichern", "id", "" + eigen.getId(), "stand", stand, "username", "eigen-f@example.com", "rollen", rolle);
            assertEquals(vorher, userRepository.findAll().toString(), rolle);
        }
        // the same request without anything forbidden takes effect, tenant and lock flag from outside do not
        sende(seite, "_csrf", token, "aktion", "speichern", "id", "" + eigen.getId(), "stand", stand, "username", "eigen-f@example.com",
                "rollen", "USER", "vorname", "Eva", "mandat", "beta", "zusatz", "beta", "gesperrt", "true", "totpEnabled", "true", "password", "roh");
        MyUserEntity danach = stand(eigen);
        assertEquals("Eva", danach.getVorname());
        assertEquals("alpha", danach.getMandat());
        assertEquals(eigen.getPassword(), danach.getPassword());
        assertFalse(danach.isGesperrt() || danach.isTotpEnabled());
        assertEquals(List.of(), zusatzMandate.findByUsername("eigen-f@example.com"));

        assertEquals(403, seite.context().request().post(url(SEITE), formular("aktion", "loeschen", "id", "" + eigen.getId())).status(), "ohne CSRF-Token");
        assertNotNull(stand(eigen));
        seite.context().close();

        Page person = angemeldet(browser, "person-f@example.com", "alpha", "light", 1440, "USER");
        assertEquals(403, person.navigate(url(SEITE)).status());
        person.context().close();
    }

    private void sende(Page seite, String... paare) {
        seite.context().request().post(url(SEITE), formular(paare));
    }

    /** The way back works as well: both kinds of table read and write the same state. */
    @Test
    void einstellungenDerJsfTabelleGeltenWeiter() {
        String name = "leitung-g@example.com";
        Page seite = angemeldet(browser, name, "default", "light", 1600, "ADMIN", "USER");
        seite.navigate(url("/nosec/tabellen-probe.xhtml"));
        seite.locator("#fm\\:tbl thead th:has(.ui-column-title:text-is('Nachname'))").locator(".ui-column-title").click();
        seite.locator("#fm\\:tbl thead th.ui-state-active").waitFor();
        seite.click("#fm\\:anz-oeffnen");
        seite.locator(".pt-ts-panel .ui-tabs-nav li").nth(1).click();
        seite.locator(".pt-ts-reihenfolge li.ui-orderlist-item[data-item-value='id'] .pt-ts-schalter-sichtbar").click();
        seite.locator("#fm\\:tbl thead th .ui-column-title:text-is('ID')").waitFor(new Locator.WaitForOptions().setState(com.microsoft.playwright.options.WaitForSelectorState.HIDDEN));
        seite.waitForCondition(() -> Boolean.FALSE.equals(einstellungen.findByUniqueId(name).getTabellenStaende().get("default/useradmin").getColumnVisible().get("id")));
        seite.context().close();

        Page neu = offen(name, "default", "light", 1440);
        assertThat(neu.locator("th[data-spalte=username]")).hasCount(1);
        assertThat(neu.locator("th[data-spalte=id]")).hasCount(0);
        assertThat(neu.locator("th[data-spalte=nachname]")).hasAttribute("aria-sort", "ascending");
        neu.click("#useradmin-oeffnen");
        neu.locator("#useradmin-id-an").check();
        assertThat(neu.locator("th[data-spalte=id]")).hasCount(1);
        neu.context().close();

        Page zurueck = angemeldet(browser, name, "default", "light", 1600);
        zurueck.navigate(url("/nosec/tabellen-probe.xhtml"));
        assertThat(zurueck.locator("#fm\\:tbl thead th .ui-column-title:text-is('ID')")).isVisible();
        zurueck.context().close();
    }

    @Test
    void alteAdresseUndFilter() {
        MyUserEntity k = benutzer("lesezeichen-h@example.com", "default", "light", "USER");
        Page seite = offen("leitung-h@example.com", "default", "light", 1440, "ROOT", "USER");
        seite.navigate(url("/useradmin.xhtml?id=" + k.getId()));
        assertEquals(url(SEITE + "?id=" + k.getId()), seite.url());
        assertThat(seite.locator("#username")).hasValue("lesezeichen-h@example.com");
        seite.keyboard().press("Escape");
        assertThat(seite.locator("dialog[data-pt-dialog]")).hasCount(0);
        seite.fill("#useradmin-username-filter", "LESEZEICHEN");
        assertThat(seite.locator(".pt-ts tbody tr")).hasCount(1);
        assertEquals(url(SEITE), seite.url());
        seite.context().close();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390", "light, 1280"})
    void aussehen(String modus, int breite) {
        MyUserEntity k = benutzer("anna.muster@example.com", "default", "light", "USER", "ADMIN");
        Page seite = offen("leitung-" + modus + breite + "@example.com", "default", modus, breite, "ROOT", "USER");
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        assertEquals(List.of(), zeile(seite, "anna.muster@example.com").evaluate("""
                tr => [...tr.querySelectorAll('.pt-knopf')].filter(b => {
                    const r = b.getBoundingClientRect();
                    return !r.width || r.left < 0 || r.right > Math.min(innerWidth, tr.closest('.pt-ts-rahmen').getBoundingClientRect().right + 1);
                }).map(b => b.id)"""), "jeder Knopf ohne Schieben sichtbar");
        bild(seite, "liste", modus, breite);
        seite.click("#bearbeiten-" + k.getId());
        assertThat(seite.locator("#username")).hasValue("anna.muster@example.com");
        bild(seite, "dialog", modus, breite);
        seite.locator("#rollen summary").click();
        seite.locator("#startpage").scrollIntoViewIfNeeded();
        bild(seite, "dialog-unten", modus, breite);
        assertEquals(true, seite.evaluate("(d => d.scrollWidth <= d.clientWidth)(document.querySelector('dialog[data-pt-dialog]'))"), "Dialog ohne Querscrollen");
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
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/useradmin", name + "-" + modus + "-" + breite + ".png")));
    }

    private MyUserEntity benutzer(String name, String mandat, String modus, String... rollen) {
        if (userRepository.findByUsername(name) != null) {
            return userRepository.findByUsername(name);
        }
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setMandat(mandat);
        user.setVorname("Vera");
        user.setNachname("Muster");
        List.of(rollen).forEach(user::addRole);
        userRepository.save(user);
        UserPreference wahl = new UserPreference();
        wahl.setUniqueId(name);
        wahl.setDarkMode(modus);
        einstellungen.save(wahl);
        return user;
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
