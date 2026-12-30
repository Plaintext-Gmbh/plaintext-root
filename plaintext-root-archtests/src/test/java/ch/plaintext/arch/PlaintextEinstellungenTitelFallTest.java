/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.boot.menu.MenuAnnotation;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3396: the rule {@code einstellungsseiteHeisstEinstellungen} is red for any other settings title and green otherwise. */
class PlaintextEinstellungenTitelFallTest {

    @MenuAnnotation(title = "Abo-Einstellungen", link = "abo-einstellungen.html", parent = "Ablage")
    static class AndererName {
    }

    @MenuAnnotation(title = "Währung-Einst", link = "waehrungssettings.html", parent = "Verrechnung")
    static class Abgekuerzt {
    }

    @MenuAnnotation(title = "Konfiguration", link = "konfig.html", parent = "Schaltzentrale")
    static class Konfiguration {
    }

    @MenuAnnotation(title = "Einstellungen", link = "einstellungen.html", parent = "Wiki")
    static class RichtigerName {
    }

    @MenuAnnotation(title = "Konfigurierbare Tabelle", link = "demo-table.html", parent = "Demo")
    static class KeineEinstellungsseite {
    }

    private static JavaClasses importiere(Class<?>... k) {
        return new ClassFileImporter().importClasses(k);
    }

    @Test
    @DisplayName("anderer Name, Abkürzung und «Konfiguration» rot, «Einstellungen» und andere Seiten grün")
    void regel() {
        for (Class<?> falsch : new Class<?>[] {AndererName.class, Abgekuerzt.class, Konfiguration.class}) {
            AssertionError f = assertThrows(AssertionError.class,
                    () -> PlaintextArchitectureTest.einstellungsseiteHeisstEinstellungen.check(importiere(falsch)));
            assertTrue(f.getMessage().contains("genau «Einstellungen»") && f.getMessage().contains(PlaintextArchitectureTest.EINSTELLUNGEN_REGEL),
                    () -> "erwartet Hinweis auf den Titel und die Allowlist in: " + f.getMessage());
        }
        assertDoesNotThrow(() -> PlaintextArchitectureTest.einstellungsseiteHeisstEinstellungen
                .check(importiere(RichtigerName.class, KeineEinstellungsseite.class)));
    }
}
