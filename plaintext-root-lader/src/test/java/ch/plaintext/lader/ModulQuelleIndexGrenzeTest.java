/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.lader;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3029: ein Index bis 8 MB wird gelesen, ein groesserer mit verstaendlicher Meldung abgelehnt. */
class ModulQuelleIndexGrenzeTest {

    private static final int GRENZE = 8 * 1024 * 1024;

    @TempDir
    Path ordner;

    private static byte[] index(int bytes) {
        byte[] b = new byte[bytes];
        Arrays.fill(b, (byte) '#');
        return b;
    }

    private static void pruefeMeldung(URI ziel) {
        String meldung = assertThrows(IOException.class, () -> new ModulQuelle().text(ziel)).getMessage();
        assertTrue(meldung.contains(ziel.toString()) && meldung.contains("groesser als 8 MB")
                && meldung.contains("Abhilfe"), meldung);
    }

    @Test
    void datei() throws Exception {
        Path datei = ordner.resolve("index.txt");
        Files.write(datei, index(GRENZE));
        assertEquals(GRENZE, new ModulQuelle().text(datei.toUri()).length());

        Files.write(datei, index(GRENZE + 1));
        pruefeMeldung(datei.toUri());
    }

    @Test
    void http() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", austausch -> {
            byte[] b = index(austausch.getRequestURI().getPath().endsWith("gross") ? GRENZE + 1 : GRENZE);
            austausch.sendResponseHeaders(200, b.length);
            try (var raus = austausch.getResponseBody()) {
                raus.write(b);
            }
        });
        server.start();
        try {
            URI basis = URI.create("http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort() + "/");
            assertEquals(GRENZE, new ModulQuelle().text(basis.resolve("passt")).length());
            pruefeMeldung(basis.resolve("gross"));
        } finally {
            server.stop(0);
        }
    }
}
