/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.objstore.SimpleStorableEntityRepository;
import ch.plaintext.cron.CronConfigEntity;
import ch.plaintext.cron.CronConfigStore;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Karte 3054: der erste Aufruf legt die Menü-Konfiguration eines Mandats und die Einstellungen eines Benutzers an.
 * Kommen mehrere erste Aufrufe gleichzeitig, darf nur eine Zeile entstehen; mit zweien endet jede Seite in HTTP 500.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class GleichzeitigerErsterAufrufIT {

    private static final int GLEICHZEITIG = 4;
    private static final int RUNDEN = 10;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "gleichzeitigersteraufrufit");
    }

    @Autowired
    private MandateMenuVisibilityService menu;

    @Autowired
    private UserPrefsSimpleStorage prefs;

    @Autowired
    private SimpleStorableEntityRepository einstellungenRepository;

    @Autowired
    private MandateMenuConfigRepository menuRepository;

    @Autowired
    private CronConfigStore crons;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Test
    void menuKonfigurationEntstehtNurEinmal() throws Exception {
        for (int i = 0; i < RUNDEN; i++) {
            String mandat = "wettlauf" + i;
            assertThat(gleichzeitig(() -> menu.getOrCreateConfig(mandat).getId())).doesNotContainNull().hasSize(1);
        }
        assertThat(anzahl("SELECT count(*) FROM mandate_menu_config WHERE mandate_name LIKE 'wettlauf%'")).isEqualTo(RUNDEN);
    }

    @Test
    void gespeicherteMenuKonfigurationEntstehtNurEinmal() throws Exception {
        for (int i = 0; i < RUNDEN; i++) {
            String mandat = "speichern" + i;
            gleichzeitig(() -> menu.saveConfig(mandat, Set.of(), true).getId());
        }
        assertThat(anzahl("SELECT count(*) FROM mandate_menu_config WHERE mandate_name LIKE 'speichern%' AND is_whitelist_mode"))
                .isEqualTo(RUNDEN);
    }

    @Test
    void einstellungenEntstehenNurEinmal() throws Exception {
        for (int i = 0; i < RUNDEN; i++) {
            String benutzer = "wettlauf" + i + "@example.ch";
            gleichzeitig(() -> {
                UserPreference p = new UserPreference();
                p.setUniqueId(benutzer);
                try {
                    return prefs.save(p);
                } catch (org.springframework.dao.OptimisticLockingFailureException e) {
                    return true; // die Bean lädt dann neu und speichert noch einmal
                }
            });
        }
        assertThat(anzahl("SELECT count(*) FROM simple_storable_entity WHERE unique_id LIKE 'wettlauf%'")).isEqualTo(RUNDEN);
        assertThat(prefs.findByUniqueId("wettlauf0@example.ch")).isNotNull();
    }

    /** Karte 3186: sucht und legt an wie der CronController beim Start, hier vier Slots gleichzeitig. */
    @Test
    void cronZeileEntstehtNurEinmal() throws Exception {
        for (int i = 0; i < RUNDEN; i++) {
            String name = "Wettlauf" + i;
            assertThat(gleichzeitig(() -> crons.findByCronNameAndMandat(name, "global")
                    .orElseGet(() -> crons.save(cronZeile(name, "0 6 * * *"))).getId())).doesNotContainNull().hasSize(1);
        }
        assertThat(anzahl("SELECT count(*) FROM cron_config WHERE cron_name LIKE 'Wettlauf%'")).isEqualTo(RUNDEN);
    }

    /** Karte 3186: der langsamere Slot übernimmt die Zeile des schnelleren, er überschreibt sie nicht. */
    @Test
    void vorhandeneCronZeileBehaeltIhreEinstellungen() {
        CronConfigEntity erste = crons.save(cronZeile("Vorhanden", "5 4 * * *"));
        CronConfigEntity zweite = crons.save(cronZeile("Vorhanden", "0 6 * * *"));

        assertThat(zweite.getId()).isEqualTo(erste.getId());
        assertThat(zweite.getCronExpression()).isEqualTo("5 4 * * *");
        assertThat(zweite.isEnabled()).isFalse();
        assertThat(zweite.isStartup()).isTrue();
        assertThat(zweite.getCreatedDate()).isNotNull();
    }

    private static CronConfigEntity cronZeile(String name, String ausdruck) {
        CronConfigEntity zeile = new CronConfigEntity();
        zeile.setCronName(name);
        zeile.setMandat("global");
        zeile.setCronExpression(ausdruck);
        zeile.setEnabled(false);
        zeile.setStartup(true);
        return zeile;
    }

    /** Beide Anlagen tragen ihre Transaktion selbst, sonst käme ohne äussere eine TransactionRequiredException. */
    @Test
    void anlegenGehtOhneAeussereTransaktion() {
        for (int i = 0; i < 2; i++) {
            einstellungenRepository.anlegenFallsNeu("ohne-transaktion");
            menuRepository.createIfMissing("ohne-transaktion");
        }
        assertThat(anzahl("SELECT count(*) FROM simple_storable_entity WHERE unique_id = 'ohne-transaktion'")).isEqualTo(1);
        assertThat(anzahl("SELECT count(*) FROM mandate_menu_config WHERE mandate_name = 'ohne-transaktion'")).isEqualTo(1);
    }

    /** Die Migrationen löschen nichts: Bei Doppelten brechen sie ab, nach dem Bereinigen läuft der nächste Start durch. */
    @Test
    void migrationBrichtBeiDoppeltenAbUndLaesstAlleZeilenStehen() {
        brichtAbUndLaeuftNachBereinigung("1797969156", "mandate_menu_config", "ux_mandate_menu_config_mandate_name", """
                INSERT INTO mandate_menu_config (id, mandate_name, is_whitelist_mode) VALUES
                  (900001, 'doppelt', FALSE), (900002, 'doppelt', TRUE), (900003, 'einzeln', NULL);
                INSERT INTO mandate_hidden_menus (config_id, menu_title) VALUES (900001, 'A'), (900002, 'B'), (900003, 'C')""",
                "DELETE FROM mandate_hidden_menus WHERE config_id = 900001; DELETE FROM mandate_menu_config WHERE id = 900001");
        brichtAbUndLaeuftNachBereinigung("1797969157", "simple_storable_entity", "ux_simple_storable_entity_unique_id", """
                INSERT INTO simple_storable_entity (id, unique_id, version, my_object) VALUES
                  (900001, 'doppelt', 7, 'a'), (900002, 'doppelt', NULL, 'b'), (900003, 'einzeln', 0, 'c')""",
                "DELETE FROM simple_storable_entity WHERE id = 900001");
        // Karte 3184
        brichtAbUndLaeuftNachBereinigung("1798122347", "my_user_entity", "ux_my_user_entity_username", """
                INSERT INTO my_user_entity (id, username) VALUES (900001, 'doppelt'), (900002, 'doppelt'), (900003, 'einzeln')""",
                "DELETE FROM my_user_entity WHERE id = 900001");
        brichtAbUndLaeuftNachBereinigung("1798122348", "my_user_entity", "ux_my_user_entity_oidc_subject", """
                INSERT INTO my_user_entity (id, username, oidc_subject) VALUES
                  (900011, 'sub1', 'gleich'), (900012, 'sub2', 'gleich'), (900013, 'sub3', NULL), (900014, 'sub4', NULL)""",
                "DELETE FROM my_user_entity WHERE id = 900011");
        // Karte 3186
        brichtAbUndLaeuftNachBereinigung("1798127195", "cron_config", "ux_cron_config_name_mandat", """
                INSERT INTO cron_config (id, cron_name, mandat, enabled, startup) VALUES
                  (900001, 'Doppelt', 'a', TRUE, FALSE), (900002, 'Doppelt', 'a', FALSE, FALSE), (900003, 'Doppelt', 'b', TRUE, FALSE)""",
                "DELETE FROM cron_config WHERE id = 900001");
    }

    /** Stellt den Stand vor der Migration her (ohne Index, mit Doppelten) und lässt Flyway sie noch einmal ausführen. */
    private void brichtAbUndLaeuftNachBereinigung(String version, String tabelle, String index, String doppelte, String bereinigen) {
        jdbc.execute("DROP INDEX " + index);
        jdbc.update("DELETE FROM flyway_schema_history WHERE version = ?", version);
        jdbc.execute(doppelte);
        List<String> vorher = zeilen(tabelle);
        List<String> menusVorher = zeilen("mandate_hidden_menus");

        assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class).hasMessageContaining(index);
        assertThat(zeilen(tabelle)).hasSizeGreaterThanOrEqualTo(3).isEqualTo(vorher);
        assertThat(zeilen("mandate_hidden_menus")).isEqualTo(menusVorher);

        jdbc.execute(bereinigen);
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(anzahl("SELECT count(*) FROM pg_indexes WHERE indexname = '" + index + "'")).isEqualTo(1);
    }

    private List<String> zeilen(String tabelle) {
        return jdbc.queryForList("SELECT t::text FROM " + tabelle + " t ORDER BY 1", String.class);
    }

    private Integer anzahl(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    /** Führt {@code aufruf} gleichzeitig aus und gibt die verschiedenen Ergebnisse zurück; eine Ausnahme schlägt durch. */
    private static <T> Set<T> gleichzeitig(Callable<T> aufruf) throws Exception {
        CyclicBarrier start = new CyclicBarrier(GLEICHZEITIG);
        try (var pool = Executors.newFixedThreadPool(GLEICHZEITIG)) {
            List<Future<T>> laeufe = new ArrayList<>();
            for (int i = 0; i < GLEICHZEITIG; i++) {
                laeufe.add(pool.submit(() -> {
                    start.await();
                    return aufruf.call();
                }));
            }
            Set<T> ergebnisse = new java.util.HashSet<>();
            for (Future<T> l : laeufe) {
                ergebnisse.add(l.get());
            }
            return ergebnisse;
        }
    }
}
