/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.entity;

import ch.plaintext.boot.plugins.security.helpers.TotpSecretCrypto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3393: switch off = reads both forms, writes plaintext; so the release before can take over again. */
class OidcSecretConverterTest {

    private final OidcSecretConverter aus = new OidcSecretConverter(false);
    private final OidcSecretConverter ein = new OidcSecretConverter(true);

    @BeforeEach
    void schluessel() {
        TotpSecretCrypto.configure("test-schluessel");
    }

    @AfterEach
    void ohneSchluessel() {
        TotpSecretCrypto.configure(null);
    }

    @Test
    void ausgeschaltetLiestBeidesUndSchreibtKlartext() {
        String gespeichert = ein.convertToDatabaseColumn("geheim");
        assertTrue(gespeichert.startsWith("enc1:"));
        assertEquals("geheim", aus.convertToEntityAttribute(gespeichert));
        assertEquals("geheim", aus.convertToEntityAttribute("geheim"));
        assertEquals("geheim", aus.convertToDatabaseColumn("geheim"));
    }

    @Test
    void leerBleibtLeerUndUnlesbarBleibtErhalten() {
        assertNull(ein.convertToDatabaseColumn(null));
        assertEquals("", ein.convertToDatabaseColumn(""));
        String gespeichert = ein.convertToDatabaseColumn("geheim");
        TotpSecretCrypto.configure("anderer-schluessel");
        assertEquals(gespeichert, ein.convertToEntityAttribute(gespeichert));
        assertEquals(gespeichert, ein.convertToDatabaseColumn(gespeichert));
    }
}
