/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3060: Einordnung jeder Fundstelle nach Ort, Modul und relativem Pfad. */
class XhtmlDebugControllerEinordnungTest {

    private static final String ERSTES_MUSTER = "classpath*:META-INF/resources/**/*.xhtml";

    private static Resource datei(String uri) throws IOException {
        Resource r = mock(Resource.class);
        when(r.getURI()).thenReturn(URI.create(uri));
        when(r.getFilename()).thenReturn(uri.substring(uri.lastIndexOf('/') + 1));
        if (uri.startsWith("file:")) {
            when(r.getFile()).thenReturn(new File(URI.create(uri).getPath()));
        }
        return r;
    }

    private static String seite(Resource... ressourcen) throws IOException {
        ResourcePatternResolver resolver = mock(ResourcePatternResolver.class);
        when(resolver.getResources(anyString())).thenReturn(new Resource[0]);
        when(resolver.getResources(ERSTES_MUSTER)).thenReturn(ressourcen);
        XhtmlDebugController controller = new XhtmlDebugController();
        ReflectionTestUtils.setField(controller, "resourcePatternResolver", resolver);
        return controller.debugXhtmlResources();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            jar:file:/m2/plaintext-zeiterfassung-1.jar!/META-INF/a.xhtml  | JAR Resource | plaintext-zeiterfassung | META-INF/a.xhtml | plaintext-zeiterfassung-1.jar
            jar:file:/m2/plaintext-webapp-menu-1.jar!/META-INF/a.xhtml    | JAR Resource | plaintext-webapp-menu   | META-INF/a.xhtml | plaintext-webapp-menu-1.jar
            jar:file:/m2/plaintext-webapp-1.jar!/META-INF/a.xhtml         | JAR Resource | plaintext-webapp        | META-INF/a.xhtml | plaintext-webapp-1.jar
            jar:file:/m2/plaintext-legacy-1.jar!/META-INF/a.xhtml         | JAR Resource | plaintext-legacy        | META-INF/a.xhtml | plaintext-legacy-1.jar
            jar:file:/m2/primefaces-15.jar!/META-INF/a.xhtml              | JAR Resource | primefaces              | META-INF/a.xhtml | primefaces-15.jar
            jar:file:/m2/fremd-1.jar!/META-INF/a.xhtml                    | JAR Resource | other                   | META-INF/a.xhtml | fremd-1.jar
            jar:nested:/app.jar/!lib/fremd.jar!/META-INF/a.xhtml          | JAR Resource | other                   | lib/fremd.jar    | other
            file:/x/plaintext-zeiterfassung/src/a.xhtml                   | File System  | plaintext-zeiterfassung | src/a.xhtml      | plaintext-zeiterfassung
            file:/x/plaintext-webapp-menu/src/a.xhtml                     | File System  | plaintext-webapp-menu   | src/a.xhtml      | plaintext-webapp-menu
            file:/x/plaintext-webapp/src/a.xhtml                          | File System  | plaintext-webapp        | src/a.xhtml      | plaintext-webapp
            file:/x/plaintext-legacy/src/a.xhtml                          | File System  | plaintext-legacy        | src/a.xhtml      | plaintext-legacy
            file:/x/anderes/src/a.xhtml                                   | File System  | unknown                 | a.xhtml          | unknown
            http://localhost/pfad/a.xhtml                                 | Other (http) | unknown                 | a.xhtml          | unknown
            """)
    void fundstelle(String uri, String ort, String modul, String pfad, String quelle) throws IOException {
        String html = seite(datei(uri));

        boolean jar = ort.startsWith("JAR");
        String symbol = jar ? "📦 " : ort.startsWith("File") ? "📁 " : "📄 ";
        assertThat(html)
                .contains("<h2>" + symbol + ort + "<span class='count'>1</span></h2>")
                .contains("<div class='summary-label'>" + ort + "</div><div class='summary-value'>1</div>")
                .contains("<span class='" + (jar ? "jar" : "module") + "-badge'>" + modul + "</span><span class='count-small'>1</span>")
                .contains(jar ? ">Source JAR</th>" : ">Module Path</th>")
                .contains("<div class='file-path'>" + pfad + "</div>")
                .contains("<span style='color: #999;'>-</span>")
                .contains("<code style='font-size: 0.8em;'>" + quelle + "</code>");
    }

    @Test
    void unlesbareDateiBehaeltDenNamenUndEineKaputteRessourceZaehltNicht() throws IOException {
        Resource unlesbar = mock(Resource.class);
        when(unlesbar.getURI()).thenReturn(URI.create("file:/x/plaintext-webapp/b.xhtml"));
        when(unlesbar.getFile()).thenThrow(new IOException("weg"));
        when(unlesbar.getFilename()).thenReturn("b.xhtml");
        Resource kaputt = mock(Resource.class);
        when(kaputt.getURI()).thenThrow(new IOException("kaputt"));

        String html = seite(unlesbar, kaputt, datei("file:/x/anderes/a.xhtml"));

        assertThat(html)
                .contains("<div class='summary-label'>Total Resources</div><div class='summary-value'>2</div>")
                .contains("<span class='module-badge'>unknown</span><span class='count-small'>2</span>");
        assertThat(html.indexOf("'file-path'>a.xhtml<")).isPositive().isLessThan(html.indexOf("'file-path'>b.xhtml<"));
    }
}
