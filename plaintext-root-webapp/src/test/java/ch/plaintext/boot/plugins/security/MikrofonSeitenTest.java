/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Karte 3413: the microphone is off everywhere except on the pages named in {@code plaintext.security.mikrofon-seiten}. */
class MikrofonSeitenTest {

    private static final String AUS = "camera=(), microphone=(), geolocation=(), payment=()";
    private static final String AN = "camera=(), microphone=(self), geolocation=(), payment=()";

    private static String kopf(List<String> seiten, String pfad) {
        MockHttpServletRequest anfrage = new MockHttpServletRequest("GET", pfad);
        MockHttpServletResponse antwort = new MockHttpServletResponse();
        PlaintextSecurityConfig.berechtigungen(seiten).writeHeaders(anfrage, antwort);
        return antwort.getHeader("Permissions-Policy");
    }

    @Test
    void vorgabeIstUeberallAus() {
        assertEquals(AUS, kopf(new PlaintextSecurityProperties().getMikrofonSeiten(), "/einkaufslisten.html"));
    }

    @Test
    void nurDieGenannteSeite() {
        List<String> seiten = List.of("/einkaufslisten.html");
        assertEquals(AN, kopf(seiten, "/einkaufslisten.html"));
        for (String andere : List.of("/", "/index.html", "/einkaufslisten-einstellungen.html", "/x/einkaufslisten.html", "/einkaufslisten.html/x")) {
            assertEquals(AUS, kopf(seiten, andere), andere);
        }
    }
}
