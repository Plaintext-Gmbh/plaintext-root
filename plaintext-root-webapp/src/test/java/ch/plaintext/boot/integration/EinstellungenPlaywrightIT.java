/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import beispiel.BeispielSeite;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karten 3340 and 3334: both pages «Einstellungen» in the browser, screenshots in {@code target/einstellungen/}. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.menu.scan-package=ch.plaintext,beispiel", "plaintext.oberflaeche.topbar-rollen=KASSE",
        "plaintext.oberflaeche.farbwahl=false"})
@ActiveProfiles("test")
@Import({BeispielSeite.class, EinstellungenPlaywrightIT.Menues.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EinstellungenPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";
    private static final String ADMIN = "/admin-einstellungen.html";
    private static final String KEY = "oberflaeche.topbar";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "einstellungenplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;
    @Autowired ISettingsService settings;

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

    @Test
    void adminStelltDenEigenenMandantenEin() {
        waehleFarbe(angemeldet("ei-kundin", "beta", "light", 1440, "USER", "BEISPIEL"));
        Page kundin = angemeldet("ei-kundin", "beta", "light", 1440, "USER", "BEISPIEL");
        assertEquals("#123456", farbe(kundin));

        Page seite = angemeldet("ei-chef", "beta", "light", 1440, "USER", "ADMIN");
        seite.navigate(url(ADMIN));
        assertThat(seite.locator("#nurRoot")).hasCount(0);
        assertThat(seite.locator(".layout-menu a[href='admin-einstellungen.html']")).hasCount(1);
        assertThat(seite.locator(".layout-menu a[href='setup.html']")).hasCount(0);
        seite.click("#topbar");
        seite.locator("#farbe label", new Page.LocatorOptions().setHasText("Orange")).click();
        assertThat(seite.locator(".pt-einst-muster")).isVisible();
        bild(seite, "admin", "light", 1440);
        seite.click("#eigeneErlaubt");
        seite.click("#speichern");
        assertThat(seite.locator("#inhalt .pt-meldung")).containsText("Gespeichert");
        assertEquals("false", settings.getString(KEY, "beta"));
        assertEquals("orange", settings.getString("oberflaeche.farbe", "beta"));
        assertEquals("false", settings.getString("oberflaeche.eigene-farbe", "beta"));
        assertNull(settings.getString("oberflaeche.farbe", "alpha"), "fremder Mandant unberührt");
        String orange = farbe(seite);

        for (String adresse : List.of("/myuser.html", "/beispiel.html")) {
            kundin.navigate(url(adresse));
            assertThat(kundin.locator(".layout-topbar")).hasCount(0);
            assertEquals(orange, farbe(kundin), adresse);
            seite.navigate(url("/myuser.html"));
            assertThat(seite.locator("#themeColorGrid")).hasCount(0);
        }

        seite.navigate(url(ADMIN));
        bild(seite, "admin-gespeichert", "light", 1440);
        seite.locator("#farbe label", new Page.LocatorOptions().setHasText("Vorgabe der App")).click();
        assertThat(seite.locator(".pt-einst-muster")).hasCount(0);
        seite.click("#eigeneErlaubt");
        seite.click("#speichern");
        assertThat(seite.locator("#inhalt .pt-meldung")).containsText("Gespeichert");
        kundin.navigate(url("/myuser.html"));
        assertEquals("#123456", farbe(kundin), "die frühere Wahl gilt wieder");
        assertEquals(List.of(), jsFehler);
    }

    @ParameterizedTest(name = "{0} {1}px")
    @CsvSource({"light, 1440", "dark, 1440", "light, 390"})
    void rootSiehtBeideSeiten(String modus, int breite) {
        Page seite = angemeldet("ei-root-" + modus + breite, "alpha", modus, breite, "USER", "ROOT");
        for (String adresse : List.of(ADMIN, "/setup.html")) {
            seite.navigate(url(adresse));
            bild(seite, adresse.substring(1).replace(".html", ""), modus, breite);
            for (Locator bereich : seite.locator(".pt-einst details.pt-karte > summary, #inhaltBereich > summary").all()) {
                bereich.click();
            }
            seite.evaluate("scrollTo(0, 0)");
            bild(seite, adresse.substring(1).replace(".html", "") + "-offen", modus, breite);
            assertEquals("", seite.evaluate("""
                    [...document.querySelectorAll('.pt-einst, .pt-einst *')]
                        .filter(e => e.checkVisibility() && !e.closest('.pt-ts') && e.getBoundingClientRect().right > innerWidth + 1)
                        .map(e => e.tagName + '.' + e.className).join(' ')"""), adresse);
        }
        assertEquals(List.of(), jsFehler);
    }

    @Test
    void rootSpeichertDieBereiche() {
        Page seite = angemeldet("ei-root", "alpha", "light", 1440, "USER", "ROOT");
        seite.navigate(url(ADMIN));
        seite.locator("summary", new Page.LocatorOptions().setHasText("Erscheinungsbild")).click();
        seite.fill("#footerText", "Fuss 3340");
        seite.click("#fusszeile-speichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("Footer-Einstellungen gespeichert");
        assertEquals("Fuss 3340", settings.getString("branding.footer.text", "alpha"));
        assertNull(settings.getString("branding.footer.showVersion", "alpha"), "nicht angefasst, nicht geschrieben");
        seite.navigate(url(ADMIN));
        assertThat(seite.locator(".layout-footer")).containsText("Fuss 3340");

        seite.navigate(url("/settings.html"));
        assertTrue(seite.url().endsWith("/setup.html"), seite.url());
        assertThat(seite.locator(".pt-einst a[href$='/admin-einstellungen.html']")).isVisible();
        seite.locator("summary", new Page.LocatorOptions().setHasText("Erweitert")).click();
        seite.click("#neuerEintrag");
        assertThat(seite.locator("dialog[open] #key")).isVisible();
        seite.navigate(url("/setup.html"));
        seite.click("#home");
        seite.click("#startseiteSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("gespeichert");
        seite.navigate(url("/setup.html"));
        assertThat(seite.locator(".layout-menu a:has(.pi-home)")).hasCount(0);
        seite.click("#home");
        seite.click("#startseiteSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("gespeichert");
        seite.navigate(url("/setup.html"));
        assertThat(seite.locator(".layout-menu a:has(.pi-home)")).hasCount(1);
        assertEquals(List.of(), jsFehler);
    }

    @Test
    void erweitertAnlegenAendernLoeschen() {
        Page seite = angemeldet("ei-root-erweitert", "alpha", "light", 1440, "USER", "ROOT");
        seite.navigate(url("/setup.html"));
        seite.locator("summary", new Page.LocatorOptions().setHasText("Erweitert")).click();
        Locator dialog = seite.locator("dialog[open]");
        Locator zeile = seite.locator("#schluessel tbody tr", new Page.LocatorOptions().setHasText("probe.karte3340"));

        seite.click("#neuerEintrag");
        seite.fill("#key", "probe.karte3340");
        seite.fill("#wert", "eins");
        seite.click("#eintragSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("Einstellung gespeichert");
        assertThat(dialog).hasCount(0);
        seite.fill("#suche", "karte3340");
        seite.click("#suchen");
        assertThat(seite.locator("#schluessel tbody tr")).hasCount(1);
        assertThat(zeile).containsText("eins");
        assertEquals("eins", settings.getString("probe.karte3340", "alpha"));

        zeile.locator("a").first().click();
        assertThat(seite.locator("#key[readonly]")).isVisible();
        seite.fill("#wert", "zwei");
        seite.click("#eintragSpeichern");
        assertThat(zeile).containsText("zwei");
        assertEquals("zwei", settings.getString("probe.karte3340", "alpha"));

        zeile.locator("a").first().click();
        seite.click("#loeschen");
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(zeile).hasCount(0);
        assertNull(settings.getString("probe.karte3340", "alpha"));
        assertEquals(List.of(), jsFehler);
    }

    /** Karte 3435: the switch holds on the next page, with JSF and without; the framework menus stay on top. */
    @Test
    void rootSortiertDasMenueAlphabetisch() {
        Page seite = angemeldet("ei-root-menue", "alpha", "light", 1440, "USER", "ADMIN", "ROOT");
        seite.navigate(url("/setup.html"));
        List<String> vorher = menue(seite);
        assertEquals(List.of("Home", "Root", "Admin"), vorher.subList(0, 3));
        assertEquals(List.of("Zeiten", "Übungen"), vorher.stream().filter(List.of("Zeiten", "Übungen")::contains).toList());
        List<String> unterRoot = kinder(seite, "Root");
        assertEquals(List.of("Touren", "Äpfel", "Einstellungen"), kinder(seite, "Zeiten"));
        bildMenue(seite, "menue-vorher");

        seite.click("#menueAlphabetisch");
        seite.click("#menueSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("ab der nächsten Seite");
        for (String adresse : List.of("/myuser.html", "/setup.html")) {
            seite.navigate(url(adresse));
            List<String> nachher = menue(seite);
            assertEquals(List.of("Home", "Root", "Admin"), nachher.subList(0, 3), adresse);
            assertEquals(List.of("Übungen", "Zeiten"), nachher.stream().filter(List.of("Zeiten", "Übungen")::contains).toList(), adresse);
            assertEquals(unterRoot, kinder(seite, "Root"), adresse);
            assertEquals(List.of("Äpfel", "Touren", "Einstellungen"), kinder(seite, "Zeiten"), adresse);
        }
        assertThat(seite.locator("#menueAlphabetisch")).isChecked();
        bildMenue(seite, "menue-nachher");
        seite.click("#menueAlphabetisch");
        seite.click("#menueSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("ab der nächsten Seite");
        seite.navigate(url("/setup.html"));
        assertEquals(vorher, menue(seite));
        assertEquals(List.of(), jsFehler);
    }

    private static final String TITEL = "e => [...e.children].map(li => li.querySelector(':scope > a > span').textContent.trim())";

    @SuppressWarnings("unchecked")
    private static List<String> menue(Page seite) {
        return (List<String>) seite.locator("ul.layout-menu").evaluate(TITEL);
    }

    @SuppressWarnings("unchecked")
    private static List<String> kinder(Page seite, String menue) {
        return (List<String>) seite.locator("ul.layout-menu > li").filter(new Locator.FilterOptions().setHas(
                seite.locator(":scope > a > span", new Page.LocatorOptions().setHasText(menue)))).locator("> ul").evaluate(TITEL);
    }

    private static void bildMenue(Page seite, String name) {
        seite.locator("ul.layout-menu > li > a", new Page.LocatorOptions().setHasText("Zeiten")).click();
        bild(seite, name, "light", 1440);
    }

    /** Module menus whose order is not the alphabet. No {@code @TestConfiguration}: the package scan would bring them into every other test. */
    static class Menues {
        @Bean MenuItemImpl zeiten() { return punkt("Zeiten", "", 40); }
        @Bean MenuItemImpl uebungen() { return punkt("Übungen", "", 41); }
        @Bean MenuItemImpl touren() { return punkt("Touren", "Zeiten", 1); }
        @Bean MenuItemImpl aepfel() { return punkt("Äpfel", "Zeiten", 2); }
        @Bean MenuItemImpl zeitenEinstellungen() { return punkt("Einstellungen", "Zeiten", 0); }

        private static MenuItemImpl punkt(String titel, String eltern, int order) {
            MenuItemImpl m = new MenuItemImpl();
            m.setTitle(titel);
            m.setParent(eltern);
            m.setOrder(order);
            m.setCommand("beispiel.html");
            m.setIcon("pi pi-star");
            m.setRoles(List.of("BEISPIEL"));
            return m;
        }
    }

    private void waehleFarbe(Page seite) {
        UserPreference wahl = einstellungen.findByUniqueId("ei-kundin");
        wahl.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        wahl.setComponentTheme("custom");
        wahl.setCustomColor("#123456");
        einstellungen.save(wahl);
        seite.context().close();
    }

    private static String farbe(Page seite) {
        return (String) seite.evaluate("getComputedStyle(document.documentElement).getPropertyValue('--pt-primary-color').trim()");
    }

    private static void bild(Page seite, String name, String modus, int breite) {
        seite.waitForTimeout(400);
        seite.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target/einstellungen", name + "-" + modus + "-" + breite + ".png")));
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
