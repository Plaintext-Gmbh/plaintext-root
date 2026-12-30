/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.apitoken.ApiTokenRevocationLookup;
import ch.plaintext.boot.plugins.security.magiclink.HashedOneTimeTokenService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.boot.plugins.security.service.KontosperreService;
import ch.plaintext.boot.plugins.security.service.KontosperreService.Ergebnis;
import ch.plaintext.settings.PasswortWegAusEvent;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.security.authentication.ott.GenerateOneTimeTokenRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Karte 3243: a locked account gets in on no way, through the real filter chain. E-mail code: {@link EmailAnmeldungIT}. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "plaintext.rate-limit.login.max-requests=1000",
        "PLAINTEXT_COOKIE_SECURE=false"}) // the Java client sends no secure cookie over http
@ActiveProfiles("test")
@Timeout(60) // without the limit of one second a test would wait for ever instead of failing
class KontosperreIT {

    /** The answer takes a second. Generous for a slow CI run, well below the 30 seconds without the limit. */
    private static final Duration ZEITGRENZE = Duration.ofSeconds(10);

    private static final String PASSWORT = "ein-test-passwort";

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "kontosperreit");
    }

    @LocalServerPort
    int port;
    @Autowired
    MyUserRepository users;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    KontosperreService kontosperre;
    @Autowired
    HashedOneTimeTokenService einmalLinks;
    @Autowired
    SetupConfigService setup;
    @Autowired
    ApiTokenRevocationLookup tokens;
    @Autowired
    PlaintextSecurity security;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    AnmeldedatenWiderruf widerruf;
    @Autowired
    TransactionTemplate transaktion;
    @Autowired
    ApplicationEventPublisher ereignisse;

    private MyUserEntity konto;

    @BeforeEach
    void vorbereiten() {
        SetupConfig c = setup.getOrCreate("default");
        c.setEmailLoginEnabled(true); // Karte 3388: the one switch «E-Mail-Adresse»
        setup.save(c);
        konto = anlegen("user");
    }

    private MyUserEntity anlegen(String rolle) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername("sperre-" + System.nanoTime() + "@example.com");
        u.setPassword(passwordEncoder.encode(PASSWORT));
        u.addRole(rolle);
        u.setMandat("default");
        return users.save(u);
    }

    /** One browser with its own cookies; redirects are not followed. */
    private final class Browser {
        private final CookieManager cookies = new CookieManager();
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();

        String passwort(String benutzer, String passwort) throws Exception {
            return formular("/login", "username=" + URLEncoder.encode(benutzer, StandardCharsets.UTF_8)
                    + "&password=" + passwort + "&remember-me=on");
        }

        /** @return where the answer leads */
        String formular(String pfad, String felder) throws Exception {
            Matcher m = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(get("/login.xhtml").body());
            assertThat(m.find()).isTrue();
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri(pfad))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(felder + "&_csrf=" + m.group(1))).build(),
                    HttpResponse.BodyHandlers.ofString());
            return r.headers().firstValue("Location").orElse("");
        }

        HttpResponse<String> get(String pfad) throws Exception {
            return http.send(HttpRequest.newBuilder(uri(pfad)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        /** The page is open to every signed-in person and to nobody else. */
        boolean angemeldet() throws Exception {
            return get("/access-denied.xhtml").statusCode() == 200;
        }

        /** As after the timeout of the session, or without «angemeldet bleiben». */
        void vergiss(String cookie) {
            List<HttpCookie> treffer = cookies.getCookieStore().getCookies().stream()
                    .filter(c -> cookie.equals(c.getName())).toList();
            assertThat(treffer).as(cookie).isNotEmpty();
            treffer.forEach(c -> cookies.getCookieStore().remove(uri("/"), c));
        }

        private URI uri(String pfad) {
            return URI.create("http://localhost:" + port + pfad);
        }
    }

    /** Past the service, so sessions and remember-me tokens stay and each way has to refuse by itself. */
    private void nurInDerDatenbankSperren() {
        jdbc.update("UPDATE my_user_entity SET gesperrt = TRUE WHERE id = ?", konto.getId());
    }

    @Test
    void passwort_gleicheAntwortWieUnbekannt_undNachEntsperrenWiederGueltig() throws Exception {
        kontosperre.setze(konto.getId(), true);
        Browser b = new Browser();
        assertThat(b.passwort(konto.getUsername(), PASSWORT))
                .isEqualTo(b.passwort("unbekannt@example.com", PASSWORT)).contains("error");
        assertThat(b.angemeldet()).isFalse();

        kontosperre.setze(konto.getId(), false);
        b.passwort(konto.getUsername(), PASSWORT);
        assertThat(b.angemeldet()).isTrue();
    }

    @Test
    void sperrenBeendetSitzungUndAngemeldetBleiben() throws Exception {
        Browser b = new Browser();
        b.passwort(konto.getUsername(), PASSWORT);
        assertThat(b.angemeldet()).isTrue();

        assertThat(kontosperre.setze(konto.getId(), true)).isEqualTo(Ergebnis.GEAENDERT);

        assertThat(b.angemeldet()).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM persistent_logins WHERE username = ?", Integer.class,
                konto.getUsername())).isZero();
    }

    @Test
    void sitzungDieDasRegisterNichtKennt_endetBeiDerNaechstenAnfrage() throws Exception {
        Browser b = new Browser();
        b.passwort(konto.getUsername(), PASSWORT);
        b.vergiss("remember-me");
        assertThat(b.angemeldet()).isTrue();

        nurInDerDatenbankSperren();

        assertThat(b.angemeldet()).isFalse();
        jdbc.update("UPDATE my_user_entity SET gesperrt = FALSE WHERE id = ?", konto.getId());
        assertThat(b.angemeldet()).as("die Sitzung selbst ist beendet").isFalse();
    }

    @Test
    void angemeldetBleiben() throws Exception {
        Browser b = new Browser();
        b.passwort(konto.getUsername(), PASSWORT);
        b.vergiss("JSESSIONID");
        assertThat(b.angemeldet()).as("Positivkontrolle: das Cookie meldet an").isTrue();

        b.vergiss("JSESSIONID");
        nurInDerDatenbankSperren();

        assertThat(b.angemeldet()).isFalse();
    }

    /** Karte 3393: the password way goes off. Remembered sign-ins of every account end, open sessions stay. */
    @Test
    void passwortWegAus_beendetAngemeldetBleibenAllerKonten() throws Exception {
        Browser gemerkt = new Browser();
        gemerkt.passwort(konto.getUsername(), PASSWORT);
        gemerkt.vergiss("JSESSIONID");
        assertThat(gemerkt.angemeldet()).as("Positivkontrolle: das Cookie meldet an").isTrue();
        gemerkt.vergiss("JSESSIONID");
        Browser offen = new Browser();
        offen.passwort(anlegen("user").getUsername(), PASSWORT);

        ereignisse.publishEvent(new PasswortWegAusEvent());

        assertThat(gemerkt.angemeldet()).isFalse();
        assertThat(offen.angemeldet()).as("offene Sitzung").isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM persistent_logins", Integer.class)).isZero();
    }

    @Test
    void einmalLinkVonVorDerSperre() throws Exception {
        String offen = einmalLinks.generate(new GenerateOneTimeTokenRequest(konto.getUsername())).getTokenValue();
        String gesperrt = einmalLinks.generate(new GenerateOneTimeTokenRequest(konto.getUsername())).getTokenValue();
        assertThat(einmalLinkMeldetAn(offen)).as("Positivkontrolle").isTrue();

        kontosperre.setze(konto.getId(), true);

        assertThat(einmalLinkMeldetAn(gesperrt)).isFalse();
        einmalLinks.generate(new GenerateOneTimeTokenRequest(konto.getUsername()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM magic_link_token WHERE username = ?", Integer.class,
                konto.getUsername())).as("kein neuer Link").isEqualTo(2);
    }

    private boolean einmalLinkMeldetAn(String token) throws Exception {
        Browser b = new Browser();
        b.formular("/login/ott", "token=" + token);
        return b.angemeldet();
    }

    @Test
    void apiTokensUndAbfrageFuerModule() {
        assertThat(tokens.isUserDeleted(konto.getId())).isFalse();
        assertThat(security.isKontoGesperrt(konto.getUsername())).isFalse();

        kontosperre.setze(konto.getId(), true);

        assertThat(tokens.isUserDeleted(konto.getId())).isTrue();
        assertThat(security.isKontoGesperrt(konto.getUsername())).isTrue();
        assertThat(security.isKontoGesperrt("unbekannt@example.com")).isFalse();
    }

    @Test
    void speichernEinesAltenStandesHebtDieSperreNichtAuf() {
        kontosperre.setze(konto.getId(), true);
        konto.setVorname("Alt");
        users.save(konto);

        MyUserEntity gespeichert = users.findById(konto.getId()).orElseThrow();
        assertThat(gespeichert.getVorname()).isEqualTo("Alt");
        assertThat(gespeichert.isGesperrt()).isTrue();
    }

    @Test
    void vonZweiGleichzeitigGesperrtenRootKontenBleibtEinesOffen() throws Exception {
        List<Long> bisher = users.findAll().stream().filter(u -> u.getRoles().stream().anyMatch("root"::equalsIgnoreCase))
                .map(MyUserEntity::getId).toList();
        MyUserEntity a = anlegen("root");
        MyUserEntity b = anlegen("ROOT");
        bisher.forEach(id -> jdbc.update("UPDATE my_user_entity SET gesperrt = TRUE WHERE id = ?", id));
        try (ExecutorService zwei = Executors.newFixedThreadPool(2)) {
            List<Callable<Ergebnis>> klicks = List.of(() -> kontosperre.setze(a.getId(), true), () -> kontosperre.setze(b.getId(), true));
            List<Ergebnis> ergebnisse = new java.util.ArrayList<>();
            for (var f : zwei.invokeAll(klicks)) {
                ergebnisse.add(f.get());
            }
            assertThat(ergebnisse).containsExactlyInAnyOrder(Ergebnis.GEAENDERT, Ergebnis.LETZTES_ROOT);
            long offen = users.findById(a.getId()).orElseThrow().isGesperrt() ? b.getId() : a.getId();
            long gesperrt = offen == a.getId() ? b.getId() : a.getId();
            assertThat(kontosperre.wennNichtLetztesRoot(offen, () -> users.deleteById(offen))).isFalse();
            assertThat(users.existsById(offen)).isTrue();
            assertThat(kontosperre.wennNichtLetztesRoot(gesperrt, () -> users.deleteById(gesperrt))).isTrue();
            assertThat(users.existsById(gesperrt)).isFalse();
        } finally {
            bisher.forEach(id -> jdbc.update("UPDATE my_user_entity SET gesperrt = FALSE WHERE id = ?", id));
            users.deleteAllById(java.util.stream.Stream.of(a.getId(), b.getId()).filter(users::existsById).toList());
        }
    }

    /** A second connection holds the whole table, as a migration or a backup may do. */
    @Test
    void blockierteTabelle_seiteAntwortetUndBekanntGesperrteBleibenDraussen() throws Exception {
        Browser offen = new Browser();
        offen.passwort(anlegen("user").getUsername(), PASSWORT);
        Browser erster = new Browser();
        Browser zweiter = new Browser();
        Browser entsperrt = new Browser();
        MyUserEntity wiederOffen = anlegen("user");
        erster.passwort(konto.getUsername(), PASSWORT);
        zweiter.passwort(konto.getUsername(), PASSWORT);
        nurInDerDatenbankSperren();
        assertThat(erster.angemeldet()).as("ab hier kennt die Instanz die Sperre").isFalse();
        kontosperre.setze(wiederOffen.getId(), true);
        kontosperre.setze(wiederOffen.getId(), false);
        entsperrt.passwort(wiederOffen.getUsername(), PASSWORT);

        try (Connection blockade = jdbc.getDataSource().getConnection()) {
            blockade.setAutoCommit(false);
            blockade.createStatement().execute("LOCK TABLE my_user_entity IN ACCESS EXCLUSIVE MODE");
            try {
                // not a .xhtml page: those read the table themselves (tenant switcher in topbar.xhtml)
                assertThat(statusSchnell(offen, "/nosec/version")).isEqualTo(200);
                assertThat(statusSchnell(entsperrt, "/nosec/version")).isEqualTo(200);
                assertThat(statusSchnell(zweiter, "/access-denied.xhtml")).as("weiter zur Anmeldung").isEqualTo(302);
            } finally {
                blockade.rollback();
                blockade.setAutoCommit(true);
            }
        }
        assertThat(offen.angemeldet()).as("die Sitzung lebt noch").isTrue();
        assertThat(entsperrt.angemeldet()).as("Entsperren wirkt sofort").isTrue();
    }

    @Test
    void leererPool_hoechstensEineSekundeUndBekanntGesperrteBleibenDraussen() throws Exception {
        MyUserEntity offen = anlegen("user");
        kontosperre.setze(konto.getId(), true);
        HikariDataSource pool = jdbc.getDataSource().unwrap(HikariDataSource.class);
        List<Connection> alle = new ArrayList<>();
        try {
            while (alle.size() < pool.getMaximumPoolSize()) {
                alle.add(pool.getConnection());
            }
            assertTimeoutPreemptively(ZEITGRENZE, () -> assertThat(kontosperre.istGesperrt(konto.getId())).isTrue());
            assertTimeoutPreemptively(ZEITGRENZE, () -> assertThat(kontosperre.istGesperrt(offen.getId())).isFalse());
        } finally {
            for (Connection c : alle) {
                c.close();
            }
        }
    }

    /** The database for the query of the check only: it can keep back an answer that was already read, or be gone. */
    private static final class Traege extends DelegatingDataSource {
        private final AtomicInteger abfragen = new AtomicInteger();
        private final CountDownLatch gelesen = new CountDownLatch(1);
        private final CountDownLatch weiter = new CountDownLatch(1);
        private final CountDownLatch weiterMitDenSpaeteren = new CountDownLatch(1);
        private volatile boolean haelt = true;
        private volatile boolean weg;
        private volatile Thread erste;

        Traege(DataSource ziel) {
            super(ziel);
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection echt = super.getConnection();
            if (!Thread.currentThread().isVirtual()) {
                return echt;
            }
            CountDownLatch meins = abfragen.incrementAndGet() == 1 ? weiter : weiterMitDenSpaeteren;
            if (weg) {
                echt.close();
                throw new SQLException("weg");
            }
            if (!haelt) {
                return echt;
            }
            if (meins == weiter) {
                erste = Thread.currentThread();
            }
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (p, m, args) -> {
                if (m.getName().equals("close")) { // after the row was read, before the caller gets it
                    gelesen.countDown();
                    meins.await();
                }
                try {
                    return m.invoke(echt, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,false", "true,true", "false,true"})
    void verspaeteteAlteAntwortUeberschreibtDenNeuerenStandNicht(boolean sperren, boolean neueAbfrageLaeuftNoch) throws Exception {
        kontosperre.setze(konto.getId(), !sperren);
        Traege traege = new Traege(jdbc.getDataSource());
        KontosperreService service = new KontosperreService(new JdbcTemplate(traege), users, widerruf);
        try {
            CompletableFuture<Boolean> alteAnfrage = CompletableFuture.supplyAsync(() -> service.istGesperrt(konto.getId()));
            assertThat(traege.gelesen.await(5, TimeUnit.SECONDS)).isTrue();

            transaktion.executeWithoutResult(t -> service.setze(konto.getId(), sperren));
            traege.haelt = neueAbfrageLaeuftNoch;
            assertThat(service.istGesperrt(konto.getId())).as("wirkt sofort").isEqualTo(sperren);
            assertThat(traege.abfragen).as("fragt neu, statt auf die alte Abfrage zu warten").hasValue(2);

            traege.weiter.countDown();
            alteAnfrage.join();
            traege.erste.join();
            traege.weg = true;
            assertThat(service.istGesperrt(konto.getId())).as("gemerkter Stand").isEqualTo(sperren);
        } finally {
            traege.weiter.countDown();
            traege.weiterMitDenSpaeteren.countDown();
        }
    }

    @Test
    void vieleAnfragenEinesKontosLoesenEineAbfrageAus() throws Exception {
        Traege traege = new Traege(jdbc.getDataSource());
        KontosperreService service = new KontosperreService(new JdbcTemplate(traege), users, widerruf);
        try (ExecutorService viele = Executors.newFixedThreadPool(30)) {
            List<Callable<Boolean>> anfragen = Collections.nCopies(30, () -> service.istGesperrt(konto.getId()));
            assertTimeoutPreemptively(ZEITGRENZE, () -> {
                for (var f : viele.invokeAll(anfragen)) {
                    assertThat(f.get()).isFalse();
                }
            });
            assertThat(traege.abfragen).hasValue(1);
        } finally {
            traege.weiter.countDown();
        }
    }

    private static int statusSchnell(Browser b, String pfad) {
        return assertTimeoutPreemptively(ZEITGRENZE, () -> b.get(pfad).statusCode());
    }

    @Test
    void unbekanntesKontoUndZweiterKlick() {
        assertThat(kontosperre.setze(Long.MAX_VALUE, true)).isEqualTo(Ergebnis.UNBEKANNT);
        assertThat(kontosperre.setze(konto.getId(), false)).isEqualTo(Ergebnis.UNVERAENDERT);
    }
}
