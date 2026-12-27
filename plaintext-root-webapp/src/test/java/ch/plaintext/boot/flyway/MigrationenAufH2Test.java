/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.flyway;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 3280: the public demos run on H2, everything else on PostgreSQL. Every migration of root has to run on both. */
@DisplayName("Karte 3280: alle Migrationen von root laufen auf H2")
class MigrationenAufH2Test {

    /** Same options as in the configuration of the demos. */
    private static final String URL = "jdbc:h2:mem:migrationen;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
            + "DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=KEY,VALUE,INDEX,TYPE,USER,YEAR,MONTH,DAY,VALUES,ROW,NUMBER";

    @Test
    void alleMigrationenLaufen_undEinMandatHatHoechstensEineHauptadresse() throws SQLException {
        Flyway flyway = Flyway.configure().dataSource(URL, "sa", "").locations("classpath:db/migration").outOfOrder(true).load();

        assertThat(flyway.migrate().migrationsExecuted).isGreaterThan(50);
        assertThat(flyway.info().pending()).isEmpty();

        try (Connection c = DriverManager.getConnection(URL, "sa", ""); Statement s = c.createStatement()) {
            adresse(s, "a.example", "a", "TRUE");
            adresse(s, "a2.example", "a", "NULL");
            adresse(s, "a3.example", "a", "NULL");
            adresse(s, "b.example", "b", "TRUE");
            assertThatThrownBy(() -> adresse(s, "a4.example", "a", "TRUE")).hasMessageContaining("uq_mandat_adresse_haupt");
        }
    }

    private static void adresse(Statement s, String adresse, String mandat, String haupt) throws SQLException {
        s.executeUpdate("INSERT INTO mandat_adresse (adresse, mandat, status, pruefwert, haupt, erstellt_am) VALUES ('"
                + adresse + "', '" + mandat + "', 'AKTIV', 'x', " + haupt + ", CURRENT_TIMESTAMP)");
    }
}
