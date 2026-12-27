/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.boot.utils.I18nSeedLinter;
import ch.plaintext.boot.utils.I18nSeedLinter.SeedRow;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The German text is the key and all modules share one translation per language. A module that translates a text
 * differently from another one is red in its own pull request (Karte 3238), not only noticed by
 * {@code I18nSeedImporter} when an application starts with both.
 *
 * <p>Compared are the seed files of this reactor with those in the latest released jars of all other modules. Only rows
 * that are new or changed since the own last release count, and only when no other module has the same wording: whoever
 * joins an existing one does not cause the contradiction. Without changed rows nothing but the own jar is fetched.
 *
 * <p><b>Exception</b> (e.g. a better translation that the other modules follow one by one): {@code i18n-widerspruch
 * <Text>::<language>  # <reason>} in the allowlist ({@link ArchAllowlist}), blanks in the text written as {@code _}.
 */
class PlaintextI18nWiderspruchTest {

    static final String ALLOWLIST_REGEL = "i18n-widerspruch";

    private static final String ABLAGE = "https://maven.plaintext.ch";
    private static final String RELEASES = ABLAGE + "/releases/ch/plaintext/";
    private static final String MODULLISTE = ABLAGE + "/api/maven/details/releases/ch/plaintext";
    private static final String SEED_SUFFIX = "src/main/resources/i18n";
    /**
     * Artifacts that can carry seed files.
     * ponytail: fwtool is left out, its only jar is 130 MB; include it once it publishes its pages as a module.
     */
    private static final Pattern MODUL = Pattern.compile("plaintext-(?:(?:modul|root|admin|guild)-.+(?<!-api|-parent)|z-schuetu)");
    private static final Pattern NAME = Pattern.compile("\"name\":\"([^\"]+)\"");
    private static final Pattern RELEASE = Pattern.compile("<release>([^<]+)</release>");
    private static final Pattern ARTIFACT = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final int GLEICHZEITIG = 6;

    /**
     * {@code externe-module}: applications unpack the sources of the modules they pin there, with or without a pom.xml.
     * Those are no modules of the reactor, and a wording can only be corrected in the module's own repository (Karte 3145).
     */
    private static final Set<String> NICHT_LESEN = Set.of("target", "node_modules", ".git", "externe-module");

    record Schluessel(String text, String sprache) {
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Test
    void neueUebersetzungenWidersprechenKeinemAnderenModul() throws InterruptedException {
        List<Path> seedOrdner = eigene(ReactorLayout.repoRoot(), ReactorLayout.sourceRoots(SEED_SUFFIX));
        ReactorLayout.untergrenze(seedOrdner, 0, SEED_SUFFIX); // app, guild and iot have no seed files, but always a reactor
        assertEquals(List.of(), uebersehen(ReactorLayout.repoRoot(), seedOrdner),
                "i18n-Dateien im Reactor, die der Scan nach '" + SEED_SUFFIX + "' nicht findet und darum nicht prueft");
        // Surefire scans this class once per Maven module; in a module repository the one with the seed file is enough.
        assumeTrue(!ReactorLayout.modulRepo() || Files.isDirectory(ReactorLayout.start().resolve(SEED_SUFFIX)),
                "Modul ohne i18n-Dateien");
        Map<String, List<SeedRow>> eigene = new TreeMap<>();
        Set<String> eigeneArtefakte = new TreeSet<>();
        for (Path ordner : seedOrdner) {
            String artefakt = artefakt(ordner.resolve("../../../../pom.xml").normalize());
            eigeneArtefakte.add(artefakt);
            eigene.put(artefakt, zeilen(ordner));
        }
        assumeTrue(!eigene.isEmpty(), "Reactor ohne i18n-Dateien");

        List<String> befunde;
        try {
            Map<String, List<SeedRow>> freigegeben = lade(eigeneArtefakte);
            Map<String, List<SeedRow>> geaendert = geaendert(eigene, freigegeben);
            if (geaendert.values().stream().allMatch(List::isEmpty)) {
                return;
            }
            byte[] liste = hole(MODULLISTE);
            if (liste == null) {
                throw new IOException("HTTP 404 von " + MODULLISTE);
            }
            Set<String> fremde = fremde(new String(liste, StandardCharsets.UTF_8), eigeneArtefakte);
            Map<String, List<SeedRow>> alle = new TreeMap<>(lade(fremde));
            if (alle.isEmpty()) {
                throw new IOException("keine i18n-Dateien in " + fremde.size() + " Artefakten gefunden");
            }
            alle.putAll(eigene);
            befunde = widersprueche(geaendert, alle);
        } catch (IOException e) {
            String grund = "Uebersetzungen der anderen Module nicht lesbar: " + e;
            if (System.getenv("CI") == null) {
                abort(grund);
            }
            fail(grund);
            return;
        }

        ArchAllowlist allowlist = ArchAllowlist.fuer(ALLOWLIST_REGEL);
        List<String> verstoesse = new ArrayList<>(allowlist.fehler());
        befunde.stream().filter(b -> !allowlist.erlaubt(b.substring(0, b.indexOf(" -> ")).replace(' ', '_')))
                .forEach(verstoesse::add);
        if (!verstoesse.isEmpty()) {
            fail("\n=== I18N-WIDERSPRUCH: anders uebersetzt als in anderen Modulen ===\n  ! "
                    + String.join("\n  ! ", verstoesse)
                    + "\nGleiche Bedeutung: dieselbe Uebersetzung nehmen. Andere Bedeutung: eigener deutscher Text"
                    + " («Neu beginnen» statt «Neu»).\nBegruendete Ausnahme: '" + ALLOWLIST_REGEL
                    + " <Text_mit_Unterstrichen>::<sprache>  # <Grund>' in " + ArchAllowlist.DATEINAME + ".\n");
        }
    }

    /** Artifacts of the repository listing that can carry seed files, without the own ones. */
    static Set<String> fremde(String liste, Set<String> eigene) {
        Set<String> fremde = new TreeSet<>();
        Matcher m = NAME.matcher(liste);
        while (m.find()) {
            if (MODUL.matcher(m.group(1)).matches() && !eigene.contains(m.group(1))) {
                fremde.add(m.group(1));
            }
        }
        return fremde;
    }

    /** Without the folders in {@link #NICHT_LESEN}; no reactor at all is left to {@link ReactorLayout#untergrenze}. */
    static List<Path> eigene(Path reactor, List<Path> ordner) {
        return reactor == null ? ordner : ordner.stream().filter(o -> {
            for (Path teil : reactor.relativize(o)) {
                if (NICHT_LESEN.contains(teil.toString())) {
                    return false;
                }
            }
            return true;
        }).toList();
    }

    /** Seed files below any {@code src/main} that lie in none of the folders found: moved or nested too deep. */
    static List<String> uebersehen(Path reactor, List<Path> gefunden) {
        List<String> uebersehen = new ArrayList<>();
        try {
            Files.walkFileTree(reactor, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path ordner, BasicFileAttributes attribute) {
                    // not entered at all: a parallel build deletes folders in target while this scan runs
                    return NICHT_LESEN.contains(String.valueOf(ordner.getFileName())) || gefunden.contains(ordner)
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path datei, BasicFileAttributes attribute) {
                    String name = reactor.relativize(datei).toString().replace('\\', '/');
                    if (name.matches("(.*/)?src/main/(.*/)?i18n/.*\\.csv")) {
                        uebersehen.add(name);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Reactor nicht lesbar: " + reactor, e);
        }
        return uebersehen.stream().sorted().toList();
    }

    /** Rows of each artifact that its last release does not contain in the same wording. */
    static Map<String, List<SeedRow>> geaendert(Map<String, List<SeedRow>> eigene, Map<String, List<SeedRow>> freigegeben) {
        Map<String, List<SeedRow>> neu = new TreeMap<>();
        eigene.forEach((artefakt, zeilen) -> {
            Map<Schluessel, String> alt = new HashMap<>();
            freigegeben.getOrDefault(artefakt, List.of()).forEach(z -> alt.put(schluessel(z), z.translatedText()));
            neu.put(artefakt, zeilen.stream().filter(z -> !z.translatedText().equals(alt.get(schluessel(z)))).toList());
        });
        return neu;
    }

    /**
     * One line {@code <text>::<language> -> …} per changed row whose wording no other artifact has although others
     * translate the text. Joining an existing wording is fine, even while the others still disagree among themselves:
     * otherwise a correction across several modules would keep all of them red until the last release.
     */
    static List<String> widersprueche(Map<String, List<SeedRow>> geaendert, Map<String, List<SeedRow>> alle) {
        Map<Schluessel, Map<String, Set<String>>> fassungen = new HashMap<>();
        alle.forEach((artefakt, zeilen) -> zeilen.forEach(z -> fassungen.computeIfAbsent(schluessel(z), k -> new TreeMap<>())
                .computeIfAbsent(z.translatedText(), k -> new TreeSet<>()).add(artefakt)));
        List<String> befunde = new ArrayList<>();
        geaendert.forEach((artefakt, zeilen) -> zeilen.forEach(z -> {
            Map<String, Set<String>> andere = new TreeMap<>(fassungen.getOrDefault(schluessel(z), Map.of()));
            Set<String> gleiche = andere.remove(z.translatedText());
            if (!andere.isEmpty() && Set.of(artefakt).equals(gleiche)) {
                befunde.add(z.defaultLabel() + "::" + z.languageCode() + " -> " + artefakt + " (Zeile " + z.line() + ") sagt «"
                        + z.translatedText() + "», anders: " + andere);
            }
        }));
        return befunde;
    }

    private static Schluessel schluessel(SeedRow z) {
        return new Schluessel(z.defaultLabel(), z.languageCode());
    }

    private static List<SeedRow> zeilen(Path ordner) {
        try (Stream<Path> dateien = Files.list(ordner)) {
            return dateien.filter(p -> p.toString().endsWith(".csv")).sorted()
                    .flatMap(p -> I18nSeedLinter.parse(p).rows().stream()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Seed-Verzeichnis nicht lesbar: " + ordner, e);
        }
    }

    private static String artefakt(Path pom) {
        try {
            Matcher m = ARTIFACT.matcher(Files.readString(pom).replaceFirst("(?s)<parent>.*?</parent>", ""));
            if (m.find()) {
                return m.group(1);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("pom.xml nicht lesbar: " + pom, e);
        }
        throw new IllegalStateException("keine artifactId in " + pom);
    }

    /** Seed rows from the latest released jar of each artifact; artifacts without a jar or without seeds are absent. */
    private Map<String, List<SeedRow>> lade(Set<String> artefakte) throws IOException, InterruptedException {
        Map<String, Future<List<SeedRow>>> laufend = new TreeMap<>();
        Map<String, List<SeedRow>> ergebnis = new TreeMap<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(GLEICHZEITIG)) {
            artefakte.forEach(a -> laufend.put(a, pool.submit(() -> ausJar(a))));
            for (Map.Entry<String, Future<List<SeedRow>>> e : laufend.entrySet()) {
                List<SeedRow> zeilen = e.getValue().get();
                if (!zeilen.isEmpty()) {
                    ergebnis.put(e.getKey(), zeilen);
                }
            }
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        }
        return ergebnis;
    }

    private List<SeedRow> ausJar(String artefakt) throws IOException, InterruptedException {
        byte[] metadaten = hole(RELEASES + artefakt + "/maven-metadata.xml");
        Matcher m = metadaten == null ? null : RELEASE.matcher(new String(metadaten, StandardCharsets.UTF_8));
        byte[] jar = m == null || !m.find() ? null
                : hole(RELEASES + artefakt + "/" + m.group(1) + "/" + artefakt + "-" + m.group(1) + ".jar");
        List<SeedRow> zeilen = new ArrayList<>();
        if (jar != null) {
            ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar));
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if (e.getName().matches("i18n/[^/]+\\.csv")) {
                    zeilen.addAll(I18nSeedLinter.parse(new BufferedReader(new InputStreamReader(zip, StandardCharsets.UTF_8))).rows());
                }
            }
        }
        return zeilen;
    }

    /** Body of the answer, {@code null} for 404 (never released, or a parent without a jar). */
    private byte[] hole(String url) throws IOException, InterruptedException {
        HttpResponse<byte[]> antwort = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        if (antwort.statusCode() == 404) {
            return null;
        }
        if (antwort.statusCode() != 200) {
            throw new IOException("HTTP " + antwort.statusCode() + " von " + url);
        }
        return antwort.body();
    }

    @Test
    void nurNeueOderGeaenderteZeilenZaehlen() {
        SeedRow bestand = new SeedRow("Neu", "en", "Start over", 2);
        SeedRow neu = new SeedRow("Aus", "en", "From module", 3);
        SeedRow gleich = new SeedRow("Ja", "en", "Yes", 4);
        Map<String, List<SeedRow>> eigene = Map.of("ich", List.of(bestand, neu, gleich));
        Map<String, List<SeedRow>> geaendert = geaendert(eigene, Map.of("ich", List.of(bestand)));
        assertEquals(Map.of("ich", List.of(neu, gleich)), geaendert);

        Map<String, List<SeedRow>> alle = new HashMap<>(eigene);
        alle.put("root", List.of(new SeedRow("Neu", "en", "New", 1), new SeedRow("Aus", "en", "Off", 2),
                new SeedRow("Aus", "fr", "Désactivé", 3), new SeedRow("Ja", "en", "Yes", 4)));
        assertEquals(List.of("Aus::en -> ich (Zeile 3) sagt «From module», anders: {Off=[root]}"), widersprueche(geaendert, alle));

        alle.put("dritter", List.of(new SeedRow("Aus", "en", "From module", 9)));
        assertEquals(List.of(), widersprueche(geaendert, alle), "Fassung eines anderen Moduls uebernommen");
    }

    @Test
    void auchGuildModuleWerdenVerglichen() {
        String liste = Stream.of("plaintext-guild-member", "plaintext-guild-member-api", "plaintext-guild-parent",
                "plaintext-modul-wiki", "plaintext-modul-ich", "plaintext-webapp").map(n -> "{\"name\":\"" + n + "\"}").toList().toString();
        Set<String> fremde = fremde(liste, Set.of("plaintext-modul-ich"));
        assertEquals(Set.of("plaintext-guild-member", "plaintext-modul-wiki"), fremde);

        Map<String, List<SeedRow>> ich = Map.of("plaintext-modul-ich", List.of(new SeedRow("Mitglied", "en", "Fellow", 2)));
        Map<String, List<SeedRow>> alle = new HashMap<>(ich);
        fremde.forEach(a -> alle.put(a, a.contains("-guild-") ? List.of(new SeedRow("Mitglied", "en", "Member", 5)) : List.of()));
        assertEquals(List.of("Mitglied::en -> plaintext-modul-ich (Zeile 2) sagt «Fellow», anders: {Member=[plaintext-guild-member]}"),
                widersprueche(ich, alle));
    }
}
