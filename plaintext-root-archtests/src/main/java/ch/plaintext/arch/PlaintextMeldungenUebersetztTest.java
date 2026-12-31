/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.boot.utils.I18nSeedLinter.Seed;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every message text in the Java code of the reactor has a row in a seed file for en, fr and it. Without one the user
 * reads German. Rows of the reactor and of jars on the test classpath count, as in {@link PlaintextI18nSeedTest}.
 *
 * <p>What the search sees: {@link MeldungsTexte}. Exceptions: {@code // i18n-seed-ok} on the line of the call, or
 * {@code i18n-meldung <path>  # <reason>} in the {@link ArchAllowlist}.
 */
class PlaintextMeldungenUebersetztTest {

    static final String ALLOWLIST_REGEL = "i18n-meldung";

    static final List<String> SPRACHEN = List.of("en", "fr", "it");

    /** Lower bound per reactor; elsewhere "calls with a text, but none found" is the only bound. root 150 instead of 200 (Karte 3448): 189 found, pages without JSF
     *  have no separate title «Fehler» or «Erfolg». */
    private static final Map<String, Integer> MINDESTENS = Map.of("plaintext-root-parent", 150);

    @Test
    void jedeMeldungIstUebersetzt() {
        List<Path> wurzeln = ReactorLayout.sourceRoots("src/main/java");
        ReactorLayout.untergrenze(wurzeln, 1, "src/main/java");

        Map<Path, Seed> eigene = PlaintextI18nSeedTest.reactorSeeds();
        Set<String> namen = eigene.keySet().stream().map(p -> p.getFileName().toString()).collect(Collectors.toSet());
        Set<String> zeilen = zeilen(eigene.values());
        zeilen.addAll(zeilen(PlaintextI18nSeedTest.foreignSeeds(namen).values()));

        ArchAllowlist erlaubt = ArchAllowlist.fuer(ALLOWLIST_REGEL);
        List<MeldungsTexte.Text> texte = new ArrayList<>();
        wurzeln.forEach(w -> texte.addAll(MeldungsTexte.suche(w)));
        long aufrufe = wurzeln.stream().mapToLong(MeldungsTexte::aufrufeMitText).sum();
        int mindestens = Math.max(aufrufe > 0 ? 1 : 0, ReactorLayout.mindestensFuerDiesenReactor(MINDESTENS, 0));
        assertTrue(texte.size() >= mindestens, () -> "Nur " + texte.size() + " Meldungen gefunden, erwartet mindestens "
                + mindestens + " (" + aufrufe + " Aufrufe mit Text): die Suche in MeldungsTexte greift nicht mehr.");

        List<String> verstoesse = new ArrayList<>(erlaubt.fehler());
        fehlend(texte, zeilen).forEach((zeile, t) -> {
            String datei = ReactorLayout.relativ(t.datei());
            if (!erlaubt.erlaubt(datei)) {
                verstoesse.add(zeile + "  <- " + datei + ":" + t.zeile());
            }
        });
        assertTrue(verstoesse.isEmpty(), () -> "Meldungen ohne Übersetzung, Zeile «<Text>;<Sprache>;<Übersetzung>» in "
                + "src/main/resources/i18n/*.csv ergänzen, Werte als %1, %2 (docs/TRANSLATIONS.md von plaintext-root):\n"
                + String.join("\n", verstoesse));
    }

    /** {@code text;language} without a row, with the first place that uses it. */
    static Map<String, MeldungsTexte.Text> fehlend(List<MeldungsTexte.Text> texte, Set<String> zeilen) {
        Map<String, MeldungsTexte.Text> fehlend = new TreeMap<>();
        for (MeldungsTexte.Text t : texte) {
            for (String sprache : SPRACHEN) {
                String zeile = t.schluessel() + ";" + sprache;
                if (!zeilen.contains(zeile)) {
                    fehlend.putIfAbsent(zeile, t);
                }
            }
        }
        return fehlend;
    }

    static Set<String> zeilen(Collection<Seed> seeds) {
        Set<String> zeilen = new HashSet<>();
        seeds.forEach(s -> s.rows().forEach(r -> zeilen.add(r.defaultLabel() + ";" + r.languageCode())));
        return zeilen;
    }
}
