/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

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
import com.microsoft.playwright.options.ScreenshotAnimations;
import com.microsoft.playwright.options.WaitUntilState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3153: the sample pages of plaintext-primeunit (list, dialog, form) and the style guide look the way they were
 * accepted, light and dark, wide and on the phone. Only the content of the page is compared: menu, top bar and footer
 * change with every new page or version.
 *
 * <p>The accepted pictures are in {@code src/test/resources/bilder}. They hold only with the fonts of the Playwright
 * image, so the test runs in the CI and through {@code ci/bildvergleich.sh}, elsewhere it is skipped.
 * How to accept a new state: docs/ui/UI_GRUNDLAGE.md.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.docker.compose.enabled=false",
                "plaintext.cron.default-enabled=false",
                "plaintext.cron.default-startup=false",
                // the sample pages have no menu entry
                "plaintext.security.page-guard.allowlist=/muster-liste.xhtml,/muster-dialog.xhtml,/muster-formular.xhtml"
        }
)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MusterBilderPlaywrightIT {

    private static final String BENUTZER = "pw-musterbilder";
    private static final String PASSWORT = "Playwright-2026!";
    private static final Path ABGENOMMEN = Path.of("src/test/resources/bilder");
    private static final Path ERGEBNIS = Path.of("target/bildvergleich");
    private static final boolean ABNEHMEN = Boolean.getBoolean("bilder.abnehmen");
    /** Per colour channel, 0-255. Border and surface differ by only 31, a tolerance of 32 missed rounder corners. */
    private static final int FARBTOLERANZ = 8;
    private static final int ERLAUBTE_PIXEL = 20;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "musterbilderplaywrightit");
    }

    @LocalServerPort
    int port;
    @Autowired
    MyUserRepository userRepository;
    @Autowired
    PasswordEncoder passwordEncoder;

    private Playwright playwright;
    private Browser browser;

    @TestConfiguration
    static class Muster {
        @Bean
        MusterBean musterBean() {
            return new MusterBean();
        }
    }

    /** The data behind the sample pages: fixed, so that every run shows the same. */
    public static class MusterBean {
        private final List<Vertrag> vertraege = List.of(
                new Vertrag("V-1001", "Aktiv", "ok", new BigDecimal("1250.00")),
                new Vertrag("V-1002", "Läuft aus", "warnung", new BigDecimal("98765.40")),
                new Vertrag("V-1003", "Gekündigt", "fehler", new BigDecimal("0.05")));

        public List<Vertrag> getVertraege() { return vertraege; }
        public Vertrag getAuswahl() { return vertraege.getFirst(); }
        public String getName() { return "Muster AG"; }
        public LocalDate getBeginn() { return LocalDate.of(2026, 1, 15); }
        public boolean isAktiv() { return true; }
        public void neu() { /* the dialog opens in the browser */ }
    }

    public record Vertrag(String nummer, String status, String statusArt, BigDecimal betrag) {
    }

    @BeforeAll
    void setup() {
        Assumptions.assumeTrue(System.getenv("PLAYWRIGHT_BROWSERS_PATH") != null,
                "Only in the Playwright image: other fonts, other pictures. Use ci/bildvergleich.sh");
        MyUserEntity admin = new MyUserEntity();
        admin.setUsername(BENUTZER);
        admin.setMandat("default");
        admin.setPassword(passwordEncoder.encode(PASSWORT));
        admin.addRole("ROOT");
        admin.addRole("ADMIN");
        admin.addRole("USER");
        userRepository.save(admin);
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
    }

    @AfterAll
    void teardown() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    @ParameterizedTest(name = "{0}, {1} px")
    @CsvSource({"light,1440", "dark,1440", "light,390", "dark,390"})
    void seitenSehenAusWieAbgenommen(String modus, int breite) throws IOException {
        List<String> abweichungen = new ArrayList<>();
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                .setViewportSize(breite, 900).setLocale("de-CH").setTimezoneId("Europe/Zurich"))) {
            // The mode comes in as in a user's browser: UserPreferencesBackingBean reads this cookie.
            context.addCookies(List.of(new Cookie("plaintext-theme", modus).setUrl(url("/"))));
            Page page = context.newPage();
            page.setDefaultTimeout(90_000); // the first call compiles the pages, runners are slow
            page.navigate(url("/login.html"));
            page.fill("#username", BENUTZER);
            page.fill("#password", PASSWORT);
            page.locator("#password").press("Enter");
            page.waitForURL(u -> !u.contains("login"));

            for (String seite : List.of("muster-liste", "muster-dialog", "muster-formular", "styleguide")) {
                page.navigate(url("/" + seite + ".html"), new Page.NavigateOptions().setWaitUntil(WaitUntilState.LOAD));
                page.waitForSelector(".pt-seitenkopf h1");
                assertEquals(modus, page.locator("html").getAttribute("data-theme"), "mode did not arrive");
                Locator ausschnitt = page.locator(".layout-content");
                if (seite.equals("muster-dialog")) {
                    page.locator("[id='seite:neu']").click();
                    // the element with the id spans the whole window, the box itself is the parent of the title bar
                    ausschnitt = page.locator("[id='vertragDlg'] .ui-dialog-titlebar").locator("..");
                    ausschnitt.waitFor();
                }
                page.waitForFunction("() => document.fonts.status === 'loaded' && PrimeFaces.ajax.Queue.isEmpty()"
                        + " && document.getAnimations().every(a => a.playState !== 'running')");
                String name = seite + "-" + ("light".equals(modus) ? "hell" : "dunkel") + "-" + breite;
                vergleiche(name, ausschnitt.screenshot(new Locator.ScreenshotOptions()
                        .setAnimations(ScreenshotAnimations.DISABLED)
                        // it is fixed and would lie on top of a page longer than the window
                        .setStyle(".layout-topbar { visibility: hidden !important }")), abweichungen);
            }
        }
        assertTrue(abweichungen.isEmpty(), "Looks different from what was accepted: " + abweichungen
                + ". Intended? Then accept it, see docs/ui/UI_GRUNDLAGE.md");
    }

    /** Writes the new picture to target/bildvergleich and, if it differs, the differing pixels in red beside it. */
    private static void vergleiche(String name, byte[] png, List<String> abweichungen) throws IOException {
        if (ABNEHMEN) {
            Files.write(Files.createDirectories(ABGENOMMEN).resolve(name + ".png"), png);
            return;
        }
        Files.write(Files.createDirectories(ERGEBNIS).resolve(name + ".png"), png);
        Path datei = ABGENOMMEN.resolve(name + ".png");
        if (!Files.exists(datei)) {
            abweichungen.add(name + ": no accepted picture");
            return;
        }
        BufferedImage soll = ImageIO.read(datei.toFile());
        BufferedImage ist = ImageIO.read(new ByteArrayInputStream(png));
        if (soll.getWidth() != ist.getWidth() || soll.getHeight() != ist.getHeight()) {
            abweichungen.add("%s: size %dx%d instead of %dx%d".formatted(name, ist.getWidth(), ist.getHeight(),
                    soll.getWidth(), soll.getHeight()));
            return;
        }
        BufferedImage unterschied = new BufferedImage(ist.getWidth(), ist.getHeight(), BufferedImage.TYPE_INT_RGB);
        int anzahl = 0;
        int links = ist.getWidth(), oben = ist.getHeight(), rechts = 0, unten = 0;
        for (int y = 0; y < ist.getHeight(); y++) {
            for (int x = 0; x < ist.getWidth(); x++) {
                if (abstand(soll.getRGB(x, y), ist.getRGB(x, y)) > FARBTOLERANZ) {
                    unterschied.setRGB(x, y, 0xff0000);
                    anzahl++;
                    links = Math.min(links, x);
                    rechts = Math.max(rechts, x);
                    oben = Math.min(oben, y);
                    unten = Math.max(unten, y);
                }
            }
        }
        if (anzahl > ERLAUBTE_PIXEL) {
            ImageIO.write(unterschied, "png", ERGEBNIS.resolve(name + "-unterschied.png").toFile());
            abweichungen.add("%s: %d pixels, between %d,%d and %d,%d".formatted(name, anzahl, links, oben, rechts, unten));
        }
    }

    private static int abstand(int a, int b) {
        return Math.max(Math.abs((a >> 16 & 255) - (b >> 16 & 255)),
                Math.max(Math.abs((a >> 8 & 255) - (b >> 8 & 255)), Math.abs((a & 255) - (b & 255))));
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }
}
