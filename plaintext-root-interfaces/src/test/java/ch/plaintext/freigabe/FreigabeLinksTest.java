/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.freigabe;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Card 3397: an older freigabe module keeps loading and says clearly what it cannot do. */
class FreigabeLinksTest {

    /** Like freigabe 4.x: its own {@code liste} and {@code widerrufe(Long)}, none of the new methods. */
    private static class Alt implements FreigabeLinks {
        public List<String> liste(String typ, Long objektId) {
            return List.of("old");
        }

        public void widerrufe(Long linkId) {
            throw new AssertionError("revoked without checking the object");
        }

        @Override
        public String erzeugeAdresse(String typ, Long objektId, String teil, FreigabeRecht recht, Integer gueltigTage, String zweck) {
            return null;
        }

        @Override
        public String erzeugeAdresseBis(String typ, Long objektId, String teil, FreigabeRecht recht, LocalDate gueltigBis, String zweck) {
            return null;
        }

        @Override
        public int widerrufeAlle(String typ, Long objektId) {
            return 0;
        }
    }

    @Test
    void olderImplementationReportsUnsupported() {
        FreigabeLinks alt = new Alt();
        assertThrows(UnsupportedOperationException.class, () -> alt.linksVon("t", 1L));
        assertThrows(UnsupportedOperationException.class, () -> alt.widerrufe("t", 1L, 2L));
    }

    @Test
    void lastValidDayStillCounts() {
        LocalDate heute = LocalDate.of(2026, 12, 31);
        assertFalse(bis(heute).abgelaufen(heute));
        assertFalse(bis(null).abgelaufen(heute));
        assertTrue(bis(heute.minusDays(1)).abgelaufen(heute));
    }

    private static FreigabeLinkInfo bis(LocalDate tag) {
        return new FreigabeLinkInfo(1L, null, null, null, tag, 0, null);
    }
}
