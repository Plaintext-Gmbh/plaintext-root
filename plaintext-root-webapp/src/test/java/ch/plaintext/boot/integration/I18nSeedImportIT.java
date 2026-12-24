/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.i18n.service.I18nService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 3155: der Seed-Import gegen PostgreSQL, mit Migration, Transaktion und echten Schreibzugriffen. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class I18nSeedImportIT {

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "i18nseedimportit");
    }

    @Autowired
    private I18nService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void dateiFuehrtHandpflegeBleibtUndOhneAenderungWirdNichtGeschrieben() {
        assertThat(anzahl("seed_text = translated_text")).as("Start hat vorbelegt").isGreaterThan(1300);

        setze("Speichern", "Sav", "Sav");
        setze("Abbrechen", "Stop", "Cancel");
        setze("Löschen", "Delete", null);
        jdbc.update("DELETE FROM i18n_translation WHERE default_label = 'Bearbeiten'");
        service.importSeedTranslations();

        assertThat(text("Speichern")).as("Korrektur aus der Datei").isEqualTo("Save");
        assertThat(text("Abbrechen")).as("von Hand").isEqualTo("Stop");
        assertThat(anzahl("default_label = 'Löschen' AND language_code = 'en' AND seed_text = 'Delete'")).isEqualTo(1);
        assertThat(text("Bearbeiten")).isEqualTo("Edit");

        // xmin wechselt bei jedem UPDATE: ein zweiter Lauf darf keine Zeile anfassen
        String vorher = fingerabdruck();
        service.importSeedTranslations();
        assertThat(fingerabdruck()).isEqualTo(vorher);
    }

    private void setze(String label, String text, String seedText) {
        assertThat(jdbc.update("UPDATE i18n_translation SET translated_text = ?, seed_text = ? "
                + "WHERE default_label = ? AND language_code = 'en'", text, seedText, label)).isEqualTo(1);
    }

    private String text(String label) {
        return jdbc.queryForObject("SELECT translated_text FROM i18n_translation WHERE default_label = ? AND language_code = 'en'",
                String.class, label);
    }

    private Long anzahl(String bedingung) {
        return jdbc.queryForObject("SELECT count(*) FROM i18n_translation WHERE " + bedingung, Long.class);
    }

    private String fingerabdruck() {
        return jdbc.queryForObject("SELECT md5(string_agg(id || ':' || xmin::text, ',' ORDER BY id)) FROM i18n_translation", String.class);
    }
}
