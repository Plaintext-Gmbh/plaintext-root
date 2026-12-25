/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.modules.ModulApi;

import java.time.Instant;

/**
 * A change to a {@link VerbundenesElement} coming from a subscriber (card 3195). Only what means the same everywhere can
 * change; {@code null} leaves the value as it is, so a date can be moved but not removed. For a new element (card 3196) the
 * same four values, {@code null} = not given.
 *
 * @param titel    new title
 * @param start    new start; for whole days as in {@link VerbundenesElement}
 * @param ende     new end; for whole days the day after the last one
 * @param erledigt done or open again
 */
@ModulApi(art = ModulApi.Art.DTO)
public record ElementAenderung(String titel, Instant start, Instant ende, Boolean erledigt) {
}
