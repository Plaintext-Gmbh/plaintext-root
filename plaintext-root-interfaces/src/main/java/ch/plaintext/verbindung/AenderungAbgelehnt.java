/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.modules.ModulApi;

/**
 * A change was refused and nothing has changed: not allowed, not possible for this element, or the element is no longer in
 * the expected state (card 3195). The message goes to the log and names no content, person or tenant.
 */
@ModulApi(art = ModulApi.Art.DTO)
public class AenderungAbgelehnt extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public AenderungAbgelehnt(String grund) {
        super(grund);
    }
}
