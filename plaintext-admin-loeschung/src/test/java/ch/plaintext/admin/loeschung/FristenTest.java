/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 2571: die drei Auslöser (Entscheid Daniel 28.11.2026). */
class FristenTest {

    private static final Instant REG = Instant.parse("2026-01-10T10:00:00Z");
    private final LoeschungProperties p = new LoeschungProperties();

    private static Instant tag(String s) {
        return Instant.parse(s + "T12:00:00Z");
    }

    @Test
    void gratisOhneBezahlungDreiMonateNachErfassung() {
        Fristen.Stand s = new Fristen.Stand(REG, tag("2026-04-01"), null, null, null);
        assertThat(Fristen.faellig(s, p, tag("2026-04-09"))).isEmpty();
        assertThat(Fristen.faellig(s, p, tag("2026-04-10"))).get()
                .extracting(Fristen.Faellig::ausloeser).isEqualTo(Fristen.Ausloeser.GRATIS);
    }

    @Test
    void inaktivitaetSetztDieAnmeldungZurueckWennGratisAusIst() {
        p.setGratisOhneBezahlung(false);
        Fristen.Stand s = new Fristen.Stand(REG, tag("2026-03-01"), null, null, null);
        assertThat(Fristen.faellig(s, p, tag("2026-05-31"))).isEmpty();
        assertThat(Fristen.faellig(s, p, tag("2026-06-01"))).get()
                .extracting(Fristen.Faellig::ausloeser).isEqualTo(Fristen.Ausloeser.INAKTIVITAET);
    }

    @Test
    void bezahltWirdNieAngefragtAusserNachKuendigung() {
        Instant bezahlt = tag("2027-01-10");
        assertThat(Fristen.naechster(new Fristen.Stand(REG, null, null, null, bezahlt), p, tag("2026-12-01"))).isEmpty();
        assertThat(Fristen.faellig(new Fristen.Stand(REG, null, tag("2026-06-01"), null, bezahlt), p, tag("2026-09-01")))
                .get().extracting(Fristen.Faellig::ausloeser).isEqualTo(Fristen.Ausloeser.KUENDIGUNG);
    }

    @Test
    void nachAblaufDesAbosDreiMonateNachDemLetztenBezahltenTag() {
        Fristen.Stand s = new Fristen.Stand(REG, tag("2026-02-01"), null, null, tag("2026-05-01"));
        assertThat(Fristen.faellig(s, p, tag("2026-07-31"))).isEmpty();
        assertThat(Fristen.faellig(s, p, tag("2026-08-01"))).isPresent();
    }

    @Test
    void verlaengernSchiebtUmDreiMonate() {
        Fristen.Stand s = new Fristen.Stand(REG, null, null, tag("2026-04-12"), null);
        assertThat(Fristen.faellig(s, p, tag("2026-07-11"))).isEmpty();
        assertThat(Fristen.faellig(s, p, tag("2026-07-12"))).isPresent();
    }

    @Test
    void abgeschalteteAusloeserGreifenNicht() {
        p.setGratisOhneBezahlung(false);
        p.setInaktivitaet(false);
        p.setKuendigung(false);
        assertThat(Fristen.naechster(new Fristen.Stand(REG, null, REG, null, null), p, tag("2030-01-01"))).isEmpty();
    }
}
