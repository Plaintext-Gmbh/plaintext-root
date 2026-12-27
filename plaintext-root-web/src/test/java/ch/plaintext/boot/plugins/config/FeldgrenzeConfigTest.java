/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.config;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test for the form-field limit default (Card 3377). Every case runs against an embedded
 * Tomcat — the assertion is the HTTP status of a real POST, not the wiring.
 */
class FeldgrenzeConfigTest {

    @Test
    void tomcatDefault_lehntFormularUeber1000Ab() throws Exception {
        withServer(new TomcatServletWebServerFactory(0), basis -> {
            HttpResponse<String> gross = posten(basis + "/form", koerper(1001));
            assertEquals(400, gross.statusCode(),
                    "Voraussetzung: Tomcat-Default (1000) lehnt das Formular ab — sonst testet nichts mehr die Vorgabe");
        });
    }

    @Test
    void vorgabe_erhoehtGrenzeAuf5000() throws Exception {
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
        new FeldgrenzeConfig().feldgrenzeVorgabe().customize(factory);
        withServer(factory, basis -> {
            HttpResponse<String> knapp = posten(basis + "/form", koerper(FeldgrenzeConfig.MAX_PARAMETER_VORGABE));
            assertEquals(200, knapp.statusCode(), "Formular mit exakt 5000 Feldern muss ankommen");
            assertTrue(knapp.body().startsWith("Parameter: "), knapp.body());
        });
    }

    @Test
    void vorgabe_respektiertAusdruecklichGesetzteEigenschaft() throws Exception {
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
        // simuliert server.tomcat.max-parameter-count einer Anwendung (Boot traegt ihn ueber
        // einen eigenen Connector-Customizer ein, der vor dieser Vorgabe laeuft)
        factory.addConnectorCustomizers(connector -> connector.setMaxParameterCount(8000));
        new FeldgrenzeConfig().feldgrenzeVorgabe().customize(factory);
        withServer(factory, basis -> {
            HttpResponse<String> dazwischen = posten(basis + "/form", koerper(5001));
            assertEquals(200, dazwischen.statusCode(), "Eigene Eigenschaft der Anwendung muss gelten, nicht die Vorgabe");
            HttpResponse<String> ueberAchtTausend = posten(basis + "/form", koerper(8001));
            assertEquals(400, ueberAchtTausend.statusCode(), "Die eigene Grenze (8000) muss weiterhin greifen");
        });
    }

    private static void withServer(TomcatServletWebServerFactory factory, Wurf wurf) throws Exception {
        factory.addInitializers(servletContext -> servletContext
                .addServlet("zaehler", new HttpServlet() {
                    @Override
                    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
                        resp.setStatus(HttpServletResponse.SC_OK);
                        resp.getWriter().write("Parameter: " + req.getParameterMap().size());
                    }
                })
                .addMapping("/form"));
        WebServer server = factory.getWebServer();
        server.start();
        try {
            wurf.pruefen("http://127.0.0.1:" + server.getPort());
        } finally {
            server.stop();
        }
    }

    @FunctionalInterface
    private interface Wurf {
        void pruefen(String basis) throws Exception;
    }

    private static String koerper(int anzahlParameter) {
        return IntStream.range(0, anzahlParameter)
                .mapToObj(i -> "feld" + i + "=w" + i)
                .collect(Collectors.joining("&"));
    }

    private static HttpResponse<String> posten(String url, String koerper) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(koerper))
                .build();
        return HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());
    }
}
