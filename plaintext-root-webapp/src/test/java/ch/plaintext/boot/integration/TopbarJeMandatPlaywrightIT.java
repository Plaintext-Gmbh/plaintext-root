/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import beispiel.BeispielSeite;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.BenutzermenuBeitrag;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.web.VersionBean;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Component;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3282: the top bar hidden per tenant, on a JSF page and on a page without JSF, wide and on the phone. The person
 * still reaches account, language and sign-out; the other tenant and the administration keep the bar.
 * Screenshots: {@code target/topbar-je-mandat/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.menu.scan-package=ch.plaintext,beispiel", "plaintext.oberflaeche.topbar-rollen=KASSE",
        "plaintext.oberflaeche.farbwahl=false", "plaintext.security.page-guard.aliases.einladen=beispiel"})
@ActiveProfiles("test")
@Import(BeispielSeite.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TopbarJeMandatPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";
    private static final String KEY = "oberflaeche.topbar";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "topbarjemandatplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired ISettingsService settings;
    @Autowired VersionBean version;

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
    void leisteAusInAlpha() {
        settings.setSetting(KEY, "alpha", "false", "BOOLEAN", null);
        settings.deleteSetting(KEY, "beta");
    }

    @ParameterizedTest(name = "{0} {1}px {2}")
    @CsvSource({"/myuser.html, 1440, light", "/myuser.html, 390, dark", "/beispiel.html, 1440, dark", "/beispiel.html, 390, light"})
    void ausgeblendetOhneStreifenMitKontoInDerFusszeile(String adresse, int breite, String modus) {
        String name = "tb-kunde-" + modus + breite;
        Page seite = angemeldet(name, "alpha", modus, breite, "USER", "BEISPIEL");
        seite.navigate(url(adresse));

        assertThat(seite.locator(".layout-topbar, .menu-wrapper, #layout-config")).hasCount(0);
        assertEquals("0px 0px", seite.locator(".layout-main").evaluate("e => getComputedStyle(e).paddingTop + ' ' + getComputedStyle(e).marginLeft"));
        assertEquals(0, ((Number) seite.locator(".layout-main").evaluate("e => e.getBoundingClientRect().top + scrollY")).intValue());
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        assertEquals(true, seite.locator(".pt-konto").evaluate("k => [...k.querySelectorAll('a, button')].every(e => {"
                + " const r = e.getBoundingClientRect(); return r.width >= 44 && r.height >= 44 && r.left >= 0 && r.right <= innerWidth; })"), "antippbar");
        assertThat(seite.locator(".pt-konto a[href*='myuser.html']")).hasCount(1);
        bild(seite, adresse.substring(1).replace(".html", ""), modus, breite);
        seite.locator(".pt-konto").scrollIntoViewIfNeeded();
        bild(seite, adresse.substring(1).replace(".html", "") + "-fuss", modus, breite);

        seite.locator(".pt-konto-sprache").getByText("fr").click();
        assertThat(seite.locator(".pt-konto [data-pt-logout-form]")).not().hasText("Abmelden");
        assertThat(seite.locator(".pt-konto-sprache .pt-aktiv")).hasText("fr");
        seite.locator(".pt-konto [data-pt-logout-form]").click();
        seite.waitForURL("**/login.html**");
        seite.navigate(url(adresse));
        assertTrue(seite.url().contains("login"), "abgemeldet: " + seite.url());
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    @ParameterizedTest(name = "{0} in {1}")
    @CsvSource({"BEISPIEL, beta", "ADMIN, alpha", "ROOT, alpha", "KASSE, alpha"})
    void andereBehaltenDieLeiste(String rolle, String mandat) {
        Page seite = angemeldet("tb-" + rolle.toLowerCase() + "-" + mandat, mandat, "light", 1440, "USER", "BEISPIEL", rolle);
        for (String adresse : List.of("/myuser.html", "/beispiel.html")) {
            seite.navigate(url(adresse));
            assertThat(seite.locator(".layout-topbar")).isVisible();
            assertThat(seite.locator(".layout-menu")).hasCount(1);
            assertThat(seite.locator(".pt-konto")).hasCount(0);
        }
        seite.context().close();
    }

    /** Finds the switch without the user administration; the condition keeps it out of every other test. */
    @RestController
    @ConditionalOnProperty("plaintext.oberflaeche.topbar-rollen")
    static class WechselProbe {
        @Autowired PlaintextSecurity security;

        @GetMapping("/nosec/probe-wechsel-bild")
        String wechsel(@RequestParam long id) {
            security.startImpersonation(id);
            return "" + security.isImpersonating();
        }
    }

    /** Karte 3442: who one is and the way back, on both kinds of pages, even where the tenant hides the bar. */
    @ParameterizedTest(name = "{0} {1}px {2}")
    @CsvSource({"/myuser.html, 1440, light", "/myuser.html, 390, dark", "/beispiel.html, 1440, dark", "/beispiel.html, 390, light"})
    void imWechselStehtWerManIst_undDerWegZurueck(String adresse, int breite, String modus) {
        String person = "wechsel-ziel-" + modus;
        benutzer(person, "alpha", modus, "USER", "BEISPIEL");
        MyUserEntity ziel = userRepository.findByUsername(person);
        ziel.setVorname("Mia");
        ziel.setNachname("Muster");
        userRepository.save(ziel);
        String ich = "tb-wechsel-" + modus + breite;
        Page seite = angemeldet(ich, "alpha", modus, breite, "USER", "BEISPIEL", "ROOT");
        seite.navigate(url(adresse));
        assertThat(seite.locator(".pt-wechsel")).hasCount(0);
        seite.navigate(url("/nosec/probe-wechsel-bild?id=" + ziel.getId()));
        seite.navigate(url(adresse));

        assertThat(seite.locator(".pt-wechsel strong")).hasText("Mia Muster");
        assertEquals(true, seite.locator(".pt-wechsel").evaluate("w => { const r = w.getBoundingClientRect(), k = w.querySelector('a, button').getBoundingClientRect();"
                + " return r.left >= 0 && r.right <= innerWidth && r.bottom <= innerHeight && r.top > innerHeight / 2 && k.height >= 44 && k.width >= 44 && r.height < 60; }"), "im Bild, antippbar und auf einer Zeile");
        assertEquals(true, seite.evaluate("document.documentElement.scrollWidth <= innerWidth"), "kein Querscrollen");
        bild(seite, "wechsel-" + adresse.substring(1).replace(".html", ""), modus, breite);

        seite.locator(".pt-wechsel").locator("a, button").click();
        assertThat(seite.locator(".pt-wechsel")).hasCount(0);
        assertThat(seite.locator(".layout-topbar")).isVisible();
        assertEquals(List.of(), jsFehler);
        seite.context().close();
    }

    /** Karte 3451: entry of a module, only for the people of one test. */
    @Component
    @ConditionalOnProperty("plaintext.oberflaeche.topbar-rollen")
    static class BeitragProbe implements BenutzermenuBeitrag {
        @Autowired PlaintextSecurity security;

        @Override public String id() { return "probe"; }
        @Override public String text() { return "Notiz"; }
        @Override public String icon() { return "pi pi-comment"; }
        @Override public String skript() { return "/jakarta.faces.resource/probe.js.xhtml?ln=beitrag"; }
        @Override public boolean sichtbar() { return security.getUser().startsWith("tb-beitrag"); }
    }

    /**
     * Karte 3451: the entry of a module in the user menu or the footer, on a JSF page ({@code einladen}) and on one without
     * JSF. Its script knows module, version and page, and the headers of root allow a picture of the screen.
     */
    @ParameterizedTest(name = "{0} {1} {2}px {3}")
    @CsvSource({"einladen, beta, 1440, light", "einladen, beta, 390, dark", "einladen, alpha, 390, light",
            "beispiel, beta, 1440, dark", "beispiel, beta, 390, light", "beispiel, alpha, 1440, light"})
    void punktEinesModulsMitSkript(String name, String mandat, int breite, String modus) {
        Page seite = angemeldet("tb-beitrag-" + mandat + modus + breite, mandat, modus, breite, "USER", "BEISPIEL");
        seite.navigate(url("/" + name + ".html?geheim=42"));
        boolean leiste = mandat.equals("beta");
        if (leiste) {
            seite.locator("#user-menu-button").click();
        }
        Locator punkt = seite.locator("[data-pt-beitrag=probe]");
        assertThat(punkt).hasText("Notiz");
        assertThat(punkt).isVisible();
        bild(seite, "beitrag-" + name + "-" + mandat, modus, breite);
        assertEquals("", punkt.evaluate("e => { const r = e.getBoundingClientRect(); return r.left >= 0 && r.right <= innerWidth && r.height >= 36 ? '' : JSON.stringify(r); }"), "im Bild");
        punkt.click();
        assertThat(seite.locator("body")).hasAttribute("data-probe", "beispiel|" + version.getVersion() + "|" + name + ".html|csrf");
        if (leiste) {
            assertThat(seite.locator("#user-menu-dropdown")).isHidden();
        }
        if (name.equals("beispiel")) { // a form that leads to another page exchanges only #inhalt, the button follows
            seite.evaluate("() => { const f = document.createElement('form'); f.action = '/myuser.html'; document.getElementById('inhalt').append(f); htmx.process(f); f.requestSubmit(); }");
            assertThat(seite.locator("[data-pt-beitrag=probe]")).hasAttribute("data-seite", "myuser.html");
            assertThat(seite.locator("[data-pt-beitrag=probe]")).hasAttribute("data-modul", "");
        }
        assertEquals(true, seite.evaluate("document.featurePolicy.allowsFeature('display-capture')"), "Bildschirmaufnahme");
        assertEquals(List.of(), jsFehler);
        seite.context().close();

        Page andere = angemeldet("tb-ohne-" + mandat + modus + breite, mandat, modus, breite, "USER", "BEISPIEL");
        andere.navigate(url("/" + name + ".html"));
        assertThat(andere.locator("[data-pt-beitrag], script[src*=probe]")).hasCount(0);
        andere.context().close();
    }

    private static void bild(Page seite, String name, String modus, int breite) {
        seite.waitForTimeout(400);
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/topbar-je-mandat", name + "-" + modus + "-" + breite + ".png")));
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
        benutzer(name, mandat, modus, rollen);
        Page seite = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 900).setLocale("en-US")).newPage();
        seite.navigate(url("/login.html"));
        seite.fill("#username", name);
        seite.fill("#password", PASSWORT);
        seite.locator("#password").press("Enter");
        seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
        seite.waitForLoadState();
        jsFehler.clear();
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
