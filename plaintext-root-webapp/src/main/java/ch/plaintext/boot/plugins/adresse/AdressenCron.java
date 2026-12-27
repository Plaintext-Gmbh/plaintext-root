/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import ch.plaintext.PlaintextCron;
import ch.plaintext.bus.ExecutionScope;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/** Card 3280, prototype as plaintext-admin-cron requires (card 2354). */
@Component
@Scope("prototype")
@ConditionalOnProperty("plaintext.adressen.endung")
public class AdressenCron implements PlaintextCron {

    private final AdressenService adressen;

    public AdressenCron(AdressenService adressen) {
        this.adressen = adressen;
    }

    @Override
    public ExecutionScope getScope() {
        return ExecutionScope.APPLICATION;
    }

    @Override
    public String getDisplayName() {
        return "Adressen der Mandate prüfen";
    }

    @Override
    public String getDefaultCronExpression() {
        return "20 * * * *";
    }

    @Override
    public void run(String mandant) {
        adressen.allePruefen();
    }
}
