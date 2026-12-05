/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.boot.plugins.security.PlaintextLoginEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Karte 2571: jede Anmeldung setzt die Inaktivitäts-Frist ihres Kundenmandanten zurück. */
@OhneAltesModul
@Component
public class AnmeldungMerker {

    private final LoeschungSpeicher speicher;
    private final LoeschungDienst dienst;

    public AnmeldungMerker(LoeschungSpeicher speicher, LoeschungDienst dienst) {
        this.speicher = speicher;
        this.dienst = dienst;
    }

    @EventListener
    public void angemeldet(PlaintextLoginEvent e) {
        if (dienst.istKunde(e.getMandat())) {
            speicher.anmeldung(e.getMandat(), Instant.now());
        }
    }
}
