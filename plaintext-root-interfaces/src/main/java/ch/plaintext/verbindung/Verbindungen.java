/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.modules.ModulApi;

import java.util.List;

/**
 * Access of a {@link VerbindungsZiel} to the elements subscribed into it (cards 3197, 3195). Implemented by
 * {@code plaintext-modul-freigabe}; inject it as {@code ObjectProvider<Verbindungen>}, without that module there are no
 * connections and the target runs as before.
 *
 * <p>Access is checked on every call. A connection that is paused or deleted, or whose publisher or subscriber no
 * longer belongs to the tenant, delivers nothing. The answer does not tell these cases apart from an unknown one, so
 * nothing about other tenants leaks. Managing connections (page and MCP) is not part of this contract.</p>
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.NEU)
public interface Verbindungen {

    /**
     * Active subscriptions into one object of a target. One that is missing here is not active for this reader: paused,
     * deleted, or a person lost the membership or the role. Hide its elements, but delete nothing you store about them;
     * it can come back.
     *
     * @param zielTyp {@link VerbindungsZiel#typ()}
     * @param zielRef {@link VerbindungsZiel.Zielobjekt#ref()}
     * @param mandat  tenant of the object
     * @param leser   login name of the reader, {@code null} if unknown; personal subscriptions are left out unless they
     *                belong to the reader
     * @return never {@code null}
     */
    List<Abo> abos(String zielTyp, String zielRef, String mandat, String leser);

    /**
     * Current elements of a subscription, read live from the source. An element that is missing is deleted in the source
     * only if {@link #abos} still lists the subscription afterwards.
     *
     * @param aboId  {@link Abo#id()}
     * @param mandat tenant of the object the elements appear in
     * @param leser  as in {@link #abos}
     * @return never {@code null}; empty if the subscription is unknown, not active or not visible to the reader
     * @throws IllegalStateException if the source is failing; keep what is shown, the elements are not gone
     */
    List<VerbundenesElement> elemente(long aboId, String mandat, String leser);

    /**
     * May this person change elements of the subscription? For the display; {@link #aendere} checks again.
     *
     * @param aboId  {@link Abo#id()}
     * @param mandat tenant of the object the elements appear in
     * @param person login name of the person who writes
     */
    default boolean aenderbar(long aboId, String mandat, String person) {
        return false;
    }

    /**
     * Changes an element in its source. All access is checked here on every call, a target only checks write access to its
     * own object. Allowed only within one tenant and if the publisher has opened the offer for changes.
     *
     * @param aboId           {@link Abo#id()}
     * @param elementRef      {@link VerbundenesElement#ref()}
     * @param aenderung       the new values
     * @param erwarteterStand {@link VerbundenesElement#stand()} the person has seen
     * @param mandat          tenant of the object the elements appear in
     * @param person          login name of the person who writes
     * @throws AenderungAbgelehnt if it is not allowed or the element has changed meanwhile; nothing has changed then
     */
    default void aendere(long aboId, String elementRef, ElementAenderung aenderung, String erwarteterStand,
                         String mandat, String person) {
        throw new AenderungAbgelehnt("read-only");
    }

    /**
     * Do new entries in this object of a target go to a source? For the display; {@link #anlegen} checks again.
     *
     * @param zielTyp {@link VerbindungsZiel#typ()}
     * @param zielRef {@link VerbindungsZiel.Zielobjekt#ref()}
     * @param mandat  tenant of the object
     * @param person  login name of the person who writes
     */
    default boolean anlegbar(String zielTyp, String zielRef, String mandat, String person) {
        return false;
    }

    /**
     * Creates an element in the one source whose offer is open for new elements in this object (card 3196). Access is
     * checked as for {@link #aendere}. If several subscriptions are possible nothing is created, the target must not guess.
     * A refusal is also reported to the person inside the application, a device often shows none.
     *
     * @param zielTyp    {@link VerbindungsZiel#typ()}
     * @param zielRef    {@link VerbindungsZiel.Zielobjekt#ref()}
     * @param neu        title and dates of the new element
     * @param schluessel identifies the entry at the target, see {@link VerbindungsQuelle#anlegen}
     * @param mandat     tenant of the object
     * @param person     login name of the person who writes
     * @throws AenderungAbgelehnt if it is not allowed, not unique or not possible; nothing has been created then
     */
    default void anlegen(String zielTyp, String zielRef, ElementAenderung neu, String schluessel, String mandat,
                         String person) {
        throw new AenderungAbgelehnt("read-only");
    }

    /**
     * A subscription as the target sees it.
     *
     * @param id        id of the connection
     * @param quelleTyp {@link VerbindungsQuelle#typ()}
     * @param name      display name of the offer
     * @param stufe     level of the subscription
     */
    record Abo(long id, String quelleTyp, String name, FreigabeScope stufe) {
    }
}
