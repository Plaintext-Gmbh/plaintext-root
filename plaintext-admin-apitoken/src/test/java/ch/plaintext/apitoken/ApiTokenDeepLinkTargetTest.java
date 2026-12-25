/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.PlaintextSecurity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3194: der Link aus dem Kalender öffnet nur die Seite der eigenen Tokens. */
class ApiTokenDeepLinkTargetTest {

    @Test
    void nurEigeneTokensImMandat() {
        ApiTokenService service = mock(ApiTokenService.class);
        PlaintextSecurity security = mock(PlaintextSecurity.class);
        ApiToken t = new ApiToken();
        t.setId(5L);
        when(service.getAllTokens(1L, "a")).thenReturn(List.of(t));
        ApiTokenDeepLinkTarget ziel = new ApiTokenDeepLinkTarget(service, security);

        assertFalse(ziel.isAccessible("a", "5"), "ohne Anmeldung");
        when(security.getId()).thenReturn(1L);
        assertTrue(ziel.isAccessible("a", "5"));
        assertFalse(ziel.isAccessible("a", "6"));
        assertFalse(ziel.isAccessible("b", "5"));
        when(security.getId()).thenReturn(2L);
        assertFalse(ziel.isAccessible("a", "5"), "andere Person, auch ROOT");
    }
}
