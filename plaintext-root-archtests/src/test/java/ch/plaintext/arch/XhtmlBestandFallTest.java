/*
 * Copyright (C) plaintext.ch, 2027.
 */
package ch.plaintext.arch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3450: an empty folder, a missing file and a file of an older version all turn the comparison red. */
class XhtmlBestandFallTest {

    private static final Map<String, Set<String>> JARS = Map.of(
            "plaintext-modul-eins", Set.of("META-INF/resources/a.xhtml", "META-INF/resources/b.xhtml"),
            "plaintext-modul-zwei", Set.of("META-INF/resources/a.xhtml"));

    @Test
    void sameFilesAreGreen() {
        assertDoesNotThrow(() -> XhtmlBestand.pruefe(List.of(datei("eins", "a"), datei("eins", "b"), datei("zwei", "a")), JARS, Set.of()));
    }

    @Test
    void emptyFolderIsRedAndSaysWhatToDo() {
        AssertionError e = assertThrows(AssertionError.class, () -> XhtmlBestand.pruefe(List.of(), JARS, Set.of()));
        assertTrue(e.getMessage().contains("diese Regel löschen"), e.getMessage());
    }

    @Test
    void noModuleJarIsRedEvenIfTheApplicationHasItsOwnXhtml() {
        List<Path> eigene = List.of(Path.of("/repo/app/src/main/resources/META-INF/resources/a.xhtml"));
        AssertionError e = assertThrows(AssertionError.class, () -> XhtmlBestand.pruefe(eigene, Map.of(), Set.of()));
        assertTrue(e.getMessage().startsWith("Kein Modul-Jar"), e.getMessage());
        assertDoesNotThrow(() -> XhtmlBestand.pruefe(eigene, Map.of("plaintext-modul-ohne", Set.of()), Set.of()), "a module without XHTML counts");
    }

    @Test
    void missingFileIsRedEvenIfTheNumberFits() {
        // three files as expected, but b of «eins» is missing and c is none of the jar: only the paths tell
        AssertionError e = assertThrows(AssertionError.class,
                () -> XhtmlBestand.pruefe(List.of(datei("eins", "a"), datei("eins", "c"), datei("zwei", "a")), JARS, Set.of()));
        assertTrue(e.getMessage().contains("nicht gelesen: [plaintext-modul-eins/META-INF/resources/b.xhtml]"), e.getMessage());
        assertTrue(e.getMessage().contains("[plaintext-modul-eins/META-INF/resources/c.xhtml]"), e.getMessage());
    }

    @Test
    void wholeModuleMissingIsRedUnlessListedWithAReason() {
        List<Path> nurEins = List.of(datei("eins", "a"), datei("eins", "b"));
        assertThrows(AssertionError.class, () -> XhtmlBestand.pruefe(nurEins, JARS, Set.of()));
        assertDoesNotThrow(() -> XhtmlBestand.pruefe(nurEins, JARS, Set.of("plaintext-modul-zwei")));
        assertThrows(AssertionError.class, () -> XhtmlBestand.pruefe(nurEins, JARS, Set.of("plaintext-modul-zwei", "plaintext-modul-weg")),
                "an exception nobody needs any more");
    }

    @Test
    void expectedFilesComeFromTheJars(@TempDir Path ordner) throws Exception {
        Path modul = jar(ordner.resolve("plaintext-modul-eins-1.2.3.jar"), "META-INF/resources/a.xhtml", "META-INF/resources/a.css");
        Path ohne = jar(ordner.resolve("plaintext-modul-ohne-2.0.0.jar"), "templates/a.html");
        Path fremd = jar(ordner.resolve("primefaces-16.0.6.jar"), "META-INF/resources/x.xhtml");
        try (URLClassLoader lader = new URLClassLoader(new URL[]{modul.toUri().toURL(), ohne.toUri().toURL(), fremd.toUri().toURL()}, null)) {
            assertEquals(Map.of("plaintext-modul-eins", Set.of("META-INF/resources/a.xhtml"), "plaintext-modul-ohne", Set.of()),
                    XhtmlBestand.ausModulJars(lader));
        }
    }

    private static Path datei(String modul, String seite) {
        return Path.of("/repo/externe-module/plaintext-modul-" + modul + "/src/main/resources/META-INF/resources/" + seite + ".xhtml");
    }

    private static Path jar(Path ziel, String... eintraege) throws Exception {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(ziel), manifest)) {
            for (String name : eintraege) {
                out.putNextEntry(new JarEntry(name));
                out.closeEntry();
            }
        }
        return ziel;
    }
}
