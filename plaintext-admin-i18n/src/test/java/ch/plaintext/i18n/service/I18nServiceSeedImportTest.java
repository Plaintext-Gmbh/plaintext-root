/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.service;

import ch.plaintext.boot.utils.I18nSeedLinter;
import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.bus.ExecutionScope;
import ch.plaintext.bus.PlaintextEventBus;
import ch.plaintext.i18n.repository.I18nTranslationRepository;
import ch.plaintext.i18n.seeds.I18nSeedsRead;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Status report 29.08.2026, wave 2: the seed importer is the only place where a deployment touches
 * the translation table. These tests prove the promise made in the Javadoc of
 * {@link I18nSeedImporter}: missing rows are created, {@code X_} placeholders are
 * replaced, corrections in a file arrive, a text maintained by hand is NEVER overwritten. The real seed of this module is read
 * ({@code i18n/plaintext-root.csv} on the test classpath).
 */
@DisplayName("I18nService.importSeedTranslations: die Datei fuehrt, Handpflege bleibt")
class I18nServiceSeedImportTest {

    private I18nTranslationRepository repository;
    private I18nService service;
    private I18nSeedImporter importer;
    private final Map<String, I18nTranslation> db = new HashMap<>();
    private final List<I18nTranslation> geschrieben = new ArrayList<>();

    @BeforeEach
    void setUp() {
        repository = mock(I18nTranslationRepository.class);
        when(repository.findAll()).thenAnswer(a -> List.copyOf(db.values()));
        when(repository.saveAll(anyIterable())).thenAnswer(a -> {
            geschrieben.clear();
            a.<Iterable<I18nTranslation>>getArgument(0).forEach(t -> {
                geschrieben.add(t);
                db.put(t.getDefaultLabel() + "::" + t.getLanguageCode(), t);
            });
            return List.copyOf(geschrieben);
        });
        importer = new I18nSeedImporter(repository);
        service = new I18nService(repository, importer);
    }

    @Test
    @DisplayName("Leere Datenbank: jede Seed-Zeile wird angelegt (Speichern -> Save/Enregistrer/Salva)")
    void leereDatenbankWirdVorbelegt() {
        service.importSeedTranslations();

        assertTrue(db.size() >= 280, "Seed plaintext-root.csv erwartet, angelegt: " + db.size());
        assertEquals("Save", db.get("Speichern::en").getTranslatedText());
        assertEquals("Enregistrer", db.get("Speichern::fr").getTranslatedText());
        assertEquals("Salva", db.get("Speichern::it").getTranslatedText());
        // Target languages of the seed = getAvailableLanguages() without de; de would have no effect
        // because translate() returns the German default text unchanged.
        assertTrue(db.keySet().stream().allMatch(k -> k.endsWith("::en") || k.endsWith("::fr") || k.endsWith("::it")),
                "nur en/fr/it-Zeilen erwartet: " + db.keySet());
    }

    @Test
    @DisplayName("Gepflegter Text bleibt: 'Store' wird nicht durch die Seed 'Save' ersetzt")
    void gepflegterTextWirdNichtUeberschrieben() {
        I18nTranslation gepflegt = new I18nTranslation(7L, "Speichern", "en", "Store", null);
        db.put("Speichern::en", gepflegt);

        service.importSeedTranslations();

        assertEquals("Store", db.get("Speichern::en").getTranslatedText());
        assertEquals("Enregistrer", db.get("Speichern::fr").getTranslatedText(),
                "fehlende Sprache desselben Labels wird trotzdem vorbelegt");
    }

    @Test
    @DisplayName("X_-Platzhalter wird durch die Seed ersetzt — auf demselben Datensatz (Id bleibt)")
    void platzhalterWirdErsetzt() {
        db.put("Speichern::en", new I18nTranslation(7L, "Speichern", "en", "X_Speichern", null));

        service.importSeedTranslations();

        I18nTranslation t = db.get("Speichern::en");
        assertEquals("Save", t.getTranslatedText());
        assertEquals(7L, t.getId());
    }

    @Test
    @DisplayName("Zweiter Lauf aendert nichts mehr (idempotent)")
    void zweiterLaufIstIdempotent() {
        service.importSeedTranslations();
        service.importSeedTranslations();

        assertTrue(geschrieben.isEmpty(), "geschrieben: " + geschrieben);
    }

    @Test
    @DisplayName("Korrektur in der Datei kommt an, solange niemand den Text von Hand geaendert hat")
    void korrekturAusDerDateiKommtAn() {
        db.put("Speichern::en", new I18nTranslation(7L, "Speichern", "en", "Sav", "Sav"));
        db.put("Speichern::fr", new I18nTranslation(8L, "Speichern", "fr", "Sauver", "Enregistre"));

        service.importSeedTranslations();

        assertEquals("Save", db.get("Speichern::en").getTranslatedText());
        assertEquals("Sauver", db.get("Speichern::fr").getTranslatedText(), "von Hand geaendert");
    }

