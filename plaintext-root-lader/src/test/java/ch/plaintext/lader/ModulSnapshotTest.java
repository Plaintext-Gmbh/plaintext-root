/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.lader;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 2611: SNAPSHOT-Kanal ohne Signatur und sha256, nur mit Freigabe und nie mit Profil prod. */
class ModulSnapshotTest {

    private static final String NAME = "plaintext-modul-b";
    private static final String VERSION = "3.4.0-SNAPSHOT";
    private static final byte[] B1 = TestJars.zip("ch/plaintext/b/B.class", "b1");
    private static final byte[] B2 = TestJars.zip("ch/plaintext/b/B.class", "b2");

    @TempDir
    Path dir;
    @TempDir
    Path konfig;
    @TempDir
    Path reposilite;

    private ModulLader.Huelle huelle;

    @BeforeEach
    void vorbereiten() throws IOException {
        huelle = new ModulLader.Huelle("3.100.0", "3.0.0", TestJars.huelle(konfig.resolve("app.jar")));
        aufraeumen();
    }

    @AfterEach
    void aufraeumen() {
        System.clearProperty(ModulAuswahl.SNAPSHOTS_PROPERTY);
        System.clearProperty("spring.profiles.active");
        System.clearProperty(ModulAuswahl.UNSIGNIERT_GELADEN);
        System.clearProperty(ModulAuswahl.SNAPSHOT_GELADEN);
    }

    /** Wie {@code mvn deploy} in Reposilite snapshots: Zeitstempel-Jar und maven-metadata.xml. */
    private void deploy(int build, byte[] jar) throws IOException {
        Path ordner = Files.createDirectories(reposilite.resolve("ch/plaintext/" + NAME + "/" + VERSION));
        Files.write(ordner.resolve(NAME + "-3.4.0-20261202.0100" + build + "0-" + build + ".jar"), jar);
        Files.writeString(ordner.resolve("maven-metadata.xml"), "<metadata><groupId>ch.plaintext</groupId><artifactId>" + NAME
                + "</artifactId><version>" + VERSION + "</version><versioning><snapshot><timestamp>20261202.0100" + build
                + "0</timestamp><buildNumber>" + build + "</buildNumber></snapshot></versioning></metadata>");
        Files.writeString(reposilite.resolve("ch/plaintext/" + NAME + "/maven-metadata.xml"), "<metadata><versioning><versions>"
                + "<version>3.3.0</version><version>" + VERSION + "</version></versions></versioning></metadata>");
    }

    private List<Path> starten() throws Exception {
        Files.writeString(dir.resolve(ModulAuswahl.AUSWAHL),
                ModulAuswahl.auswahlText(List.of(new ModulAuswahl.Wahl(NAME, VERSION)), "Test"));
        ModulQuelle quelle = new ModulQuelle(ModulQuelle.PLAINTEXT, ModulQuelle.CENTRAL, reposilite.toUri());
        return new ModulLader(dir, quelle, null, huelle, konfig, dir.resolve("gibt-es-nicht")).vorbereiten();
    }

    private Map<String, String> status() throws IOException {
        return ModulAuswahl.statusLesen(dir);
    }

    @Test
    void devInstanzMitFreigabeLaedtUnsigniertUndHoltBeiJedemStartNeu() throws Exception {
        System.setProperty(ModulAuswahl.SNAPSHOTS_PROPERTY, "true");
        deploy(1, B1);

        List<Path> jars = starten();
        assertThat(jars).hasSize(1);
        assertThat(Files.readAllBytes(jars.get(0))).isEqualTo(B1);
        assertThat(status()).containsEntry("ergebnis", "OK").containsEntry("snapshot", NAME + ":" + VERSION);
        assertThat(System.getProperty(ModulAuswahl.SNAPSHOT_GELADEN)).isEqualTo(NAME + ":" + VERSION);
        assertThat(Files.readString(dir.resolve(ModulAuswahl.STAND))).doesNotContain(NAME); // letzter guter Stand bleibt signiert

        deploy(2, B2); // neuer Push: gleiche Version, neue Jar
        jars = starten();
        assertThat(Files.readAllBytes(jars.get(0))).isEqualTo(B2);
    }

    @Test
    void ohneFreigabeAbgelehntUndLaut() throws Exception {
        deploy(1, B1);

        assertThat(starten()).isEmpty();
        assertThat(status()).containsEntry("ergebnis", "TEILWEISE");
        assertThat(status().get("grund")).contains("SNAPSHOT " + NAME + " " + VERSION + " abgelehnt").contains("nicht freigegeben");
        assertThat(System.getProperty(ModulAuswahl.SNAPSHOT_GELADEN)).isNull();
    }

