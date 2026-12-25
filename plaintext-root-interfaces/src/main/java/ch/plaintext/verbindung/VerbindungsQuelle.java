/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.modules.ModulApi;

import java.util.List;
import java.util.Set;

/**
 * A module that publishes its elements so that other modules can subscribe to them (card 3197). The module registers one
 * Spring bean and knows none of its subscribers; see {@code docs/CONNECTIONS.md}.
 *
 * <p>Elements stay in the source and are read live. {@link #elemente} also runs without a signed-in user (calendar
 * feeds): use the tenant and person of the {@link VerbindungsKontext}, never {@code PlaintextSecurity}.</p>
 */
@ModulApi(art = ModulApi.Art.ERWEITERUNG, stabilitaet = ModulApi.Stabilitaet.NEU)
public interface VerbindungsQuelle {

    /** Stable key, {@code [a-z0-9-]}, e.g. {@code projekt}; stored with every connection. */
    String typ();

    /** Display name on the page of the connections. */
    default String bezeichnung() {
        return typ();
    }

    /**
     * Roles of which the publishing person needs at least one, e.g. the role of the module. The connection checks them
     * when publishing and on every read, also without a signed-in user; without the role it delivers nothing. ROOT always
     * passes.
     *
     * @return empty if no role is needed
     */
    default Set<String> rollen() {
        return Set.of();
    }

    /**
     * What this person may publish in this tenant, for example the projects.
     *
     * @return never {@code null}
     */
    List<VerbindungsAngebot> angebote(String mandat, String person);

    /**
     * Current state of a published offer, complete: an element that is missing here disappears at the subscriber.
     *
     * @param ref     {@link VerbindungsAngebot#ref()}
     * @param kontext who published and who reads
     * @return never {@code null}; empty if the offer does not exist in the publisher's tenant or the publisher may no
     *         longer see it
     * @throws RuntimeException if the source cannot answer; never return an empty list then, it means «deleted»
     */
    List<VerbundenesElement> elemente(String ref, VerbindungsKontext kontext);
}
