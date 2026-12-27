/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://www.mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.mailtemplate.service.MailTemplateService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3173, Schritt 2 (Repro, kein Umbau): zwei Tabs in <b>derselben</b> Sitzung, die Liste
 * aendert sich im zweiten Tab, ein Klick im ersten Tab trifft den falschen Eintrag.
 *
 * <p>Fund: «Listenseiten halten ihre Liste je Sitzung und loesen einen Klick
 * ueber die Zeilennummer auf.» Die Zeilenaktion wird beim Klick serverseitig ueber den
 * Zeilenindex gegen die <i>aktuelle</i> Liste aufgeloest — der Stift auf Zeile B loescht oder
 * oeffnet dann den Eintrag, der seit dem Rendern auf B's Position gerutscht ist.</p>
 *
 * <p>Zwei Seiten, die beiden Uebergabearten aus der Messung auf 3173:</p>
 * <ul>
 *   <li><b>Objekt-Uebergabe</b> (Modul-Seite): mailtemplates.xhtml,
 *       {@code actionListener="#{mailTemplateBean.edit(t)"} — das Objekt wird beim Decodieren
 *       ueber den Zeilenindex neu aufgeloest, die Referenz schuetzt nicht.</li>
 *   <li><b>Selektion / kein Argument</b> (root-Seite): mandate.xhtml,
 *       {@code p:commandLink} mit {@code f:setPropertyActionListener value="#{mandat}"} und
 *       {@code action="#{mandateBackingBean.selectMandat()}"} — dasselbe in Gruen.</li>
 * </ul>
 *
 * <p><b>Determinismus.</b> Die Listenreihenfolge von mandate.xhtml kommt aus einem HashSet und
 * ist nicht vorhersagbar; deshalb liest der Test die tatsaechliche DOM-Reihenfolge im ersten Tab
 * und loescht im zweiten Tab genau den Vorgaenger W der angeklickten Zeile X. Danach rutscht der
 * stale dargestellte Nachfolger Y auf X's Platz — erwarteter (falscher) Treffer ist also Y.</p>
 *
 * <p>Beide Tests erwarten das <b>KORREKTE</b> Verhalten (Klick auf X trifft X). Sie sind heute
 * rot — genau das ist der Beleg fuer den Fund; nach der Behebung auf 3173 muessen sie gruen
 * werden.</p>
 *
 * <p>Aufbau wie {@link TabellenstandZweiBenutzerPlaywrightIT}: eingebettetes PostgreSQL,
 * Chromium headless; ohne installiertes Chromium ueberspringt sich die Klasse.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.docker.compose.enabled=false",
                "plaintext.cron.default-enabled=false",
                "plaintext.cron.default-startup=false"
        }
)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ZeilenklickZweiTabsPlaywrightIT {

    private static final String ADMIN = "pw-3173-admin";
    private static final String PASSWORT = "Playwright-2026!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "zeilenklickzweitabsplaywrightit");
    }

    @LocalServerPort int port;
    @Autowired MyUserRepository userRepository;
    @Autowired UserMandateRepository userMandateRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired MailTemplateService mailTemplateService;
    @Autowired MandateMenuVisibilityService menuService;

    private Playwright playwright;
    private Browser browser;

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
        if (userRepository.findByUsername(ADMIN) == null) {
            MyUserEntity user = new MyUserEntity();
            user.setUsername(ADMIN);
            user.setPassword(passwordEncoder.encode(PASSWORT));
            user.addRole("ADMIN");
            user.addRole("USER");
            user.addRole("ROOT");
            user.setMandat("default");
            userRepository.save(user);
        }
    }

    @AfterAll
    void closeBrowser() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    private Page anmelden(BrowserContext kontext) {
        Page seite = kontext.newPage();
        seite.navigate(url("/login.html"));
        seite.fill("#username", ADMIN);
        seite.fill("#password", PASSWORT);
        seite.locator("#password").press("Enter");
        seite.waitForURL(u -> !u.contains("login"), new Page.WaitForURLOptions().setTimeout(90_000));
        return seite;
    }

    /** Texte der sichtbaren Zeilen, umlaufsicher getrimmt. */
    private static List<String> zeilenTexte(Locator zeilen) {
        List<String> texte = new ArrayList<>();
        for (String roh : zeilen.allInnerTexts()) {
            texte.add(roh.strip());
        }
        return texte;
    }

    // ------------------------------------------------------------------ Objekt-Uebergabe (Modul-Seite)

    @Test
    @DisplayName("Objekt-Uebergabe: Stift auf Zeile B laedt nach Loeschung in Tab 2 den falschen Override")
    void objektUebergabeModulMailtexte() {
        String a = "mt-3173-a", b = "mt-3173-b", c = "mt-3173-c";
        mailTemplateService.save("default", a, "Betreff A", "Body A", false);
        mailTemplateService.save("default", b, "Betreff B", "Body B", false);
        mailTemplateService.save("default", c, "Betreff C", "Body C", false);

        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            tabA.navigate(url("/mailtemplates.html"));
            tabA.locator("#fm\\:tbl").waitFor();

            List<String> reihen = zeilenTexte(tabA.locator("#fm\\:tbl_data tr"));
            int idxB = indexMitPrefix(reihen, b);
            String w = prefix(reihen.get(idxB - 1));
            String erwarteterFalscher = prefix(reihen.get(idxB + 1));

            // Tab 2, dieselbe Sitzung: Vorgaenger W loeschen (frisches DOM = aktuelle Liste)
            Page tabB = ctx.newPage();
            tabB.navigate(url("/mailtemplates.html"));
            tabB.locator("#fm\\:tbl").waitFor();
            tabB.locator("#fm\\:tbl_data tr")
                    .filter(new Locator.FilterOptions().setHasText(w))
                    .locator("button[title*='entfernen']")
                    .click();
            tabB.locator(".ui-confirmdialog-yes:visible").click();
            tabB.locator("#fm\\:tbl_data tr")
                    .filter(new Locator.FilterOptions().setHasText(w))
                    .waitFor(new Locator.WaitForOptions().setState(com.microsoft.playwright.options.WaitForSelectorState.HIDDEN));

            // Tab 1, veraltetes DOM: Stift auf der Zeile, die noch B zeigt
            tabA.locator("#fm\\:tbl_data tr")
                    .filter(new Locator.FilterOptions().setHasText(b))
                    .locator("button[title='Override ändern']")
                    .click();
            String geladen = warteAufFeld(tabA, "#fm\\:key");

            // Karte 3173: genau ein Klick = genau ein Durchlauf — die Aktion darf nicht doppelt
            // laufen (FacesMessage pro Lauf; zwei Laeufe haetten zwei Meldungen geschrieben).
            assertEquals(1, tabA.locator(".ui-growl-item").count(),
                    "Die Aktion lief nicht genau einmal — Growl-Meldungen: "
                            + tabA.locator(".ui-growl-item").allTextContents());

            assertEquals(b, geladen,
                    "Karte 3173 reproduziert: Stift auf '" + b + "' laedt nach dem Loeschen von '"
                            + w + "' im zweiten Tab den Eintrag auf dessen Platz ('"
                            + erwarteterFalscher + "') statt '" + b + "'");
            assertNotEquals(erwarteterFalscher, geladen);
        }
    }

    // ------------------------------------------------------------------ Selektion / kein Argument (root-Seite)

    @Test
    @DisplayName("Selektion ohne Argument: Klick auf Mandat B waehlt nach Loeschung in Tab 2 das falsche Mandat")
    void selektionRootMandate() {
        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            tabA.navigate(url("/mandate.html"));
            tabA.locator(".mandat-item").first().waitFor();
            for (String name : List.of("md-3173-a", "md-3173-b", "md-3173-c")) {
                tabA.fill("#fm\\:newMandatName", name);
                tabA.locator("button:has-text('Erstellen')").click();
                tabA.locator(".mandat-item")
                        .filter(new Locator.FilterOptions().setHasText(name))
                        .waitFor();
            }

            List<String> reihen = zeilenTexte(tabA.locator(".mandat-item"));
            // Tripel (W, X, Y) direkt hintereinander, W loeschbar (nicht "default"); mit drei
            // erzeugten Mandaten neben "default" gibt es immer ein solches Tripel.
            int[] wxy = tripelMitLoeschbaremVorgaenger(reihen);
            String w = prefix(reihen.get(wxy[0]));
            String x = prefix(reihen.get(wxy[1]));
            String erwarteterFalscher = prefix(reihen.get(wxy[2]));

            // Tab 2, dieselbe Sitzung: W auswaehlen und loeschen
            Page tabB = ctx.newPage();
            tabB.navigate(url("/mandate.html"));
            tabB.locator(".mandat-item").first().waitFor();
            tabB.locator(".mandat-item")
                    .filter(new Locator.FilterOptions().setHasText(w))
                    .locator("a").click(); // der Link ist nur so breit wie der Name, die Mitte der Zeile liegt daneben
            tabB.locator("button:has-text('Aus Verwaltung entfernen')").click();
            tabB.locator(".ui-confirmdialog-yes:visible").click();
            tabB.locator(".mandat-item")
                    .filter(new Locator.FilterOptions().setHasText(w))
                    .waitFor(new Locator.WaitForOptions().setState(com.microsoft.playwright.options.WaitForSelectorState.HIDDEN));

            // Tab 1, veraltetes DOM: auf der Zeile klicken, die noch X zeigt
            // Ausgewaehlt ist dort schon etwas, darum auf die Antwort warten und nicht auf die Markierung
            tabA.waitForResponse(r -> r.request().method().equals("POST"), () -> tabA.locator(".mandat-item")
                    .filter(new Locator.FilterOptions().setHasText(x))
                    .locator("a").click());
            tabA.waitForFunction("() => PrimeFaces.ajax.Queue.isEmpty()");
            String gewaehlt = prefix(tabA.locator(".mandat-item.selected").innerText());

            assertEquals(x, gewaehlt,
                    "Karte 3173 reproduziert: Klick auf '" + x + "' waehlt nach dem Loeschen von '"
                            + w + "' im zweiten Tab den Eintrag auf dessen Platz ('"
                            + erwarteterFalscher + "') statt '" + x + "'");
            assertNotEquals(erwarteterFalscher, gewaehlt);
        }
    }

    // ------------------------------------------------------------------ Feld, das sofort speichert (pt:zeilenFeld)

    @Test
    @DisplayName("Mandatswahl: nach einer Löschung im zweiten Tab bekommt kein Benutzer das Mandat eines anderen")
    void sofortSpeicherndesFeld() {
        List<String> namen = List.of("feld-3173-a", "feld-3173-b", "feld-3173-c", "feld-3173-d");
        for (String name : namen) {
            MyUserEntity user = new MyUserEntity();
            user.setUsername(name);
            user.setPassword(passwordEncoder.encode(PASSWORT));
            user.addRole("USER");
            user.setMandat("anfang");
            userRepository.save(user);
        }
        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            tabA.navigate(url("/mandate.html"));
            tabA.locator("#fm\\:usersTable").waitFor();
            List<String> reihen = zeilenTexte(tabA.locator("#fm\\:usersTable_data tr"));
            List<String> gezeigt = reihen.stream().map(ZeilenklickZweiTabsPlaywrightIT::prefix).filter(namen::contains).toList();
            Page tabB = ctx.newPage();

            // Zweimal: auch der leere Wert darf nicht am Schutz vorbei
            List<String> wahl = List.of("-- Kein Mandat --", "default");
            for (int i = 0; i < wahl.size(); i++) {
                userRepository.delete(userRepository.findByUsername(gezeigt.get(i)));
                tabB.navigate(url("/mandate.html"));
                tabB.locator("#fm\\:usersTable").waitFor();

                // Tab 1 zeigt noch die alte Liste, alle Zeilen darunter sind um eine gerutscht
                tabA.waitForResponse(r -> r.request().method().equals("POST"),
                        waehlen(tabA, gezeigt.get(i + 1), wahl.get(i)));
                tabA.locator(".ui-growl-item:has-text('Eintrag nicht gefunden')").first().waitFor();
                for (String name : gezeigt.subList(i + 1, gezeigt.size())) {
                    assertEquals("anfang", userRepository.findByUsername(name).getMandat(), name + " nach " + wahl.get(i));
                }
                tabA.locator("#fm\\:usersTable_data tr")
                        .filter(new Locator.FilterOptions().setHasText(gezeigt.get(i)))
                        .waitFor(new Locator.WaitForOptions().setState(com.microsoft.playwright.options.WaitForSelectorState.DETACHED));
            }

            // Die Tabelle ist jetzt frisch, die Wahl geht wieder
            String geklickt = gezeigt.get(2);
            waehlen(tabA, geklickt, "default").run();
            warteAufMandat(geklickt, "default");
        } finally {
            // sonst steht ihr Mandat «anfang» in der Liste der anderen Tests
            namen.stream().map(userRepository::findByUsername).filter(Objects::nonNull).forEach(userRepository::delete);
        }
    }

    // ------------------------------------------------------------------ Dialog mit Auswahl je Sitzung (pt:formularEintrag)

    @Test
    @DisplayName("Knopf im Tabellenkopf läuft auch auf einer Seite ohne geschützten Dialog")
    void knopfImTabellenkopf() {
        try (BrowserContext ctx = browser.newContext()) {
            Page seite = anmelden(ctx);
            seite.navigate(url("/mandate.html"));
            var antwort = seite.waitForResponse(r -> r.request().postData() != null // nicht die Anfrage der Tabelle selbst
                            && r.request().postData().contains("jakarta.faces.source=fm%3AusersTable%3A"),
                    () -> seite.locator("button:has-text('Filter zurücksetzen')").first().click());
            assertEquals(200, antwort.status());
            String text = antwort.text();
            assertFalse(text.contains("<error>"), text);
            assertTrue(text.contains("usersTable"), text);
        }
    }

    @Test
    @DisplayName("Benutzerdialog: wählt der zweite Tab einen anderen Benutzer, ändert der erste keinen von beiden")
    void dialogMitAuswahlJeSitzung() {
        String a = "dialog-3173-a@example.org", b = "dialog-3173-b@example.org";
        for (String name : List.of(a, b)) {
            MyUserEntity user = new MyUserEntity();
            user.setUsername(name);
            user.setPassword(passwordEncoder.encode(PASSWORT));
            user.addRole("USER");
            user.setMandat("default");
            user.setVorname("anfang");
            userRepository.save(user);
        }
        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            Page tabB = ctx.newPage();
            oeffneBenutzer(tabA, a);
            oeffneBenutzer(tabB, b);

            tabA.fill("#fm\\:vorname", "aus Tab 1");
            speichern(tabA);
            tabA.locator(ABGEWIESEN).first().waitFor();
            assertEquals("aus Tab 1", tabA.locator("#fm\\:vorname").inputValue(), "der getippte Text bleibt stehen");
            assertEquals(a, tabA.locator("#fm\\:username").inputValue());

            // Auch ein Knopf, der nur sich selbst abschickt, und auch beim zweiten Versuch
            tabA.locator("#fm\\:dlg button:has-text('Benutzer löschen')").click();
            tabA.waitForResponse(r -> r.request().method().equals("POST"),
                    () -> tabA.locator(".ui-confirmdialog-yes:visible").click());
            speichern(tabA);
            for (String name : List.of(a, b)) {
                MyUserEntity user = userRepository.findByUsername(name);
                assertNotNull(user, name + " wurde gelöscht");
                assertEquals("anfang", user.getVorname(), name);
            }

            // Der zweite Tab zeigt noch seinen Eintrag und darf speichern
            tabB.fill("#fm\\:vorname", "aus Tab 2");
            speichern(tabB);
            assertEquals("aus Tab 2", userRepository.findByUsername(b).getVorname());

            // Neu geöffnet geht es auch im ersten wieder
            oeffneBenutzer(tabA, a);
            assertEquals("anfang", tabA.locator("#fm\\:vorname").inputValue(), "kein Rest der abgewiesenen Eingabe");
            tabA.fill("#fm\\:vorname", "aus Tab 1");
            speichern(tabA);
            assertEquals("aus Tab 1", userRepository.findByUsername(a).getVorname());
            assertEquals("aus Tab 2", userRepository.findByUsername(b).getVorname());
        } finally {
            for (String name : List.of(a, b)) { // sonst verschieben sie die Listen der anderen Tests
                MyUserEntity user = userRepository.findByUsername(name);
                if (user != null) {
                    userRepository.delete(user);
                }
            }
        }
    }

    @Test
    @DisplayName("Benutzerdialog: nach einem Eingabefehler bleiben Angaben und Mandate des nächsten Benutzers unverändert")
    void nachEingabefehlerAnderenOeffnen() {
        String a = "rest-3173-a@example.org", b = "rest-3173-b@example.org";
        benutzerMitMandaten(a, "rest-3173-a", "default");
        benutzerMitMandaten(b, "rest-3173-b", "rest-3173-a");
        try (BrowserContext ctx = browser.newContext()) {
            Page seite = anmelden(ctx);
            oeffneBenutzer(seite, a);
            seite.fill("#fm\\:vorname", "Text von A");
            seite.fill("#fm\\:username", "keine Adresse");
            speichern(seite);
            seite.locator("#fm\\:dlg .ui-dialog-titlebar-close").click();
            seite.locator("#fm\\:tbl_data tr").filter(new Locator.FilterOptions().setHasText(b))
                    .locator("button[title='Bearbeiten']").click();
            seite.waitForFunction("n => document.getElementById('fm:username')?.value === n", b);
            assertEquals("anfang", seite.locator("#fm\\:vorname").inputValue());
            seite.locator("#fm\\:dlg:visible").waitFor();
            speichern(seite);
            seite.locator("#fm\\:dlg").waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN));

            MyUserEntity gespeichert = userRepository.findByUsername(b);
            assertEquals("anfang", gespeichert.getVorname());
            assertEquals("rest-3173-b", gespeichert.getMandat());
            assertEquals(List.of("rest-3173-a"), userMandateRepository.findByUsername(b).stream().map(UserMandate::getMandat).toList());
        } finally {
            for (String name : List.of(a, b)) {
                userMandateRepository.deleteAll(userMandateRepository.findByUsername(name));
                Optional.ofNullable(userRepository.findByUsername(name)).ifPresent(userRepository::delete);
            }
        }
    }

    private void benutzerMitMandaten(String name, String mandat, String zusatz) {
        MyUserEntity user = new MyUserEntity();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.addRole("USER");
        user.setMandat(mandat);
        user.setVorname("anfang");
        userRepository.save(user);
        UserMandate weiteres = new UserMandate();
        weiteres.setUsername(name);
        weiteres.setMandat(zusatz);
        weiteres.setActive(true);
        userMandateRepository.save(weiteres);
    }

    @Test
    @DisplayName("Menükonfiguration ohne Ajax: Speichern im ersten Tab trifft nicht das Mandat des zweiten")
    void formularOhneAjax() {
        String a = "menu-3173-a", b = "menu-3173-b";
        for (String mandat : List.of(a, b)) {
            MyUserEntity user = new MyUserEntity(); // die Übersicht zeigt nur Mandate, die ein Benutzer hat
            user.setUsername(mandat + "@example.org");
            user.setPassword(passwordEncoder.encode(PASSWORT));
            user.addRole("USER");
            user.setMandat(mandat);
            userRepository.save(user);
        }
        menuService.saveConfig(a, Set.of("Nur A"), false);
        menuService.saveConfig(b, Set.of("Nur B"), true);
        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            Page tabB = ctx.newPage();
            oeffneMenu(tabA, a);
            oeffneMenu(tabB, b);

            tabA.locator("button:has-text('Speichern')").click();
            tabA.locator(ABGEWIESEN).first().waitFor();
            tabB.navigate(url("/mandatemenu.html"));
            for (String mandat : List.of(a, b)) {
                String zeile = tabB.locator("[id$='mandatesTable_data'] tr")
                        .filter(new Locator.FilterOptions().setHasText(mandat)).innerText();
                assertTrue(zeile.contains(mandat.equals(a) ? "Nur A" : "Nur B"), zeile);
                assertFalse(zeile.contains(mandat.equals(a) ? "Nur B" : "Nur A"), zeile);
            }

            // Gleiches Mandat, aber der zweite Tab schaltet den Modus um
            oeffneMenu(tabA, a);
            oeffneMenu(tabB, a);
            tabB.locator("button:has-text('wechseln')").click();
            tabB.waitForFunction("() => PrimeFaces.ajax.Queue.isEmpty()");
            tabA.locator("button:has-text('Speichern')").click();
            tabA.locator(ABGEWIESEN).first().waitFor();

            oeffneMenu(tabA, a);
            tabA.locator("button:has-text('Speichern')").click();
            tabA.waitForURL(u -> u.contains("mandatemenu."));
        } finally {
            Stream.of(a, b).map(m -> userRepository.findByUsername(m + "@example.org")).filter(Objects::nonNull)
                    .forEach(userRepository::delete);
            Stream.of(a, b).map(menuService::getOrCreateConfig).forEach(menuService::deleteConfig);
        }
    }

    @Test
    @DisplayName("Cron: Der Dialog ist geschützt, und die Liste im ersten Tab bleibt bedienbar")
    void cronNeuOeffnen() {
        String ausdruck = "[id='fm:tbl_data'] button:has(.pi-calendar)", feld = "#fm\\:crone";
        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            Page tabB = ctx.newPage();
            tabA.navigate(url("/cron.html"));
            tabB.navigate(url("/cron.html"));
            tabA.locator(ausdruck).nth(0).click();
            tabA.locator(feld).waitFor();
            tabB.locator(ausdruck).nth(1).click();
            tabB.locator(feld).waitFor();

            tabA.locator("#fm\\:bem button:has-text('Speichern')").click();
            tabA.locator(ABGEWIESEN).first().waitFor();

            // «Bitte diesen Eintrag neu öffnen» muss ohne Neuladen gehen
            tabA.locator("#fm\\:bem .ui-dialog-titlebar-close").click();
            tabA.locator(ABGEWIESEN).first().waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN));
            tabA.locator(ausdruck).nth(0).click();
            tabA.locator(feld).waitFor();
            tabA.locator("#fm\\:bem button:has-text('Speichern')").click();
            tabA.locator(feld).waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN));
            assertEquals(0, tabA.locator(ABGEWIESEN).count());
        }
    }

    @Test
    @DisplayName("Freigabe-Links: der erste Tab legt keinen Link für das Objekt des zweiten an")
    void freigabeLinkFuerAnderesObjekt() {
        String knopf = "#fm\\:frg-neu", nichtGefunden = ".ui-messages-error:has-text('nicht gefunden')";
        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            Page tabB = ctx.newPage();
            tabA.navigate(url("/nosec/freigabelinks-probe.xhtml?id=1"));
            tabB.navigate(url("/nosec/freigabelinks-probe.xhtml?id=2"));

            tabA.locator(knopf).click();
            tabA.locator(ABGEWIESEN).first().waitFor();
            assertEquals(0, tabA.locator(nichtGefunden).count(), "Die Aktion darf nicht laufen");

            // Kein Modul kennt den Typ der Probe: «nicht gefunden» belegt, dass die Aktion im richtigen Tab laeuft.
            tabB.locator(knopf).click();
            tabB.locator(nichtGefunden).first().waitFor();
            assertEquals(0, tabB.locator(ABGEWIESEN).count());
        }
    }

    /** Karte 3243: with two tabs, because a toggle on the outdated list would unlock again. */
    @Test
    @DisplayName("Konto sperren: Rückfrage, sichtbarer Zustand, alter Tab hebt die Sperre nicht auf")
    void kontoSperrenUndEntsperren() {
        String name = "sperre-3243@example.com";
        MyUserEntity u = new MyUserEntity();
        u.setUsername(name);
        u.addRole("USER");
        u.setMandat("default");
        userRepository.save(u);
        String sperren = "button[title='Konto sperren']", entsperren = "button[title='Konto entsperren']";
        try (BrowserContext ctx = browser.newContext()) {
            Page tabA = anmelden(ctx);
            Page tabB = ctx.newPage();
            tabA.navigate(url("/useradmin.html"));
            tabB.navigate(url("/useradmin.html"));
            assertTrue(zeile(tabA, ADMIN).locator(sperren).isDisabled(), "Das eigene Konto ist nicht sperrbar");

            zeile(tabA, name).locator(sperren).click();
            tabA.locator(".ui-confirm-dialog-message:has-text('CalDAV'), .ui-confirmdialog:has-text('CalDAV')").first().waitFor();
            assertFalse(userRepository.findByUsername(name).isGesperrt(), "Erst nach der Rückfrage");
            Locator nein = tabA.locator(".ui-confirmdialog-no:visible");
            tabA.waitForCondition(() -> (Boolean) nein.evaluate("e => e === document.activeElement"));
            tabA.keyboard().press("Enter");
            nein.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN));
            assertFalse(userRepository.findByUsername(name).isGesperrt(), "«Nein» ist vorgewählt, die Eingabetaste sperrt nicht");

            zeile(tabA, name).locator(sperren).click();
            tabA.locator(".ui-confirmdialog-yes:visible").click();
            zeile(tabA, name).locator(".ui-tag:has-text('Gesperrt')").waitFor();
            assertTrue(userRepository.findByUsername(name).isGesperrt());

            zeile(tabB, name).locator(sperren).click();
            tabB.locator(".ui-confirmdialog-yes:visible").click();
            tabB.waitForFunction("() => PrimeFaces.ajax.Queue.isEmpty()");
            assertTrue(userRepository.findByUsername(name).isGesperrt(), "Der alte Tab darf nicht entsperren");

            zeile(tabA, name).locator(entsperren).click();
            tabA.locator(".ui-confirmdialog-yes:visible").click();
            zeile(tabA, name).locator(sperren).waitFor();
            assertFalse(userRepository.findByUsername(name).isGesperrt());
        }
    }

    /** Karte 3348: at 1280 px with the menu open, and as cards on the phone, nobody has to scroll sideways for a button. */
    @ParameterizedTest
    @ValueSource(ints = {1280, 390})
    @DisplayName("Benutzerliste: alle vier Knöpfe ohne seitliches Schieben sichtbar, jede Spalte noch da")
    void knoepfeDerBenutzerlisteSichtbar(int breite) {
        try (BrowserContext ctx = browser.newContext(new Browser.NewContextOptions().setViewportSize(breite, 844))) {
            Page seite = anmelden(ctx);
            seite.navigate(url("/useradmin.html"));
            zeile(seite, ADMIN).waitFor();
            assertEquals(10, seite.locator("#fm\\:tbl_head th").count(), "Keine Spalte geht verloren");
            assertEquals(List.of(), zeile(seite, ADMIN).evaluate("""
                    tr => {
                        const rahmen = tr.closest('.ui-datatable-tablewrapper').getBoundingClientRect();
                        const knoepfe = [...tr.querySelectorAll('button')].filter(b => b.offsetWidth);
                        const draussen = knoepfe.filter(b => {
                            const r = b.getBoundingClientRect();
                            return r.left < rahmen.left || r.right > Math.min(rahmen.right, innerWidth);
                        }).map(b => b.title);
                        return knoepfe.length === 4 ? draussen : ['Knöpfe: ' + knoepfe.length];
                    }"""));
        }
    }

    private static Locator zeile(Page seite, String benutzer) {
        return seite.locator("#fm\\:tbl_data tr").filter(new Locator.FilterOptions().setHasText(benutzer));
    }

    private void oeffneMenu(Page seite, String mandat) {
        seite.navigate(url("/mandatemenu.html"));
        seite.locator("[id$='mandatesTable_data'] tr").filter(new Locator.FilterOptions().setHasText(mandat))
                .locator("button:has-text('Bearbeiten')").click();
        seite.waitForURL(u -> u.contains("mandatemenudetail"));
        seite.locator("button:has-text('Speichern')").waitFor();
    }

    private static final String ABGEWIESEN = ".ui-growl-item:has-text('Nichts geändert')";

    private void oeffneBenutzer(Page seite, String benutzer) {
        seite.navigate(url("/useradmin.html"));
        seite.locator("#fm\\:tbl_data tr").filter(new Locator.FilterOptions().setHasText(benutzer))
                .locator("button[title='Bearbeiten']").click();
        seite.locator("#fm\\:dlg:visible").waitFor();
        assertEquals(benutzer, warteAufFeld(seite, "#fm\\:username"));
    }

    private static void speichern(Page seite) {
        seite.waitForResponse(r -> r.request().method().equals("POST")
                        && String.valueOf(r.request().postData()).contains("vorname"),
                () -> seite.locator("#fm\\:dlg button:has-text('Speichern')").click());
        // Die erste Antwort kann die der Pruefung des Benutzernamens sein, sie schickt das ganze Formular mit
        seite.waitForFunction("() => PrimeFaces.ajax.Queue.isEmpty()");
    }

    private static Runnable waehlen(Page seite, String benutzer, String mandat) {
        return () -> {
            seite.locator("#fm\\:usersTable_data tr")
                    .filter(new Locator.FilterOptions().setHasText(benutzer))
                    .locator(".ui-selectonemenu").click();
            seite.locator(".ui-selectonemenu-panel:visible li")
                    .filter(new Locator.FilterOptions().setHasText(mandat)).click();
        };
    }

    private void warteAufMandat(String benutzer, String mandat) {
        String ist = null;
        for (int i = 0; i < 100 && !mandat.equals(ist); i++) {
            ist = userRepository.findByUsername(benutzer).getMandat();
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        assertEquals(mandat, ist, benutzer);
    }

    /** Erster whitespace-getrennter Teil des Eintrags (ab " " haengt u.a. " (aktiv)"). */
    private static String prefix(String zeile) {
        return zeile.split("\\s+", 2)[0];
    }

    private static int indexMitPrefix(List<String> reihen, String name) {
        for (int i = 0; i < reihen.size(); i++) {
            if (prefix(reihen.get(i)).equals(name)) {
                return i;
            }
        }
        throw new AssertionError(name + " nicht in " + reihen);
    }

    private static int[] tripelMitLoeschbaremVorgaenger(List<String> reihen) {
        for (int i = 0; i + 2 < reihen.size(); i++) {
            if (!"default".equals(prefix(reihen.get(i)))) {
                return new int[]{i, i + 1, i + 2};
            }
        }
        throw new AssertionError("kein Tripel mit loeschbarem Vorgaenger in " + reihen);
    }

    /** Pollt ein Eingabefeld, bis es einen Wert traegt (Ajax-Update nach dem Klick). */
    private static String warteAufFeld(Page seite, String selector) {
        String wert = "";
        for (int i = 0; i < 100; i++) {
            wert = seite.locator(selector).inputValue();
            if (!wert.isEmpty()) {
                return wert;
            }
            seite.waitForTimeout(100);
        }
        throw new AssertionError("Feld " + selector + " blieb leer");
    }
}
