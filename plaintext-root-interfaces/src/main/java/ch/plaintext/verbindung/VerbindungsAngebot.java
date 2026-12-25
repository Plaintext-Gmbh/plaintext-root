/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.modules.ModulApi;

import java.util.Objects;

/**
 * Something a {@link VerbindungsQuelle} can publish, for example one project (card 3197).
 *
 * @param ref        stable reference inside the source
 * @param name       display name
 * @param hoechstens widest level this offer allows; {@code PERSOENLICH} for data that must never leave the person
 * @param gehoertZu  {@link #ref()} of the offer this one is a part of, for example the board of a column; {@code null} if
 *                   it stands on its own. The page lists parts only after the whole has been chosen
 */
@ModulApi(art = ModulApi.Art.DTO)
public record VerbindungsAngebot(String ref, String name, FreigabeScope hoechstens, String gehoertZu) {

    public VerbindungsAngebot {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(hoechstens, "hoechstens");
    }

    /** An offer that stands on its own. */
    public VerbindungsAngebot(String ref, String name, FreigabeScope hoechstens) {
        this(ref, name, hoechstens, null);
    }
}
