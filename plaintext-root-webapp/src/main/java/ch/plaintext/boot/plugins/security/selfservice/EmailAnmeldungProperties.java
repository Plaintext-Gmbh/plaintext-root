/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/** Karte 3156: sign-in by e-mail code. Switched on with {@code plaintext.login.art=email-code}. */
@Component
@ConfigurationProperties(prefix = "plaintext.email-anmeldung")
@Data
public class EmailAnmeldungProperties {

    static final String SCHALTER = "plaintext.login.art";
    static final String AN = "email-code";

    /** Validity of code and link. */
    private Duration gueltig = Duration.ofMinutes(10);

    /** Tries per code. */
    private int maxVersuche = 5;

    /** Mails per address within {@link #fenster}, for known and unknown addresses alike. */
    private int maxMails = 5;

    private Duration fenster = Duration.ofMinutes(15);

    /** Mails per address in 24 hours: with {@link #maxVersuche} the bound for guessing one address over a long time. */
    private int maxMailsProTag = 20;

    /** Colour of the button in the mail (mail programs know no CSS variables). */
    private String mailFarbe = "#2E7D32";

    /**
     * Providers shown as «Weiter mit …», as aliases of the identity providers in Keycloak ({@code google,microsoft}). Each one is
     * switched on by naming it; needs an active OIDC configuration. Empty = none.
     */
    private List<String> anbieter = List.of();

    /**
     * Karte 3453: an inconspicuous link «Admin» at the bottom of the own pages ({@code plaintext.login.art=email-code}) to the
     * usual login card; «Mit Passwort anmelden» goes from the first page. Convenience only, every way keeps its switch.
     */
    private boolean adminLink;

    /** How long the browser remembers the address (only the address, only for the pages under {@code /anmelden}). */
    private Duration adresseMerken = Duration.ofDays(180);
}
