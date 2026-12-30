/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for OidcConfig — the OIDC provider entity (Karte 3379: Serializable for session-scoped beans).
 */
class OidcConfigTest {

    /** Karte 3379 (java:S1948): die Entitaet muss die Sitzungs-Serialisierung ueberleben — Zustand erhalten. */
    @Test
    void serialisierung_erhaeltZustand() throws Exception {
        OidcConfig config = new OidcConfig();
        config.setId(7L);
        config.setName("Test-IdP");
        config.setIssuerUrl("https://idp.example.com");
        config.setClientId("client-1");
        config.setClientSecret("geheim");
        config.setScopes("openid,profile");
        config.setAutoCreateUsers(true);
        config.setDefaultMandat("acme");

        OidcConfig zurueck = runde(config);

        assertEquals(7L, zurueck.getId());
        assertEquals("Test-IdP", zurueck.getName());
        assertEquals("https://idp.example.com", zurueck.getIssuerUrl());
        assertEquals("client-1", zurueck.getClientId());
        assertEquals("geheim", zurueck.getClientSecret());
        assertEquals("openid,profile", zurueck.getScopes());
        assertTrue(zurueck.isAutoCreateUsers());
        assertEquals("acme", zurueck.getDefaultMandat());
    }

    @Test
    void secretStehtNichtInDerTextform() {
        OidcConfig config = new OidcConfig();
        config.setClientSecret("erfundenes-geheimnis");
        assertFalse(config.toString().contains("erfundenes-geheimnis"));
    }

    @SuppressWarnings("unchecked")
    private static <T extends java.io.Serializable> T runde(T orig) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
            oos.writeObject(orig);
        }
        try (java.io.ObjectInputStream ois = new java.io.ObjectInputStream(
                new java.io.ByteArrayInputStream(bos.toByteArray()))) {
            return (T) ois.readObject();
        }
    }
}
