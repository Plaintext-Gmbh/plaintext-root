/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.lader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Holt Modul-Jars nur von fest einkompilierten Basis-URLs (Karte 1513).
 *
 * <p>Die Konfig im PV enthaelt nie eine URL: die Adresse entsteht aus Basis + Maven-Pfad
 * (Gruppe/Name/Version, eng geprueft in {@link ModulKonfig}). Eigene Artefakte ({@code ch.plaintext})
 * kommen von maven.plaintext.ch, alles andere von Maven Central. Weiterleitungen werden nicht verfolgt,
 * damit keine Antwort den Download auf ein anderes Ziel umlenken kann. Eine SSRF-Pruefung wie
 * {@code AusgehendesZiel} braucht es darum nicht: es gibt kein vom Benutzer bestimmtes Ziel, und der
 * Lader muss ohne root-common (nur JDK) laufen.
 */
final class ModulQuelle {

    static final URI PLAINTEXT = URI.create("https://maven.plaintext.ch/releases/");
    static final URI CENTRAL = URI.create("https://repo1.maven.org/maven2/");
    /** Karte 2611: SNAPSHOT-Kanal (nur Entwicklung/Test), fest wie {@link #PLAINTEXT}; Module liegen unter ch.plaintext. */
    static final URI SNAPSHOTS = URI.create("https://maven.plaintext.ch/snapshots/");

    /** Obergrenze je Jar, damit eine falsche Antwort das PV nicht fuellt. */
    static final long MAX_BYTES = 300L * 1024 * 1024;

    /** Karte 1608: Obergrenze fuer eine Indexdatei; Karte 3029: 8 statt 1 MB, der Index der app war bei 98 %. */
    static final int MAX_INDEX_BYTES = 8 * 1024 * 1024;

    private final URI plaintextBasis;
    private final URI centralBasis;
    private final URI snapshotBasis;
    private final HttpClient client;
    /** Karte 1618: Verzeichnis einer Registry (normalisiert) -> Authorization-Kopf; nur fuer Ziele darunter. */
    private final java.util.Map<String, String> anmeldungen = new java.util.concurrent.ConcurrentHashMap<>();

    ModulQuelle() {
        this(PLAINTEXT, CENTRAL, SNAPSHOTS);
    }

    /** Nur fuer Tests: andere feste Basen (z.B. ein lokaler Server). */
    ModulQuelle(URI plaintext, URI central) {
        this(plaintext, central, SNAPSHOTS);
    }

