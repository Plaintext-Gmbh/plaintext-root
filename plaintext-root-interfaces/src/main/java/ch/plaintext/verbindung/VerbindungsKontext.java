/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.modules.ModulApi;

import java.util.Objects;

/**
 * On whose behalf a {@link VerbindungsQuelle} is read (card 3197). Whether the reader may see the offer at all has
 * been checked before; the source looks its data up in {@link #mandat()} and may narrow the result by reader.
 *
 * @param mandat      tenant of the publisher
 * @param person      login name of the publisher
 * @param leserMandat tenant of the subscriber
 * @param leserPerson login name of the subscriber, {@code null} when the whole tenant subscribed; for a change
 *                    always the person who writes
 */
@ModulApi(art = ModulApi.Art.DTO)
public record VerbindungsKontext(String mandat, String person, String leserMandat, String leserPerson) {

    public VerbindungsKontext {
        Objects.requireNonNull(mandat, "mandat");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(leserMandat, "leserMandat");
    }
}
