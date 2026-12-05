/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.PlaintextCron;
import ch.plaintext.bus.ExecutionScope;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Karte 2571: täglich anfragen, zurücknehmen oder offboarden. Prototype, wie plaintext-admin-cron es verlangt (Karte 2354). */
@OhneAltesModul
@Component
@Scope("prototype")
public class LoeschungCron implements PlaintextCron {

    private final LoeschungDienst dienst;

    public LoeschungCron(LoeschungDienst dienst) {
        this.dienst = dienst;
    }

    @Override
    public ExecutionScope getScope() {
        return ExecutionScope.APPLICATION;
    }

    @Override
    public String getDisplayName() {
        return "Löschung: Gratis-Konten anfragen und offboarden";
    }

    @Override
    public String getDefaultCronExpression() {
        return "15 4 * * *";
    }

    @Override
    public void run(String mandant) {
        dienst.lauf(Instant.now());
    }
}
