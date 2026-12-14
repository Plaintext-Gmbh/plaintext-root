/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.huelle;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 2899: plaintext-modul-kontakte nimmt freemarker provided (Huellen-Regel), ez-vcard laedt es schon beim
 * Parsen einer vCard (CardDAV-PUT). Fehlt es in der Huelle, wirft der PUT auf PROD NoClassDefFoundError.
 */
class HuelleLiefertFreemarkerTest {

    @Test
    void freemarkerLiegtAmKlassenpfadDerHuelle() throws Exception {
        Class<?> c = Class.forName("freemarker.template.TemplateException");
        assertThat(c.getProtectionDomain().getCodeSource().getLocation().toString()).contains("freemarker");
    }
}
