/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import org.junit.jupiter.api.Test;

import java.time.Period;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 2588: Mailtexte je Sprache. */
class LoeschungTexteTest {

    @Test
    void jedeSpracheErsetztAllePlatzhalter() {
        LoeschungProperties p = new LoeschungProperties();
        p.setAnmeldungNimmtAnfrageZurueck(true);
        for (String s : LoeschungTexte.SPRACHEN) {
            var m = LoeschungTexte.platzhalter(s, p);
            m.put("link", "L");
            m.put("bis", "B");
            m.put("anmelden", LoeschungTexte.anmelden(s, p));
            LoeschungTexte.Vorlage v = LoeschungTexte.anfrage(s);
            assertThat(LoeschungTexte.ersetze(v.betreff() + v.text(), m)).as(s).doesNotContain("{").contains("/login.html");
            assertThat(LoeschungTexte.ersetze(LoeschungTexte.offboarding(s), m)).as(s).doesNotContain("{");
            LoeschungTexte.Seite x = LoeschungTexte.seite(s);
            assertThat(LoeschungTexte.ersetze(x.frage() + x.bleibt() + x.verlaengertBleibt(), m)).as(s).doesNotContain("{");
        }
    }

    /** Karte 2983: fr las «Prolongez-le alors de un mois de plus». */
    @Test
    void franzoesischOhneDeUn() {
        LoeschungProperties p = new LoeschungProperties();
        p.setFrist(Period.ofMonths(1));
        var m = LoeschungTexte.platzhalter("fr", p);
        m.put("link", "L");
        m.put("bis", "B");
        m.put("anmelden", "");
        String text = LoeschungTexte.ersetze(LoeschungTexte.anfrage("fr").text(), m);
        assertThat(text).contains("en un clic pour un mois de plus :").doesNotContain(" de un ");
    }

    @Test
    void fristenInWorten() {
        assertThat(LoeschungTexte.dauer("en", Period.ofMonths(1), true)).isEqualTo("one month");
        assertThat(LoeschungTexte.weitere("fr", Period.ofMonths(3))).isEqualTo("3 mois de plus");
        assertThat(LoeschungTexte.weitere("it", Period.ofMonths(1))).isEqualTo("un altro mese");
        assertThat(LoeschungTexte.weitere("en", Period.ofMonths(1))).isEqualTo("another month");
        assertThat(LoeschungTexte.weitere("en", Period.ofMonths(3))).isEqualTo("another 3 months");
        assertThat(LoeschungTexte.dauer("it", Period.ofDays(45), false)).isEqualTo("45 giorni");
        assertThat(LoeschungTexte.dauer("de", Period.ofMonths(3), true)).isEqualTo("drei Monaten");
    }

    @Test
    void unbekannteSpracheIstDeutsch() {
        LoeschungProperties p = new LoeschungProperties();
        p.getSprachen().put("rm", new LoeschungProperties.Texte());
        assertThat(LoeschungTexte.sprache("rm", p)).isEqualTo("de");
        assertThat(LoeschungTexte.sprache(null, p)).isEqualTo("de");
        assertThat(LoeschungTexte.sprache(" EN ", p)).isEqualTo("de");
        p.getSprachen().put("en", new LoeschungProperties.Texte());
        assertThat(LoeschungTexte.sprache(" EN ", p)).isEqualTo("en");
    }
}
