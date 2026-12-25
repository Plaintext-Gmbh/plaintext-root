/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.modules.ModulApi;

import java.util.List;

/**
 * Read access of a {@link VerbindungsZiel} to the elements subscribed into it (card 3197). Implemented by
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
