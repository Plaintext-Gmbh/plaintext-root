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
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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

import java.nio.file.Path;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3087: the menu shows the open page in every menu form, light and dark, and the dashboard can be switched off on
 * the page «Startseite». Screenshots go to {@code target/menue-markierung/}. «Sessions» is moved below «Cron» so that
 * the third level is covered, too.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false",
        "plaintext.menu.platzierung.admin_sessions.parent=Cron"})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MenuMarkierungPlaywrightIT {

    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "menumarkierungplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserPrefsSimpleStorage einstellungen;

    private Playwright playwright;
    private Browser browser;

    @BeforeAll
    void start() {
        try {
            playwright = Playwright.create();
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
        } catch (RuntimeException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Chromium not installed: " + e.getMessage());
        }
    }

    @AfterAll
    void ende() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    @ParameterizedTest(name = "{0} {1} {2}px")
    @CsvSource({"layout-sidebar, light, 1440", "layout-sidebar, dark, 1440", "layout-slim, light, 1440", "layout-slim, dark, 1440",
            "layout-horizontal, light, 1440", "layout-horizontal, dark, 1440",
            "layout-sidebar, light, 390", "layout-slim, dark, 390", "layout-horizontal, light, 390"})
    void offeneSeiteIstMarkiert(String form, String modus, int breite) {
        Page seite = angemeldet(form, modus, breite);
        String[][] faelle = {
                {"/index.html", "index.html"},
                {"/setup.html", "setup.html"},
                {"/mandatemenu.html?a=1&b=2", "mandatemenu.html"},
                {"/mandatemenudetail.html", "mandatemenu.html"},
                {"/sessions.html", "sessions.html"}};
        for (String[] fall : faelle) {
            seite.navigate(url(fall[0]));
            Locator markiert = seite.locator(".layout-menu [aria-current=page]");
            assertEquals(1, markiert.count(), fall[0]);
            assertEquals(fall[1], markiert.getAttribute("href"), fall[0]);
            seite.waitForTimeout(400);
            boolean handy = breite < 992;
            if (handy) {
                seite.locator(".menu-button").click();
                seite.waitForTimeout(400);
            }
            if (!handy && !form.equals("layout-sidebar")) {
                assertEquals(0, seite.locator(".layout-menu > li.active-menuitem").count(), "kein Flyout ueber dem Inhalt: " + fall[0]);
                if (seite.locator(".layout-menu > li.pt-menue-pfad").count() > 0) {
                    assertNotEquals("none", stil(seite.locator(".layout-menu > li.pt-menue-pfad > a"), "boxShadow"), fall[0]);
                    seite.locator(".layout-menu > li.pt-menue-pfad > a").hover();
                    seite.waitForTimeout(400);
                }
            }
            seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/menue-markierung",
                    form + "-" + modus + "-" + breite + "-" + fall[0].replaceAll("^/|\\.html.*", "") + ".png")));
            assertEquals("", verdecktVon(markiert), form + " " + breite + " " + fall[0]);
            assertEquals(stil(seite.locator(".layout-menu"), "--pt-primary-color"), stil(markiert, "backgroundColor"), fall[0]);
        }
        seite.navigate(url("/myuser.html"));
        assertEquals(0, seite.locator(".layout-menu [aria-current=page]").count(), "myuser hat keinen Eintrag");
        seite.context().close();
    }

    @Test
    void vonHandGeschlossenBleibtZu() {
        Page seite = angemeldet("layout-sidebar", "light", 1440);
        seite.navigate(url("/setup.html"));
        Locator root = seite.locator(".layout-menu > li.pt-menue-pfad");
        assertTrue(root.getAttribute("class").contains("active-menuitem"));
        root.locator("> a").click();
        seite.waitForTimeout(2500);
        assertTrue(!root.getAttribute("class").contains("active-menuitem"), "der zweite Lauf von menu.js oeffnet nicht wieder");
        seite.context().close();
    }

    @Test
    void dashboardAusUndWiederAn() {
        Page seite = angemeldet("layout-sidebar", "light", 1440);
        seite.navigate(url("/setup.html"));
        seite.uncheck("#dashboard");
        seite.click("#startseiteSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("Ohne Dashboard");

        assertThat(seite.locator("#dashboard")).not().isChecked(); // what was typed stays
        waehle(seite, "setup.html");
        seite.click("#startseiteSpeichern");
        assertThat(seite.locator("#einst-hinweis")).containsText("gespeichert");
        seite.navigate(url("/index.html"));
        assertTrue(seite.url().endsWith("/setup.html"), seite.url());
        assertEquals(0, seite.locator(".layout-menu a[href='index.html']").count());
        assertEquals("setup.html", seite.locator(".layout-menu > li > a:has(.pi-home)").first().getAttribute("href"));
        assertTrue(!seite.locator("#dashboard").isChecked());
        seite.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/menue-markierung/dashboard-aus.png")));

        seite.click("#zuruecksetzen");
        seite.click("#pt-rueckfrage button[value=ja]");
        assertThat(seite.locator("#einst-hinweis")).containsText("Zurückgesetzt");
        seite.navigate(url("/index.html"));
        assertTrue(seite.url().endsWith("/index.html"), seite.url());
        seite.context().close();
    }

    /** The field with search hides the selection it belongs to. */
    private static void waehle(Page seite, String link) {
        seite.locator("#seite").evaluate("(s, w) => { s.value = w; s.dispatchEvent(new Event('change', {bubbles: true})); }", link);
    }

    /** Computed value; a colour variable is resolved to rgb first. */
    private static String stil(Locator element, String name) {
        return (String) element.first().evaluate("""
                (e, name) => {
                    if (!name.startsWith('--')) return getComputedStyle(e)[name];
                    const probe = e.appendChild(document.createElement('i'));
                    probe.style.color = 'var(' + name + ')';
                    const farbe = getComputedStyle(probe).color;
                    probe.remove();
                    return farbe;
                }""", name);
    }

    /** Empty if the entry is really on the screen, otherwise what lies there: folded away, scrolled out or covered. */
    private static String verdecktVon(Locator element) {
        return (String) element.evaluate("""
                e => {
                    const r = e.getBoundingClientRect();
                    const oben = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
                    return e.contains(oben) ? '' : JSON.stringify(r) + (oben ? oben.outerHTML.slice(0, 120) : ' ausserhalb');
                }""");
    }

    private Page angemeldet(String form, String modus, int breite) {
        String name = "pw-" + form + "-" + modus + "-" + breite;
        if (userRepository.findByUsername(name) == null) {
            MyUserEntity user = new MyUserEntity();
            user.setUsername(name);
            user.setPassword(passwordEncoder.encode(PASSWORT));
            user.addRole("ROOT");
            user.addRole("ADMIN");
            user.setMandat("default");
            userRepository.save(user);
            UserPreference wahl = new UserPreference();
            wahl.setUniqueId(name);
            wahl.setMenuMode(form);
            wahl.setDarkMode(modus);
            einstellungen.save(wahl);
        }
        BrowserContext kontext = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 900));
        kontext.addCookies(List.of(new Cookie("plaintext-theme", modus).setUrl(url("/"))));
        Page seite = kontext.newPage();
        seite.navigate(url("/login.html"));
        seite.fill("#username", name);
        seite.fill("#password", PASSWORT);
        seite.locator("#password").press("Enter");
        seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
        assertEquals(1, seite.locator(".layout-wrapper." + form).count(), "Menueform");
        return seite;
    }

    private String url(String pfad) {
        return "http://localhost:" + port + pfad;
    }
}
