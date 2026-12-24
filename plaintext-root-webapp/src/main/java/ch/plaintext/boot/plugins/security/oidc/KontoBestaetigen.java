/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.oidc;

import lombok.Getter;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

import java.time.Duration;
import java.time.Instant;

/**
 * Karte 3156: the provider vouches for the address, but there is an account with it already. Whoever signs in has to prove the
 * mailbox to this application, in the same browser, before the two are linked. The failed sign-in leaves this exception in the
 * session ({@code WebAttributes.AUTHENTICATION_EXCEPTION}), which is what binds it to the browser.
 */
@Getter
public class KontoBestaetigen extends OAuth2AuthenticationException {

    private static final Duration GUELTIG = Duration.ofMinutes(20);

    private final String benutzername;
    private final String oidcSubject;
    private final Instant seit = Instant.now();

    KontoBestaetigen(String benutzername, String oidcSubject) {
        super(new OAuth2Error("konto_bestaetigen"), "Bestehendes Konto: zuerst mit einem Code per E-Mail bestätigen");
        this.benutzername = benutzername;
        this.oidcSubject = oidcSubject;
    }

    /** Limited, so that nobody who uses the same browser later completes the link of somebody else. */
    public boolean gilt() {
        return seit.plus(GUELTIG).isAfter(Instant.now());
    }
}
