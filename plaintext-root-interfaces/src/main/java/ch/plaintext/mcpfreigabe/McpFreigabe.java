/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.mcpfreigabe;

import ch.plaintext.modules.ModulApi;

/**
 * Karte 2876: MCP release per module and role. root enforces it centrally (tools/list and every call, in
 * {@code McpWerkzeugKatalog}); the switches and their storage belong to the module management
 * ({@code plaintext-modul-modules}). Without an implementation root keeps the rules it had before (rights of the
 * caller only), so the shell works fully without the module.
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.STABIL)
public interface McpFreigabe {

    /**
     * May the caller of the current SecurityContext (role from OIDC/token, tenant) use the MCP tools of this group?
     *
     * @param gruppe tool group as {@link McpWerkzeugVerzeichnis} names it, e.g. {@code modul-kalender}
     */
    boolean erlaubt(String gruppe);
}
