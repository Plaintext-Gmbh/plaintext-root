/*
 * Copyright (C) plaintext.ch, 2027.
 */
package ch.plaintext.arch;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3450: proves that a rule about XHTML really read the XHTML files, without a fixed minimum number.
 *
 * <p>An application that unpacks the sources of its modules to {@code externe-module/<artifactId>/src/main/resources} states so with
 * the file {@value #VERTRAG} on its test class path. The expected files come from the module jars on the class path, never from
 * {@code externe-module/}; otherwise the comparison would check itself. Modules that are not unpacked on purpose are listed there
 * with a reason: {@code nicht-entpackt.<artifactId> = reason}.
 */
public final class XhtmlBestand {

    static final String VERTRAG = "xhtml-bestand.properties";

    private static final String NICHT_ENTPACKT = "nicht-entpackt.";
    private static final Pattern MODUL_JAR = Pattern.compile("/(plaintext-modul-[a-z-]+?)-\\d[^/]*\\.jar!/");
    private static final Pattern ENTPACKT = Pattern.compile("(?:^|/)externe-module/([^/]+)/src/main/resources/(.+)$");

    private XhtmlBestand() {
    }

    /** Red unless {@code gelesen}, the files the calling rule reads, contains exactly the XHTML files of the module jars. */
    public static void pruefe(Collection<Path> gelesen) {
        ClassLoader lader = XhtmlBestand.class.getClassLoader();
        Properties vertrag = vertrag(lader);
        assertTrue(vertrag != null, VERTRAG + " fehlt auf dem Test-Klassenpfad");
        pruefe(gelesen, ausModulJars(lader), ausnahmen(vertrag));
    }

    /** As {@link #pruefe(Collection)}; a repository without {@value #VERTRAG} keeps its minimum number. */
    static void pruefe(Collection<Path> gelesen, Map<String, Integer> jeReactor, int sonst) {
        if (vertrag(XhtmlBestand.class.getClassLoader()) != null) {
            pruefe(gelesen);
            return;
        }
        int mindestens = ReactorLayout.mindestensFuerDiesenReactor(jeReactor, sonst);
        assertTrue(gelesen.size() >= mindestens,
                "Nur " + gelesen.size() + " XHTML-Dateien unter " + ReactorLayout.repoRoot() + " gefunden, festgehalten sind fuer "
                        + ReactorLayout.reactorArtifactId() + " mindestens " + mindestens
                        + " — die Suche greift ins Leere und ihr Ergebnis ist wertlos.");
    }

    static void pruefe(Collection<Path> gelesen, Map<String, Set<String>> jars, Set<String> nichtEntpackt) {
        assertTrue(!gelesen.isEmpty(), "Keine XHTML-Datei gelesen: externe-module/ ist nicht entpackt oder die Suche greift ins Leere. "
                + "Gibt es wirklich keine XHTML mehr, diese Regel löschen.");
        assertTrue(!jars.isEmpty(), "Kein Modul-Jar auf dem Klassenpfad erkannt: der Abgleich hätte nichts zu vergleichen.");

        Set<String> soll = new TreeSet<>();
        jars.forEach((modul, pfade) -> {
            if (!nichtEntpackt.contains(modul)) {
                pfade.forEach(p -> soll.add(modul + "/" + p));
            }
        });
        Set<String> ist = new TreeSet<>();
        for (Path datei : gelesen) {
            Matcher m = ENTPACKT.matcher(datei.toString().replace('\\', '/'));
            if (m.find()) {
                ist.add(m.group(1) + "/" + m.group(2));
            }
        }
        Set<String> fehlen = new TreeSet<>(soll);
        fehlen.removeAll(ist);
        Set<String> zuviel = new TreeSet<>(ist);
        zuviel.removeAll(soll);
        Set<String> unnoetig = new TreeSet<>(nichtEntpackt);
        unnoetig.removeIf(modul -> !jars.getOrDefault(modul, Set.of()).isEmpty());
        assertTrue(fehlen.isEmpty() && zuviel.isEmpty() && unnoetig.isEmpty(),
                "Die gelesenen XHTML-Dateien sind nicht die der Modul-Jars.\n  In einem Jar, aber nicht gelesen: " + fehlen
                        + "\n  Gelesen, aber in keinem Jar (veraltet entpackt, mvn clean): " + zuviel
                        + "\n  Ausnahme in " + VERTRAG + " ohne XHTML im Jar, bitte streichen: " + unnoetig);
    }

    /** XHTML files per module, read from the jars of the class path. */
    static Map<String, Set<String>> ausModulJars(ClassLoader lader) {
        Map<String, Set<String>> ergebnis = new TreeMap<>();
        try {
            // Every jar Maven builds has a manifest; java.class.path is no source, Surefire may pass a single jar that refers to the others.
            for (URL manifest : Collections.list(lader.getResources(JarFile.MANIFEST_NAME))) {
                Matcher m = MODUL_JAR.matcher(manifest.toString());
                if (!m.find()) {
                    continue;
                }
                JarURLConnection verbindung = (JarURLConnection) manifest.openConnection();
                verbindung.setUseCaches(false);
                try (JarFile jar = verbindung.getJarFile()) {
                    List<String> pfade = jar.stream().map(e -> e.getName()).filter(n -> n.endsWith(".xhtml")).toList();
                    ergebnis.computeIfAbsent(m.group(1), k -> new TreeSet<>()).addAll(pfade);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Modul-Jars nicht lesbar", e);
        }
        return ergebnis;
    }

    private static Properties vertrag(ClassLoader lader) {
        try (InputStream in = lader.getResourceAsStream(VERTRAG)) {
            if (in == null) {
                return null;
            }
            Properties p = new Properties();
            p.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
            return p;
        } catch (IOException e) {
            throw new UncheckedIOException(VERTRAG + " nicht lesbar", e);
        }
    }

    private static Set<String> ausnahmen(Properties vertrag) {
        Set<String> module = new TreeSet<>();
        for (String k : vertrag.stringPropertyNames()) {
            assertTrue(k.startsWith(NICHT_ENTPACKT) && !vertrag.getProperty(k).isBlank(),
                    VERTRAG + ": «" + k + "» ist keine Ausnahme mit Grund (" + NICHT_ENTPACKT + "<artifactId> = Grund)");
            module.add(k.substring(NICHT_ENTPACKT.length()));
        }
        return module;
    }
}
