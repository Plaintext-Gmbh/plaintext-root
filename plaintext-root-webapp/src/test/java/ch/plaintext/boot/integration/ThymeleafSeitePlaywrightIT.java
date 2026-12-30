/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import beispiel.BeispielSeite;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.notifications.NotificationService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.APIResponse;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3159: a page with Thymeleaf and htmx in the running application: protection (role, CSRF, tenant), header, dialog,
 * selection with search, Swiss date. {@link BeispielSeite} is the page. The {@code *.html} mapping comes back by property
 * on purpose: an instance may still carry it and must not break controller pages. Screenshots: {@code target/thymeleaf-seite/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.menu.scan-package=ch.plaintext,beispiel",
        "server.servlet.session.cookie.secure=false", // WebKit drops secure cookies on http://localhost, Chromium does not
        "joinfaces.faces-servlet.url-mappings=*.jsf,*.xhtml,*.html"})
@ActiveProfiles("test")
@Import(BeispielSeite.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ThymeleafSeitePlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "thymeleafseiteplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired BeispielSeite beispiel;
    @Autowired NotificationService benachrichtigungen;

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
    void daten() {
        jsFehler.clear();
        beispiel.daten.clear();
        eintrag(1, "default", "Erster");
        eintrag(2, "beta", "Fremder");
    }

    private void eintrag(long id, String mandat, String name) {
        BeispielSeite.Eintrag e = new BeispielSeite.Eintrag();
        e.setId(id);
        e.setMandat(mandat);
        e.setName(name);
        e.setBeginn(LocalDate.of(2026, 2, 3));
        beispiel.daten.put(id, e);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/beispiel.html", "/beispiel%2Ehtml", "/beispiel.htm%6C", "/beispiel.html;a=b", "/beispiel.html/", "/BEISPIEL.html"})
    void ohneRolleKeinInhalt(String adresse) {
        Page seite = angemeldet("tl-ohne", "default", "light", 1440, "USER");
        APIResponse antwort = seite.context().request().get(url(adresse));
        assertFalse(antwort.text().contains("Erster"), adresse + " HTTP " + antwort.status());
        seite.context().close();
    }

    @Test
    void ohneAnmeldungZumLogin() {
        Page seite = browser.newPage();
        seite.navigate(url("/beispiel.html"));
        assertTrue(seite.url().contains("login"), seite.url());
        seite.close();
    }

    /** Karte 3403: the next page and another page size keep the parameters of the page. */
    @Test
    void blaetternBehaeltDieParameterDerSeite() {
        for (int i = 10; i < 70; i++) {
            eintrag(i, "default", "Nr " + i);
        }
        Page seite = angemeldet("tl-blatt", "default", "light", 1440, "USER", "BEISPIEL");
        seite.navigate(url("/beispiel.html?filter=a%26b"));
        seite.locator(".pt-blaettern a").last().click();
        seite.waitForURL("**/beispiel.html?filter=a%26b&seite=2&zeilen=20");
        seite.locator(".pt-blaettern select").selectOption("50");
        seite.waitForURL("**/beispiel.html?filter=a%26b&zeilen=50");
        assertEquals("50", seite.locator(".pt-blaettern select").inputValue());
        assertTrue(seite.locator(".pt-blaettern").innerText().contains("1 / 2 (61)"));
        seite.goBack();
        seite.waitForURL("**/beispiel.html?filter=a%26b&seite=2&zeilen=20");
        seite.context().close();
    }

    @Test
    void schreibenNurMitCsrfTokenUndNurImEigenenMandanten() {
        Page seite = angemeldet("tl-mit", "default", "light", 1440, "USER", "BEISPIEL");
        var http = seite.context().request();
        seite.navigate(url("/beispiel.html"));
        String token = (String) seite.evaluate("document.querySelector('input[name=_csrf]').value");

        assertEquals(403, http.post(url("/beispiel.html"), formular("aktion", "loeschen", "id", "1")).status());
        assertEquals(403, http.post(url("/api/kopfzeile/sprache"), formular("sprache", "fr")).status());
        assertEquals(404, http.post(url("/beispiel.html"), formular("aktion", "loeschen", "id", "2", "_csrf", token)).status());
        assertEquals(404, http.post(url("/beispiel.html"), formular("aktion", "speichern", "id", "2", "name", "x", "_csrf", token)).status());
        assertEquals(404, http.get(url("/beispiel.html?aktion=bearbeiten&id=2")).status());
        assertFalse(seite.content().contains("Fremder"));
        assertEquals("Fremder", beispiel.daten.get(2L).getName());

        assertEquals(200, http.post(url("/beispiel.html"), formular("aktion", "speichern", "id", "1", "name", "", "_csrf", token)).status());
        assertEquals("Erster", beispiel.daten.get(1L).getName(), "abgelehnte Eingabe bleibt draussen");
        assertEquals(200, http.post(url("/beispiel.html"), formular("aktion", "speichern", "id", "1", "name", "Neu", "mandat", "beta", "_csrf", token)).status());
        assertEquals("Neu", beispiel.daten.get(1L).getName());
        assertEquals("default", beispiel.daten.get(1L).getMandat(), "mandat steht nicht in der Feldliste");
        seite.context().close();
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390", "dark, 390"})
    void erfassenMitDialogSucheUndDatum(String modus, int breite) {
        Page seite = angemeldet("tl-" + modus + breite, "default", modus, breite, "USER", "ADMIN", "BEISPIEL");
        seite.navigate(url("/beispiel.html"));
        assertEquals("beispiel.html", seite.locator(".layout-menu [aria-current=page]").getAttribute("href"));
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        bild(seite, "liste", modus, breite);

        seite.click("#neu");
        Locator dialog = seite.locator("dialog[data-pt-dialog]");
        assertThat(dialog).isVisible();
        assertThat(seite.locator("#name")).isFocused();
        Object rechts = dialog.evaluate("d => { const k = d.querySelector('.pt-dialog-kopf [data-pt-schliessen]').getBoundingClientRect(),"
                + " r = d.getBoundingClientRect(); return k.top - r.top < 60 && r.right - k.right < 60; }");
        assertEquals(true, rechts, "✕ oben rechts");

        seite.fill("#beginn", "31.02.2026");
        dialog.locator("button[value=speichern]").click();
        assertThat(dialog.locator(".pt-feldfehler")).hasCount(2);
        assertThat(seite.locator("#beginn")).hasValue("31.02.2026");

        seite.fill("#name", "Zweiter");
        Locator suche = seite.getByLabel("Kontakt", new Page.GetByLabelOptions().setExact(true));
        suche.click();
        assertThat(dialog.locator(".pt-auswahl li")).hasCount(100);
        suche.fill("zoe mul");
        assertThat(dialog.locator(".pt-auswahl li")).hasText("Zoë Müller 42");
        bild(seite, "dialog", modus, breite);
        suche.press("Enter");
        assertThat(suche).hasValue("Zoë Müller 42");
        assertThat(dialog).isVisible();

        seite.fill("#beginn", "5.3.2026");
        seite.evaluate("() => { HTMLInputElement.prototype.showPicker = function () { this.dataset.offen = this.value; this.value = '2026-04-09'; this.onchange(); }; }");
        dialog.locator("[data-pt-kalender]").click();
        assertThat(dialog.locator("input[type=date]")).hasAttribute("data-offen", "2026-03-05");
        assertThat(seite.locator("#beginn")).hasValue("09.04.2026");
        dialog.locator("button[value=speichern]").click();

        assertThat(dialog).hasCount(0);
        assertThat(seite.locator(".pt-meldung strong")).hasText("Gespeichert");
        assertThat(seite.locator("table.pt-tabelle tbody tr")).hasCount(2);
        BeispielSeite.Eintrag neu = beispiel.daten.get(3L);
        assertEquals("Zweiter", neu.getName());
        assertEquals(42L, neu.getKontaktId());
        assertEquals(LocalDate.of(2026, 4, 9), neu.getBeginn());

        seite.locator("tbody tr").last().locator("a").click();
        assertThat(seite.locator("#beginn")).hasValue("09.04.2026");
        assertThat(seite.locator("#kontaktId-suche0")).hasValue("Zoë Müller 42");
        dialog.locator(".pt-dialog-kopf [data-pt-schliessen]").click();
        assertThat(dialog).hasCount(0);

        seite.locator("tbody tr").last().locator("button").click();
        seite.locator("#pt-rueckfrage button[value=ja]").click();
        assertThat(seite.locator("tbody tr")).hasCount(1);
        assertNull(beispiel.daten.get(3L));
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    /**
     * Karte 3401: on the phone, title and buttons of the dialog stay visible at every scroll position and every field can be
     * reached. Keyboard and browser bars shrink only the visualViewport, no headless browser has them, so its height is replaced here.
     */
    @ParameterizedTest(name = "{0} x {1}, covered {2}")
    @CsvSource({"390, 844, 0", "390, 844, 60", "390, 844, 336", "390, 420, 0", "844, 340, 0"})
    void dialogAufDemTelefon(int breite, int hoehe, int tastatur) {
        try (Browser webkit = playwright.webkit().launch()) {
            Page seite = angemeldet(webkit, "tl-telefon", "default", "light", breite, "USER", "BEISPIEL");
            seite.setViewportSize(breite, hoehe);
            seite.navigate(url("/beispiel.html?aktion=bearbeiten"));
            assertThat(seite.locator("dialog[data-pt-dialog]")).isVisible();
            seite.evaluate("""
                    tastatur => {
                        document.querySelector('dialog .pt-formular').insertAdjacentHTML('beforeend',
                            Array.from({length: 12}, (_, i) => `<label for="x${i}">Feld</label><input id="x${i}" type="text">`).join(''));
                        if (tastatur) {
                            Object.defineProperty(visualViewport, 'height', {get: () => innerHeight - tastatur});
                            visualViewport.dispatchEvent(new Event('resize'));
                        }
                    }""", tastatur);
            Object verdeckt = seite.evaluate("""
                    tastatur => {
                        const d = document.querySelector('dialog[data-pt-dialog]'), aus = [];
                        const pruefe = (e, was) => {
                            const r = e.getBoundingClientRect();
                            const oben = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
                            if (r.top < 0 || r.bottom > innerHeight - tastatur || !e.contains(oben)) { aus.push(was); }
                        };
                        for (const stand of [0, .5, 1]) {
                            d.scrollTop = stand * d.scrollHeight;
                            pruefe(d.querySelector('.pt-dialog-kopf [data-pt-schliessen]'), 'Schliessen bei ' + stand);
                            pruefe(d.querySelector('button[value=speichern]'), 'Speichern bei ' + stand);
                        }
                        d.querySelectorAll('input[type=text]').forEach(e => { e.focus(); e.scrollIntoView({block: 'nearest'}); pruefe(e, e.id); });
                        return aus.join(', ');
                    }""", tastatur);
            assertEquals("", verdeckt);
            assertEquals("16px", seite.locator("#name").evaluate("e => getComputedStyle(e).fontSize"), "iOS zooms in below 16px");
            bild(seite, "telefon-" + hoehe + "-" + tastatur, "light", breite);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1440, 390})
    void kopfzeile(int breite) {
        benutzer("tl-beta", "beta", "light", "USER");
        String name = "tl-kopf" + breite;
        Page seite = angemeldet(name, "default", "light", breite, "ROOT", "ADMIN", "BEISPIEL");
        benachrichtigungen.notify(name, "default", "probe", "Probetitel", "Probetext", Map.of(), "/beispiel.html");
        seite.navigate(url("/beispiel.html"));

        assertThat(seite.locator("#pt-glocke .topbar-badge")).hasText("1");
        assertEquals(true, seite.locator("#logoutLink").evaluate("e => e.getBoundingClientRect().right <= innerWidth"), "Abmelden im Bild");
        seite.click("#notif-bell-button");
        assertThat(seite.locator(".pt-ungelesen")).containsText("Probetitel");
        assertEquals(true, seite.locator("#notif-dropdown").evaluate("e => { const r = e.getBoundingClientRect(); return r.left >= 0 && r.right <= innerWidth; }"), "Liste im Bild");
        bild(seite, "glocke", "light", breite);
        seite.locator(".pt-ungelesen button").click();
        assertThat(seite.locator("#pt-glocke .topbar-badge")).hasCount(0);

        seite.click("#layout-config-button");
        assertThat(seite.locator("#layout-config")).isVisible();
        bild(seite, "einstellungen", "light", breite);
        seite.waitForResponse(r -> r.url().contains("/api/preferences/save") && r.ok(),
                () -> seite.locator("#config-form input[value=dark]").check());
        assertThat(seite.locator("html")).hasAttribute("data-theme", "dark");
        seite.navigate(url("/beispiel.html"));
        assertThat(seite.locator("html")).hasAttribute("data-theme", "dark");

        seite.click("#i18n-lang-button");
        seite.locator("#i18n-lang-dropdown button[lang=fr]").click();
        assertThat(seite.locator("html")).hasAttribute("lang", "fr");
        assertThat(seite.locator("#logoutLink")).not().hasAttribute("title", "Abmelden");

        seite.navigate(url("/beispiel.html?aktion=bearbeiten&id=1"));
        seite.locator("dialog button[value=speichern]").click();
        assertThat(seite.locator(".pt-meldung strong").first()).hasText("Enregistré");
        seite.locator("select[name=mandat]").selectOption("beta");
        assertThat(seite.locator("tbody tr td").first()).hasText("Fremder");
        assertFalse(seite.url().contains("id="), seite.url());

        if (breite > 640) {
            seite.locator("#global-search-input").fill("Sess");
            assertThat(seite.locator("#global-search-results")).isVisible();
        }
        seite.click("#andere");
        seite.waitForURL("**/myuser.html");
        assertThat(seite.locator("#config-form")).hasCount(1);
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
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/thymeleaf-seite", name + "-" + modus + "-" + breite + ".png")));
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

    private Page angemeldet(String name, String mandat, String modus, int breite, String... rollen) {
        return angemeldet(browser, name, mandat, modus, breite, rollen);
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
