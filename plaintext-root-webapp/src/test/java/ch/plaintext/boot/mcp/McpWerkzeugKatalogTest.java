/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.web.SpringSecurityProvider;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 2583: hints derived from the scope barrier, tools/list filtered by the caller's rights. */
class McpWerkzeugKatalogTest {

    static class Werkzeuge {
        @McpTool(name = "list_dinge", description = "x")
        @PreAuthorize("hasAuthority('SCOPE_READ') and hasAnyRole('KUNDE','ADMIN')")
        public String liste() {
            return "";
        }

        @McpTool(name = "erstelle_ding", description = "x")
        @PreAuthorize("hasAuthority('SCOPE_WRITE') and hasAnyRole('KUNDE','ADMIN')")
        public String erstelle() {
            return "";
        }

        @McpTool(name = "delete_ding", description = "x")
        @PreAuthorize("hasAuthority('SCOPE_WRITE') and hasRole('ADMIN')")
        public String loesche() {
            return "";
        }

        @McpTool(name = "send_mail", description = "x", annotations = @McpTool.McpAnnotations(title = "Mail senden",
                destructiveHint = false))
        @PreAuthorize("hasAuthority('SCOPE_WRITE')")
        public String sende() {
            return "";
        }

        @McpTool(name = "rumpfpruefung", description = "x")
        public String rumpf() {
            return "";
        }

        @McpTool(name = "mit_argument", description = "x")
        @PreAuthorize("hasAuthority('SCOPE_READ') and #id > 3")
        public String arg(Long id) {
            return "";
        }
    }

    private final McpWerkzeugKatalog katalog =
            new McpWerkzeugKatalog(() -> List.of(new Werkzeuge()), new DefaultMethodSecurityExpressionHandler(), List::of);

    @AfterEach
    void aufraeumen() {
        SecurityContextHolder.clearContext();
    }

    private static McpSchema.Tool tool(String name) {
        return new McpSchema.Tool(name, name, "x", Map.of("type", "object"), null,
                new McpSchema.ToolAnnotations("", false, true, false, true, null), null, null);
    }

    @Test
    void fehlertextNurEinmal() {
        String sep = System.lineSeparator();
        McpSchema.CallToolResult doppelt = McpSchema.CallToolResult.builder().isError(true)
                .addTextContent("Short 40 gibt es nicht." + sep + "Short 40 gibt es nicht.").build();
        assertThat(((McpSchema.TextContent) McpWerkzeugKatalog.ohneDoppeltenText(doppelt).content().get(0)).text())
                .isEqualTo("Short 40 gibt es nicht.");
        assertThat(McpWerkzeugKatalog.ohneDoppeltenText(doppelt).isError()).isTrue();
        McpSchema.CallToolResult mitUrsache = McpSchema.CallToolResult.builder().isError(true)
                .addTextContent("Aufruf fehlgeschlagen" + sep + "Verbindung abgelehnt").build();
        assertThat(McpWerkzeugKatalog.ohneDoppeltenText(mitUrsache)).isSameAs(mitUrsache);
        McpSchema.CallToolResult ok = McpSchema.CallToolResult.builder().isError(false)
                .addTextContent("a" + sep + "a").build();
        assertThat(McpWerkzeugKatalog.ohneDoppeltenText(ok)).isSameAs(ok);
    }

    @Test
    void lesendesWerkzeugIstReadOnly() {
        McpSchema.Tool t = katalog.mitHinweisen(tool("list_dinge"));
        assertThat(t.title()).isEqualTo("List dinge");
        assertThat(t.annotations().title()).isEqualTo("List dinge");
        assertThat(t.annotations().readOnlyHint()).isTrue();
        assertThat(t.annotations().destructiveHint()).isFalse();
        assertThat(t.annotations().openWorldHint()).isFalse();
        assertThat(t.inputSchema()).isEqualTo(Map.of("type", "object"));
    }

    @Test
    void jedesSchreibendeWerkzeugIstDestruktiv() {
        assertThat(katalog.mitHinweisen(tool("erstelle_ding")).annotations().readOnlyHint()).isFalse();
        assertThat(katalog.mitHinweisen(tool("erstelle_ding")).annotations().destructiveHint()).isTrue();
        assertThat(katalog.mitHinweisen(tool("delete_ding")).annotations().destructiveHint()).isTrue();
    }

    @Test
    void eigenerTitelBleibtUnveraendert() {
        McpSchema.Tool t = tool("send_mail");
        assertThat(katalog.mitHinweisen(t)).isSameAs(t);
        assertThat(katalog.mitHinweisen(tool("unbekannt")).title()).isEqualTo("unbekannt");
    }

