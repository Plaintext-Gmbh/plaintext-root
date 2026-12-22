/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.objstore.SimpleStorableEntityRepository;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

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
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaktion;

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

    @Test
    void migrationFuehrtDoppelteZusammen() {
        neuMigrieren("contract_mandate_menu_config_eindeutig", "ux_mandate_menu_config_mandate_name", """
                INSERT INTO mandate_menu_config (id, mandate_name, is_whitelist_mode) VALUES
                  (900001, 'doppelt', FALSE), (900002, 'doppelt', TRUE), (900003, 'doppelt', TRUE), (900004, 'einzeln', NULL),
                  (900005, 'leer', FALSE), (900006, 'leer', FALSE);
                INSERT INTO mandate_hidden_menus (config_id, menu_title) VALUES
                  (900001, 'Verworfen'), (900002, 'A'), (900002, 'B'), (900003, 'B'), (900004, 'X');
                INSERT INTO mandate_hidden_menus (config_id, menu_title) VALUES (900003, 'C'), (900002, 'D')""");
        assertThat(jdbc.queryForList("SELECT id FROM mandate_menu_config WHERE id > 900000 ORDER BY id", Long.class))
                .containsExactly(900002L, 900004L, 900005L);
        assertThat(jdbc.queryForList("SELECT config_id || ' ' || menu_title FROM mandate_hidden_menus WHERE config_id > 900000 "
                + "ORDER BY 1", String.class)).containsExactly("900002 A", "900002 B", "900002 C", "900002 D", "900004 X");

        neuMigrieren("contract_simple_storable_entity_eindeutig", "ux_simple_storable_entity_unique_id", """
                INSERT INTO simple_storable_entity (id, unique_id, version) VALUES
                  (900001, 'doppelt', 7), (900002, 'doppelt', NULL), (900003, 'gleich', 0), (900004, 'gleich', 0)""");
        assertThat(jdbc.queryForList("SELECT id FROM simple_storable_entity WHERE id > 900000 ORDER BY id", Long.class))
                .containsExactly(900001L, 900004L);
    }

    /** Stellt den Stand vor der Migration her (ohne Index, mit Doppelten) und führt ihre SQL-Datei noch einmal aus. */
    private void neuMigrieren(String migration, String index, String doppelte) {
        transaktion.executeWithoutResult(t -> {
            jdbc.execute("DROP INDEX " + index);
            jdbc.execute(doppelte);
            try {
                var datei = new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*__" + migration + ".sql");
                assertThat(datei).hasSize(1);
                jdbc.execute(datei[0].getContentAsString(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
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
