/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.lader;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 2724 (Entscheid Daniel 06.12.2026 14:53): SNAPSHOT-Kanal ueber den Ordner einer Registry (Instanzen ohne Netz). */
class ModulSnapshotUeberRegistryTest {

    private static final String KOPF = "Basic " + Base64.getEncoder().encodeToString("kunde:geheim".getBytes(StandardCharsets.UTF_8));

    @TempDir
    Path dir;

    private HttpServer server;

    @AfterEach
    void stoppen() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void zeileWirdGelesenUndNurMitHttpsRegistryAngenommen() throws Exception {
        Path f = dir.resolve("q.txt");
        Files.writeString(f, "registry folien https://modules.example/nosec/k/index.txt anmeldung-env=K\nsnapshots ueber folien\n");
        assertThat(ModulAuswahl.quellenLesen(f).snapshotsUeber()).isEqualTo("folien");

        Files.writeString(f, "registry folien http://modules.example/nosec/k/index.txt\nsnapshots ueber folien\n");
        assertThatThrownBy(() -> ModulAuswahl.quellenLesen(f)).hasMessageContaining("https-Registry");
        Files.writeString(f, "registry folien https://modules.example/nosec/k/index.txt\nsnapshots ueber andere\n");
        assertThatThrownBy(() -> ModulAuswahl.quellenLesen(f)).hasMessageContaining("https-Registry");

        Files.writeString(f, "registry folien https://modules.example/nosec/k/index.txt\n");
        assertThat(ModulAuswahl.quellenLesen(f).snapshotsUeber()).isNull();
    }

    @Test
    void snapshotKommtAusDemRegistryOrdnerMitDerenAnmeldung() throws Exception {
        List<String> pfade = new ArrayList<>();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String p = ex.getRequestURI().getPath();
            pfade.add(p);
            byte[] body;
            if (!KOPF.equals(ex.getRequestHeaders().getFirst("Authorization"))) {
                body = new byte[0];
                ex.sendResponseHeaders(401, -1);
            } else if (p.equals("/nosec/k/index.txt")) {
                body = "plaintext-modul-index 1\n".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, body.length);
            } else if (p.equals("/nosec/k/snapshots/ch/plaintext/plaintext-modul-b/1.0.0-SNAPSHOT/maven-metadata.xml")) {
                body = "<metadata><versioning><snapshot><timestamp>20261206.140000</timestamp><buildNumber>7</buildNumber></snapshot></versioning></metadata>"
                        .getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, body.length);
            } else if (p.equals("/nosec/k/snapshots/ch/plaintext/plaintext-modul-b/1.0.0-SNAPSHOT/plaintext-modul-b-1.0.0-20261206.140000-7.jar")) {
                body = TestJars.zip("ch/plaintext/b/B.class", "b");
                ex.sendResponseHeaders(200, body.length);
            } else {
                body = new byte[0];
                ex.sendResponseHeaders(404, -1);
            }
            if (body.length > 0) {
                ex.getResponseBody().write(body);
            }
            ex.close();
        });
        server.start();
        URI index = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/nosec/k/index.txt");
        // Direktes Reposilite gibt es fuer diese Instanz nicht: jede Anfrage dorthin waere ein Fehler.
        ModulQuelle quelle = new ModulQuelle(ModulQuelle.PLAINTEXT, ModulQuelle.CENTRAL, URI.create("http://127.0.0.1:9/snapshots/"));
        ModulAuswahl.Quellen q = new ModulAuswahl.Quellen(List.of(), List.of(new ModulAuswahl.Registry("folien", index, "K")),
                false, "folien");

        ModulAuswahl.Angebot a = ModulAuswahl.angebot(q, quelle, Map.of("K", "kunde:geheim"));
        assertThat(a.fehler()).isEmpty();
        String[] geholt = quelle.snapshotLaden("plaintext-modul-b", "1.0.0-SNAPSHOT", dir.resolve("b.jar"));

        assertThat(geholt[0]).isEqualTo("plaintext-modul-b-1.0.0-20261206.140000-7.jar");
        assertThat(Files.size(dir.resolve("b.jar"))).isPositive();
        assertThat(pfade).allMatch(p -> p.startsWith("/nosec/k/"));
    }
}
