/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.kalender.ExternalCalendarProvider;
import ch.plaintext.zeiterfassung.kalender.ZeiterfassungKalenderProvider;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Card 3197: {@link PlaintextVerbindungenTest} catches a new calendar provider and leaves the existing one alone. */
class PlaintextVerbindungenFallTest {

    static class Neu implements ExternalCalendarProvider {
    }

    interface Zwischenschritt extends ExternalCalendarProvider {
    }

    static class UeberUmweg implements Zwischenschritt {
    }

    private static void pruefe(Class<?>... klassen) {
        PlaintextVerbindungenTest.neueKalenderquellenGehenUeberVerbindungen.check(new ClassFileImporter().importClasses(klassen));
    }

    @Test
    void neueUmsetzungenWerdenGemeldetAuchUeberEinenUmweg() {
        for (Class<?> neu : new Class<?>[]{Neu.class, UeberUmweg.class}) {
            String meldung = assertThrows(AssertionError.class, () -> pruefe(neu)).getMessage();
            assertTrue(meldung.contains(neu.getSimpleName()) && meldung.contains("VerbindungsQuelle"), meldung);
        }
    }

    @Test
    void derBestandBleibtErlaubt() {
        pruefe(ZeiterfassungKalenderProvider.class, ExternalCalendarProvider.class, PlaintextVerbindungenFallTest.class);
    }
}
