/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 2578: die Verlängern-Seite trägt Stil, Modus und Fusslinks der Instanz wie die übrigen öffentlichen Seiten. */
class LoeschungControllerTest {

    private final LoeschungDienst dienst = mock(LoeschungDienst.class);

    LoeschungControllerTest() {
        when(dienst.einstellungen()).thenReturn(new LoeschungProperties());
    }

    @Test
    void seiteMitStilModusUndFusslinksDerInstanz() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("plaintext.oberflaeche.stylesheets[0]", "/css/instanz.css")
                .withProperty("plaintext.oberflaeche.links[0].text", "Datenschutz")
                .withProperty("plaintext.oberflaeche.links[0].url", "/datenschutz")
                .withProperty("plaintext.oberflaeche.links[1].text", "Impressum")
                .withProperty("plaintext.oberflaeche.links[1].url", "https://plaintext.ch/impressum/")
                .withProperty("plaintext.oberflaeche.standard-modus", "dark");
        String html = new LoeschungController(dienst, env).frage("<t>", null).getBody();

        assertThat(html).contains("<html lang=\"de\" class=\"pt-dunkel\">", "href=\"/css/instanz.css?rev=",
                "<a href=\"/datenschutz\">Datenschutz</a> &middot; <a href=\"https://plaintext.ch/impressum/\">Impressum</a>",
                "value=\"&lt;t&gt;\"").doesNotContain("presenter.css");
    }

    @Test
    void ohneKonfigurationWieBisher() {
        String html = new LoeschungController(dienst, new MockEnvironment()).frage("t", null).getBody();
        assertThat(html).contains("<html lang=\"de\">", "presenter.css").doesNotContain("<a href=");
    }

    /** Karte 2588: Sprache aus dem Link; ohne Texte der Instanz für sie deutsch. */
    @Test
    void spracheAusDemLink() {
        LoeschungProperties p = new LoeschungProperties();
        p.getSprachen().put("it", new LoeschungProperties.Texte());
        when(dienst.einstellungen()).thenReturn(p);
        String it = new LoeschungController(dienst, new MockEnvironment()).frage("t", "it").getBody();
        assertThat(it).contains("<html lang=\"it\">", "Prolungare il Suo Gratis-Konto?", "name=\"l\" value=\"it\"");
        String fr = new LoeschungController(dienst, new MockEnvironment()).frage("t", "fr").getBody();
        assertThat(fr).contains("<html lang=\"de\">", "Gratis-Konto verlängern?");
    }
}
