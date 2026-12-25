/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.testsupport.EmbeddedPg;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test verifying that all Flyway migrations run successfully
 * against a real PostgreSQL database (embedded, see EmbeddedPg).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class FlywayMigrationTest {


    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "flywaymigrationtest");
    }

    @Autowired
    private Flyway flyway;

    @Autowired
    private DataSource dataSource;

    @Test
    void allMigrationsRunSuccessfully() {
        MigrationInfo[] applied = flyway.info().applied();
        assertNotNull(applied);
        assertTrue(applied.length > 0, "At least one migration should have been applied");

        for (MigrationInfo info : applied) {
            assertNull(info.getState().isResolved() ? null : info.getState(),
                    "Migration " + info.getVersion() + " should be resolved, but was: " + info.getState());
        }
    }

    @Test
    void noMigrationsPending() {
        MigrationInfo[] pending = flyway.info().pending();
        assertEquals(0, pending.length, "No migrations should be pending after startup");
    }

    @Test
    void coreTablesExist() throws Exception {
        List<String> expectedTables = List.of(
                "my_user_entity",
                "persistent_logins",
                "simple_storable_entity"
        );

        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            List<String> actualTables = new ArrayList<>();
            try (ResultSet rs = meta.getTables(null, null, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    actualTables.add(rs.getString("TABLE_NAME").toLowerCase());
                }
            }

            for (String table : expectedTables) {
                assertTrue(actualTables.contains(table),
                        "Expected table '" + table + "' not found. Existing tables: " + actualTables);
            }
        }
    }

    /** Karte 2517: das Rollen-Set (XStream) wird mit vielen Modulrollen laenger als 255 Zeichen. */
    @Test
    void rollenSpalteFasstLangesRollenSet() throws Exception {
        try (Connection conn = dataSource.getConnection();
             ResultSet rs = conn.getMetaData().getColumns(null, null, "my_user_entity", "roles")) {
            assertTrue(rs.next(), "Spalte my_user_entity.roles fehlt");
            assertTrue(rs.getInt("COLUMN_SIZE") >= 4000, "roles zu kurz: " + rs.getInt("COLUMN_SIZE"));
        }
    }

    /** Karte 3050: the two contract migrations turn old plain session ids into the value the code looks up, and only once. */
    @Test
    void alteSitzungsIdsWerdenZumPruefwert() throws Exception {
        String klartext = "0123456789ABCDEF0123456789ABCDEF";
        String pruefwert = ch.plaintext.sessions.service.HttpSessionRegistry.hash(klartext);
        try (Connection conn = dataSource.getConnection(); var st = conn.createStatement()) {
            conn.setAutoCommit(false);
            st.execute("INSERT INTO user_session (active, created_date, last_activity_time, login_time, mandat, session_id, user_id, username)"
                    + " VALUES (true, now(), now(), now(), 'm', '" + klartext + "', 1, 'karte3050')");
            for (String id : List.of("'" + klartext + "'", "NULL")) {
                st.execute("INSERT INTO impersonation_audit (admin_user_id, admin_username, target_user_id, target_username, started_at, session_id)"
                        + " VALUES (1, 'karte3050', 2, 'ziel', now(), " + id + ")");
            }
            var dateien = new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                    .getResources("classpath*:db/migration/V*__contract_*session_id_als_sha256.sql");
            assertEquals(2, dateien.length);
            for (int lauf = 1; lauf <= 2; lauf++) {
                for (var datei : dateien) {
                    org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(conn, datei);
                }
                assertEquals(List.of(pruefwert), spalte(st, "SELECT session_id FROM user_session WHERE username = 'karte3050'"));
                assertEquals(java.util.Arrays.asList(pruefwert, null),
                        spalte(st, "SELECT session_id FROM impersonation_audit WHERE admin_username = 'karte3050' ORDER BY id"));
            }
            conn.rollback();
        }
    }

    private static List<String> spalte(java.sql.Statement st, String sql) throws java.sql.SQLException {
        List<String> werte = new ArrayList<>();
        try (ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                werte.add(rs.getString(1));
            }
        }
        return werte;
    }
}