    @Test
    void scopeLesenNurOhneAnderenScope() {
        assertThat(McpWerkzeugKatalog.nurLesen("hasAuthority('SCOPE_READ')")).isTrue();
        assertThat(McpWerkzeugKatalog.nurLesen("hasAuthority('SCOPE_READ') and hasAuthority('SCOPE_ADMIN')")).isFalse();
        assertThat(McpWerkzeugKatalog.nurLesen("hasAuthority('SCOPE_WRITE')")).isFalse();
        assertThat(McpWerkzeugKatalog.nurLesen(null)).isFalse();
    }

    @Test
    void kundeSiehtNurSeineWerkzeuge() {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("k", "", "SCOPE_READ", "SCOPE_WRITE", "ROLE_KUNDE"));
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isTrue();
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("erstelle_ding"))).isTrue();
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("delete_ding"))).isFalse();
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("rumpfpruefung"))).isFalse();
    }

    @Test
    void werkzeugOhneAnnotationNurFuerAdminMitAdminScope() {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("a", "", "SCOPE_READ", "SCOPE_WRITE", "SCOPE_ADMIN", "ROLE_ADMIN"));
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("rumpfpruefung"))).isTrue();
    }

    @Test
    void leseTokenSiehtKeineSchreibwerkzeuge() {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("k", "", "SCOPE_READ", "ROLE_KUNDE"));
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isTrue();
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("erstelle_ding"))).isFalse();
    }

    @Test
    void ohneAufruferOderUnentscheidbarSichtbar() {
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("delete_ding"))).isTrue();
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("k", "", "SCOPE_READ"));
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("unbekannt"))).isTrue();
        assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("mit_argument"))).isTrue();
    }

    /** Karte 2607: the tools' jar has an admin-only page (like rechnungen behind module-roles on folien). */
    private McpWerkzeugKatalog mitAdminSeite() {
        MenuItemImpl seite = new MenuItemImpl();
        seite.setTitle("Dinge");
        seite.setCommand("dinge.html");
        seite.setRoles(List.of("ADMIN"));
        seite.setSecurityProvider(new SpringSecurityProvider());
        seite.setQuelle(MenuItemImpl.quelleVon(Werkzeuge.class));
        return new McpWerkzeugKatalog(() -> List.of(new Werkzeuge()), new DefaultMethodSecurityExpressionHandler(),
                () -> List.of(seite));
    }

    @Test
    void werkzeugeEinesJarsNurMitErlaubterSeite() {
        McpWerkzeugKatalog k = mitAdminSeite();
        SyncToolSpecification spec = k.mitHinweisen(List.of(new SyncToolSpecification(tool("list_dinge"),
                (ex, req) -> McpSchema.CallToolResult.builder().addTextContent("ok").build()))).getFirst();

        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("k", "", "SCOPE_READ", "SCOPE_WRITE", "ROLE_KUNDE"));
        assertThat(k.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isFalse();
        assertThat(spec.callHandler().apply(null, null).isError()).isTrue();

        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("a", "", "SCOPE_READ", "ROLE_ADMIN"));
        assertThat(k.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isTrue();
        assertThat(spec.callHandler().apply(null, null).isError()).isNotEqualTo(Boolean.TRUE);
    }

    @Test
    void jarOhneSeitenUndOhneAufruferUnveraendert() {
        McpWerkzeugKatalog k = mitAdminSeite();
        assertThat(k.seiteErlaubt("list_dinge")).isTrue();
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("k", "", "ROLE_KUNDE"));
        assertThat(katalog.seiteErlaubt("list_dinge")).isTrue();
        assertThat(k.seiteErlaubt("unbekannt")).isTrue();
    }

    /** Karte 2697 */
    @Test
    void gruppeAusDemJar() {
        assertThat(McpWerkzeugKatalog.gruppeVon("jar:nested:/app.jar/!BOOT-INF/lib/plaintext-modul-kalender-1.4.0.jar!/"))
                .isEqualTo("modul-kalender");
        assertThat(McpWerkzeugKatalog.gruppeVon("file:/opt/module/plaintext-z-2fa-3.134.0-SNAPSHOT.jar")).isEqualTo("z-2fa");
        assertThat(McpWerkzeugKatalog.gruppeVon("file:/w/plaintext-admin-modules/target/classes/")).isEqualTo("admin-modules");
        assertThat(McpWerkzeugKatalog.gruppeVon("nested:/app.jar/!BOOT-INF/classes/")).isEqualTo("anwendung");
        assertThat(McpWerkzeugKatalog.gruppeVon(null)).isNull();
        assertThat(McpWerkzeugKatalog.passt("modul-kalender", java.util.Set.of("kalender"))).isTrue();
        assertThat(McpWerkzeugKatalog.passt("modul-kalender", java.util.Set.of("modul-kalender"))).isTrue();
        assertThat(McpWerkzeugKatalog.passt("modul-kalender", java.util.Set.of("lender"))).isFalse();
        assertThat(McpWerkzeugKatalog.passt(null, java.util.Set.of("x"))).isFalse();
    }

    /** Karte 2697: ?faehigkeiten= narrows the list and the call; list_faehigkeiten always stays. */
    @Test
    void faehigkeitenAusDerUrl() {
        String eigene = McpWerkzeugKatalog.gruppeVon(MenuItemImpl.quelleVon(Werkzeuge.class));
        SyncToolSpecification spec = katalog.mitHinweisen(List.of(new SyncToolSpecification(tool("list_dinge"),
                (ex, req) -> McpSchema.CallToolResult.builder().addTextContent("ok").build()))).getFirst();
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("a", "", "SCOPE_READ", "SCOPE_WRITE", "ROLE_ADMIN"));
        org.springframework.mock.web.MockHttpServletRequest r = new org.springframework.mock.web.MockHttpServletRequest();
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(r));
        try {
            assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isTrue();

            r.setParameter("faehigkeiten", "gibtsnicht");
            assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isFalse();
            assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("unbekannt"))).isFalse();
            assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool(McpWerkzeugKatalog.EINSTIEG))).isTrue();
            assertThat(spec.callHandler().apply(null, null).isError()).isTrue();

            r.setParameter("faehigkeiten", "gibtsnicht, " + eigene.toUpperCase(java.util.Locale.ROOT));
            assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isTrue();
            assertThat(katalog.isVisible(McpTransportContext.EMPTY, tool("delete_ding"))).isTrue();
            assertThat(spec.callHandler().apply(null, null).isError()).isNotEqualTo(Boolean.TRUE);
            // the list ignores the chosen groups and shows only what the caller may use
            assertThat(katalog.faehigkeiten().get(eigene)).contains("list_dinge", "delete_ding")
                    .doesNotContain("rumpfpruefung");
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    /** Karte 2876: with a release the group of the tool decides, in the list and in the call; without one nothing changes. */
    @Test
    void freigabeJeGruppeSperrtListeUndAufruf() {
        String eigene = McpWerkzeugKatalog.gruppeVon(MenuItemImpl.quelleVon(Werkzeuge.class));
        java.util.Set<String> frei = new java.util.HashSet<>();
        McpWerkzeugKatalog k = new McpWerkzeugKatalog(() -> List.of(new Werkzeuge()),
                new DefaultMethodSecurityExpressionHandler(), List::of, () -> frei::contains);
        SyncToolSpecification spec = k.mitHinweisen(List.of(
                new SyncToolSpecification(tool("list_dinge"), (ex, req) -> McpSchema.CallToolResult.builder().addTextContent("ok").build()),
                new SyncToolSpecification(tool("von_hand"), (ex, req) -> McpSchema.CallToolResult.builder().addTextContent("ok").build())))
                .getFirst();
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("a", "", "SCOPE_READ", "SCOPE_WRITE", "ROLE_ADMIN"));

        assertThat(k.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isFalse();
        assertThat(spec.callHandler().apply(null, null).isError()).isTrue();
        assertThat(k.isVisible(McpTransportContext.EMPTY, tool(McpWerkzeugKatalog.EINSTIEG))).isTrue();
        assertThat(k.faehigkeiten()).doesNotContainKey(eigene);
        // a tool without @McpTool belongs to the group ohne-gruppe and is switched like any other
        assertThat(k.isVisible(McpTransportContext.EMPTY, tool("von_hand"))).isFalse();

        frei.add(eigene);
        assertThat(k.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isTrue();
        assertThat(spec.callHandler().apply(null, null).isError()).isNotEqualTo(Boolean.TRUE);
        assertThat(k.werkzeugeJeGruppe().get(eigene)).contains("list_dinge", "delete_ding");
        assertThat(k.werkzeugeJeGruppe().get(McpWerkzeugKatalog.OHNE_GRUPPE)).containsExactly("von_hand");

        // without a caller (stdio, tests) and without a release: as before
        SecurityContextHolder.clearContext();
        assertThat(k.isVisible(McpTransportContext.EMPTY, tool("list_dinge"))).isTrue();
        assertThat(katalog.freigegeben("list_dinge")).isTrue();
    }
}
