/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.apitoken.IApiTokenService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 2583, end to end over HTTP with real tokens: {@code tools/list} only shows what the token may call, and
 * every listed tool carries title and readOnlyHint/destructiveHint. This is the measurement the unit test cannot
 * make: the list filter reads the caller from the SecurityContext, which only works if the MCP SDK runs the
 * listing on the request thread.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "plaintext.mcp.bearer-filter.enabled=true",
        "plaintext.mcp.bearer-filter.validation=DATABASE",
        "plaintext.security.permit-all-patterns=/mcp/**",
        "plaintext.security.csrf-ignore-patterns=/mcp/**",
        "plaintext.mcp.server-info.title=Plaintext Test",
        "plaintext.mcp.server-info.website-url=https://test.example"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class McpWerkzeugListeIT {

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "mcpwerkzeuglisteit");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MyUserRepository benutzer;

    @Autowired
    private IApiTokenService tokens;

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    private String token(String rolle, String scope) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername("karte2583-" + rolle + "-" + System.nanoTime() + "@test.ch");
        u.addRole("user");
        u.addRole(rolle);
        u.setMandat("default");
        u = benutzer.saveAndFlush(u);
        return tokens.createToken(u.getId(), "default", "it-" + rolle, u.getUsername(), 7, scope);
    }

    private HttpResponse<String> post(String token, String sitzung, String body) throws Exception {
        return post("/mcp", token, sitzung, body);
    }

    private HttpResponse<String> post(String pfad, String token, String sitzung, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pfad))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (sitzung != null) {
            b.header("Mcp-Session-Id", sitzung);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** JSON-RPC result from a JSON or an SSE body. */
    private JsonNode ergebnis(HttpResponse<String> r) throws Exception {
        String body = r.body();
        if (!body.stripLeading().startsWith("{")) {
            body = body.lines().filter(l -> l.startsWith("data:")).map(l -> l.substring(5).strip())
                    .reduce((a, b) -> b).orElseThrow(() -> new AssertionError("keine Daten: " + r.body()));
        }
        JsonNode n = json.readTree(body);
        assertThat(n.has("result")).as(body).isTrue();
        return n.get("result");
    }

    private record Liste(JsonNode serverInfo, List<JsonNode> werkzeuge, String pfad, String sitzung) { }

    private Liste liste(String token) throws Exception {
        return liste("/mcp", token);
    }

    private Liste liste(String pfad, String token) throws Exception {
        HttpResponse<String> init = post(pfad, token, null, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{"
                + "\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"it\",\"version\":\"1\"}}}");
        assertThat(init.statusCode()).as(init.body()).isEqualTo(200);
        JsonNode info = ergebnis(init).get("serverInfo");
        String sitzung = init.headers().firstValue("Mcp-Session-Id").orElse(null);
        post(pfad, token, sitzung, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        List<JsonNode> w = new ArrayList<>();
        ergebnis(post(pfad, token, sitzung, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}"))
                .get("tools").forEach(w::add);
        return new Liste(info, w, pfad, sitzung);
    }

    private JsonNode rufe(Liste l, String token, String werkzeug) throws Exception {
        return ergebnis(post(l.pfad(), token, l.sitzung(), "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"" + werkzeug + "\",\"arguments\":{}}}"));
    }

    /** Karte 2697: groups chosen in the connection URL narrow tools/list and calls; without them nothing changes. */
    @Test
    void faehigkeitenAusDerVerbindungsUrl() throws Exception {
        String token = token("admin", "ADMIN");
        Liste alle = liste(token);
        assertThat(namen(alle)).contains("list_faehigkeiten", "list_roles");

        JsonNode gruppen = json.readTree(rufe(alle, token, "list_faehigkeiten").path("content").get(0).path("text").asText());
        String gruppe = null;
        List<String> werkzeugeDerGruppe = new ArrayList<>();
        for (JsonNode g : gruppen) {
            List<String> w = new ArrayList<>();
            g.path("werkzeuge").forEach(x -> w.add(x.asText()));
            if (w.contains("list_roles")) {
                gruppe = g.path("faehigkeit").asText();
                werkzeugeDerGruppe = w;
            }
        }
        assertThat(gruppe).as(gruppen.toString()).isNotBlank();

        Liste eine = liste("/mcp?faehigkeiten=" + gruppe, token);
        assertThat(namen(eine)).contains("list_faehigkeiten", "list_roles");
        assertThat(namen(eine).size()).isLessThan(namen(alle).size());
        List<String> erlaubt = new ArrayList<>(werkzeugeDerGruppe);
        erlaubt.add("list_faehigkeiten");
        assertThat(erlaubt).containsAll(namen(eine));

        String fremd = namen(alle).stream().filter(n -> !erlaubt.contains(n)).findFirst().orElseThrow();
        JsonNode gesperrt = rufe(eine, token, fremd);
        assertThat(gesperrt.path("isError").asBoolean()).as(gesperrt.toString()).isTrue();
        assertThat(gesperrt.toString()).contains("keiner gewählten Fähigkeit");
    }

    @Test
    void leseTokenSiehtNurLesewerkzeugeMitHinweisen() throws Exception {
        Liste lesen = liste(token("user", "READ"));
        Liste admin = liste(token("admin", "ADMIN"));

        assertThat(lesen.werkzeuge()).isNotEmpty();
        // Gefiltert: ein READ-Token eines Benutzers sieht weniger als ein ADMIN-Token eines Admins.
        assertThat(lesen.werkzeuge().size()).isLessThan(admin.werkzeuge().size());
        for (JsonNode t : lesen.werkzeuge()) {
            assertThat(t.path("annotations").path("readOnlyHint").asBoolean()).as(t.toString()).isTrue();
        }
        for (JsonNode t : admin.werkzeuge()) {
            JsonNode a = t.path("annotations");
            assertThat(t.path("title").asText()).as(t.toString()).isNotBlank();
            assertThat(a.path("readOnlyHint").asBoolean() || a.path("destructiveHint").asBoolean())
                    .as(t.toString()).isTrue();
        }
        // Karte 2607/2606: Werkzeuge eines Jars nur mit einer erlaubten Seite dieses Jars (Rollenzuteilung: ADMIN,
        // Sidecars: ROOT), auch wenn @PreAuthorize nur den Scope prüft.
        assertThat(namen(lesen)).doesNotContain("list_roles", "list_sidecars", "list_speicher_ablagen");
        assertThat(namen(admin)).contains("list_roles").doesNotContain("list_sidecars");
        assertThat(lesen.serverInfo().path("title").asText()).isEqualTo("Plaintext Test");
        assertThat(lesen.serverInfo().path("websiteUrl").asText()).isEqualTo("https://test.example");
    }

    private static List<String> namen(Liste l) {
        return l.werkzeuge().stream().map(t -> t.path("name").asText()).toList();
    }
}
