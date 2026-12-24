/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot;

import org.joinfaces.autoconfigure.JoinfacesAutoConfiguration;
import org.joinfaces.autoconfigure.faces.FacesServletAutoConfiguration;
import org.joinfaces.autoconfigure.faces.JakartaFaces3AutoConfiguration;
import org.joinfaces.autoconfigure.mojarra.MojarraAutoConfiguration;
import org.joinfaces.autoconfigure.primefaces.PrimefacesAutoConfiguration;
import org.joinfaces.autoconfigure.servlet.initparams.ServletContextInitParameterPropertiesAutoConfiguration;
import org.joinfaces.autoconfigure.tomcat.TomcatAutoConfiguration;
import org.joinfaces.autoconfigure.weld.WeldSpringBootAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Renders and clicks the {@code pt:} tags with Faces alone, without starting the application (Karte 3126). */
@SpringBootTest(classes = LoeschknopfTagTest.NurFaces.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.config.name=ohne-anwendung")
class LoeschknopfTagTest {

    private static final String KENNWERT = "kennwert-aus-der-anfrage";
    private static final String SEITE = """
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:h="jakarta.faces.html"
                  xmlns:p="http://primefaces.org/ui" xmlns:pt="http://plaintext.ch/ui">
            <h:head/><h:body><h:form id="fm">
            <pt:deleteButton action="#{zaehler.loeschen(7)}" update="@form"/>
            <pt:deleteButton action="#{zaehler.loeschen(7)}" update="@form" header="Eigener Titel"/>
            <p:dataTable id="t" value="#{zaehler.zeilen}" var="row">
              <pt:colText value="#{row}"/><pt:colText value="#{row}" header="Eigene Spalte"/>
              <pt:colDate value="#{null}"/><pt:colAmount value="#{1}"/>
            </p:dataTable>
            </h:form></h:body></html>
            """;

    public static class Zaehler {
        final AtomicInteger aufrufe = new AtomicInteger();

        public void loeschen(long id) {
            assertEquals(7, id);
            aufrufe.incrementAndGet();
        }

        public List<String> getZeilen() {
            return List.of("zeile");
        }
    }

    /** Stands in for the bean {@code i18n} of plaintext-admin-i18n: German, so the key itself. */
    public static class Texte {
        public String t(String text) {
            return text;
        }
    }

    /** Faces and Tomcat only: no database, none of our modules. */
    @ImportAutoConfiguration({TomcatServletWebServerAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            JoinfacesAutoConfiguration.class, JakartaFaces3AutoConfiguration.class, FacesServletAutoConfiguration.class,
            MojarraAutoConfiguration.class, PrimefacesAutoConfiguration.class, TomcatAutoConfiguration.class,
            ServletContextInitParameterPropertiesAutoConfiguration.class, WeldSpringBootAutoConfiguration.class})
    static class NurFaces {
        @Bean
        Zaehler zaehler() {
            return new Zaehler();
        }

        @Bean
        Texte i18n() {
            return new Texte();
        }

        @Bean
        WebServerFactoryCustomizer<TomcatServletWebServerFactory> seite() throws IOException {
            Path web = Files.createTempDirectory("loeschknopf");
            Files.writeString(web.resolve("seite.xhtml"), SEITE);
            return fabrik -> fabrik.setDocumentRoot(web.toFile());
        }
    }

    @Autowired
    private Zaehler zaehler;
    @LocalServerPort
    private int port;
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    private String sende(String formular) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/seite.xhtml"))
                .header("X-Probe", KENNWERT);
        if (formular != null) {
            b.header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(formular));
        }
        HttpResponse<String> antwort = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, antwort.statusCode(), antwort.body());
        return antwort.body();
    }

    @Test
    void ohneTitelStehtDerStandardUndNieDieAnfrage() throws Exception {
        String html = sende(null);
        assertFalse(html.contains(KENNWERT), "Die Seite enthält Kopfzeilen der Anfrage");
        assertTrue(html.contains("Eigener Titel") && html.contains("Eigene Spalte"), html);
        assertTrue(html.contains("Wirklich löschen?") || html.contains("Wirklich l\\u00F6schen?"), html);
    }

    @Test
    void aktionLaeuftGenauEinmalUndOhneFehler() throws Exception {
        zaehler.aufrufe.set(0);
        String html = sende(null);
        assertEquals(0, zaehler.aufrufe.get(), "Schon das Anzeigen der Seite löst die Aktion aus");
        Matcher knopf = Pattern.compile("<button id=\"([^\"]+)\"").matcher(html);
        Matcher zustand = Pattern.compile("name=\"jakarta.faces.ViewState\"[^>]*value=\"([^\"]+)\"").matcher(html);
        assertTrue(knopf.find() && zustand.find(), html);
        String id = URLEncoder.encode(knopf.group(1), StandardCharsets.UTF_8);
        String antwort = sende("fm=fm&" + id + "=" + id + "&jakarta.faces.partial.ajax=true&jakarta.faces.source=" + id
                + "&jakarta.faces.partial.execute=" + id + "&jakarta.faces.partial.render=fm"
                + "&jakarta.faces.ViewState=" + URLEncoder.encode(zustand.group(1), StandardCharsets.UTF_8));
        assertEquals(1, zaehler.aufrufe.get(), antwort);
        assertFalse(antwort.contains("<error>"), antwort);
        assertTrue(antwort.contains("<update id=\"fm\">"), antwort);
    }
}
