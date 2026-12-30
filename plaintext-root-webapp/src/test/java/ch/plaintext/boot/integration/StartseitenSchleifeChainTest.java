/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Card 1331 — STOERUNG 23.09.2026: after the login Daniel was locked out by a redirect loop
 * {@code / -> /Index.html -> / -> ...}. His start page was {@code Index.html} (capital I); it passed
 * the form check of {@code StartpageResolver}, the page does not exist, and
 * {@code PlaintextErrorViewResolver} turned the 404 of a browser request into a redirect to
 * {@code /} — which sent the browser to the missing page again.
 *
 * <p><b>Why through the real chain:</b> the loop needs three parts at once — the login success
 * handler, {@code /} ({@code Index}) and the ERROR dispatch with the HTML error view. MockMvc
 * performs no ERROR dispatch (see {@link ErrorDispatchChainTest}); only a real Tomcat shows the
 * 302 that closed the loop.</p>
 *
 * <p>Positive control: an individual start page that exists ({@code access-denied.html}, a real
 * root page) is still used after the login and by {@code /}.</p>
 *
 * <p><b>Why {@code @DirtiesContext}:</b> every cached Spring context keeps its
 * connection pool open until the JVM ends. On the first CI run of this test (Woodpecker root #331)
 * the one additional context was enough for the CI PostgreSQL to answer the NEXT test class
 * ({@code FlywayMigrationTest}) with "FATAL: sorry, too many clients already". This class needs
 * its context exactly once, so it closes it afterwards. (A smaller pool is no way out: with
 * {@code maximum-pool-size=2} the context does not even start — Flyway waits 30 s for a connection.)</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StartseitenSchleifeChainTest {

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "startseitenschleifechaintest");
        registry.add("plaintext.startseite.verzeichnis", () -> KONFIG.toString());
    }

    /** Karte 3005: configuration directory of the instance with its own start page. */
    @org.junit.jupiter.api.io.TempDir
    static java.nio.file.Path KONFIG;

    private static final String PASSWORT = "startseite-test-passwort";

    @LocalServerPort
    private int port;

    @Autowired
    private MyUserRepository userRepository;

    @Autowired
    private ch.plaintext.boot.web.HomeSeite homeSeite;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private RestClient client() {
        java.net.http.HttpClient jdkClient = java.net.http.HttpClient.newBuilder()
                .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
                .build();
        return RestClient.builder()
                .requestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory(jdkClient))
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (req, res) -> { })
                .build();
    }

    @ParameterizedTest(name = "Startseite {0} -> index.html")
    @ValueSource(strings = {"Index.html", "gibtesnicht.html"})
    @DisplayName("Nicht existierende Startseite: Login und / fuehren auf index.html, nicht in eine Schleife")
    void nichtExistierendeStartseite_faelltAufIndexZurueck(String startseite) {
        String session = login(benutzer(startseite));

        String wurzel = location(get("/", session, MediaType.TEXT_HTML_VALUE));
        assertTrue(wurzel.endsWith("/index.html") || wurzel.equals("index.html"),
                "/ muss auf index.html leiten, nicht auf " + startseite + " — war: " + wurzel);
    }

    @Test
    @DisplayName("Nicht existierende Seite im Browser: keine Umleitung zurueck auf / (der Schleifenschluss)")
    void nichtExistierendeSeite_leitetNichtAufWurzel() {
        String session = login(benutzer("Index.html"));

        ResponseEntity<String> seite = get("/Index.html", session, MediaType.TEXT_HTML_VALUE);
        String ziel = seite.getHeaders().getFirst(HttpHeaders.LOCATION);
        assertNotEquals("/", pfad(ziel), "Ein 404 darf nicht auf / umleiten — / fuehrt zur Startseite zurueck");
        if (seite.getStatusCode().is3xxRedirection()) {
            assertEquals("/index.html", pfad(ziel),
                    "Wenn umgeleitet wird, dann auf die feste Seite /index.html — war: " + ziel);
        } else {
            assertEquals(404, seite.getStatusCode().value());
        }
    }

    @Test
    @DisplayName("Ohne Accept: text/html bleibt es beim 404 (so sah der Testbenutzer per curl den Fehler)")
    void ohneHtmlAccept_bleibt404() {
        String session = login(benutzer("Index.html"));

        ResponseEntity<String> seite = get("/Index.html", session, MediaType.APPLICATION_JSON_VALUE);
        assertEquals(404, seite.getStatusCode().value());
    }

    @Test
    @DisplayName("Positivkontrolle: eine existierende individuelle Startseite bleibt")
    void existierendeStartseite_bleibt() {
        String benutzer = benutzer("access-denied.html");
        String session = login(benutzer);

        String wurzel = location(get("/", session, MediaType.TEXT_HTML_VALUE));
        assertTrue(wurzel.endsWith("access-denied.html"),
                "Eine existierende Startseite muss weiter benutzt werden — war: " + wurzel);
    }

    /**
     * Karte 1547: eine Template-Seite rendert PrimeFaces deutsch. Das f:view des Templates lieferte
     * ohne languageBean {@code null}; Mojarra nimmt dann das JVM-Locale (en) statt der
     * default-locale de aus faces-config. Bundle-Tests sahen das nicht, nur die gerenderte Seite.
     * Hier im selben Kontext, damit kein weiterer Spring-Kontext Verbindungen haelt.
     */
    @Test
    @DisplayName("Template-Seite angemeldet: PrimeFaces-Locale de, html lang=de")
    void templateSeite_rendertDeutschesLocale() {
        String session = login(benutzer("access-denied.html"));

        // PROD und CI laufen im JVM-Locale en; der Entwicklerrechner hat oft de_CH und saehe den Fehler nicht.
        java.util.Locale vorher = java.util.Locale.getDefault();
        ResponseEntity<String> seite;
        try {
            java.util.Locale.setDefault(java.util.Locale.ENGLISH);
            seite = get("/access-denied.html", session, MediaType.TEXT_HTML_VALUE);
        } finally {
            java.util.Locale.setDefault(vorher);
        }
        assertEquals(200, seite.getStatusCode().value());
        String html = seite.getBody();
        assertNotNull(html);
        assertTrue(html.contains("id=\"globalGrowl\"") || html.contains(":globalGrowl\""),
                "Positivkontrolle: die Seite laeuft durch das root-Template");
        assertTrue(html.contains("locales/locale-de.js"), "PrimeFaces muss locale-de.js laden");
        assertTrue(!html.contains("locales/locale-en.js"), "kein locale-en.js auf einer deutschen Seite");
        assertTrue(html.matches("(?s).*<html[^>]*\\slang=\"de\".*"), "html lang muss de sein");
    }

    @Test
    @DisplayName("Karte 3005: Home folgt der Startseite, Dashboard erscheint nur, wenn Home woanders hinfuehrt")
    void home_folgtDerStartseite() {
        String eigene = login(benutzer("access-denied.html"));
        assertEquals("/access-denied.html", pfad(location(get("/home.html", eigene, MediaType.TEXT_HTML_VALUE))));
        String seite = get("/access-denied.html", eigene, MediaType.TEXT_HTML_VALUE).getBody();
        assertNotNull(seite);
        assertTrue(menueLinks(seite).contains("access-denied.html"), "Menue: Home zeigt direkt auf die Startseite");
        assertTrue(seite.contains(">Dashboard<"), "Dashboard braucht einen eigenen Menuepunkt");

        String ohne = login(benutzer("gibtesnicht.html"));
        assertEquals("/index.html", pfad(location(get("/home.html", ohne, MediaType.TEXT_HTML_VALUE))));
        String kacheln = get("/access-denied.html", ohne, MediaType.TEXT_HTML_VALUE).getBody();
        assertNotNull(kacheln);
        assertTrue(!kacheln.contains(">Dashboard<"), "Home ist schon das Dashboard: kein zweiter Menuepunkt");
    }

    /** Same rule as the smoke test before a rollout (plaintext-scripts, rauchtest_testkonto): 200, no redirect. */
    @Test
    @DisplayName("Karte 3005: jeder Menuelink antwortet 200 ohne Umleitung, auch ohne eigene Startseite")
    void jederMenuelink_ohneUmleitung() {
        String session = login(benutzer("gibtesnicht.html"));
        java.util.Set<String> links = menueLinks(get("/index.html", session, MediaType.TEXT_HTML_VALUE).getBody());
        assertTrue(links.contains("index.html"), "Home muss direkt auf das Dashboard zeigen — war: " + links);
        for (String link : links) {
            assertEquals(200, get("/" + link, session, MediaType.TEXT_HTML_VALUE).getStatusCode().value(), link);
        }
    }

    private static java.util.Set<String> menueLinks(String html) {
        assertNotNull(html);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("href=\"([^\"#?/][^\"#?]*\\.x?html)\"").matcher(html);
        java.util.Set<String> links = new java.util.TreeSet<>();
        while (m.find()) {
            links.add(m.group(1));
        }
        return links;
    }

    @Test
    @DisplayName("Karte 3005: startseite.html der Instanz, bereinigt; ohne Datei das Dashboard statt einer Schleife")
    void home_zeigtDieDateiDerInstanz() throws java.io.IOException {
        String session = login(benutzer("home.html"));
        java.nio.file.Path datei = KONFIG.resolve("startseite.html");
        assertEquals("/index.html", pfad(location(get("/home.html", session, MediaType.TEXT_HTML_VALUE))));

        java.nio.file.Files.writeString(datei, "<h1 class=\"x\">Eigene Seite</h1><script>boese()</script>");
        try {
            ResponseEntity<String> seite = get("/home.html", session, MediaType.TEXT_HTML_VALUE);
            assertEquals(200, seite.getStatusCode().value());
            assertNotNull(seite.getBody());
            assertTrue(seite.getBody().contains("<h1 class=\"x\">Eigene Seite</h1>"));
            assertTrue(!seite.getBody().contains("boese"), "script muss entfernt sein");
        } finally {
            java.nio.file.Files.delete(datei);
        }
    }

    @Test
    @DisplayName("Karte 3042: im Setup gespeichert, wirkt ohne Neustart bei Login, / und Home; weg = Dashboard")
    void gespeicherteStartseite_wirktSofort() {
        String name = benutzer("");
        try {
            homeSeite.speichern("home.html", true, true, java.util.Map.of("de", "<h1>Aus dem Setup</h1><script>boese()</script>"));
            String session = login(name);
            assertTrue(location(get("/", session, MediaType.TEXT_HTML_VALUE)).endsWith("home.html"));
            String seite = get("/home.html", session, MediaType.TEXT_HTML_VALUE).getBody();
            assertNotNull(seite);
            assertTrue(seite.contains("<h1>Aus dem Setup</h1>") && !seite.contains("boese"));
            assertTrue(menueLinks(seite).contains("home.html"));

            // Gespeichert, aber weg (Modul entfernt) oder fuer den Benutzer gesperrt: Dashboard.
            for (String zu : java.util.List.of("gibtesnicht.html", "setup.html")) {
                homeSeite.speichern(zu, true, true, java.util.Map.of());
                assertTrue(location(get("/", session, MediaType.TEXT_HTML_VALUE)).endsWith("index.html"), zu);
                assertEquals("/index.html", pfad(location(get("/home.html", session, MediaType.TEXT_HTML_VALUE))), zu);
            }
        } finally {
            homeSeite.zuruecksetzen();
        }
        assertTrue(location(get("/", login(name), MediaType.TEXT_HTML_VALUE)).endsWith("index.html"));
    }

    @Test
    @DisplayName("Karte 3087: ohne Dashboard kein Verweis, die Adresse fuehrt zur Startseite, nie in eine Schleife")
    void ohneDashboard() {
        String session = login(benutzer(""));
        String root = login(benutzer("", "root"));
        try {
            homeSeite.speichern("home.html", true, true, java.util.Map.of("de", "<h1>Eigene</h1>"));
            assertTrue(menueLinks(get("/home.html", session, MediaType.TEXT_HTML_VALUE).getBody()).contains("index.html"), "Vorgabe: sichtbar");

            homeSeite.speichern("home.html", true, false, java.util.Map.of("de", "<h1>Eigene</h1>"));
            for (String adresse : java.util.List.of("/index.html", "/index.xhtml", "/index.html?a=1")) {
                String ziel = pfad(location(get(adresse, session, MediaType.TEXT_HTML_VALUE)));
                if (ziel.equals("/index.html")) {
                    ziel = pfad(location(get(ziel, session, MediaType.TEXT_HTML_VALUE)));
                }
                assertEquals("/home.html", ziel, adresse);
            }
            ResponseEntity<String> seite = get("/home.html", session, MediaType.TEXT_HTML_VALUE);
            assertEquals(200, seite.getStatusCode().value());
            assertTrue(!menueLinks(seite.getBody()).contains("index.html"));

            // Startseite nur fuer ROOT: der Benutzer kommt nicht hinein und bleibt auf dem Dashboard, ohne Schleife.
            homeSeite.speichern("setup.html", true, false, java.util.Map.of());
            assertEquals(200, get("/index.html", session, MediaType.TEXT_HTML_VALUE).getStatusCode().value());
            assertNotEquals(200, get("/setup.html", session, MediaType.TEXT_HTML_VALUE).getStatusCode().value());
            assertEquals("/setup.html", pfad(location(get("/index.html", root, MediaType.TEXT_HTML_VALUE))));
        } finally {
            homeSeite.zuruecksetzen();
        }
        assertEquals(200, get("/index.html", session, MediaType.TEXT_HTML_VALUE).getStatusCode().value());
    }

    @Test
    @DisplayName("Karte 3334: ohne Home kein Menuepunkt, die Adresse fuehrt zur Startseite, nie in eine Schleife")
    void ohneHome() {
        String session = login(benutzer(""));
        try {
            assertTrue(get("/index.html", session, MediaType.TEXT_HTML_VALUE).getBody().contains("pi pi-home"));
            homeSeite.speichern("myuser.html", false, true, java.util.Map.of());
            String dashboard = get("/index.html", session, MediaType.TEXT_HTML_VALUE).getBody();
            assertTrue(!dashboard.contains("pi pi-home"));
            assertEquals("/myuser.html", pfad(location(get("/home.html", session, MediaType.TEXT_HTML_VALUE))));
            assertTrue(location(get("/", session, MediaType.TEXT_HTML_VALUE)).endsWith("myuser.html"));

            // Eigene Wahl «Home» ohne Home: es gilt die Startseite der Instanz.
            String eigene = login(benutzer("home.html"));
            assertEquals("/myuser.html", pfad(location(get("/home.html", eigene, MediaType.TEXT_HTML_VALUE))));
        } finally {
            homeSeite.zuruecksetzen();
        }
    }

    @Test
    @DisplayName("Karte 3403: eine Seite ohne JSF ist als Startseite gueltig, fuer den Benutzer und fuer die Instanz")
    void seiteEinesControllersAlsStartseite() {
        String eigene = login(benutzer("api-token.html"));
        assertTrue(location(get("/", eigene, MediaType.TEXT_HTML_VALUE)).endsWith("/api-token.html"));
        assertEquals(200, get("/api-token.html", eigene, MediaType.TEXT_HTML_VALUE).getStatusCode().value());
        String session = login(benutzer(""));
        try {
            homeSeite.speichern("api-token.html", false, true, java.util.Map.of());
            assertTrue(location(get("/", session, MediaType.TEXT_HTML_VALUE)).endsWith("/api-token.html"));
        } finally {
            homeSeite.zuruecksetzen();
        }
    }

    @Test
    @DisplayName("Karte 3340: alte Adressen fuehren ROOT zu den Einstellungen, alle anderen kommen nicht hinein")
    void alteAdressen() {
        String root = login(benutzer("", "root"));
        String admin = login(benutzer("", "admin"));
        for (String alt : java.util.List.of("/settings.html", "/startseite-setup.html")) {
            assertEquals("/setup.html", pfad(location(get(alt, root, MediaType.TEXT_HTML_VALUE))), alt);
            assertEquals(403, get(alt, admin, MediaType.TEXT_HTML_VALUE).getStatusCode().value(), alt);
        }
        assertEquals(403, get("/admin-einstellungen.html", login(benutzer("")), MediaType.TEXT_HTML_VALUE).getStatusCode().value());
        String seite = get("/admin-einstellungen.html", admin, MediaType.TEXT_HTML_VALUE).getBody();
        assertNotNull(seite);
        assertTrue(seite.contains("fm:farbe") && !seite.contains("nurRoot"), "ADMIN sieht die Bereiche von ROOT nicht");
        assertTrue(get("/admin-einstellungen.html", login(benutzer("", "root")), MediaType.TEXT_HTML_VALUE).getBody().contains("nurRoot:footerText"));
    }

    @Test
    @DisplayName("Karte 3042: die Maske oeffnet nur ROOT, USER und ADMIN sehen sie nicht im Menue")
    void maske_nurFuerRoot() {
        for (String rolle : java.util.List.of("user", "admin")) {
            String session = login(benutzer("", rolle));
            assertNotEquals(200, get("/setup.html", session, MediaType.TEXT_HTML_VALUE).getStatusCode().value(), rolle);
            String dashboard = get("/index.html", session, MediaType.TEXT_HTML_VALUE).getBody();
            assertNotNull(dashboard);
            assertTrue(!menueLinks(dashboard).contains("setup.html"), rolle);
        }
        String root = login(benutzer("", "root"));
        ResponseEntity<String> maske = get("/setup.html", root, MediaType.TEXT_HTML_VALUE);
        assertEquals(200, maske.getStatusCode().value());
        assertNotNull(maske.getBody());
        assertTrue(maske.getBody().contains("fm:sprachen:text_it"), "Textfeld je Sprache");
        assertTrue(menueLinks(maske.getBody()).contains("setup.html"));
    }

    // ---------------------------------------------------------------------------------------

    /** Creates (or resets) a user with the given start page and returns the login name. */
    private String benutzer(String startseite) {
        return benutzer(startseite, "user");
    }

    private String benutzer(String startseite, String rolle) {
        String name = "startseite-" + rolle + startseite.replaceAll("[^A-Za-z]", "").toLowerCase() + "@example.com";
        MyUserEntity user = userRepository.findByUsername(name);
        if (user == null) {
            user = new MyUserEntity();
            user.setUsername(name);
            user.setMandat("default");
            user.addRole(rolle);
        }
        user.setPassword(passwordEncoder.encode(PASSWORT));
        user.setStartpage(startseite);
        userRepository.save(user);
        return name;
    }

    private String login(String benutzer) {
        ResponseEntity<String> loginSeite = client().get().uri("/login.xhtml").retrieve().toEntity(String.class);
        String session = sessionCookie(loginSeite, null);
        String csrf = csrf(loginSeite.getBody());
        ResponseEntity<String> login = client().post()
                .uri("/login")
                .header(HttpHeaders.COOKIE, session)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body("username=" + benutzer + "&password=" + PASSWORT + "&_csrf=" + csrf)
                .retrieve().toEntity(String.class);
        assertTrue(login.getStatusCode().is3xxRedirection(), "Login muss umleiten, war: " + login.getStatusCode());
        String ziel = location(login);
        assertTrue(!ziel.contains("/login"), "Login muss gelingen, war: " + ziel);
        return sessionCookie(login, session);
    }

    private ResponseEntity<String> get(String pfad, String session, String accept) {
        return client().get().uri(pfad)
                .header(HttpHeaders.COOKIE, session)
                .header(HttpHeaders.ACCEPT, accept)
                .retrieve().toEntity(String.class);
    }

    private static String location(ResponseEntity<String> response) {
        assertTrue(response.getStatusCode().is3xxRedirection(), "Umleitung erwartet, war: " + response.getStatusCode());
        String ziel = response.getHeaders().getFirst(HttpHeaders.LOCATION);
        assertNotNull(ziel);
        return ziel;
    }

    /** Path part of a Location header (absolute or relative). */
    private static String pfad(String location) {
        if (location == null) {
            return "";
        }
        return location.replaceFirst("^https?://[^/]+", "");
    }

    private static String sessionCookie(ResponseEntity<String> response, String fallback) {
        for (String setCookie : response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE)) {
            if (setCookie.startsWith("JSESSIONID=")) {
                return setCookie.split(";", 2)[0];
            }
        }
        return fallback;
    }

    private static String csrf(String html) {
        assertNotNull(html);
        Matcher m = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(html);
        if (m.find()) {
            return m.group(1);
        }
        m = Pattern.compile("value=\"([^\"]+)\"\\s+name=\"_csrf\"").matcher(html);
        assertTrue(m.find(), "CSRF-Token nicht in HTML gefunden");
        return m.group(1);
    }
}
