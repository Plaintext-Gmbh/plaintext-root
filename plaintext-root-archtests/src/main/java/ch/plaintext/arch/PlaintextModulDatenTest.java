/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.modules.ModuleDescriptor;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every entity of a module is either listed in {@link ModuleDescriptor#entities()} or excepted with a reason
 * (Karte 3259). An entity that is missing there is neither exported nor cleared, and nobody notices.
 *
 * <p>Read from bytecode: the class literals in {@code entities()}. Maven modules without a {@link ModuleDescriptor}
 * are not checked.
 *
 * <p><b>Allowlist.</b> Rule {@value #REGEL}, target = fully qualified name of the entity; an entry that is no
 * longer needed is red too.
 */
class PlaintextModulDatenTest {

    /** Rule identifier in the allowlist. */
    static final String REGEL = "modul-daten";

    private static final String ENTITY = "jakarta.persistence.Entity";

    @Test
    @DisplayName("Jede Entity eines Moduls steht im ModuleDescriptor oder mit Grund in der Allowlist")
    void jedeEntityIstAngemeldet() {
        ArchAllowlist allowlist = ArchAllowlist.fuer(REGEL);
        List<String> verstoesse = new ArrayList<>(allowlist.fehler());
        nichtAngemeldet(PlaintextLayeringTest.importiereReactorKlassen()).stream()
                .filter(e -> !allowlist.erlaubt(e)).forEach(verstoesse::add);
        assertTrue(verstoesse.isEmpty(), () -> "\n\nDiese Entities fehlen in ModuleDescriptor.entities(), sie werden weder"
                + " gesichert noch geleert:\n  " + String.join("\n  ", verstoesse)
                + "\n\nLoesung: dort eintragen. Soll die Tabelle stehen bleiben (Zugaenge, Protokolle, Stand eines Abrufs):"
                + " '" + REGEL + " <Entity>  # <Karte, Grund>' in " + ArchAllowlist.DATEINAME + ".\n");
    }

    @Test
    @DisplayName("Jeder modul-daten-Eintrag der Allowlist trifft noch eine nicht angemeldete Entity")
    void keineVerwaistenAusnahmen() {
        List<String> verwaist = ArchAllowlist.fuer(REGEL).unbenutzt(nichtAngemeldet(PlaintextLayeringTest.importiereReactorKlassen()));
        assertTrue(verwaist.isEmpty(), () -> "\n\nDiese '" + REGEL + "'-Ausnahmen braucht es nicht mehr, Zeile aus "
                + ArchAllowlist.DATEINAME + " loeschen:\n  " + String.join("\n  ", verwaist) + "\n");
    }

    /** Fully qualified names of the entities missing in the descriptor of their Maven module. */
    static Set<String> nichtAngemeldet(JavaClasses klassen) {
        Map<String, String> modulJeKlasse = PlaintextModulgrenzenTest.modulJeKlasse(klassen);
        Map<String, Set<String>> angemeldetJeModul = new HashMap<>();
        for (JavaClass k : klassen) {
            if (!k.isInterface() && k.isAssignableTo(ModuleDescriptor.class)) {
                Set<String> angemeldet = angemeldetJeModul.computeIfAbsent(modulJeKlasse.get(k.getName()), m -> new HashSet<>());
                k.tryGetMethod("entities").ifPresent(m ->
                        m.getReferencedClassObjects().forEach(r -> angemeldet.add(r.getRawType().getName())));
            }
        }
        Set<String> fehlt = new TreeSet<>();
        for (JavaClass k : klassen) {
            Set<String> angemeldet = angemeldetJeModul.get(modulJeKlasse.get(k.getName()));
            if (angemeldet != null && k.isAnnotatedWith(ENTITY) && !angemeldet.contains(k.getName())) {
                fehlt.add(k.getName());
            }
        }
        return fehlt;
    }
}