    @Test
    void prodInstanzAbgelehntAuchMitFreigabe() throws Exception {
        System.setProperty(ModulAuswahl.SNAPSHOTS_PROPERTY, "true");
        System.setProperty("spring.profiles.active", "default,prod");
        deploy(1, B1);

        assertThat(starten()).isEmpty();
        assertThat(status()).containsEntry("ergebnis", "TEILWEISE");
        assertThat(status().get("grund")).contains("Profil prod");
        assertThat(ModulAuswahl.snapshotVerweigert(NAME, Map.of(ModulAuswahl.SNAPSHOTS_ENV, ModulAuswahl.SNAPSHOTS_WERT,
                "SPRING_PROFILES_ACTIVE", "prod"), null)).contains("Profil prod");
        System.clearProperty(ModulAuswahl.SNAPSHOTS_PROPERTY);
        assertThat(ModulAuswahl.snapshotVerweigert(NAME, Map.of(ModulAuswahl.SNAPSHOTS_ENV, ModulAuswahl.SNAPSHOTS_WERT), null)).isNull();
        assertThat(ModulAuswahl.snapshotVerweigert(NAME, Map.of(ModulAuswahl.SNAPSHOTS_ENV, "ja"), null)).contains("nicht freigegeben");
    }

    @Test
    void keinIndexDarfEineSnapshotZeileTragen() {
        String index = ModulAuswahl.INDEX_KOPF + "\nmodul " + NAME + " " + VERSION + " root-min=3.0.0 sha256=" + "0".repeat(64)
                + " datei=b.jar signatur=" + ModulAuswahl.SNAPSHOT_SIGNATUR + "\n";
        assertThatThrownBy(() -> ModulAuswahl.indexParsen(index, "fremd", java.net.URI.create("https://x.example/index.txt")))
                .hasMessageContaining("in keinem Index erlaubt");
    }

    @Test
    void festesImageNimmtKeinenSnapshot() {
        System.setProperty(ModulAuswahl.SNAPSHOTS_PROPERTY, "true");
        assertThatThrownBy(() -> ModulAuswahl.aufloesen(List.of(new ModulAuswahl.Wahl(NAME, VERSION)),
                new ModulAuswahl.Angebot(List.of(), Map.of()), List.of(), huelle, false))
                .hasMessageContaining("SNAPSHOT nicht im festen Image");
    }

    @Test
    void versionenFuerDieSeite() throws Exception {
        deploy(1, B1);
        ModulQuelle quelle = new ModulQuelle(ModulQuelle.PLAINTEXT, ModulQuelle.CENTRAL, reposilite.toUri());
        assertThat(quelle.snapshotVersionen(NAME)).containsExactly(VERSION);
        assertThat(quelle.snapshotVersionen("plaintext-modul-gibt-es-nicht")).isEmpty();
    }

    /** Karte 2613 (Entscheid Daniel): mit Liste genau diese Module, auch mit Profil prod; alle anderen abgelehnt. */
    @Test
    void listeErlaubtGenauDieseModuleAuchAufProd() {
        Map<String, String> app = Map.of(ModulAuswahl.SNAPSHOTS_ENV, "erlaubt:plaintext-modul-bookmarks, " + NAME,
                "SPRING_PROFILES_ACTIVE", "prod");
        assertThat(ModulAuswahl.snapshotVerweigert(NAME, app, "prod")).isNull();
        assertThat(ModulAuswahl.snapshotVerweigert("plaintext-modul-bookmarks", app, null)).isNull();
        assertThat(ModulAuswahl.snapshotVerweigert("plaintext-modul-wiki", app, "prod")).contains("steht nicht in");
        assertThat(ModulAuswahl.snapshotVerweigert(NAME, Map.of(ModulAuswahl.SNAPSHOTS_ENV, "erlaubt:"), "prod")).contains("steht nicht in");
    }
    /** Karte 2724: ein SNAPSHOT erbt die Bibliotheken vom neuesten Release desselben Moduls, nicht dessen braucht. */
    @Test
    void snapshotErbtStuecklisteVomRelease() {
        System.setProperty(ModulAuswahl.SNAPSHOTS_PROPERTY, "true");
        String sha = "a".repeat(64);
        java.net.URI idx = java.net.URI.create("https://m.example/index.txt");
        ModulAuswahl.Zeile rel = new ModulAuswahl.Zeile("modul", NAME, "3.3.0", "3.0.0", "b".repeat(64), null,
                List.of(NAME + "-api:3.3.0"), List.of("org.example:lib:1.2.0@" + sha), "b.jar", "sig", "modules", idx);
        ModulAuswahl.Zeile bib = new ModulAuswahl.Zeile("bib", "org.example:lib", "1.2.0", null, null, null,
                List.of(), List.of(), "lib/lib-1.2.0.jar", null, "modules", idx);
        List<ModulAuswahl.Zeile> z = ModulAuswahl.aufloesen(List.of(new ModulAuswahl.Wahl(NAME, VERSION)),
                new ModulAuswahl.Angebot(List.of(rel, bib), Map.of()), List.of(), huelle, true);
        assertThat(z).hasSize(2);
        assertThat(z.get(0).version()).isEqualTo(VERSION);
        assertThat(ModulAuswahl.istSnapshot(z.get(0))).isTrue();
        assertThat(z.get(0).bibliotheken()).containsExactly("org.example:lib:1.2.0@" + sha);
        assertThat(z.get(0).braucht()).isEmpty(); // Lauf 2273: braucht des Releases fuehrte zu Versionskonflikten
        assertThat(z.get(1).name()).isEqualTo("org.example:lib");
        assertThat(z.get(1).sha256()).isEqualTo(sha);
    }
}
