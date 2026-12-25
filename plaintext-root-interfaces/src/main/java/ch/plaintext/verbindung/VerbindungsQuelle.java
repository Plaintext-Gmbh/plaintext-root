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

    /** Can elements be changed by subscribers at all? Without {@code true} every connection to this module is read-only. */
    default boolean aenderbar() {
        return false;
    }

    /**
     * Changes one element for a subscriber, completely or not at all. Tenant, person, write access and role have been
     * checked before. The source compares {@code erwarteterStand} with the current {@link VerbundenesElement#stand()} and
     * writes in the same transaction, and records the change with the person in its own history. Like {@link #elemente}
     * it runs without a signed-in user. There is no way to delete an element.
     *
     * @param ref             {@link VerbindungsAngebot#ref()}
     * @param elementRef      {@link VerbundenesElement#ref()}
     * @param aenderung       the new values
     * @param erwarteterStand the state the person has seen
     * @param kontext         who published; {@link VerbindungsKontext#leserPerson()} is the person who changes
     * @throws AenderungAbgelehnt if the element does not belong to the offer, is in another state or cannot take the change
     */
    default void aendere(String ref, String elementRef, ElementAenderung aenderung, String erwarteterStand,
                         VerbindungsKontext kontext) {
        throw new AenderungAbgelehnt("read-only");
    }

    /**
     * Where new elements of an offer may go, for example the columns of a board (card 3196). The publisher picks one when
     * opening the offer for new elements. Called again before every {@link #anlegen}: a place that is missing here is no
     * longer allowed.
     *
     * @param ref    {@link VerbindungsAngebot#ref()}
     * @param mandat tenant of the publisher
     * @return never {@code null}, the suggestion first; empty if the offer takes no new elements
     */
    default List<Ort> orteFuerNeue(String ref, String mandat) {
        return List.of();
    }

    /**
     * Creates an element for a subscriber, completely or not at all, so that it is part of the offer afterwards. Checked
     * before: everything as for {@link #aendere}, and that {@code ort} is one of {@link #orteFuerNeue}. The source records
     * the person and that the element came from a subscriber.
     *
     * @param ref        {@link VerbindungsAngebot#ref()}
     * @param ort        {@link Ort#ref()}
     * @param neu        title and dates of the new element
     * @param schluessel identifies the entry at the subscriber, at most 255 characters. Devices send an entry again if they
     *                   miss the answer: the same key in the same offer must not create a second element
     * @param kontext    as for {@link #aendere}
     * @return {@link VerbundenesElement#ref()} of the new element, or of the one created earlier with this key
     * @throws AenderungAbgelehnt if the element cannot be created like this
     */
    default String anlegen(String ref, String ort, ElementAenderung neu, String schluessel, VerbindungsKontext kontext) {
        throw new AenderungAbgelehnt("read-only");
    }

    /**
     * A place for new elements.
     *
     * @param ref  stable reference inside the source
     * @param name display name
     */
    record Ort(String ref, String name) {
    }
}
