/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.claude;

import ch.plaintext.claude.ClaudeAnfrage.Bild;
import ch.plaintext.claude.ClaudeAnfrage.Nachricht;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3413: pictures are an addition, callers from before keep working. */
class ClaudeAnfrageTest {

    @Test
    void withoutPicturesNothingChanges() {
        assertTrue(new Nachricht("user", "Hallo").bilder().isEmpty());
        assertEquals(new Nachricht("user", "Hallo"), Nachricht.benutzer("Hallo"));
        assertTrue(new Nachricht("user", "Hallo", null).bilder().isEmpty());
        // An implementation from before Karte 3413 knows nothing of pictures and must say so.
        assertFalse(new ClaudeClient() {
            @Override
            public boolean isKonfiguriert() {
                return true;
            }

            @Override
            public ClaudeAntwort frage(ClaudeAnfrage anfrage) {
                return null;
            }
        }.kannBilder());
    }

    @Test
    void aPictureIsCheckedAndNeverPrinted() {
        Nachricht n = Nachricht.benutzer("Was steht hier?", new Bild("image/jpeg", new byte[]{1, 2, 3}));
        assertEquals("Bild[image/jpeg, 3 bytes]", n.bilder().getFirst().toString());
        assertThrows(IllegalArgumentException.class, () -> new Bild("image/heic", new byte[]{1}));
        assertThrows(IllegalArgumentException.class, () -> new Bild("image/png", new byte[0]));
    }
}
