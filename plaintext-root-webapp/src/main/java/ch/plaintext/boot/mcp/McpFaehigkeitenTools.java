/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Karte 2697: entry to the capabilities (tool groups) that the connection URL can choose. */
public class McpFaehigkeitenTools {

    private final ObjectProvider<McpWerkzeugKatalog> katalog;

    public McpFaehigkeitenTools(ObjectProvider<McpWerkzeugKatalog> katalog) {
        this.katalog = katalog;
    }

    @PreAuthorize("hasAuthority('SCOPE_READ')")
    @McpTool(name = McpWerkzeugKatalog.EINSTIEG, description = "Listet die Fähigkeiten (Werkzeug-Gruppen, je Modul) dieser "
            + "Anwendung mit den Werkzeugen, die dieses Konto nutzen darf. Wer nur einige braucht, hängt sie an die "
            + "Verbindungs-URL: /mcp?" + McpWerkzeugKatalog.PARAMETER + "=kalender,mail (ganzer Name oder dessen Ende); dann "
            + "zeigt die Verbindung nur deren Werkzeuge. Ohne Parameter sind alle sichtbar. Ändert nichts.")
    public String listFaehigkeiten() {
        JsonMapper json = JsonMapper.builder().build();
        ArrayNode a = json.createArrayNode();
        katalog.getObject().faehigkeiten().forEach((gruppe, werkzeuge) -> {
            ObjectNode o = a.addObject().put("faehigkeit", gruppe).put("anzahl", werkzeuge.size());
            werkzeuge.forEach(o.putArray("werkzeuge")::add);
        });
        return a.toPrettyString();
    }
}
