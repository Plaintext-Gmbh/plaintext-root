/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Seed files the scan does not find must be reported, otherwise the comparison is green without having read them (Karte 3238). */
class PlaintextI18nWiderspruchFallTest {

    private static final String SEED = "src/main/resources/i18n";

    @TempDir
    private Path reactor;

    @Test
    void meldetSeedDateienAusserhalbDerGefundenenOrdner() throws IOException {
        Path gefunden = datei("modul-a/" + SEED + "/a.csv");
        datei("modul-a/" + SEED + "/former/alt.csv");
        datei("a/b/c/d/e/f/modul-b/" + SEED + "/b.csv");
        datei("modul-c/src/main/resources/META-INF/i18n/c.csv");

        assertEquals(List.of("a/b/c/d/e/f/modul-b/" + SEED + "/b.csv", "modul-c/src/main/resources/META-INF/i18n/c.csv"),
                PlaintextI18nWiderspruchTest.uebersehen(reactor, List.of(gefunden)));
    }

    @Test
    void ohneSeedDateienNichtsZuMelden() throws IOException {
        datei("modul-a/src/test/resources/i18n/test.csv");
        datei("modul-a/target/classes/src/main/resources/i18n/kopie.csv");
        datei("modul-a/src/main/resources/daten/liste.csv");

        assertEquals(List.of(), PlaintextI18nWiderspruchTest.uebersehen(reactor, List.of()));
    }

    /** A folder in {@code target} that cannot be read, or disappears during a parallel build, must not matter. */
    @Test
    void liestTargetGarNichtErst() throws IOException {
        Path gesperrt = datei("modul-a/target/weg/x.csv");
        assumeTrue(gesperrt.toFile().setReadable(false) && !Files.isReadable(gesperrt), "root reads everything");
        try {
            assertEquals(List.of(), PlaintextI18nWiderspruchTest.uebersehen(reactor, List.of()));
        } finally {
            gesperrt.toFile().setReadable(true); // so that JUnit can delete it
        }
    }

    private Path datei(String name) throws IOException {
        Path p = reactor.resolve(name);
        Files.createDirectories(p.getParent());
        return Files.writeString(p, "a;en;b\n").getParent();
    }
}
