/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.freigabe;

import ch.plaintext.modules.ModulApi;

import java.time.LocalDate;
import java.util.List;

/**
 * Creates and revokes share links from a module's own code (card 1498), e.g. when a page is made public or an
 * event gets a helper link whose expiry the module sets itself. Implemented by {@code plaintext-root-freigabe};
 * inject it as {@code ObjectProvider<FreigabeLinks>} (the implementation in turn looks up the module's
 * {@link FreigabeQuelle}). The same rules apply as in the UI and over MCP: only in the signed-in user's tenant and
 * only when {@link FreigabeQuelle#darfFreigeben} allows it; the token is stored as a hash only.
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.NEU)
public interface FreigabeLinks {

    /**
     * @param teil        {@code null} or blank = the whole object
     * @param recht       {@code null} = {@link FreigabeRecht#LESEN}
     * @param gueltigTage {@code null} = root default (90), {@code 0} = unlimited, at most 3650
     * @return the address; it is shown only this once
     * @throws java.util.NoSuchElementException if the type is unknown or the user may not share the object
     * @throws IllegalArgumentException         for {@code rw} without a writing module, or values out of range
     */
    String erzeugeAdresse(String typ, Long objektId, String teil, FreigabeRecht recht, Integer gueltigTage, String zweck);

    /**
     * Like {@link #erzeugeAdresse}, but valid up to and including a fixed day (e.g. end of an event + 1 day).
     *
     * @param gueltigBis required, from today up to 3650 days ahead; a day in the past is rejected, never unlimited
     */
    String erzeugeAdresseBis(String typ, Long objektId, String teil, FreigabeRecht recht, LocalDate gueltigBis, String zweck);

    /**
     * Revokes every link on the object that the user may manage; they answer 404 at once.
     *
     * @return number of revoked links
     */
    int widerrufeAlle(String typ, Long objektId);

    /**
     * The links on one object, newest first, expired ones included; never the token or the address (only the hash is stored).
     * Not called {@code liste}: implementations up to freigabe 4.x have a method of that name and signature with
     * another element type, which would take the place of this default.
     *
     * @return empty for {@code null}, an unknown type and an object the user may not share
     * @throws UnsupportedOperationException if the installed implementation does not support it
     */
    default List<FreigabeLinkInfo> linksVon(String typ, Long objektId) {
        throw new UnsupportedOperationException("The installed freigabe module cannot list the links of an object");
    }

    /**
     * Revokes one link of an object; it answers 404 at once.
     *
     * @param linkId {@link FreigabeLinkInfo#id()}; a running number, therefore it only counts together with its object
     * @throws java.util.NoSuchElementException if the link is not in the user's tenant, belongs to another object or
     *                                          the user may not share the object; the cases look the same
     * @throws UnsupportedOperationException    if the installed implementation does not support it
     */
    default void widerrufe(String typ, Long objektId, Long linkId) {
        throw new UnsupportedOperationException("The installed freigabe module cannot revoke a single link");
    }
}
