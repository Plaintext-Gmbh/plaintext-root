/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.modules.ModulApi;

/**
 * Bus event: elements of an offer have changed (published by its {@link VerbindungsQuelle}), or a connection to it was
 * paused, resumed or deleted (published by the implementation of {@link Verbindungen}; card 3197). It is a hint to read
 * again and does not say which; a lost event costs nothing because every read is current. Publish it with
 * {@link ch.plaintext.freigabe.FreigabeScope#zustellung()} of the level, never wider.
 *
 * @param quelleTyp {@link VerbindungsQuelle#typ()}
 * @param ref       {@link VerbindungsAngebot#ref()}
 */
@ModulApi(art = ModulApi.Art.EREIGNIS)
public record VerbindungGeaendert(String quelleTyp, String ref) {
}
