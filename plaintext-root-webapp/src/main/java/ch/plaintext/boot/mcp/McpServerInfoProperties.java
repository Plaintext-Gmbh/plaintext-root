/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Karte 2583: what a client (Claude, the MCP registry) shows of this server. Empty values stay out of
 * {@code serverInfo}; name and version come from {@code spring.ai.mcp.server}.
 *
 * <pre>
 * plaintext.mcp.server-info:
 *   title: Plaintext Presenter
 *   description: Foliensätze lesen, anlegen und ändern
 *   website-url: https://folien.plaintext.ch
 *   icon-url: https://folien.plaintext.ch/favicon.png
 * </pre>
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "plaintext.mcp.server-info")
public class McpServerInfoProperties {

    private String title = "";
    private String description = "";
    private String websiteUrl = "";
    private String iconUrl = "";

    McpSchema.Implementation implementation(String name, String version) {
        List<McpSchema.Icon> icons = leer(iconUrl) ? null
                : List.of(new McpSchema.Icon(iconUrl, iconUrl.endsWith(".svg") ? "image/svg+xml" : "image/png", null, null));
        return new McpSchema.Implementation(name, wert(title), version, wert(description), icons, wert(websiteUrl));
    }

    private static boolean leer(String s) {
        return s == null || s.isBlank();
    }

    private static String wert(String s) {
        return leer(s) ? null : s;
    }
}
