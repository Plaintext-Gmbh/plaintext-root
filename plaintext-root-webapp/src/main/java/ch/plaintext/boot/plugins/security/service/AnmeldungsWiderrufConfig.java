/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.service;

import ch.plaintext.sessions.service.AnmeldungsWiderruf;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Lets the session list of plaintext-admin-sessions use {@link AnmeldedatenWiderruf} (Karte 3050). */
@Configuration
public class AnmeldungsWiderrufConfig {

    @Bean
    AnmeldungsWiderruf anmeldungsWiderruf(AnmeldedatenWiderruf widerruf) {
        return widerruf::widerrufe;
    }
}
