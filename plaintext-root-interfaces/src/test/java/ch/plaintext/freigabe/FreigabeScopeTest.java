/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.freigabe;

import ch.plaintext.bus.ExecutionScope;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests der zentralen Sichtbarkeits-Regel {@link FreigabeScope#erlaubt}.
 */
class FreigabeScopeTest {

    @Test
    void keineErlaubtNie() {
        assertFalse(FreigabeScope.KEINE.erlaubt("m", "u", "m", "u"));
    }

    @Test
    void mandatErlaubtAlleImSelbenMandat() {
        assertTrue(FreigabeScope.MANDAT.erlaubt("m", "ersteller", "m", "jemand-anderes"));
        assertFalse(FreigabeScope.MANDAT.erlaubt("m", "ersteller", "anderer-mandat", "x")); // Mandantengrenze
    }

    @Test
    void zustellungIstNieWeiterAlsDieFreigabe() {
        assertEquals(Optional.empty(), FreigabeScope.KEINE.zustellung());
        assertEquals(Optional.of(ExecutionScope.PERSOENLICH), FreigabeScope.PERSOENLICH.zustellung());
        assertEquals(Optional.of(ExecutionScope.MANDAT), FreigabeScope.MANDAT.zustellung());
        assertEquals(Optional.of(ExecutionScope.MANDAT), FreigabeScope.GLOBAL.zustellung());
    }

    @Test
    void persoenlichNurErsteller() {
        assertTrue(FreigabeScope.PERSOENLICH.erlaubt("m", "ich", "m", "ich"));
        assertFalse(FreigabeScope.PERSOENLICH.erlaubt("m", "ich", "m", "andere"));
        assertFalse(FreigabeScope.PERSOENLICH.erlaubt("m", "ich", "anderer-mandat", "ich")); // Mandantengrenze
    }
}
