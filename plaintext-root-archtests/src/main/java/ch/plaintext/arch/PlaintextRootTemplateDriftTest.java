/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drift guard for the files of {@code plaintext-root-template} that a consumer may carry as its
 * own copy instead of the dependency (Karte 1077 decision 4, widened by Karte 1088).
 *
 * <p><b>The situation.</b> {@code plaintext-root-template} ships 42 files under
 * {@code src/main/resources} that every plaintext-root application depends on. A consumer may
 * replace the template artifact by its own theme artifact ({@code plaintext-oblique-theme}, an
 * ESTV/Bund-branded ERSATZ per its own POM) and carries a <b>copy</b> of those same 42 paths.
 * Byte-identical the day the copy is made, and nobody would notice the day that stops being true:
 * the copy keeps rendering, only without the corrections root made in the meantime. Its own POM
 * says what that costs: "on a root update the 47 files have to be compared" (42 shared + 5 of its
 * own). Karte 1088 found the drift had already happened, unnoticed, for 17 of the 42 — this class
 * is the guard against it happening again silently.</p>
 *
 * <p><b>Not all 42 files carry the same rule.</b> 35 of them must stay byte-identical forever —
 * that is what this class checks, {@link #GETEILTE_DATEIEN}. The remaining 7
 * ({@code plaintext.taglib.xml}, {@code includes/template.xhtml}, {@code includes/topbar.xhtml},
 * {@code menu.xhtml}, {@code plaintext-layout/css/layout-{light,dark}.css},
 * {@code plaintext-layout/js/layout.js}) carry a documented, permanent Oblique-specific addition
 * on top of the root content (branding, a fixed horizontal menu, no colour picker, a growl styled
 * as an Oblique banner) — a hash equal to root's would be permanently wrong for THOSE, so they are
 * deliberately NOT in this list. {@code coreit-arch-inventar-design} pins its own expected hash
 * for those 7 in its own test (no cross-repository access from here — see Karte 1088, "was das
 * nicht abdeckt" below).</p>
 *
 * <p><b>How it is checked.</b> This class carries the SHA-256 of every purely-copied shared file
 * as root released it. Every copy in reach — in the sources of the reactor the test runs in, and
 * on the class path — has to match. Two consequences, both intended:</p>
 * <ul>
 *   <li><b>In root</b> the test goes red as soon as one of the files changes. The message carries
 *       the new hash; updating the constant is part of the change. That is the price for the
 *       guard working without a copy of the files and without a cross-repository dependency. The
 *       assertion message names the known consumer copy explicitly, so whoever updates the
 *       constant is pointed at the follow-up.</li>
 *   <li><b>In a consumer</b> that ships its own copy AND has both this jar and the copy on its
 *       test class path (Surefire {@code dependenciesToScan}), the test goes red as soon as the
 *       copy differs from the root version the consumer builds against — drift becomes visible in
 *       the build instead of staying silent in production.</li>
 * </ul>
 *
 * <p><b>Was das nicht abdeckt (Karte 1088):</b> {@code coreit-arch-inventar-design} (das Repo
 * hinter {@code plaintext-oblique-theme}) bindet {@code plaintext-root-archtests} heute NICHT ein
 * — das braucht Zugriff auf den BIT-Nexus fuer {@code ch.plaintext}-Koordinaten, siehe Karte 1089.
 * Diese Klasse laeuft dort also nicht automatisch und sieht die Oblique-Kopie nie. Der Ersatz dort
 * ist ein eigenstaendiger Test im Design-Repo selbst ({@code ObliqueTemplateDriftTest}), der ohne
 * diese Abhaengigkeit auskommt, aber root-seitige Aenderungen nur erkennt, wenn seine eigene
 * Hash-Tabelle von Hand nachgezogen wird — automatisch verkettet sind die beiden Tests nicht.</p>
 *
 * <p><b>Why a hash and not the files themselves.</b> A second copy inside this module would be
 * the very duplication the test is meant to expose; a build-time copy from the sibling module
 * would be one more mechanism to understand before the test can be trusted. A hash is a fact
 * that fits on one line and needs nothing but the file.</p>
 *
 * <p>Line endings are normalised before hashing, so a checkout with CRLF does not count as
 * drift. Content is compared byte for byte otherwise — a changed comment is a change. Binary
 * files (icons, favicon) go through the same UTF-8 round trip as text files; that is lossy for
 * them, but consistent on both sides of every comparison, so equality still means "same bytes".
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@Tag(ReactorLayout.NUR_APP)
class PlaintextRootTemplateDriftTest {

    /** Karte 1604: nur in einer App sinnvoll; in einem Modul-Repo uebersprungen, mit Grund. */
    @BeforeEach
    void nurInEinerApp() {
        assumeFalse(ReactorLayout.modulRepo(), "Modul-Repo: prueft Kopien der plaintext-root-template-Dateien in einer Anwendung; ein Modul fuehrt keine.");
    }

    private static final String RESOURCES_SUFFIX = "src/main/resources";

    /**
     * The 35 purely-copied shared files (of 42 total; the other 7 carry a documented permanent
     * Oblique addition, see class Javadoc) and their SHA-256 as released by root. Regenerate
     * after a change with {@code tr -d '\r' < <datei> | sha256sum} — or take the value from the
     * failing assertion.
     */
    /**
     * Erweiterungspunkte: Dateien, die eine App <b>absichtlich</b> mit einer eigenen Fassung
     * ueberschattet. Sie duerfen NICHT in {@link #GETEILTE_DATEIEN} stehen.
     *
     * <p><b>Warum es diese Liste gibt (Karte 1088, Nachtrag 07.09.2026).</b>
     * {@code includes/app-template-extra.xhtml} war zunaechst mitgeprueft. root liefert dort eine
     * leere Vorgabe, und der Kommentar in der Datei sagt woertlich, was gemeint ist: <i>„An app
     * that wants to show something here (e.g. schuetu's language switcher) puts a file of the same
     * name on its own classpath."</i> Genau das tut schuetu — mit dem Sprachumschalter, gemessen
     * am 07.09.2026:
     *
     * <pre>
     *   root    …/includes/app-template-extra.xhtml   sha256 d16547aa…  (leere Vorgabe, 4 Zeilen)
     *   schuetu …/includes/app-template-extra.xhtml   sha256 5a2643db…  (85 Zeilen, Umschalter)
     * </pre>
     *
     * Da {@link #fundstellen(String)} <i>jede</i> Kopie im Klassenpfad prueft, waere schuetus Build
     * rot geworden, sobald schuetu auf 1.675.0 oder neuer bumpt — fuer ein Verhalten, das root
     * selbst vorsieht. Ein Waechter, der die vorgesehene Benutzung als Fehler meldet, wird
     * abgeschaltet statt befolgt; deshalb steht der Hook hier und nicht dort.
     *
     * <p>Geprueft wurde das nicht geraten: alle 35 Pfade der Prueflliste wurden in app, guild,
     * schuetu und iot gesucht (Positivkontrolle: in root selbst 35 von 35 gefunden, die Suche
     * greift also). Genau eine eigene Kopie existiert — schuetus app-template-extra.xhtml.
     */
    static final Set<String> UEBERSCHATTBARE_HOOKS =
            Set.of("META-INF/resources/includes/app-template-extra.xhtml");

    /*
     * Karte 1548: die neuen Dateien der UI-2-Grundlage (css/layout.css, js/ui-grundlage.js, die
     * Tags tabelle/seitenkopf/chip/filter) stehen bewusst NICHT in dieser Liste: der Test meldet
     * eine geteilte Datei ohne jede Kopie als Fehler, und eine Oblique-Kopie, die sie noch nicht
     * hat, waere damit beim naechsten root-Bump rot — fuer Dateien, die keine Bestandsseite
     * braucht. Aufnehmen, sobald die Kopie sie uebernommen hat.
     */
    private static final Map<String, String> GETEILTE_DATEIEN = new LinkedHashMap<>();

    static {
        GETEILTE_DATEIEN.put("META-INF/tags/tableSettings.xhtml",
                "acb14783e39c7a270415d09ee2ffaf2be9bad9369b5a28a1eb7b8cc734b4fcb6");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/js/table-settings.js",
                "4b8201fbb6b35928119094c4788e9989c4b94f8c7389421beb1d79385e3e3223");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/table-settings.css",
                "48160571a98591d0fdb371e19b025f0abc19b4c7d7713f0cf0408c1147633bc1");
        GETEILTE_DATEIEN.put("META-INF/resources/includes/config.xhtml",
                "2843b2c0d4b64bf64270096d3c19df00020b064a6dc8636e5b8e75f2ad929048");
        GETEILTE_DATEIEN.put("META-INF/resources/includes/footer.xhtml",
                "2ffd4d0f0b7fcd351c81d48293981695ae528c82d2425ca03ab36e10845c8da2");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/button-spacing.css",
                "e3093936dfc1cb009364665cc97a5db21ae85f018b6d9f6ec9c3aacdbe3ea57e");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-avocado.css",
                "059c6f5be82cfdbf994fbfff0089026b6256f2d4dd764fe73d7ebe2080b1f260");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-blue.css",
                "4ed459b2e4538283a1d09a242b8fcfe38d5042cb1f3db9a5401fab7ef148635b");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-green.css",
                "1ce6ae95c2c9c7970f812cfa893974a8417f76696bf7bf711543c2252fbd5eda");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-orange.css",
                "b99f215d454f31a7b80fea638db45c1cc768c8d851abc651dad7020e9f63d332");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-purple.css",
                "42bd6b6ff11eb07335450c7a1bedd0be642dcce5b3bc2f15731ed6ef302cdf96");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-red.css",
                "da4c0be2c5356928cb229cae324989dbe254de981a64c9c363708e07fcb71f69");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-turquoise.css",
                "ddef80955ca2e4f98fbf92c78a892033ad0962fcf5996b45556b58cccf33e2fa");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/colors/color-yellow.css",
                "7653a6dac2f5dee1bea8abcc0b7169b50c06be6e0cb5e73e63c4987f31c06782");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/mobile-responsive.css",
                "7c31e7c9b4b0105193073a377e4baa6478b4743975904859169dfc77d82122ce");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/primeflex.min.css",
                "eb6819b24b9489c43b9e86f5fb8c49baef36c85eb71377d6930387157cc180c9");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/css/primeicons.css",
                "7bf62eaa59ac915dbed62bc833e795cfefda94cfa1a3b414832ca81e117f756b");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/icons/primeicons.eot",
                "b126172a6d3687866735284d17d8df1a28ab039a75afb39f952461815a5cca31");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/icons/primeicons.svg",
                "2ab98f70e1f0b8ca2820d90f025f3900cdbc92b9f088baef77939d3e98876aff");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/icons/primeicons.ttf",
                "4af92916c6c0193fda8575232c68f53e9a4e54714018c98c0189379d90bb4756");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/icons/primeicons.woff",
                "f64855a136fd830ec8b7b38c046c101d7595e91cf4e008ad5e94b9529a5153d8");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/images/favicon.ico",
                "07836b4eebb662f33d1e889673dd9589b7f7ef77af73d59359c518b805c259b9");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/js/config.js",
                "6c5be97120a2740160d5655338769016f37588bea4d2a8befe79ca052251ada0");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/js/global-search.js",
                "020d5379125f0285ca9220f638f29c5ae92837a87f1dafae11ff30469671e4d3");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/js/menu.js",
                "2726010d8ea0c0abf1adbdc86fbfba826ecb6604f8971b36f2578259dc841145");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/js/primefaces-fixes.js",
                "38e3e18c6625d884f97be2f2e42e90a898bd10584d15680e210092df44d0d525");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/js/pushstate.js",
                "ff84eff15a1bfa8ccec5234e3b965c9db65e5042241fe46915bd77a5b366b5d5");
        GETEILTE_DATEIEN.put("META-INF/resources/plaintext-layout/js/topbar.js",
                "2369f7e76dc883e5b42334a86281db088700673e3e5d79e4c0c3fb79cf7865cb");
        GETEILTE_DATEIEN.put("META-INF/resources/primefaces-plaintext/theme.css",
                "39f7efe0fc2eff1aa9e2799a0567590d9c927be1a02423c7eaf90f1a271f1abc");
        GETEILTE_DATEIEN.put("META-INF/tags/colAmount.xhtml",
                "366d41687171276e33aa4ae6cb69c2dc1eb9e3a9e861adc81bf7249c1f10e72c");
        GETEILTE_DATEIEN.put("META-INF/tags/colDate.xhtml",
                "554aa2d3757f15449061ddc3802c21d4c7a6c0808114f0528336640591f2e452");
        GETEILTE_DATEIEN.put("META-INF/tags/colText.xhtml",
                "9576055667ec8af3b8e2d83ab85534de8bbe4cd063069cc7ccf4447c5e88d699");
        GETEILTE_DATEIEN.put("META-INF/tags/deleteButton.xhtml",
                "5c906df524b1cefb89f406829dbfd742e71e116924510edeb4d1e491951084d7");
        GETEILTE_DATEIEN.put("META-INF/tags/table.xhtml",
                "5e8bcef163c5b8044edd84acb3b6ec231d515b3fa644275903c38caa234158f8");
    }

    /** One copy of a shared file: where it was found and what it hashes to. */
    private record Fundstelle(String ort, String sha256) {
    }

    @Test
    @DisplayName("Jede Kopie der 34 unveraendert geteilten plaintext-root-template-Dateien entspricht dem Stand von root")
    void kopienEntsprechenRoot() {
        List<String> fehler = new ArrayList<>();
        int geprueft = 0;
        for (Map.Entry<String, String> geteilt : GETEILTE_DATEIEN.entrySet()) {
            String pfad = geteilt.getKey();
            String erwartet = geteilt.getValue();
            List<Fundstelle> kopien = fundstellen(pfad);
            if (kopien.isEmpty()) {
                // Positive control: a guard that finds nothing must not pass as green.
                fehler.add(pfad + ": keine Kopie gefunden — weder in einem src/main/resources des Reactors "
                        + "noch auf dem Klassenpfad. Fehlt plaintext-root-template (oder das Ersatz-Artefakt) "
                        + "im Test-Klassenpfad?");
                continue;
            }
            for (Fundstelle kopie : kopien) {
                geprueft++;
                if (!erwartet.equals(kopie.sha256())) {
                    fehler.add(pfad + " in " + kopie.ort() + ": SHA-256 " + kopie.sha256()
                            + " statt " + erwartet + " (Stand von root).");
                }
            }
        }
        int kopien = geprueft;
        assertTrue(fehler.isEmpty(), () -> "Geteilte Dateien von plaintext-root-template weichen ab (" + kopien
                + " Kopien geprueft):\n  " + String.join("\n  ", fehler)
                + "\n\nIn root: die Datei wurde geaendert — den Hash in PlaintextRootTemplateDriftTest "
                + "nachfuehren, das gehoert zur Aenderung. Bekannter Konsument mit eigener Kopie: "
                + "coreit-arch-inventar-design (Artefakt plaintext-oblique-theme) — dort ebenfalls "
                + "nachziehen (Karte 1088), auch wenn diese Klasse das Repo nicht selbst sieht.\n"
                + "In einer App mit eigener Kopie (plaintext-oblique-theme): die Kopie ist gegenueber der "
                + "eingebundenen root-Version abgedriftet — aus plaintext-root-template neu uebernehmen, "
                + "sonst fehlen ihr die Korrekturen von root.");
    }

    /**
     * Haelt die Entscheidung aus Karte 1088 fest: ein Erweiterungspunkt darf nicht in die
     * Prueflliste zurueckwandern. Ohne diesen Test waere die Korrektur eine Fussnote, die beim
     * naechsten Nachtragen von Hashes wieder verschwindet — und schuetus Build faellt dann nicht
     * hier, sondern erst beim naechsten root-Bump auf, weit weg von der Ursache.
     */
    @Test
    @DisplayName("Ein ueberschattbarer App-Hook steht nicht in der Prueflliste")
    void hooksStehenNichtInDerPruefliste() {
        List<String> falschEingetragen = UEBERSCHATTBARE_HOOKS.stream()
                .filter(GETEILTE_DATEIEN::containsKey)
                .sorted()
                .toList();
        assertTrue(falschEingetragen.isEmpty(),
                "Diese Dateien sind Erweiterungspunkte — eine App ueberschattet sie absichtlich mit "
                        + "einer eigenen Fassung (heute: schuetus Sprachumschalter in "
                        + "app-template-extra.xhtml). Stehen sie in GETEILTE_DATEIEN, faerbt dieser "
                        + "Waechter den Build jeder solchen App rot, sobald sie root bumpt — fuer "
                        + "genau das Verhalten, das root selbst vorsieht:\n  "
                        + String.join("\n  ", falschEingetragen));
    }

    /**
     * Positivkontrolle zur Liste selbst: sie darf nicht leer sein und muss auf Dateien zeigen, die
     * es in root wirklich gibt. Eine Hook-Liste mit einem Tippfehler im Pfad wuerde sonst als
     * „alles gut" durchgehen und die eigentliche Absicherung stillschweigend abschalten.
     */
    @Test
    @DisplayName("Die Hook-Liste zeigt auf Dateien, die es gibt")
    void hookListeIstBelastbar() {
        assertFalse(UEBERSCHATTBARE_HOOKS.isEmpty(), "Die Hook-Liste ist leer — dann prueft der Test darueber nichts.");
        for (String hook : UEBERSCHATTBARE_HOOKS) {
            assertFalse(fundstellen(hook).isEmpty(),
                    "Kein Fund fuer den Hook " + hook + " — der Pfad stimmt nicht (mehr), und die "
                            + "Ausnahme greift ins Leere.");
        }
    }

    /** All copies of one shared file: reactor sources first, then everything the class path offers. */
    private static List<Fundstelle> fundstellen(String pfad) {
        List<Fundstelle> gefunden = new ArrayList<>();
        for (Path root : ReactorLayout.sourceRoots(RESOURCES_SUFFIX)) {
            Path datei = root.resolve(pfad);
            if (Files.isRegularFile(datei)) {
                try {
                    gefunden.add(new Fundstelle(ReactorLayout.relativ(datei), sha256(Files.readAllBytes(datei))));
                } catch (IOException e) {
                    throw new UncheckedIOException("Datei nicht lesbar: " + datei, e);
                }
            }
        }
        try {
            Enumeration<URL> urls = Thread.currentThread().getContextClassLoader().getResources(pfad);
            while (urls.hasMoreElements()) {
                URL url = urls.nextElement();
                // A reactor module's target/classes shows up here as well as under src — that is
                // two copies of the same content and counts twice; harmless, and honest.
                try (InputStream in = url.openStream()) {
                    gefunden.add(new Fundstelle(url.toString(), sha256(in.readAllBytes())));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Klassenpfad nach " + pfad + " nicht durchsuchbar", e);
        }
        return gefunden;
    }

    /** SHA-256 over the content with CRLF folded to LF. */
    static String sha256(byte[] roh) {
        String text = new String(roh, StandardCharsets.UTF_8).replace("\r\n", "\n");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 nicht verfuegbar", e);
        }
    }
}
