/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web.error;

import ch.plaintext.boot.plugins.security.selfservice.SelfServiceController;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3236: an error never ends on a second error. The way through the container: ErrorDispatchChainTest. */
class FehlerseiteTest {

    private final SelfServiceController rahmen = mock(SelfServiceController.class);

    private String seite(int status) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(status);
        new Fehlerseite(rahmen).render(Map.of("message", "geheim"), new MockHttpServletRequest(), response);
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentAsString()).doesNotContain("geheim");
        return response.getContentAsString();
    }

    @Test
    void stoerungUndAbweisungHabenEigeneTexte() throws Exception {
        when(rahmen.page(anyString(), anyString())).thenAnswer(a -> a.getArgument(1));
        assertThat(seite(500)).contains("Da ist etwas schiefgelaufen", "liegt an uns");
        assertThat(seite(403)).contains("Das hat nicht geklappt", "keinen Zugriff");
    }

    @Test
    void ohneDatenbank_bleibtDieFesteSeite() throws Exception {
        when(rahmen.page(anyString(), anyString())).thenThrow(new IllegalStateException("database down"));
        assertThat(seite(500)).contains("Da ist etwas schiefgelaufen", "</html>").doesNotContain("database");
    }
}
