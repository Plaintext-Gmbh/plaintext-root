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
     * Karte 2890: prefix of the authority that names the presented API/OAuth token ({@code McpBearerTokenFilter}),
     * e.g. {@code PROPERTY_MCP_TOKEN_KI-Verbindung 3f9a…}. Only on bearer calls, exactly once, never from the user
     * roles. The release may narrow per token with it.
     */
    String TOKEN_KENNUNG = "PROPERTY_MCP_TOKEN_";

    /**
     * May the caller of the current SecurityContext (role from OIDC/token, tenant) use the MCP tools of this group?
     *
     * @param gruppe tool group as {@link McpWerkzeugVerzeichnis} names it, e.g. {@code modul-kalender}
     */
    boolean erlaubt(String gruppe);
}
