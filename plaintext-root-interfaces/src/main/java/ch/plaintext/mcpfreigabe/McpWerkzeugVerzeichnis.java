/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.mcpfreigabe;

import ch.plaintext.modules.ModulApi;

import java.util.List;
import java.util.Map;

/**
 * Karte 2876: every MCP tool of the instance by group (the jar it comes from, without {@code plaintext-} and version),
 * regardless of the caller's rights. Read by the module view to show and switch the MCP release per module.
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.STABIL)
public interface McpWerkzeugVerzeichnis {

    /** Group → sorted tool names. */
    Map<String, List<String>> werkzeugeJeGruppe();
}
