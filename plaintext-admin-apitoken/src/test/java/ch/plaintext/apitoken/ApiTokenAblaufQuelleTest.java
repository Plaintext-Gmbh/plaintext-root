/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.I18nProvider;
import ch.plaintext.boot.deeplink.DeepLinkService;
import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.testsupport.EmbeddedPg;
import ch.plaintext.verbindung.VerbindungsKontext;
import ch.plaintext.verbindung.VerbundenesElement;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3194: Ablaufdaten der eigenen Tokens, gegen PostgreSQL, ohne angemeldeten Benutzer. */
class ApiTokenAblaufQuelleTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static JdbcTemplate jdbc;

    private final I18nProvider i18n = mock(I18nProvider.class);
    private final ISettingsService einstellungen = mock(ISettingsService.class);
    private ApiTokenAblaufQuelle quelle;

    @BeforeAll
    static void datenbank() {
        Map<String, Supplier<Object>> m = new HashMap<>();
        EmbeddedPg.registrieren(m::put, "apitokenablauf");
        jdbc = new JdbcTemplate(new DriverManagerDataSource((String) m.get("spring.datasource.url").get(),
                (String) m.get("spring.datasource.username").get(), (String) m.get("spring.datasource.password").get()));
        jdbc.execute("CREATE TABLE my_user_entity (id BIGINT PRIMARY KEY, username VARCHAR(255), vorname VARCHAR(255), nachname VARCHAR(255))");
        jdbc.execute("""
                CREATE TABLE api_token (id BIGINT PRIMARY KEY, token_hash VARCHAR(64), jti VARCHAR(64), user_id BIGINT, mandat VARCHAR(255),
                description VARCHAR(100), token_name VARCHAR(100), scope VARCHAR(20), invalidated BOOLEAN DEFAULT FALSE NOT NULL,
                deleted BOOLEAN DEFAULT FALSE, expires_at TIMESTAMP, created_at TIMESTAMP, last_used_at TIMESTAMP)""");
        jdbc.update("INSERT INTO my_user_entity VALUES (1,'anna@x.ch','Anna','Muster'), (2,'beat@x.ch',NULL,NULL)");
    }

    @BeforeEach
    void leer() {
        jdbc.update("DELETE FROM api_token");
        jdbc.execute("DROP TABLE IF EXISTS ki_oauth_refresh");
        when(i18n.languageOf(any())).thenReturn("de");
        when(i18n.translate(anyString(), anyString())).thenAnswer(a -> a.getArgument(0));
        DeepLinkService links = mock(DeepLinkService.class);
        when(links.buildRelativeLink(any(), any(), any())).thenAnswer(a -> "/deeplink?type=" + a.getArgument(0) + "&id=" + a.getArgument(2));
        quelle = new ApiTokenAblaufQuelle(jdbc, links, anbieter(i18n), anbieter(einstellungen), "plaintext-app");
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> anbieter(T t) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(t);
        return p;
    }

    private static void token(long id, long person, String mandat, String name, LocalDateTime ablauf) {
        jdbc.update("INSERT INTO api_token (id, token_hash, jti, user_id, mandat, token_name, scope, expires_at, created_at) VALUES (?,?,?,?,?,?,'WRITE',?,?)",
                id, "HASH" + id, "JTI" + id, person, mandat, name, ablauf, LocalDateTime.now().minusDays(1));
    }

    private static LocalDateTime inTagen(int tage) {
        return LocalDate.now(ZONE).plusDays(tage).atTime(12, 0);
    }

    private List<VerbundenesElement> lies(String mandat, String person) {
        return quelle.elemente("ablauf-30", new VerbindungsKontext(mandat, person, mandat, person));
    }

    @Test
    void zweiGanztaegigeEintraegeMitAllenAngaben() {
        token(5, 1, "a", "Backup", inTagen(90));

        List<VerbundenesElement> e = lies("a", "anna@x.ch");

        LocalDate ablauf = LocalDate.now(ZONE).plusDays(90);
        assertEquals(List.of("5-30", "5"), e.stream().map(VerbundenesElement::ref).toList());
        assertEquals("API-Token Backup läuft am " + DATUM.format(ablauf) + " ab (plaintext-app)", e.get(0).titel());
        assertEquals("API-Token Backup läuft ab (plaintext-app)", e.get(1).titel());
        assertEquals(ablauf.minusDays(30).atStartOfDay(ZONE).toInstant(), e.get(0).start());
        assertEquals(ablauf.atStartOfDay(ZONE).toInstant(), e.get(1).start());
        assertEquals(ablauf.plusDays(1).atStartOfDay(ZONE).toInstant(), e.get(1).ende());
        assertTrue(e.stream().allMatch(x -> x.ganztags() && !x.erledigt()));
        for (String teil : List.of("Token: Backup", "App: plaintext-app", "Mandat: a", "Person: Anna Muster",
                "Gültig bis: " + DATUM.format(ablauf), "Zugriff: WRITE", "Erstellt: ", "Zuletzt verwendet: Noch nie", "Token erneuern")) {
            assertTrue(e.get(1).beschreibung().contains(teil), teil + " fehlt in " + e.get(1).beschreibung());
        }
        assertEquals("/deeplink?type=api-token&id=5", e.get(1).link());
        assertFalse(e.toString().contains("HASH5") || e.toString().contains("JTI5"), "weder Hash noch Kennung des Tokens");
    }

    @Test
    void nurDerBesitzerImMandatDesTokens() {
        token(1, 1, "a", "Annas", inTagen(90));

        assertTrue(lies("a", "beat@x.ch").isEmpty(), "andere Person");
        assertTrue(lies("b", "anna@x.ch").isEmpty(), "anderes Mandat");
        assertTrue(quelle.elemente("ablauf-30", new VerbindungsKontext("a", "anna@x.ch", "a", "beat@x.ch")).isEmpty(), "fremder Leser");
        assertTrue(quelle.elemente("ablauf-30", new VerbindungsKontext("a", "anna@x.ch", "a", null)).isEmpty(), "unbekannter Leser");
        assertTrue(quelle.elemente("ablauf-30", new VerbindungsKontext("a", "anna@x.ch", "b", "anna@x.ch")).isEmpty(), "Leser in anderem Mandat");
        assertTrue(quelle.angebote("a", "anna@x.ch").stream().allMatch(o -> o.hoechstens() == FreigabeScope.PERSOENLICH));
    }

    @Test
    void widerrufenAbgelaufenUndServiceTokensFehlen() {
        token(1, 1, "a", "widerrufen", inTagen(90));
        token(2, 1, "a", "gelöscht", inTagen(90));
        token(3, 1, "a", "gestern", inTagen(-1));
        token(4, 1, "a", "Turnier", inTagen(90));
        token(5, 1, "a", "heute", LocalDate.now(ZONE).atStartOfDay());
        jdbc.update("UPDATE api_token SET invalidated = TRUE WHERE id = 1");
        jdbc.update("UPDATE api_token SET deleted = TRUE WHERE id = 2");
        jdbc.update("UPDATE api_token SET description = 'Service-Token - Turnier' WHERE id = 4");

        assertEquals(List.of("5"), lies("a", "anna@x.ch").stream().map(VerbundenesElement::ref).toList());
    }

    @Test
    void kurzeLaufzeitHatKeinenEintragVorDemErstellen() {
        token(1, 1, "a", "kurz", inTagen(10));

        assertEquals(List.of("1"), lies("a", "anna@x.ch").stream().map(VerbundenesElement::ref).toList());
        assertEquals(2, quelle.elemente("ablauf-7", new VerbindungsKontext("a", "anna@x.ch", "a", "anna@x.ch")).size());
    }

    @Test
    void fehlendesWirdBenanntUndSpracheAppUndNameStimmen() {
        token(1, 2, "a", "Preis %2", inTagen(90));
        jdbc.update("UPDATE api_token SET scope = NULL, created_at = NULL");
        when(i18n.languageOf("beat@x.ch")).thenReturn("en");
        when(i18n.translate("API-Token %1 läuft ab (%2)", "en")).thenReturn("API token %1 expires (%2)");
        when(einstellungen.getString(eq("branding.app.name"), eq("a"))).thenReturn("Meine App");

        VerbundenesElement e = lies("a", "beat@x.ch").getLast();

        assertEquals("API token Preis %2 expires (Meine App)", e.titel());
        assertTrue(e.beschreibung().contains("Person: beat@x.ch"), "ohne Namen der Login");
        assertTrue(e.beschreibung().contains("Zugriff: unbekannt") && e.beschreibung().contains("Erstellt: unbekannt"));
    }

    /** Columns as in plaintext-modul-mcp-oauth. */
    private static void kiTabelle() {
        jdbc.execute("CREATE TABLE ki_oauth_refresh (token_hash TEXT PRIMARY KEY, verbindung TEXT NOT NULL, user_id BIGINT NOT NULL, "
                + "mandat TEXT NOT NULL, scope TEXT NOT NULL, ablauf TIMESTAMP WITH TIME ZONE NOT NULL, widerrufen BOOLEAN NOT NULL DEFAULT FALSE)");
    }

    private static void recht(String hash, String verbindung, long person, String mandat, int tage, boolean widerrufen) {
        jdbc.update("INSERT INTO ki_oauth_refresh VALUES (?,?,?,?,'WRITE',now() + make_interval(days => ?),?)", hash, verbindung, person, mandat, tage, widerrufen);
    }

    @Test
    void kiVerbindungMitGueltigemRechtFehlt_vonHandAngelegteBleiben() {
        kiTabelle();
        token(1, 1, "a", "KI-Verbindung abc", inTagen(5));
        token(2, 1, "a", "Backup", inTagen(5));
        token(3, 1, "a", "KI-Verbindung von Hand", inTagen(5));
        recht("alt", "abc", 1, "a", 80, true); // used up by the last renewal
        recht("neu", "abc", 1, "a", 85, false);

        List<VerbundenesElement> e = lies("a", "anna@x.ch");

        assertEquals(List.of("2", "3"), e.stream().map(VerbundenesElement::ref).toList());
        assertTrue(e.stream().allMatch(x -> x.beschreibung().contains("Token erneuern")), "unverändert");
    }

    @Test
    void kiVerbindungOhneRechtOderKurzDavor_sollNeuAnmelden() {
        kiTabelle();
        token(1, 1, "a", "KI-Verbindung widerrufen", inTagen(5));
        token(2, 1, "a", "KI-Verbindung endet", inTagen(5));
        token(3, 1, "a", "KI-Verbindung fremd", inTagen(5));
        jdbc.update("UPDATE api_token SET scope = NULL");
        recht("r1", "widerrufen", 1, "a", 85, true);
        recht("r2", "endet", 1, "a", 3, false); // before the token does
        recht("r3", "fremd", 2, "a", 85, false);
        recht("r4", "fremd", 1, "b", 85, false);

        List<VerbundenesElement> e = lies("a", "anna@x.ch");

        assertEquals(List.of("1", "2", "3"), e.stream().map(VerbundenesElement::ref).toList());
        for (VerbundenesElement ki : e.subList(0, 2)) {
            assertTrue(ki.beschreibung().contains("Zugriff: WRITE") && ki.beschreibung().contains("Bitte neu anmelden"), ki.beschreibung());
            assertFalse(ki.beschreibung().contains("Token erneuern"));
        }
        assertTrue(e.get(2).beschreibung().contains("Token erneuern"), "das Recht einer anderen Person oder eines anderen Mandats zählt nicht");
    }

    @Test
    void gestoerteDatenbankIstNichtLeer() {
        ApiTokenAblaufQuelle kaputt = new ApiTokenAblaufQuelle(new JdbcTemplate(new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:1/x")),
                mock(DeepLinkService.class), anbieter(i18n), anbieter(einstellungen), "app");
        VerbindungsKontext k = new VerbindungsKontext("a", "anna@x.ch", "a", "anna@x.ch");
        assertThrows(DataAccessException.class, () -> kaputt.elemente("ablauf-30", k));
    }
}
