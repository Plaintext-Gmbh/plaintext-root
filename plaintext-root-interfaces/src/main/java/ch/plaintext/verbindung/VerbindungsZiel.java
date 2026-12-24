/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.modules.ModulApi;

import java.util.List;
import java.util.Objects;

/**
 * A module in which subscribed elements can appear, for example the calendar (card 3197). It names the objects a
 * subscription can go into and reads the elements through {@link Verbindungen}, without knowing the source.
 */
@ModulApi(art = ModulApi.Art.ERWEITERUNG, stabilitaet = ModulApi.Stabilitaet.NEU)
public interface VerbindungsZiel {

    /** Stable key, {@code [a-z0-9-]}, e.g. {@code kalender}; stored with every connection. */
    String typ();

    /** Display name on the page of the connections. */
    default String bezeichnung() {
        return typ();
    }

    /**
     * Objects this person may change in this tenant.
     *
     * @return never {@code null}
     */
    List<Zielobjekt> zielobjekte(String mandat, String person);

    /**
     * An object in which subscribed elements can appear.
     *
     * @param ref     stable reference inside the target
     * @param name    display name
     * @param geteilt whether anyone besides the person can read it; personal elements do not go in there
     */
    record Zielobjekt(String ref, String name, boolean geteilt) {

        public Zielobjekt {
            Objects.requireNonNull(ref, "ref");
        }
    }
}
