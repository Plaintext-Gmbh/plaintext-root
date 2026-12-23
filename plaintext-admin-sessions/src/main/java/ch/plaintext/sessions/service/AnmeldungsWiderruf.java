/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.service;

/**
 * Ends all logins of an account, including the remember-me tokens (Karte 3050).
 *
 * <p>Implemented by plaintext-root-webapp with {@code AnmeldedatenWiderruf}. The interface exists
 * because the webapp depends on this module and not the other way round.</p>
 */
@FunctionalInterface
public interface AnmeldungsWiderruf {

    /** Deletes the remember-me tokens and ends every session of {@code username} except the caller's. */
    void widerrufe(String username);
}
