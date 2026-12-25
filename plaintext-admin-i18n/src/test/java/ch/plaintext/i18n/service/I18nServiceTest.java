/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.service;

import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.i18n.repository.I18nTranslationRepository;
import ch.plaintext.settings.ISettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Status report 29.08.2026, measure 13 (JaCoCo gate): apart from {@code isI18nEnabled()},
 * {@code I18nService} was untested — yet the cache, the creation of placeholders and the CSV seed
 * import are exactly the places where a bug silently loses or overwrites translations.
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class I18nServiceTest {

    @Mock
    private I18nTranslationRepository repository;

    @Mock
    private ISettingsService settings;

    private I18nService service;

    @BeforeEach
    void setUp() {
        service = new I18nService(repository, new I18nSeedImporter(repository));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private static I18nTranslation eintrag(String label, String lang, String text) {
        I18nTranslation t = new I18nTranslation();
        t.setDefaultLabel(label);
        t.setLanguageCode(lang);
        t.setTranslatedText(text);
        return t;
    }

    @Nested
    @DisplayName("translate()")
    class Translate {

        @Test
        void nullArgumenteLiefernDasLabelZurueck() {
            assertNull(service.translate(null, "en"));
            assertEquals("Speichern", service.translate("Speichern", null));
        }

        @Test
        void deutschIstQuellspracheUndWirdNichtNachgeschlagen() {
            assertEquals("Speichern", service.translate("Speichern", "DE"));
            verify(repository, never()).findByDefaultLabelAndLanguageCode(anyString(), anyString());
        }

        @Test
        void trefferAusDerDatenbankWirdGecacht() {
            when(repository.findByDefaultLabelAndLanguageCode("Speichern", "en"))
                    .thenReturn(Optional.of(eintrag("Speichern", "en", "Save")));

            assertEquals("Save", service.translate("Speichern", "en"));
            assertEquals("Save", service.translate("Speichern", "en"));

            verify(repository, times(1)).findByDefaultLabelAndLanguageCode("Speichern", "en");
        }

        @Test
        void ohneUebersetzungBleibtDeutschUndDieVerwaltungBekommtEinenPlatzhalter() {
            when(repository.findByDefaultLabelAndLanguageCode("Neu", "fr")).thenReturn(Optional.empty());

            assertEquals("Neu", service.translate("Neu", "fr"));
            assertEquals("Neu", service.translate("Neu", "fr"), "auch aus dem Cache");

            ArgumentCaptor<I18nTranslation> captor = ArgumentCaptor.forClass(I18nTranslation.class);
            verify(repository).save(captor.capture());
            assertEquals("Neu", captor.getValue().getDefaultLabel());
            assertEquals("fr", captor.getValue().getLanguageCode());
            assertEquals("X_Neu", captor.getValue().getTranslatedText());
            assertTrue(service.isPlaceholder(captor.getValue().getTranslatedText()));
        }

        @Test
        void fehlerBeimAnlegenDesPlatzhaltersBrichtDieUebersetzungNichtAb() {
            when(repository.findByDefaultLabelAndLanguageCode("Neu", "it")).thenReturn(Optional.empty());
            when(repository.save(any())).thenThrow(new IllegalStateException("DB weg"));

            assertEquals("Neu", service.translate("Neu", "it"));
        }
    }

    @Test
    void platzhalterAusDerDatenbankWirdDeutschAngezeigt() {
        when(repository.findByDefaultLabelAndLanguageCode("Neu", "en")).thenReturn(Optional.of(eintrag("Neu", "en", "X_Neu")));
        assertEquals("Neu", service.translate("Neu", "en"));

        when(repository.findAll()).thenReturn(List.of(eintrag("Alt", "en", "X_Alt")));
        service.clearCache();
        assertEquals("Alt", service.translate("Alt", "en"));

        service.saveTranslation("Hand", "en", "X_Hand");
        assertEquals("Hand", service.translate("Hand", "en"));
    }

    /** Karte 3189: Meldungen aus Java, die Werte stehen schon im Text. */
    @Nested
    @DisplayName("translateMessage()")
    class Meldungen {

        @BeforeEach
        void bestand() {
            when(repository.findAll()).thenReturn(List.of(
                    eintrag("Gespeichert", "en", "Saved"),
                    eintrag("Fehler beim Speichern: %1", "en", "Error while saving: %1"),
                    eintrag("Fehler beim %1", "en", "Error during %1"),
                    eintrag("Fehler beim Speichern: %1", "fr", "Erreur lors de l'enregistrement: %1"),
                    eintrag("%1 von %2 Zeilen", "en", "%2 rows, %1 of them"),
                    eintrag("%1: %2", "en", "%2 %1"),
                    eintrag("100 % fertig", "en", "100 % done"),
                    eintrag("Neu: %1", "en", "X_Neu: %1"),
                    eintrag("Liste «%1» gelöscht", "en", "List «%1» deleted"),
                    eintrag("Bitte einen Namen angeben.", "en", "Please enter a name."),
                    eintrag("Höchstens %1 Fotos auf einmal.", "en", "At most %1 photos at once.")));
            service.clearCache();
        }

        @Test
        void setztDieWerteInDieUebersetzung() {
            assertEquals("Saved", service.translateMessage("Gespeichert", "en"));
            assertEquals("5 rows, 3 of them", service.translateMessage("3 von 5 Zeilen", "en"));
            assertEquals("Error while saving: C:\\neu $1 %2", service.translateMessage("Fehler beim Speichern: C:\\neu $1 %2", "en"));
            assertEquals("Erreur lors de l'enregistrement: x", service.translateMessage("Fehler beim Speichern: x", "fr"));
            assertEquals("Error during Laden", service.translateMessage("Fehler beim Laden", "en"));
        }

        @Test
        void uebersetztDenGrundNachDemDoppelpunktAberKeineDaten() {
            assertEquals("Error while saving: Please enter a name.",
                    service.translateMessage("Fehler beim Speichern: Bitte einen Namen angeben.", "en"));
            assertEquals("Error while saving: At most 5 photos at once.",
                    service.translateMessage("Fehler beim Speichern: Höchstens 5 Fotos auf einmal.", "en"));
            assertEquals("Error while saving: Gespeichert", service.translateMessage("Fehler beim Speichern: Gespeichert", "en"));
            assertEquals("List «Bitte einen Namen angeben.» deleted",
                    service.translateMessage("Liste «Bitte einen Namen angeben.» gelöscht", "en"));
        }

        @Test
        void unbekannteMeldungBleibtDeutschUndWirdNichtGespeichert() {
            for (String m : List.of("Anna Muster gelöscht", "a: b", "3 von 5", "Neu: x", "100 % fertig ", " von  Zeile")) {
                assertEquals(m, service.translateMessage(m, "en"));
            }
            assertEquals("Gespeichert", service.translateMessage("Gespeichert", "de"));
            assertNull(service.translateMessage(null, "en"));
            verify(repository, never()).save(any());
        }
    }

    @Test
    void autoCreatePlaceholderLegtNichtsDoppeltAn() {
        when(repository.findByDefaultLabelAndLanguageCode("Neu", "en"))
                .thenReturn(Optional.of(eintrag("Neu", "en", "New")));

        service.autoCreatePlaceholder("Neu", "en", "X_Neu");

        verify(repository, never()).save(any());
    }

    @Test
    void saveTranslationAktualisiertBestandUndCache() {
        I18nTranslation bestehend = eintrag("Speichern", "en", "X_Speichern");
        when(repository.findByDefaultLabelAndLanguageCode("Speichern", "en")).thenReturn(Optional.of(bestehend));

        I18nTranslation gespeichert = service.saveTranslation("Speichern", "en", "Save");

        assertSame(bestehend, gespeichert);
        assertEquals("Save", bestehend.getTranslatedText());
        // The cache takes effect: the DB is no longer queried for the lookup.
        assertEquals("Save", service.translate("Speichern", "en"));
        verify(repository, times(1)).findByDefaultLabelAndLanguageCode("Speichern", "en");
    }

    @Test
    void deleteTranslationEntferntEintragUndCache() {
        I18nTranslation t = eintrag("Speichern", "en", "Save");
        when(repository.findById(7L)).thenReturn(Optional.of(t));
        service.saveTranslation("Speichern", "en", "Save");

        service.deleteTranslation(7L);

        verify(repository).delete(t);
        // After the deletion translate() falls back to the DB again.
        when(repository.findByDefaultLabelAndLanguageCode("Speichern", "en")).thenReturn(Optional.empty());
        assertEquals("Speichern", service.translate("Speichern", "en"));
    }

    @Test
    void deleteTranslationOhneTrefferTutNichts() {
        when(repository.findById(99L)).thenReturn(Optional.empty());
        service.deleteTranslation(99L);
        verify(repository, never()).delete(any());
    }

    @Test
    void listenDelegierenAnsRepository() {
        List<I18nTranslation> alle = List.of(eintrag("A", "en", "a"));
        when(repository.findAllByOrderByDefaultLabelAscLanguageCodeAsc()).thenReturn(alle);
        when(repository.findByLanguageCode("en")).thenReturn(alle);

        assertSame(alle, service.getAllTranslations());
        assertSame(alle, service.getTranslationsByLanguage("en"));
    }

    @Test
    void clearCacheLaedtDenCacheAusDerDatenbankNeu() {
        when(repository.findAll()).thenReturn(List.of(eintrag("Speichern", "en", "Save")));

        service.clearCache();

        assertEquals("Save", service.translate("Speichern", "en"));
        verify(repository, never()).findByDefaultLabelAndLanguageCode(anyString(), anyString());
    }

    @Test
    void isPlaceholderErkenntNurDasPraefix() {
        assertTrue(service.isPlaceholder("X_Foo"));
        assertFalse(service.isPlaceholder("Foo"));
        assertFalse(service.isPlaceholder(null));
    }

    @Nested
    @DisplayName("getAvailableLanguages()")
    class Sprachen {

        @Test
        void ohneSettingsServiceDieVierStandardsprachen() {
            assertEquals(List.of("de", "en", "fr", "it"), service.getAvailableLanguages());
        }

        @Test
        void konfigurierteListeGewinnt() {
            ReflectionTestUtils.setField(service, "settingsService", settings);
            when(settings.getList("i18n.languages")).thenReturn(List.of("de", "en"));

            assertEquals(List.of("de", "en"), service.getAvailableLanguages());
        }

        @Test
        void leereOderKaputteEinstellungFaelltAufStandardZurueck() {
            ReflectionTestUtils.setField(service, "settingsService", settings);
            when(settings.getList("i18n.languages")).thenReturn(List.of());
            assertEquals(4, service.getAvailableLanguages().size());

            when(settings.getList("i18n.languages")).thenThrow(new IllegalStateException("kaputt"));
            assertEquals(4, service.getAvailableLanguages().size());
        }
    }

    @Nested
    @DisplayName("importSeedTranslations() — src/test/resources/i18n/seed-test.csv")
    class SeedImport {

        @Test
        void importiertNeueUeberschreibtPlatzhalterUndLaesstEchteUebersetzungenStehen() {
            I18nTranslation platzhalter = eintrag("Platzhalter", "en", "X_Platzhalter");
            when(repository.findAll()).thenReturn(List.of(eintrag("Vorhanden", "en", "Bestehend"), platzhalter));

            service.importSeedTranslations();

            List<I18nTranslation> geschrieben = geschrieben();
            // Key is label + language, not just label: on the test classpath, next to the fixture,
            // the real seed plaintext-root.csv is present too, and it carries every label in three
            // languages ("Speichern" -> Save/Enregistrer/Salva).
            Map<String, String> gespeichert = geschrieben.stream()
                    .collect(Collectors.toMap(t -> t.getDefaultLabel() + "::" + t.getLanguageCode(),
                            I18nTranslation::getTranslatedText, (a, b) -> b));

            assertEquals("Save", gespeichert.get("Speichern::en"));
            assertEquals("Cancel", gespeichert.get("Abbrechen::en"));
            assertEquals("With \"quotes\"", gespeichert.get("Zitat::en"), "Anfuehrungszeichen werden entschaerft");
            assertEquals("Real", gespeichert.get("Platzhalter::en"), "X_-Platzhalter wird ueberschrieben");
            assertSame(platzhalter, geschrieben.stream()
                    .filter(t -> "Platzhalter".equals(t.getDefaultLabel())).findFirst().orElseThrow(),
                    "bestehender Datensatz wird aktualisiert, nicht dupliziert");
            assertEquals("Bestehend", gespeichert.get("Vorhanden::en"), "echte Uebersetzung bleibt unangetastet");
            assertFalse(gespeichert.containsKey("Kaputt::en"), "Zeile mit zwei Spalten wird uebersprungen");
            assertFalse(gespeichert.containsKey("::en"), "Zeile ohne Label wird uebersprungen");
        }

        @Test
        void gleichzeitigerSchreibzugriffWirdEinmalWiederholt() {
            when(repository.saveAll(any())).thenThrow(new DataIntegrityViolationException("uq_i18n_label_lang")).thenReturn(List.of());

            service.importSeedTranslations();

            verify(repository, times(2)).saveAll(any());
        }

        @SuppressWarnings("unchecked")
        private List<I18nTranslation> geschrieben() {
            ArgumentCaptor<List<I18nTranslation>> captor = ArgumentCaptor.forClass(List.class);
            verify(repository).saveAll(captor.capture());
            return captor.getValue();
        }

        @Test
        void initFuehrtImportUndCacheLadenAus() {
            when(repository.findAll()).thenReturn(List.of(eintrag("Speichern", "en", "Save")));

            service.init();

            assertEquals("Save", service.translate("Speichern", "en"));
        }
    }
}