    @Test
    @DisplayName("Bestand ohne Herkunft: gleich dem Dateitext = aus der Datei, sonst dauerhaft von Hand")
    void bestandOhneHerkunft() {
        db.put("Speichern::en", new I18nTranslation(7L, "Speichern", "en", "Save", null));
        db.put("Speichern::fr", new I18nTranslation(8L, "Speichern", "fr", "Sauver", null));

        service.importSeedTranslations();

        assertEquals("Save", db.get("Speichern::en").getSeedText());
        assertEquals("Sauver", db.get("Speichern::fr").getTranslatedText());
        assertEquals("Enregistrer", db.get("Speichern::fr").getSeedText(), "gemerkt, was die Datei sagte: also von Hand");
    }

    @Test
    @DisplayName("Widerspruch zweier Dateien: plaintext-root gewinnt, der Text der anderen gilt als aus der Datei")
    void widerspruchZweierDateien() {
        // seed-test.csv sagt zu «Schliessen» etwas anderes als plaintext-root.csv
        db.put("Schliessen::en", new I18nTranslation(7L, "Schliessen", "en", "Shut", null));

        service.importSeedTranslations();

        assertEquals("Close", db.get("Schliessen::en").getTranslatedText());
    }

    @Test
    @DisplayName("Karte 3190: der Widerspruch geht mit Text, Sprache und beiden Dateien auf den Bus, der Gewinner zuerst")
    void widerspruchWirdGemeldet() {
        PlaintextEventBus bus = mock(PlaintextEventBus.class);
        I18nSeedReporter reporter = new I18nSeedReporter(importer, bus);
        reporter.report();
        verifyNoInteractions(bus); // noch nichts gelesen: keine Meldung, sonst gaelte alles als aufgeloest

        service.importSeedTranslations();
        reporter.report();

        ArgumentCaptor<I18nSeedsRead> gemeldet = ArgumentCaptor.forClass(I18nSeedsRead.class);
        verify(bus).publish(gemeldet.capture(), eq(ExecutionScope.APPLICATION));
        // «Speichern» steht mit demselben Text in beiden Dateien und fehlt hier darum
        assertEquals(List.of(new I18nSeedsRead.Contradiction("Schliessen", "en", List.of(
                        new I18nSeedsRead.Source("", "plaintext-root.csv", "Close"),
                        new I18nSeedsRead.Source("", "seed-test.csv", "Shut")))),
                gemeldet.getValue().contradictions());
    }

    @ParameterizedTest
    @CsvSource({
            "jar:file:/cache/plaintext-z-board-1.42.0.jar!/i18n/board.csv, plaintext-z-board",
            "jar:file:/cache/plaintext-z-board-1.42.0-SNAPSHOT.jar!/i18n/board.csv, plaintext-z-board",
            "jar:nested:/app/huelle.jar/!BOOT-INF/lib/plaintext-admin-i18n-3.192.0.jar!/i18n/plaintext-root.csv, plaintext-admin-i18n",
            "file:/repo/target/classes/i18n/board.csv, ''"})
    void modulAusDerAdresse(String url, String modul) {
        assertEquals(modul, I18nSeedImporter.module(url));
    }

    @Test
    @DisplayName("Fruehere Dateitexte (Karte 2720): ohne Herkunft kommt die Korrektur an, neben Handpflege nicht")
    void fruehereDateitexteWerdenKorrigiert() throws Exception {
        List<I18nSeedLinter.SeedRow> frueher;
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                getClass().getResourceAsStream("/i18n/former/plaintext-root.csv"), java.nio.charset.StandardCharsets.UTF_8))) {
            frueher = I18nSeedLinter.parse(reader).rows();
        }
        assertEquals(11, frueher.size());
        frueher.forEach(r -> db.put(r.defaultLabel() + "::" + r.languageCode(),
                new I18nTranslation(1L, r.defaultLabel(), r.languageCode(), r.translatedText(), null)));
        db.put("Speichern::en", new I18nTranslation(7L, "Speichern", "en", "Store", null));

        service.importSeedTranslations();

        for (I18nSeedLinter.SeedRow r : frueher) {
            I18nTranslation t = db.get(r.defaultLabel() + "::" + r.languageCode());
            assertNotEquals(r.translatedText(), t.getTranslatedText(), "Korrektur fehlt: " + r);
            assertEquals(t.getSeedText(), t.getTranslatedText());
        }
        assertEquals("Confermi il Suo indirizzo e-mail", db.get("Bitte bestätigen Sie Ihre E-Mail-Adresse::it").getTranslatedText());
        assertEquals("Store", db.get("Speichern::en").getTranslatedText());
    }
}
