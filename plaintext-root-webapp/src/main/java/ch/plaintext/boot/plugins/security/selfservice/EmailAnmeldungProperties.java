/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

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
}
