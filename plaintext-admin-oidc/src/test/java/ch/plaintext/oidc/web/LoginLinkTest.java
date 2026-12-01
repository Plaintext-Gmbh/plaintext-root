/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.web;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 2608: Login-Link-Parameter. */
class LoginLinkTest {

    @Test
    void gueltigeWerteGehenAnKeycloak() {
        Map<String, String> p = Map.of("idp", "google", "lang", "en", "theme", "dunkel");
        assertEquals(Map.of("kc_idp_hint", "google", "ui_locales", "en", "pt_theme", "dark"), LoginLink.keycloak(p::get));
        assertEquals("?idp=google&theme=dark&lang=en", LoginLink.weiter(p::get));
    }

    @Test
    void ungueltigeWerteFallenStillWeg() {
        Map<String, String> p = Map.of("idp", "<script>", "lang", "xx", "theme", "rot", "modus", "alles");
        assertTrue(LoginLink.keycloak(p::get).isEmpty());
        assertEquals("", LoginLink.weiter(p::get));
        assertNull(LoginLink.modus("alles"));
        assertNull(LoginLink.idp("Google"));
    }

    @Test
    void linkMitAuswahl() {
        assertEquals("https://app.plaintext.ch/login.html?modus=oidc&idp=github&theme=hell&lang=fr",
                LoginLink.link("https://app.plaintext.ch", "oidc", "github", "light", "fr"));
        assertEquals("https://x.ch/login.html", LoginLink.link("https://x.ch", "", "", "", ""));
    }
}
