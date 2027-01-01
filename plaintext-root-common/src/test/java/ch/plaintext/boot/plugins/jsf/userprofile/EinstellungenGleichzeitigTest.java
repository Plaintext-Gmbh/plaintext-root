/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.userprofile;

import ch.plaintext.boot.plugins.objstore.SimpleStorableConverter;
import ch.plaintext.boot.table.TableState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 3449: Abrufe derselben Sitzung ändern und speichern die Einstellungen gleichzeitig; jede Änderung muss ankommen. */
class EinstellungenGleichzeitigTest {

    private static final String BENUTZER = "anna@example.ch";

    private final Ablage ablage = new Ablage();
    private final UserPreferencesBackingBean bean = new UserPreferencesBackingBean();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(BENUTZER, "x", List.of()));
        ReflectionTestUtils.setField(bean, "storage", ablage);
        bean.init();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void wasGespeichertWirdAendertSichNichtMehr() {
        bean.merkeTabellenStand("m/eins", new TableState());
        UserPreference uebergeben = ablage.zuletzt;

        bean.merkeTabellenStand("m/zwei", new TableState());
        bean.merkeTabellenSpalten("liste", List.of("name"));
        bean.setLanguage("fr");

        assertThat(uebergeben.getTabellenStaende()).containsOnlyKeys("m/eins");
        assertThat(uebergeben.getTabellenSpalten()).isEmpty();
        assertThat(uebergeben.getLanguage()).isEqualTo("de");
    }

    @Test
    void offeneTabelleAendertDenGespeichertenStandErstBeimSpeichern() {
        TableState stand = new TableState();
        bean.merkeTabellenStand("m/eins", stand);
        stand.getColumnWidths().put("name", "100px");
        bean.tabellenStand("m/eins").getColumnWidths().put("ort", "100px");

        assertThat(ablage.zuletzt.getTabellenStaende().get("m/eins").getColumnWidths()).isEmpty();

        bean.merkeTabellenStand("m/eins", stand);
        assertThat(ablage.gelesen().getTabellenStaende().get("m/eins").getColumnWidths()).containsOnlyKeys("name");
    }

    @Test
    void konfliktBehaeltDieEigeneAenderung() {
        ablage.stoerungen.add(() -> {
            throw new ObjectOptimisticLockingFailureException(UserPreference.class, BENUTZER);
        });

        bean.merkeTabellenStand("m/eins", new TableState());

        assertThat(ablage.gelesen().getTabellenStaende()).containsOnlyKeys("m/eins");
        assertThat(bean.tabellenStand("m/eins")).isNotNull();
    }

    @Test
    void ueberholterSpeichervorgangSchreibtDenNeuerenStandNach() {
        ablage.stoerungen.add(() -> bean.merkeTabellenStand("m/zwei", new TableState()));

        bean.merkeTabellenStand("m/eins", new TableState());

        assertThat(ablage.gelesen().getTabellenStaende()).containsOnlyKeys("m/eins", "m/zwei");
    }

    @Test
    void ausfallDerDatenbankVerwirftKeineStaende() {
        bean.merkeTabellenStand("m/eins", new TableState());
        ablage.stoerungen.add(() -> {
            throw new IllegalStateException("Datenbank weg");
        });

        bean.merkeTabellenStand("m/zwei", new TableState());
        bean.setLanguage("fr");

        assertThat(ablage.gelesen().getTabellenStaende()).containsOnlyKeys("m/eins", "m/zwei");
    }

    /** Karte 2333: nur wenn die Spalte zu klein ist, fallen die Stände der anderen Tabellen weg. */
    @Test
    void zuGrosserStandWirdAlleinGespeichert() {
        bean.merkeTabellenStand("m/eins", new TableState());
        ablage.stoerungen.add(() -> {
            throw new DataIntegrityViolationException("zu lang");
        });

        bean.merkeTabellenStand("m/zwei", new TableState());

        assertThat(ablage.gelesen().getTabellenStaende()).containsOnlyKeys("m/zwei");
    }

    @Test
    void farbenBleibenNachDemNaechstenSpeichern() {
        bean.farbeHinzufuegen("Wald", "#00FF00");
        bean.farbeEntfernen("blue");
        bean.setLanguage("fr");
        assertThat(ablage.gelesen().getCustomColors()).extracting(UserPreference.NamedColor::getName).containsExactly("Wald");
        assertThat(ablage.gelesen().getHiddenColors()).containsExactly("blue");

        bean.farbeEntfernen("Wald");
        bean.farbenEinblenden();
        assertThat(ablage.gelesen().getCustomColors()).isEmpty();
        assertThat(ablage.gelesen().getHiddenColors()).isEmpty();
    }

    /** Die Spalte als Text; eine Störung läuft vor dem nächsten Schreiben, also zwischen Lesen und Commit. */
    private static class Ablage extends UserPrefsSimpleStorage {
        private final SimpleStorableConverter konverter = new SimpleStorableConverter();
        private final Deque<Runnable> stoerungen = new ArrayDeque<>();
        private String spalte;
        private UserPreference zuletzt;

        @Override
        public boolean save(UserPreference object) {
            if (!stoerungen.isEmpty()) {
                stoerungen.pop().run();
            }
            zuletzt = object;
            spalte = konverter.convertToDatabaseColumn(object);
            return true;
        }

        @Override
        public UserPreference findByUniqueId(String uniqueId) {
            return gelesen();
        }

        UserPreference gelesen() {
            return (UserPreference) konverter.convertToEntityAttribute(spalte);
        }
    }
}
