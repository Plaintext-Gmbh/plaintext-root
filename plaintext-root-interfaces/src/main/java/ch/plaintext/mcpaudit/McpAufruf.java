/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.mcpaudit;

import ch.plaintext.modules.ModulApi;

/**
 * Karte 2987: one MCP tool call, published by root as a Spring application event after the call (in
 * {@code McpWerkzeugKatalog}, the one place every call passes). A module may log or count it
 * ({@code plaintext-modul-mcp-audit}); without a listener nothing happens.
 *
 * <p>Metadata only: neither arguments nor results are part of it, on purpose. Not {@code Art.EREIGNIS}: Flow would
 * offer it as a process trigger, and a process that calls a tool would trigger itself.
 *
 * @param benutzer   name of the caller, {@code null} without a caller
 * @param benutzerId user id of the token owner, or {@code null}
 * @param mandat     tenant of the token, or {@code null}
 * @param token      name of the presented token (never its value), or {@code null}
 * @param werkzeug   tool name
 * @param gruppe     tool group as {@code McpWerkzeugVerzeichnis} names it, e.g. {@code modul-kalender}
 * @param lesend     the tool only reads (only {@code SCOPE_READ})
 * @param ergebnis   outcome
 * @param ip         client IP, or {@code null}
 * @param pfad       request path, or {@code null}
 * @param millis     duration
 */
@ModulApi(art = ModulApi.Art.DTO, seit = "3.173.0")
public record McpAufruf(String benutzer, String benutzerId, String mandat, String token, String werkzeug, String gruppe,
                        boolean lesend, Ergebnis ergebnis, String ip, String pfad, long millis) {

    /** Outcome of a call. */
    public enum Ergebnis {
        /** The tool answered. */
        OK,
        /** The tool failed. */
        FEHLER,
        /** The caller may not use the tool (right, page, release, chosen capabilities). */
        ABGEWIESEN
    }
}
