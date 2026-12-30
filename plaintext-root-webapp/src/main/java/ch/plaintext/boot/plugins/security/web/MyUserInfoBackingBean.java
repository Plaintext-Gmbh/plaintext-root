/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** The way back from {@code access-denied.xhtml}. The profile itself is {@link MeinProfilSeite} (Karte 3403). */
@Component
@RequiredArgsConstructor
public class MyUserInfoBackingBean {

    private final PlaintextSecurity plaintextSecurity;

    public String navigateToStartpage() {
        return plaintextSecurity.getStartpageOrDefault();
    }
}