    /** Nur fuer Tests: mit eigener SNAPSHOT-Basis (Karte 2611). */
    ModulQuelle(URI plaintext, URI central, URI snapshots) {
        this.plaintextBasis = plaintext;
        this.centralBasis = central;
        this.snapshotBasis = snapshots;
        this.client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    /** Karte 1618: HTTP Basic fuer alles unter dem Verzeichnis von {@code index} ({@code benutzerPasswort} = a:b). */
    void anmeldung(URI index, String benutzerPasswort) {
        anmeldungen.put(index.normalize().resolve(".").toString(), "Basic "
                + java.util.Base64.getEncoder().encodeToString(benutzerPasswort.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private HttpRequest.Builder anfrage(URI ziel) {
        HttpRequest.Builder b = HttpRequest.newBuilder(ziel);
        String z = ziel.normalize().toString();
        anmeldungen.forEach((praefix, kopf) -> {
            if (z.startsWith(praefix)) {
                b.header("Authorization", kopf);
            }
        });
        return b;
    }

    URI adresse(ModulKonfig.Eintrag e) {
        URI basis = ModulKonfig.istPlaintext(e.gruppe()) ? plaintextBasis : centralBasis;
        URI ziel = basis.resolve(e.mavenPfad());
        // Zweite Sperre neben dem Muster in ModulKonfig: das Ziel muss unter der Basis liegen.
        if (!ziel.normalize().toString().startsWith(basis.toString())
                || !ziel.getHost().equals(basis.getHost()) || ziel.getPort() != basis.getPort()) {
            throw new IllegalArgumentException("Modul '" + e.name() + "': Adresse ausserhalb der Quelle: " + ziel);
        }
        return ziel;
    }

    /**
     * Laedt das Jar nach {@code temp} und gibt dessen sha256 zurueck. Wirft bei jedem anderen Status als 200
     * (auch bei Weiterleitung) und bei Ueberschreiten von {@link #MAX_BYTES}.
     */
    String laden(ModulKonfig.Eintrag e, Path temp) throws IOException, InterruptedException {
        return laden(adresse(e), temp, "Modul '" + e.name() + "'");
    }

    /**
     * Karte 1608: laedt {@code ziel} nach {@code temp} (gleiche Regeln: nur 200, keine Weiterleitung,
     * {@link #MAX_BYTES}) und gibt den sha256 zurueck. Das Ziel stammt aus einer Registry; vertraut wird
     * ihm nicht, sondern nur der signierten Zeile, gegen deren sha256 der Aufrufer prueft.
     */
    String laden(URI ziel, Path temp, String was) throws IOException, InterruptedException {
        if ("file".equals(ziel.getScheme())) { // lokale Verzeichnis-Registry: gleiche Grenzen, kein Netz
            if (Files.size(Path.of(ziel)) > MAX_BYTES) {
                throw new IOException(was + ": groesser als " + MAX_BYTES + " Bytes");
            }
            Files.copy(Path.of(ziel), temp);
            return sha256(temp);
        }
        HttpRequest anfrage = anfrage(ziel).timeout(Duration.ofMinutes(5)).GET().build();
        HttpResponse<InputStream> antwort = client.send(anfrage, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream rein = antwort.body()) {
            if (antwort.statusCode() != 200) {
                throw new IOException(was + ": " + ziel + " antwortet " + antwort.statusCode()
                        + (antwort.statusCode() / 100 == 3 ? " (Weiterleitung wird nicht verfolgt)" : ""));
            }
            MessageDigest sha = sha256();
            long gesamt = 0;
            try (DigestInputStream d = new DigestInputStream(rein, sha);
                 OutputStream raus = Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW)) {
                byte[] puffer = new byte[64 * 1024];
                int n;
                while ((n = d.read(puffer)) > 0) {
                    gesamt += n;
                    if (gesamt > MAX_BYTES) {
                        throw new IOException(was + ": groesser als " + MAX_BYTES + " Bytes");
                    }
                    raus.write(puffer, 0, n);
                }
            }
            return HexFormat.of().formatHex(sha.digest());
        }
    }

    /** Karte 1608: eine Indexdatei (UTF-8, hoechstens {@link #MAX_INDEX_BYTES}), sonst wie {@link #laden}. */
    String text(URI ziel) throws IOException, InterruptedException {
        if ("file".equals(ziel.getScheme())) {
            if (Files.size(Path.of(ziel)) > MAX_INDEX_BYTES) {
                throw indexZuGross(ziel);
            }
            return Files.readString(Path.of(ziel), java.nio.charset.StandardCharsets.UTF_8);
        }
        HttpRequest anfrage = anfrage(ziel).timeout(Duration.ofSeconds(30)).GET().build();
        HttpResponse<InputStream> antwort = client.send(anfrage, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream rein = antwort.body()) {
            if (antwort.statusCode() != 200) {
                throw new IOException(ziel + " antwortet " + antwort.statusCode());
            }
            byte[] b = rein.readNBytes(MAX_INDEX_BYTES + 1);
            if (b.length > MAX_INDEX_BYTES) {
                throw indexZuGross(ziel);
            }
            return new String(b, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static IOException indexZuGross(URI ziel) {
        return new IOException("Der Modul-Index " + ziel + " ist groesser als " + MAX_INDEX_BYTES / (1024 * 1024)
                + " MB und wird nicht gelesen. Abhilfe: alte Versionen aus dem Index entfernen"
                + " oder die Grenze MAX_INDEX_BYTES in plaintext-root-lader anheben.");
    }

    private static final java.util.regex.Pattern ZEITSTEMPEL = java.util.regex.Pattern.compile("<timestamp>(\\d{8}\\.\\d{6})</timestamp>");
    private static final java.util.regex.Pattern BUILDNUMMER = java.util.regex.Pattern.compile("<buildNumber>(\\d{1,9})</buildNumber>");
    private static final java.util.regex.Pattern VERSION_XML = java.util.regex.Pattern.compile("<version>([^<]+)</version>");

    /** Karte 2611: Ordner von {@code ch.plaintext:<name>[:<version>]} unter der SNAPSHOT-Basis (Muster wie ModulKonfig). */
    private URI snapshotOrdner(String name, String version) {
        if (!ModulKonfig.NAME.matcher(name).matches() || version != null && !ModulKonfig.VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("SNAPSHOT: ungueltiger Name/Version " + name + " " + version);
        }
        URI ziel = snapshotBasis.resolve(ModulKonfig.STANDARD_GRUPPE.replace('.', '/') + "/" + name + "/"
                + (version == null ? "" : version + "/"));
        URI n = ziel.normalize();
        if (!n.getScheme().equals(snapshotBasis.getScheme()) || !java.util.Objects.equals(n.getHost(), snapshotBasis.getHost())
                || n.getPort() != snapshotBasis.getPort() || !n.getPath().startsWith(snapshotBasis.getPath())) {
            throw new IllegalArgumentException("SNAPSHOT '" + name + "': Adresse ausserhalb der Quelle: " + ziel);
        }
        return ziel;
    }

    /**
     * Karte 2611: holt die NEUESTE Jar von {@code ch.plaintext:<name>:<version>} (version endet auf -SNAPSHOT) laut
     * {@code maven-metadata.xml} nach {@code ziel} (ersetzt eine vorhandene). Ohne Signatur und ohne sha256-Abgleich:
     * es gibt keinen Wert, gegen den geprueft wuerde. Rueckgabe: Dateiname in Reposilite und sha256 (nur fuers Log).
     */
    String[] snapshotLaden(String name, String version, Path ziel) throws IOException, InterruptedException {
        URI ordner = snapshotOrdner(name, version);
        String meta = text(ordner.resolve("maven-metadata.xml"));
        java.util.regex.Matcher ts = ZEITSTEMPEL.matcher(meta);
        java.util.regex.Matcher bn = BUILDNUMMER.matcher(meta);
        if (!ts.find() || !bn.find()) {
            throw new IOException("SNAPSHOT " + name + " " + version + ": maven-metadata.xml ohne timestamp/buildNumber");
        }
        String datei = name + "-" + version.substring(0, version.length() - "-SNAPSHOT".length()) + "-" + ts.group(1)
                + "-" + bn.group(1) + ".jar";
        Path temp = ziel.resolveSibling("." + ziel.getFileName() + "." + java.util.UUID.randomUUID() + ".tmp");
        try {
            String sha = laden(ordner.resolve(datei), temp, "SNAPSHOT '" + name + "' " + version);
            Files.move(temp, ziel, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return new String[] {datei, sha};
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Karte 2611: SNAPSHOT-Versionen von {@code ch.plaintext:<name>} (fuer die Seite); leer, wenn es keine gibt. */
    java.util.List<String> snapshotVersionen(String name) throws IOException, InterruptedException {
        String meta;
        try {
            meta = text(snapshotOrdner(name, null).resolve("maven-metadata.xml"));
        } catch (java.nio.file.NoSuchFileException ex) {
            return java.util.List.of();
        } catch (IOException ex) {
            if (ex.getMessage() != null && ex.getMessage().endsWith(" antwortet 404")) {
                return java.util.List.of();
            }
            throw ex;
        }
        java.util.List<String> v = new java.util.ArrayList<>();
        java.util.regex.Matcher m = VERSION_XML.matcher(meta);
        while (m.find()) {
            String x = m.group(1).strip();
            if (x.endsWith("-SNAPSHOT") && ModulKonfig.VERSION.matcher(x).matches() && !v.contains(x)) {
                v.add(x);
            }
        }
        return java.util.List.copyOf(v);
    }

    static String sha256(Path datei) throws IOException {
        MessageDigest sha = sha256();
        try (InputStream rein = new DigestInputStream(Files.newInputStream(datei), sha)) {
            rein.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(sha.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
