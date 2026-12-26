/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What {@link MeldungsTexte} reads, and what {@link PlaintextMeldungenUebersetztTest} reports. */
class MeldungstexteUebersetztTest {

    @Test
    void meldetJedeFehlendeSpracheEinmal() {
        List<MeldungsTexte.Text> texte = MeldungsTexte.suche(Path.of("A.java"),
                "class A { void a() { FacesMessages.info(\"Mandat \" + n + \" erstellt\"); FacesMessages.info(\"Mandat \" + n + \" erstellt\"); } }");
        Set<String> zeilen = Set.of("Mandat %1 erstellt;en", "Mandat %1 erstellt;it");
        assertEquals(Set.of("Mandat %1 erstellt;fr"), PlaintextMeldungenUebersetztTest.fehlend(texte, zeilen).keySet());
        assertEquals(3, PlaintextMeldungenUebersetztTest.fehlend(texte, Set.of()).size());
    }

    @Test
    void zaehltAufrufeMitTextUnabhaengigVonDerSuche(@TempDir Path ordner) throws Exception {
        assertEquals(0, MeldungsTexte.aufrufeMitText(ordner), "ein Modul ohne Meldungen bleibt grün");
        Files.writeString(ordner.resolve("B.java"), "class B { void a() {\n FacesMessages.warn(\"Technisch\"); // i18n-seed-ok\n} }");
        assertEquals(0, MeldungsTexte.aufrufeMitText(ordner), "nur ausgenommene Meldungen, das Modul bleibt grün");
        Files.writeString(ordner.resolve("A.java"), """
                class A { void a() {
                    // FacesMessages.info("Kommentar");
                    FacesMessages.warn(e.getMessage());
                    FacesMessages.neuerName("Gespeichert");
                } }
                """);
        assertEquals(1, MeldungsTexte.aufrufeMitText(ordner));
        assertEquals(List.of(), MeldungsTexte.suche(ordner), "die Suche kennt den Namen nicht, der Test wird damit rot");
    }

    @Test
    void auswahlImSatzGibtJeZweigEinenText() {
        String quelle = """
                class A {
                    private static final String SPIEL = "Spiel ";
                    void a(String n, int z) {
                        FacesMessages.info("Lager «" + n + "» angelegt" + (z > 0 ? ", " + z + " neu" : ""));
                        FacesMessages.info(SPIEL + n + " wurde " + (z > 0 ? "bestätigt" : "gelöscht") + ".");
                        FacesMessages.info(Texte.t("Gespeichert"));
                        FacesMessages.warn(t("Fehlgeschlagen:") + " " + n);
                        FacesMessages.info("Termin «" + (n == null ? "" : n) + "» erstellt");
                        throw new ConverterException(FacesMessages.uebersetzteMeldung(ERNST, "Kein Datum", ""));
                    }
                }
                """;
        assertEquals(List.of("Lager «%1» angelegt, %2 neu", "Lager «%1» angelegt", "Spiel %1 wurde bestätigt.",
                        "Spiel %1 wurde gelöscht.", "Gespeichert", "Fehlgeschlagen:", "Termin «%1» erstellt",
                        "Kein Datum"),
                MeldungsTexte.suche(Path.of("A.java"), quelle).stream().map(MeldungsTexte.Text::schluessel).toList());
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
