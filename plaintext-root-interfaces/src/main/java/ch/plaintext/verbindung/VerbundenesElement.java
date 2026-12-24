/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.modules.ModulApi;

import java.time.Instant;
import java.util.Objects;

/**
 * One element of a {@link VerbindungsQuelle} as its subscribers see it (card 3197). Title, start, end and done mean the
 * same everywhere; everything else lives only in the source.
 *
 * @param ref          stable reference inside the source, the same on every read
 * @param titel        title
 * @param start        start, {@code null} without a date
 * @param ende         end, {@code null} if there is none
 * @param ganztags     whole days: start and end are midnight in Europe/Zurich, the end is the day after the last one
 * @param erledigt     done
 * @param beschreibung short text for the subscriber, may be {@code null}; no secrets
 * @param link         relative address of the element in its own module, may be {@code null}
 * @param stand        opaque version that changes with every change, so that a later change can name what it is based on
 */
@ModulApi(art = ModulApi.Art.DTO)
public record VerbundenesElement(String ref, String titel, Instant start, Instant ende, boolean ganztags,
                                 boolean erledigt, String beschreibung, String link, String stand) {

    public VerbundenesElement {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(titel, "titel");
    }
}
