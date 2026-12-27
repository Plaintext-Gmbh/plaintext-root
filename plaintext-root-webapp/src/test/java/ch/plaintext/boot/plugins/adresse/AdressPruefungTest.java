/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AdressPruefungTest {

    private HttpServer server;
    private AdressPruefung pruefung;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        antwort("/richtig", 200, "wert\n");
        antwort("/fremd", 200, "anderer");
        antwort("/weg", 404, "wert");
        server.createContext("/umleitung", t -> {
            t.getResponseHeaders().add("Location", "/richtig");
            t.sendResponseHeaders(302, -1);
            t.close();
        });
        server.start();
        pruefung = new AdressPruefung("http://localhost:" + server.getAddress().getPort() + "/{adresse}");
    }

    private void antwort(String pfad, int status, String text) {
        server.createContext(pfad, t -> {
            byte[] b = text.getBytes(StandardCharsets.UTF_8);
            t.sendResponseHeaders(status, b.length);
            t.getResponseBody().write(b);
            t.close();
        });
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void nurDerEigeneWertZaehlt() {
        assertThat(pruefung.fuehrtHierher("richtig", "wert")).isTrue();
        assertThat(pruefung.fuehrtHierher("fremd", "wert")).isFalse();
        assertThat(pruefung.fuehrtHierher("weg", "wert")).isFalse();
        assertThat(pruefung.fuehrtHierher("umleitung", "wert")).as("a redirect may lead anywhere").isFalse();
        server.stop(0);
        assertThat(pruefung.fuehrtHierher("richtig", "wert")).isFalse();
    }
}
