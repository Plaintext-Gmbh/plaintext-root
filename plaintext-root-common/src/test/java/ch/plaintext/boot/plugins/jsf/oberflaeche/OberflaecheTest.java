/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Karte 2971: Instanz-Stylesheets tragen die Startmarke, sonst hält der Browser sieben Tage alte Modul-CSS. */
class OberflaecheTest {

    @Test
    void stylesheetsTragenDieStartmarke() {
        Oberflaeche o = new Oberflaeche();
        o.getStylesheets().addAll(java.util.Arrays.asList("/jakarta.faces.resource/stil/presenter.css.xhtml",
                "/a.css?ln=x", "/b.css?v=1", "/c.css?rev=7", " ", null));
        assertEquals(List.of("/jakarta.faces.resource/stil/presenter.css.xhtml?rev=" + Oberflaeche.STAND,
                "/a.css?ln=x&rev=" + Oberflaeche.STAND, "/b.css?v=1", "/c.css?rev=7"), o.getStylesheetAdressen());
    }
}
