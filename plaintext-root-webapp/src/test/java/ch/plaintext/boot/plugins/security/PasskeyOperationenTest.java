/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3425: an address entered while the application runs counts with the next request. */
class PasskeyOperationenTest {

    @Test
    void neueAdresseGiltOhneNeustart() {
        PasskeyAdresse adresse = mock(PasskeyAdresse.class);
        PasskeyOperationen ops = new PasskeyOperationen(mock(PasskeyKonten.class), mock(UserCredentialRepository.class), adresse);
        ImmutablePublicKeyCredentialRequestOptionsRequest anfrage = new ImmutablePublicKeyCredentialRequestOptionsRequest(null);
        assertThrows(IllegalStateException.class, () -> ops.createCredentialRequestOptions(anfrage));
        when(adresse.origin()).thenReturn("https://eins.example.com:8443");
        assertEquals("eins.example.com", ops.createCredentialRequestOptions(anfrage).getRpId());
        when(adresse.origin()).thenReturn("https://zwei.example.com");
        assertEquals("zwei.example.com", ops.createCredentialRequestOptions(anfrage).getRpId());
        assertEquals("required", ops.createCredentialRequestOptions(anfrage).getUserVerification().getValue());
    }
}
