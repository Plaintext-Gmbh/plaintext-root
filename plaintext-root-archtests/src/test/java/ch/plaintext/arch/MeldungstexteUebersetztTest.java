/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.boot.utils.I18nSeedLinter;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3189: every message text in root's Java code has a row in a seed file for en, fr and it. */
class MeldungstexteUebersetztTest {

    @Test
    void jedeMeldungInRootIstUebersetzt() throws Exception {
        Set<String> zeilen = new TreeSet<>();
        for (Path ordner : ReactorLayout.sourceRoots("src/main/resources/i18n")) {
            try (Stream<Path> csv = Files.list(ordner)) {
                csv.filter(p -> p.toString().endsWith(".csv")).forEach(p -> I18nSeedLinter.parse(p).rows()
                        .forEach(r -> zeilen.add(r.defaultLabel() + "::" + r.languageCode())));
            }
        }
        int gefunden = 0;
        Map<String, String> fehlend = new TreeMap<>();
        for (Path wurzel : ReactorLayout.sourceRoots("src/main/java")) {
            for (MeldungsTexte.Text t : MeldungsTexte.suche(wurzel)) {
                gefunden++;
                for (String sprache : List.of("en", "fr", "it")) {
                    if (!zeilen.contains(t.schluessel() + "::" + sprache)) {
                        fehlend.put(t.schluessel() + ";" + sprache, ReactorLayout.relativ(t.datei()) + ":" + t.zeile());
                    }
                }
            }
        }
        assertTrue(gefunden > 200, "nur " + gefunden + " Meldungen gefunden, die Suche greift nicht mehr");
        assertEquals("", fehlend.entrySet().stream().map(e -> e.getKey() + "  <- " + e.getValue()).collect(Collectors.joining("\n")),
                "Zeile in src/main/resources/i18n/*.csv ergänzen, Werte als %1, %2 (docs/MODULE_REFERENCE.md)");
    }

    @Test
    void erkenntWerteAuswahlKonstantenUndWeitergereichteTexte() {
        String quelle = """
                class A {
                    static final String NEIN = "Nicht erlaubt";
                    void a(String n, int z) {
                        // FacesMessages.info("Kommentar");
                        FacesMessages.info("Mandat '" + n + "' erstellt (" + f(z, ",") + z + ")");
                        FacesMessages.error(FacesMessages.TITEL_FEHLER, z > 1 ? "Viele" : "Einer: " + n);
                        FacesMessages.feld("fm:betrag", ERNST, NEIN, null);
                        String text = "Erst \\"so\\"";
                        melde(text);
                        this.melde("Doch");
                        log.info("Protokoll " + n);
                        FacesMessages.warn("Technisch"); // i18n-seed-ok
                        FacesMessages.warn(e.getMessage());
                    }
                    private void melde(String detail) { zeige("Hinweis", detail); }
                    private void zeige(String t, String d) { FacesMessages.info(t, d); }
                }
                """;
        assertEquals(List.of("Mandat '%1' erstellt (%2)", "Fehler", "Viele", "Einer: %1", "Nicht erlaubt",
                        "Erst \"so\"", "Doch", "Hinweis"),
                MeldungsTexte.suche(Path.of("A.java"), quelle).stream().map(MeldungsTexte.Text::schluessel).toList());
    }
}
