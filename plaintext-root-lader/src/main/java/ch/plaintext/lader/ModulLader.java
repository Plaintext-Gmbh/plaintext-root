/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.lader;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

/**
 * Laufzeit-Module Schritt 2 (Karte 1513, Konzept 1503): bereitet vor dem Start der Huelle die Modul-Jars
 * vor und uebergibt an Spring Boot.
 *
 * <p>Start: {@code java -cp app.jar:plaintext-root-lader.jar ch.plaintext.lader.ModulLader}
 * <ol>
 *   <li>Notfall-Schalter gesetzt ({@code PLAINTEXT_MODULE=aus} oder Datei {@code NOTFALL-AUS} im
 *       Modulverzeichnis) oder keine {@code module.yaml}: Start wie heute ({@code JarLauncher}), keine
 *       Modul-Klasse, kein Netz.</li>
 *   <li>Sonst: jedes Jar muss im Cache mit passendem sha256 liegen oder wird von der festen Quelle geholt
 *       und erst nach bestandener Pruefung in den Cache gelegt. Ein Fehler bricht den Start ab, nie wird
 *       ein Modul still ausgelassen (PFLICHT-Anbieter fehlten sonst erst zur Laufzeit).</li>
 *   <li>{@code loader.path} = genau diese Jars, dann {@code PropertiesLauncher}. Vorher laeuft keine
 *       Modul-Klasse.</li>
 * </ol>
 *
 * <p>Die Datei {@code NOTFALL-AUS} wirkt mit einem einfachen Neustart des einen Containers: anders als
 * eine Umgebungsvariable (env_file wird von {@code docker restart} nicht neu gelesen) braucht sie kein
 * {@code --force-recreate}, also keine Neustart-Kaskade ueber {@code depends_on}.
 */
public final class ModulLader {

    public static final String VERZEICHNIS_ENV = "PLAINTEXT_MODULE_VERZEICHNIS";
    public static final String STANDARD_VERZEICHNIS = "/data/module";
    static final String NOTFALL_ENV = "PLAINTEXT_MODULE";
    public static final String NOTFALL_DATEI = "NOTFALL-AUS";
    public static final String KONFIG = "module.yaml";
    public static final String KONFIG_VORHER = "module.yaml.vorher";

    /** Manifest-Attribute des Huellen-Exec-Jars (gesetzt im pom von plaintext-root-webapp). */
    static final String ATTR_VERSION = "Plaintext-Root-Version";
    static final String ATTR_KOMPATIBEL_AB = "Plaintext-Root-Kompatibel-Ab";

    static final String JAR_LAUNCHER = "org.springframework.boot.loader.launch.JarLauncher";
    static final String PROPERTIES_LAUNCHER = "org.springframework.boot.loader.launch.PropertiesLauncher";
    /** Karte 1743 (Sonar java:S1192): Log-Bestandteil vor der Modulnamensliste, an vier Stellen gleich. */
    private static final String BEREIT_LOG = " Module bereit: ";
    /** Diese Zeile liest {@code lader-trocken}, darum nicht umformulieren. */
    private static final String NICHT_ANWENDBAR_LOG = "AUSWAHL NICHT ANWENDBAR: ";
    private static final String UNLESBAR_LOG = " unlesbar (";

    /**
     * Version der Huelle, aelteste root-Version, gegen die ein Modul gebaut sein darf, und das Exec-Jar
     * (fuer die Klassen-Duplikat-Pruefung, Karte 1514).
     */
    public record Huelle(String version, String kompatibelAb, Path archiv) {
    }

    private final Path verzeichnis;
    private final ModulQuelle quelle;
    private final String notfallEnv;
    private final Huelle huelle;
    private final Path konfigVerzeichnis;
    private final Path eingebettet;
    private final Path auswahlVerzeichnis;
    /** Karte 2634/2628: bricht den Start ab und darf von keinem Rueckfall-Zweig geschluckt werden. */
    static final class StartAbbruch extends IllegalStateException {
        StartAbbruch(String meldung) {
            super(meldung);
        }
    }

    /** Karte 2626: {@code name:version} des letzten erfolgreichen {@code module.yaml}-Wegs (fuer status.txt). */
    private List<String> konfigGeladen = List.of();

    ModulLader(Path verzeichnis, ModulQuelle quelle, String notfallEnv, Huelle huelle) {
        this(verzeichnis, quelle, notfallEnv, huelle, verzeichnis.resolve("kein-konfig-verzeichnis"), null);
    }

    /** Karte 1608: mit Instanz-Konfig ({@code module-quellen.txt}) und Verzeichnis eingebetteter Module. */
    ModulLader(Path verzeichnis, ModulQuelle quelle, String notfallEnv, Huelle huelle, Path konfigVerzeichnis,
               Path eingebettet) {
        this(verzeichnis, quelle, notfallEnv, huelle, konfigVerzeichnis, eingebettet, verzeichnis);
    }

    /** Karte 1618: mit eigenem Verzeichnis der Auswahl (gemeinsam fuer beide blue/green-Slots). */
    ModulLader(Path verzeichnis, ModulQuelle quelle, String notfallEnv, Huelle huelle, Path konfigVerzeichnis,
               Path eingebettet, Path auswahlVerzeichnis) {
        this.auswahlVerzeichnis = auswahlVerzeichnis == null ? verzeichnis : auswahlVerzeichnis;
        this.verzeichnis = verzeichnis;
        this.quelle = quelle;
        this.notfallEnv = notfallEnv;
        this.huelle = huelle;
        this.konfigVerzeichnis = konfigVerzeichnis;
        this.eingebettet = eingebettet;
    }

    public static void main(String[] args) throws Throwable {
        if (args.length > 0 && "--rollen".equals(args[0])) {
            rollenAufruf(args);
            return;
        }
        if (args.length > 0 && "--einbetten".equals(args[0])) {
            einbettenAufruf(args);
            return;
        }
        Path verzeichnis = Path.of(envOder(VERZEICHNIS_ENV, STANDARD_VERZEICHNIS));
        List<Path> jars;
        try {
            jars = new ModulLader(verzeichnis, new ModulQuelle(), System.getenv(NOTFALL_ENV), huelleAusManifest(),
                    Path.of(envOder(ModulAuswahl.KONFIG_ENV, ModulAuswahl.STANDARD_KONFIG)),
                    Path.of(envOder(ModulAuswahl.EINGEBETTET_ENV, ModulAuswahl.STANDARD_EINGEBETTET)),
                    Path.of(envOder(ModulAuswahl.AUSWAHL_VERZEICHNIS_ENV, verzeichnis.toString())))
                    .vorbereiten();
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            System.err.println("[modul-lader] START ABGEBROCHEN: " + ex.getMessage());
            System.err.println("[modul-lader] Notfall: Datei " + verzeichnis.resolve(NOTFALL_DATEI)
                    + " anlegen (oder " + NOTFALL_ENV + "=aus) und neu starten - die Huelle startet dann ohne Module.");
            System.exit(1);
            return;
        }
        rollenLog(jars).forEach(ModulLader::log);
        starten(jars, args);
    }

    private static void rollenAufruf(String[] args) {
        if (args.length < 2) {
            System.err.println("Aufruf: java -jar plaintext-root-lader.jar --rollen <modul.jar>...");
            System.exit(2);
        }
        List<Path> jars = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            jars.add(Path.of(args[i]));
        }
        boolean ok = true;
        for (String zeile : rollenTabelle(jars)) {
            System.out.println(zeile);
            ok &= !zeile.startsWith(UNLESBAR);
        }
        System.exit(ok ? 0 : 1);
    }

    private static void einbettenAufruf(String[] args) {
        if (args.length != 4) {
            System.err.println("Aufruf: java -cp app.jar:lader.jar " + ModulLader.class.getName()
                    + " --einbetten <auswahl.yaml> <module-quellen.txt> <zielverzeichnis>");
            System.exit(2);
        }
        try {
            einbetten(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]), new ModulQuelle(), huelleAusManifest());
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            System.err.println("[modul-lader] EINBETTEN ABGEBROCHEN: " + ex.getMessage());
            System.exit(1);
        }
    }

    /** @return die Umgebungsvariable, oder {@code standard}, wenn sie fehlt oder leer ist */
    private static String envOder(String name, String standard) {
        String wert = System.getenv(name);
        return wert == null || wert.isBlank() ? standard : wert;
    }

    private static final String UNLESBAR = "# UNLESBAR ";

    /**
     * Karte 2377 ROOT-8: welche Rollen die geprüften Jars mitbringen, eine Zeile je Jar. Ein fehlendes oder kaputtes
     * Manifest ist nur ein Hinweis, kein Fehler: der Start hängt nicht daran.
     */
    static List<String> rollenLog(List<Path> jars) {
        List<String> ret = new ArrayList<>();
        for (Path jar : jars) {
            try {
                var m = ModulManifest.lesen(jar);
                if (m.isEmpty()) {
                    ret.add(jar.getFileName() + ": kein Modul-Manifest (" + ModulManifest.PFAD + "), Rollen unbekannt");
                    continue;
                }
                ModulManifest mm = m.get();
                ret.add(mm.modul() + " " + (mm.version() == null ? "?" : mm.version()) + ": Rollen "
                        + (mm.rollen().isEmpty() ? "keine" : mm.rollen().stream()
                        .map(r -> r.name() + " (" + r.art() + (r.ohneUmgehung() ? ", ohne Umgehung" : "") + ")")
                        .collect(Collectors.joining(", "))));
            } catch (RuntimeException ex) {
                ret.add(jar.getFileName() + ": Modul-Manifest unlesbar (" + ex.getMessage() + ")");
            }
        }
        return ret;
    }

    /**
     * Karte 2377 ROOT-8, {@code --rollen}: die Vereinigung der Rollen als Tabelle (Tab-getrennt), je Jar ohne Manifest
     * eine Hinweiszeile mit {@code #}; ein unlesbares Jar beginnt mit {@value #UNLESBAR}.
     */
    static List<String> rollenTabelle(List<Path> jars) {
        List<String> ret = new ArrayList<>();
        ret.add("modul\tversion\tauthority\tart\tohneUmgehung\tbeschreibung");
        for (Path jar : jars) {
            try {
                var m = ModulManifest.lesen(jar);
                if (m.isEmpty()) {
                    ret.add("# " + jar.getFileName() + ": kein Modul-Manifest (" + ModulManifest.PFAD + ")");
                    continue;
                }
                ModulManifest mm = m.get();
                for (ModulManifest.Rolle r : mm.rollen()) {
                    ret.add(mm.modul() + "\t" + (mm.version() == null ? "" : mm.version()) + "\t" + r.authority() + "\t"
                            + r.art() + "\t" + r.ohneUmgehung() + "\t" + r.beschreibung().replace('\t', ' ').replace('\n', ' '));
                }
            } catch (RuntimeException ex) {
                ret.add(UNLESBAR + jar + ": " + ex.getMessage());
            }
        }
        return ret;
    }

    /**
     * Karte 1515: prueft eine Konfig mit genau dem Parser, den der Lader beim Start nimmt (Format, Muster,
     * Stueckliste). Fuer die Modul-Ansicht, BEVOR sie die Datei im PV schreibt.
     *
     * @return {@code name:version} je Eintrag, Module und Bibliotheken
     * @throws IllegalArgumentException mit der Meldung des Laders, wenn er die Konfig ablehnen wuerde
     */
    public static List<String> konfigPruefen(String text) {
        return ModulKonfig.parsen(text, KONFIG).stream()
                .map(e -> e.name() + ":" + e.version() + (e.bibliothek() ? " (Bibliothek)" : ""))
                .toList();
    }

    /** Liefert die Jars fuer {@code loader.path}; leer = Start ohne Module. */
    List<Path> vorbereiten() throws IOException, InterruptedException {
        if ("aus".equalsIgnoreCase(notfallEnv == null ? null : notfallEnv.strip())
                || Files.exists(verzeichnis.resolve(NOTFALL_DATEI))) {
            log("Notfall-Schalter aktiv: Start ohne Module (" + NOTFALL_ENV + "=aus bzw. "
                    + verzeichnis.resolve(NOTFALL_DATEI) + ")");
            return List.of();
        }
        Path auswahl = auswahlVerzeichnis.resolve(ModulAuswahl.AUSWAHL);
        boolean hatEingebettet = eingebettet != null && Files.isRegularFile(eingebettet.resolve(ModulAuswahl.EINGEBETTET_INDEX));
        if (hatEingebettet || Files.isRegularFile(auswahl)) {
            ModulAuswahl.Quellen q = ModulAuswahl.quellenLesen(konfigVerzeichnis.resolve(ModulAuswahl.QUELLEN));
            if (hatEingebettet && !(q.eingebettetUeberschreibbar() && Files.isRegularFile(auswahl))) {
                if (Files.isRegularFile(auswahl)) {
                    log("Laufzeit-Auswahl " + auswahl + " ignoriert: eingebettete Module haben Vorrang (in "
                            + ModulAuswahl.QUELLEN + " 'eingebettet ueberschreibbar' setzen, um das zu aendern)");
                }
                return eingebettetLaden(q);
            }
            if (hatEingebettet) {
                log("eingebettete Module uebersteuert: Laufzeit-Auswahl gilt ('eingebettet ueberschreibbar')");
            }
            return auswahlLaden(mitUiQuellen(q), auswahl);
        }
        // Karte 2626: bewusst ohne Auswahl ist module.yaml der Sollstand -> status.txt OK, damit der Waechter
        // (Karte 2623) auch Instanzen ohne Auswahl (folien, shorts) vor dem Umschalten pruefen kann.
        List<Path> jars = konfigLaden();
        if (Files.isRegularFile(verzeichnis.resolve(KONFIG))) {
            ModulAuswahl.statusSchreibenKonfig(verzeichnis, "OK", null, konfigGeladen);
        }
        return jars;
    }

    /** Karte 2408: eine kaputte {@code quellen-ui.txt} (schreibt die App) darf den Start nie kippen: ohne sie weiter. */
    private ModulAuswahl.Quellen mitUiQuellen(ModulAuswahl.Quellen q) {
        try {
            return ModulAuswahl.mitUiQuellen(q, auswahlVerzeichnis);
        } catch (Exception ex) {
            log(ModulAuswahl.QUELLEN_UI + UNLESBAR_LOG + ex.getMessage() + "): ohne Quellen aus der Oberflaeche");
            return q;
        }
    }

    /** Der {@code module.yaml}-Weg (ohne Auswahl, und Karte 1618 als Rueckfall beim ersten Start). */
    private List<Path> konfigLaden() throws IOException, InterruptedException {
        konfigGeladen = List.of();
        Path konfig = verzeichnis.resolve(KONFIG);
        if (!Files.isRegularFile(konfig)) {
            log("keine " + konfig + ": Start ohne Module");
            return List.of();
        }
        List<ModulKonfig.Eintrag> soll = ModulKonfig.lesen(konfig);
        if (soll.isEmpty()) {
            log(konfig + " ohne Module: Start ohne Module");
            return List.of();
        }
        kompatibilitaetPruefen(soll);

        Path cache = verzeichnis.resolve("cache");
        Files.createDirectories(cache);
        List<Path> jars = new ArrayList<>();
        for (ModulKonfig.Eintrag e : soll) {
            jars.add(bereitstellen(e, cache));
        }
        ModulPruefung.pruefen(soll, jars, huelle.archiv());
        aufraeumen(cache, soll);
        konfigGeladen = soll.stream().map(e -> e.name() + ":" + e.version()).toList();
        log(jars.size() + BEREIT_LOG
                + soll.stream().map(e -> e.name() + ":" + e.version()).collect(Collectors.joining(", ")));
        return jars;
    }

    /** Karte 1608: eingebettete Module (festes Image); jeder Fehler bricht den Start ab. */
    private List<Path> eingebettetLaden(ModulAuswahl.Quellen q) throws IOException, InterruptedException {
        Path index = eingebettet.resolve(ModulAuswahl.EINGEBETTET_INDEX);
        List<ModulAuswahl.Zeile> zeilen = ModulAuswahl.indexParsen(Files.readString(index), index.toString(), index.toUri());
        List<Path> jars = pruefenUndBereitstellen(zeilen, q, eingebettet, false);
        log("eingebettete Module (" + eingebettet + "): " + jars.size() + BEREIT_LOG + namen(zeilen));
        return jars;
    }

    /**
     * Karte 1608: Auswahl aus den Registries; scheitert das, gilt der letzte gute Stand ({@code stand.txt}),
     * erneut gegen Signatur und sha256 geprueft. Ist auch der ungueltig: Start ohne Module.
     */
    private List<Path> auswahlLaden(ModulAuswahl.Quellen q, Path auswahl) throws IOException, InterruptedException {
        Path cache = verzeichnis.resolve("cache");
        Path stand = verzeichnis.resolve(ModulAuswahl.STAND);
        java.util.Map<String, String> ausgerollt = ausgerollt();
        try {
            List<ModulAuswahl.Wahl> wahl = mitAusgerollterVersion(
                    ModulAuswahl.auswahlParsen(Files.readString(auswahl), auswahl.toString()), ausgerollt);
            List<String> fehlend = nichtAusgewaehlt(ausgerollt, wahl);
            if (!fehlend.isEmpty()) {
                log("ACHTUNG: ausgerollt (" + KONFIG + "), aber NICHT in der Auswahl und darum nicht geladen: " + fehlend
                        + " - hat eines davon Migrationen in der DB, bricht Flyway den Start ab (Karte 2343)");
            }
            huellePruefen();
            ModulAuswahl.Angebot angebot = wahl.isEmpty() ? new ModulAuswahl.Angebot(List.of(), java.util.Map.of())
                    : ModulAuswahl.angebot(q, quelle);
            // Karte 2593: Module des ausgerollten App-Jars zuerst; bei einem Versionskonflikt faellt das spaeter gewaehlte raus.
            wahl = new ArrayList<>(wahl);
            wahl.sort(java.util.Comparator.comparing(w -> !ausgerollt.containsKey(w.name())));
            List<String> ausgelassen = new ArrayList<>();
            List<ModulAuswahl.Zeile> zeilen = ModulAuswahl.aufloesen(wahl, angebot, q.schluessel(), huelle, true, ausgelassen);
            Files.createDirectories(cache);
            zeilen = ohneHuellenDubletten(zeilen, q, cache, ausgelassen);
            List<Path> jars = pruefenUndBereitstellen(zeilen, q, cache, true);
            ModulAuswahl.atomarSchreiben(stand, ModulAuswahl.indexText(zeilen, "letzter guter Stand, geschrieben vom ModulLader"));
            Set<String> behalten = new HashSet<>();
            zeilen.forEach(z -> behalten.add(z.dateiname()));
            cacheAufraeumen(cache, behalten);
            List<String> gruende = new ArrayList<>();
            if (!ausgelassen.isEmpty()) {
                gruende.add("ausgelassen (Versionskonflikt, passt nicht zur Huelle oder SNAPSHOT abgelehnt): " + String.join("; ", ausgelassen));
            }
            if (!angebot.fehler().isEmpty()) {
                gruende.add("Registry-Fehler (Auswahl trotzdem aufgeloest): " + angebot.fehler());
            }
            // Karte 2593: TEILWEISE macht den Deploy rot (lader-status.sh) wie ein Rueckfall, die uebrigen Module laufen.
            ModulAuswahl.statusSchreiben(verzeichnis, ausgelassen.isEmpty() ? "OK" : "TEILWEISE",
                    gruende.isEmpty() ? null : String.join(" | ", gruende), zeilen);
            log("Auswahl: " + jars.size() + BEREIT_LOG + namen(zeilen));
            return jars;
        } catch (InterruptedException ex) {
            throw ex;
        } catch (ModulAuswahl.VersionFehlt ex) {
            if (!abbrechen(ex, q, ausgerollt)) {
                log(NICHT_ANWENDBAR_LOG + ex.getMessage() + " - starte mit dem letzten guten Stand");
                return letzterGuterStandOderRueckfall(q, cache, stand, ex.getMessage(), ausgerollt);
            }
            // Karte 2981: kein Rueckfall (jeder aeltere Stand scheitert an Flyway, Neustartschleife). Abbruch vor Spring;
            // der naechste Neustart startet von selbst, sobald die Registry die Version hat. Logzeile liest lader-trocken.
            log(NICHT_ANWENDBAR_LOG + ex.getMessage() + " - kein Rueckfall, Start abgebrochen (Karte 2981)");
            ModulAuswahl.statusSchreiben(verzeichnis, "AUSWAHL-FEHLT", ex.getMessage()
                    + "; kein Rueckfall (aeltere Staende scheitern an Flyway), Start abgebrochen", List.of());
            throw new StartAbbruch("Auswahl nennt eine Version, die in keiner Registry steht: " + ex.getMessage());
        } catch (Exception ex) {
            String grund = meldung(ex);
            log(NICHT_ANWENDBAR_LOG + grund + " - starte mit dem letzten guten Stand");
            return letzterGuterStandOderRueckfall(q, cache, stand, grund, ausgerollt);
        }
    }

    /**
     * Karte 2981: Abbruch nur, wenn die Registry der Wahl wirklich abgefragt wurde (nicht etwa eine noch nicht
     * vorgeladene UI-Quelle) und das ausgerollte App-Jar die Version nicht selbst mitbringt (dann traegt der
     * {@code module.yaml}-Rueckfall genau diese Version, Deploy vor dem Upload, Karte 1618).
     */
    static boolean abbrechen(ModulAuswahl.VersionFehlt ex, ModulAuswahl.Quellen q, java.util.Map<String, String> ausgerollt) {
        boolean abgefragt = ex.registry == null || q.registries().stream().anyMatch(r -> r.name().equals(ex.registry));
        boolean mitgebracht = ex.version.equals(ausgerollt.get(ex.name));
        return abgefragt && !mitgebracht;
    }

    /**
     * Karte 1743 (Sonar java:S3776): der Fallback von {@link #auswahlLaden}, in drei kleine
     * Schritte zerlegt. Scheitert die Auswahl, gilt der letzte gute Stand ({@code stand.txt}),
     * erneut gegen Signatur und sha256 geprueft. Passt der Stand nicht zum ausgerollten App-Jar
     * oder fehlt er, Rueckfall auf {@code module.yaml}; ist auch die ungueltig: Start ohne Module.
     */
    private List<Path> letzterGuterStandOderRueckfall(ModulAuswahl.Quellen q, Path cache, Path stand, String grund,
                                                       java.util.Map<String, String> ausgerollt)
            throws IOException, InterruptedException {
        java.util.Optional<String> text;
        String abweichung;
        try {
            text = ModulAuswahl.lesen(stand);
            abweichung = text.isEmpty() || ausgerollt.isEmpty() ? null
                    : abweichung(ModulAuswahl.indexParsen(text.get(), stand.toString(), stand.toUri()), ausgerollt);
        } catch (Exception ex) {
            return ohneModule(grund + "; letzter guter Stand ungueltig: " + meldung(ex));
        }
        if (text.isPresent() && abweichung == null) {
            return standLaden(q, cache, stand, text.get(), grund);
        }
        if (abweichung != null) {
            // Karte 1618: der Stand stammt aus einem frueheren Deploy dieses Slots; alte Module zum neuen
            // App-Jar waeren schlimmer als der module.yaml-Weg mit genau den ausgerollten Modulen.
            log("letzter guter Stand passt nicht zum ausgerollten App-Jar (" + abweichung + ")");
        }
        try {
            return rueckfallOhneStand(stand, grund);
        } catch (InterruptedException | StartAbbruch ex) {
            throw ex;
        } catch (Exception ex) {
            String gescheitert = grund + "; Rueckfall auf " + KONFIG + " gescheitert: " + meldung(ex);
            if (text.isEmpty()) {
                return ohneModule(gescheitert);
            }
            // Karte 2648: ist module.yaml nicht ladbar (z.B. kein Netz im Container, veraltete module.yaml), ist der
            // gepruefte letzte gute Stand trotz Abweichung besser als ein Start ohne Module.
            log(gescheitert + " - nehme den letzten guten Stand trotz Abweichung (" + abweichung + ")");
            return standLaden(q, cache, stand, text.get(), gescheitert + "; letzter guter Stand trotz Abweichung ("
                    + abweichung + ")");
        }
    }

    /** Der letzte gute Stand, erneut gegen Signatur und sha256 geprueft; ist er ungueltig: Start ohne Module. */
    private List<Path> standLaden(ModulAuswahl.Quellen q, Path cache, Path stand, String text, String grund)
            throws InterruptedException {
        try {
            List<ModulAuswahl.Zeile> zeilen = ModulAuswahl.indexParsen(text, stand.toString(), stand.toUri());
            List<Path> jars = pruefenUndBereitstellen(zeilen, q, cache, false);
            ModulAuswahl.statusSchreiben(verzeichnis, "LETZTER-GUTER-STAND", grund, zeilen);
            log("letzter guter Stand: " + jars.size() + BEREIT_LOG + namen(zeilen));
            return jars;
        } catch (InterruptedException | StartAbbruch ex) {
            throw ex;
        } catch (Exception ex) {
            return ohneModule(grund + "; letzter guter Stand ungueltig: " + meldung(ex));
        }
    }

    private List<Path> ohneModule(String grund) {
        log(grund + ": Start ohne Module");
        ModulAuswahl.statusSchreiben(verzeichnis, "OHNE-MODULE", grund, List.of());
        return List.of();
    }

    /** Karte 2648: manche Ausnahmen (z.B. ConnectException) haben keine Meldung; dann wenigstens ihr Typ statt «null». */
    static String meldung(Exception ex) {
        return ex.getMessage() == null ? ex.getClass().getName() : ex.getMessage();
    }

    /** Karte 1618 (Entscheid Daniel): erster Start mit Auswahl ohne letzten guten Stand -> Module wie vor der Umstellung aus module.yaml. */
    private List<Path> rueckfallOhneStand(Path stand, String grund) throws IOException, InterruptedException {
        if (Files.isRegularFile(verzeichnis.resolve(KONFIG))) {
            log("kein letzter guter Stand (" + stand + "): Rueckfall auf " + KONFIG);
            List<Path> jars = konfigLaden();
            if (jars.isEmpty()) {
                // Karte 2634/2628: ein Rueckfall ohne ein einziges Modul startet nicht (vor Spring und Flyway).
                String abbruch = grund + "; " + KONFIG + " ergibt keine ladbaren Module: Start abgebrochen";
                ModulAuswahl.statusSchreiben(verzeichnis, "RUECKFALL-MODULE-YAML", abbruch, List.of());
                throw new StartAbbruch("Rueckfall auf " + KONFIG + " ohne Module (" + grund + ")");
            }
            ModulAuswahl.statusSchreibenKonfig(verzeichnis, "RUECKFALL-MODULE-YAML", grund, konfigGeladen);
            return jars;
        }
        log("kein letzter guter Stand (" + stand + "), keine " + KONFIG + ": Start ohne Module");
        ModulAuswahl.statusSchreiben(verzeichnis, "OHNE-MODULE", grund, List.of());
        return List.of();
    }

    /**
     * Karte 2343 (Vorfall 17.11.2026, board fehlte in der Auswahl): Module des ausgerollten App-Jars, die die Auswahl
     * nicht nennt, als {@code name:version} in der Reihenfolge von {@code module.yaml}.
     */
    static List<String> nichtAusgewaehlt(java.util.Map<String, String> ausgerollt, List<ModulAuswahl.Wahl> wahl) {
        Set<String> gewaehlt = new HashSet<>();
        wahl.forEach(w -> gewaehlt.add(w.name()));
        return ausgerollt.entrySet().stream().filter(e -> !gewaehlt.contains(e.getKey()))
                .map(e -> e.getKey() + ":" + e.getValue()).toList();
    }

    /**
     * Karte 1618: Module aus {@code module.yaml} (schreibt {@code huelle/start.sh} bei jedem Start aus dem ausgerollten
     * App-Jar) als name -&gt; Version; leer ohne Datei oder wenn sie unlesbar ist.
     */
    private java.util.Map<String, String> ausgerollt() {
        Path konfig = verzeichnis.resolve(KONFIG);
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        if (Files.isRegularFile(konfig)) {
            try {
                ModulKonfig.lesen(konfig).stream().filter(e -> !e.bibliothek()).forEach(e -> m.put(e.name(), e.version()));
            } catch (Exception ex) {
                log(konfig + UNLESBAR_LOG + ex.getMessage() + "): Auswahl ohne ausgerollte Versionen");
                return java.util.Map.of();
            }
        }
        return m;
    }

    /**
     * Karte 1618: {@code latest} fuer ein Modul des ausgerollten App-Jars heisst dessen Version. So bringt ein Deploy
     * die neuen Module (wie bisher), ein Neustart des alten Slots (Rueckweg) zieht keine neueren nach, und ein Start vor
     * dem Hochladen in die Registry nimmt keine aelteren.
     */
    private static List<ModulAuswahl.Wahl> mitAusgerollterVersion(List<ModulAuswahl.Wahl> wahl,
                                                                   java.util.Map<String, String> ausgerollt) {
        List<ModulAuswahl.Wahl> out = new ArrayList<>();
        for (ModulAuswahl.Wahl w : wahl) {
            String v = ausgerollt.get(w.name());
            if (ModulAuswahl.LATEST.equals(w.version()) && v != null) {
                log("Auswahl " + w.name() + ": latest = ausgerollte Version " + v + " (" + KONFIG + ")");
                out.add(new ModulAuswahl.Wahl(w.name(), v, w.registry()));
            } else {
                out.add(w);
            }
        }
        return out;
    }

    /** null, wenn jedes Modul des Stands, das auch ausgerollt ist, dieselbe Version hat; sonst das erste Beispiel. */
    private static String abweichung(List<ModulAuswahl.Zeile> stand, java.util.Map<String, String> ausgerollt) {
        for (ModulAuswahl.Zeile z : stand) {
            String v = ausgerollt.get(z.name());
            if (!z.istBibliothek() && v != null && !v.equals(z.version())) {
                return z.name() + " " + z.version() + " statt " + v;
            }
        }
        return null;
    }

    /**
     * Karte 2621 (Entscheid Daniel 06.12.2026): ein Modul mit einer Klasse, die schon in der Huelle steckt (z.B. ein
     * aus root herausgeloestes Modul auf einer Huelle, die den Teil noch enthaelt), faellt laut raus, samt den Modulen,
     * die es per braucht voraussetzen; die uebrigen laden weiter (Status TEILWEISE), statt die Auswahl zu verwerfen.
     */
    private List<ModulAuswahl.Zeile> ohneHuellenDubletten(List<ModulAuswahl.Zeile> zeilen, ModulAuswahl.Quellen q,
                                                          Path cache, List<String> ausgelassen)
            throws IOException, InterruptedException {
        huellePruefen();
        List<ModulAuswahl.Zeile> module = zeilen.stream().filter(z -> !z.istBibliothek()).toList();
        module.forEach(z -> ModulAuswahl.signaturPruefen(z, q.schluessel()));
        List<Path> jars = new ArrayList<>();
        for (ModulAuswahl.Zeile z : module) {
            jars.add(ModulAuswahl.bereitstellen(z, cache, quelle, true));
        }
        Set<Path> doppelt = ModulPruefung.mitHuelleDoppelt(jars, huelle.archiv());
        if (doppelt.isEmpty()) {
            return zeilen;
        }
        Set<String> raus = new HashSet<>();
        for (int i = 0; i < module.size(); i++) {
            if (doppelt.contains(jars.get(i))) {
                raus.add(module.get(i).name());
                ausgelassen.add(module.get(i).name() + ":" + module.get(i).version()
                        + " (Klassen gibt es schon in der Huelle " + huelle.version() + ")");
            }
        }
        return ohne(zeilen, raus, ausgelassen);
    }

    /** Ohne die Module {@code raus} und alle, die eines davon per braucht voraussetzen; Bibliotheken neu bestimmt. */
    static List<ModulAuswahl.Zeile> ohne(List<ModulAuswahl.Zeile> zeilen, Set<String> raus, List<String> ausgelassen) {
        Set<String> weg = new HashSet<>(raus);
        List<ModulAuswahl.Zeile> module = new ArrayList<>(zeilen.stream().filter(z -> !z.istBibliothek()).toList());
        boolean mehr = true;
        while (mehr) {
            mehr = false;
            for (java.util.Iterator<ModulAuswahl.Zeile> it = module.iterator(); it.hasNext(); ) {
                ModulAuswahl.Zeile z = it.next();
                String fehlt = z.braucht().stream().map(b -> b.substring(0, b.indexOf(':')))
                        .filter(weg::contains).findFirst().orElse(null);
                if (weg.contains(z.name())) {
                    it.remove();
                } else if (fehlt != null) {
                    ausgelassen.add(z.name() + ":" + z.version() + " (braucht " + fehlt + ", ausgelassen)");
                    weg.add(z.name());
                    it.remove();
                    mehr = true;
                }
            }
        }
        weg.forEach(n -> System.out.println("[modul-lader] !!! MODUL AUSGELASSEN: " + n
                + " (Klassen der Huelle oder braucht ein ausgelassenes Modul) - die uebrigen Module laden weiter !!!"));
        List<ModulAuswahl.Zeile> ergebnis = new ArrayList<>(module);
        ergebnis.addAll(ModulAuswahl.bibliotheken(module, zeilen));
        return List.copyOf(ergebnis);
    }

    /** Signatur, Jar (sha256), Kompatibilitaet und Inhaltspruefung; erst danach ist ein Jar ladbar. */
    private List<Path> pruefenUndBereitstellen(List<ModulAuswahl.Zeile> zeilen, ModulAuswahl.Quellen q, Path ort,
                                               boolean herunterladen) throws IOException, InterruptedException {
        huellePruefen();
        zeilen.forEach(z -> ModulAuswahl.signaturPruefen(z, q.schluessel()));
        List<ModulAuswahl.Zeile> module = zeilen.stream().filter(z -> !z.istBibliothek()).toList();
        List<ModulAuswahl.Zeile> alle = new ArrayList<>(module);
        alle.addAll(ModulAuswahl.bibliotheken(module, zeilen)); // sha256 der Bibliotheken nur aus der Modul-Signatur
        alle = ModulAuswahl.gegenHuelle(alle, huelle.archiv());
        List<ModulKonfig.Eintrag> eintraege = ModulAuswahl.eintraege(alle);
        kompatibilitaetPruefen(eintraege);
        List<Path> jars = new ArrayList<>();
        for (ModulAuswahl.Zeile z : alle) {
            jars.add(ModulAuswahl.bereitstellen(z, ort, quelle, herunterladen));
        }
        ModulPruefung.pruefen(eintraege, jars, huelle.archiv());
        return jars;
    }

    /**
     * Karte 1608, festes Image: loest die Auswahl (nur feste Versionen) zur Bauzeit auf, laedt und prueft wie beim
     * Start und schreibt {@code <ziel>/index.txt} (signierte Zeilen) samt Jars.
     */
    static List<ModulAuswahl.Zeile> einbetten(Path auswahl, Path quellen, Path ziel, ModulQuelle quelle, Huelle huelle)
            throws IOException, InterruptedException {
        ModulAuswahl.Quellen q = ModulAuswahl.quellenLesen(quellen);
        if (!Files.isRegularFile(quellen)) {
            throw new IllegalArgumentException(quellen + " fehlt");
        }
        ModulLader lader = new ModulLader(ziel, quelle, null, huelle, quellen.getParent(), null);
        lader.huellePruefen();
        List<ModulAuswahl.Wahl> wahl = ModulAuswahl.auswahlParsen(Files.readString(auswahl), auswahl.toString());
        ModulAuswahl.Angebot angebot = ModulAuswahl.angebot(q, quelle);
        List<ModulAuswahl.Zeile> zeilen = ModulAuswahl.aufloesen(wahl, angebot, q.schluessel(), huelle, false);
        Files.createDirectories(ziel);
        lader.pruefenUndBereitstellen(zeilen, q, ziel, true);
        ModulAuswahl.atomarSchreiben(ziel.resolve(ModulAuswahl.EINGEBETTET_INDEX),
                ModulAuswahl.indexText(zeilen, "eingebettet zur Bauzeit aus " + auswahl.getFileName()));
        log("eingebettet nach " + ziel + ": " + namen(zeilen));
        return zeilen;
    }

    private static String namen(List<ModulAuswahl.Zeile> zeilen) {
        return zeilen.stream().map(z -> z.name() + ":" + z.version()).collect(Collectors.joining(", "));
    }

    private static void cacheAufraeumen(Path cache, Set<String> behalten) throws IOException {
        try (DirectoryStream<Path> dateien = Files.newDirectoryStream(cache)) {
            for (Path p : dateien) {
                String n = p.getFileName().toString();
                if (Files.isRegularFile(p) && (n.endsWith(".jar") && !behalten.contains(n) || n.endsWith(".tmp"))) {
                    log("Cache aufraeumen (deaktiviert): " + n);
                    Files.delete(p);
                }
            }
        }
    }

    private void huellePruefen() {
        if (huelle == null || !ModulKonfig.istRootVersion(huelle.version())
                || !ModulKonfig.istRootVersion(huelle.kompatibelAb())) {
            throw new IllegalStateException("Huellen-Version unbekannt (Manifest-Attribute " + ATTR_VERSION + "/"
                    + ATTR_KOMPATIBEL_AB + " fehlen): ohne sie werden keine Module geladen");
        }
    }

    private void kompatibilitaetPruefen(List<ModulKonfig.Eintrag> soll) {
        huellePruefen();
        for (ModulKonfig.Eintrag e : soll) {
            if (e.bibliothek()) {
                continue;
            }
            if (ModulKonfig.vergleiche(e.rootMin(), huelle.version()) > 0) {
                throw new IllegalStateException("Modul '" + e.name() + "' braucht root >= " + e.rootMin()
                        + ", die Huelle ist " + huelle.version());
            }
            if (ModulKonfig.vergleiche(e.rootMin(), huelle.kompatibelAb()) < 0) {
                throw new IllegalStateException("Modul '" + e.name() + "' ist gegen root " + e.rootMin()
                        + " gebaut, die Huelle ist erst ab " + huelle.kompatibelAb() + " kompatibel");
            }
        }
    }

    private Path bereitstellen(ModulKonfig.Eintrag e, Path cache) throws IOException, InterruptedException {
        Path ziel = cache.resolve(e.dateiname());
        if (Files.isRegularFile(ziel)) {
            String ist = ModulQuelle.sha256(ziel);
            if (ist.equals(e.sha256())) {
                log("Cache: " + e.dateiname());
                return ziel;
            }
            log("Cache-Datei " + e.dateiname() + " hat sha256 " + ist + " statt " + e.sha256() + ": verworfen, neu holen");
            Files.delete(ziel);
        }
        Path temp = cache.resolve("." + e.dateiname() + "." + UUID.randomUUID() + ".tmp");
        try {
            log("Download: " + quelle.adresse(e));
            String ist = quelle.laden(e, temp);
            if (!ist.equals(e.sha256())) {
                throw new IllegalStateException("Modul '" + e.name() + "' " + e.version() + ": sha256 " + ist
                        + " passt nicht zu " + e.sha256() + " - nicht geladen");
            }
            Files.move(temp, ziel, StandardCopyOption.ATOMIC_MOVE);
            return ziel;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Loescht Jars, die weder im aktuellen noch im vorherigen Stand stehen (Rollback bleibt moeglich). */
    private void aufraeumen(Path cache, List<ModulKonfig.Eintrag> soll) throws IOException {
        Set<String> behalten = new HashSet<>();
        soll.forEach(e -> behalten.add(e.dateiname()));
        Path vorher = verzeichnis.resolve(KONFIG_VORHER);
        if (Files.isRegularFile(vorher)) {
            try {
                ModulKonfig.lesen(vorher).forEach(e -> behalten.add(e.dateiname()));
            } catch (IllegalArgumentException ex) {
                log(vorher + UNLESBAR_LOG + ex.getMessage() + "): Cache wird nicht aufgeraeumt");
                return;
            }
        }
        try (DirectoryStream<Path> dateien = Files.newDirectoryStream(cache)) {
            for (Path p : dateien) {
                String n = p.getFileName().toString();
                if (Files.isRegularFile(p) && (n.endsWith(".jar") && !behalten.contains(n) || n.endsWith(".tmp"))) {
                    log("Cache aufraeumen: " + n);
                    Files.delete(p);
                }
            }
        }
    }

    public static Huelle huelleAusManifest() throws IOException {
        Enumeration<URL> manifeste = ClassLoader.getSystemClassLoader().getResources("META-INF/MANIFEST.MF");
        while (manifeste.hasMoreElements()) {
            URL url = manifeste.nextElement();
            try (InputStream rein = url.openStream()) {
                Attributes a = new Manifest(rein).getMainAttributes();
                String ab = a.getValue(ATTR_KOMPATIBEL_AB);
                if (ab != null && a.getValue("Start-Class") != null) {
                    String v = a.getValue(ATTR_VERSION);
                    return new Huelle(v == null ? null : v.replace("-SNAPSHOT", ""), ab, archivVon(url));
                }
            }
        }
        return null;
    }

    /** {@code jar:file:/app/app.jar!/META-INF/MANIFEST.MF} -> {@code /app/app.jar}; sonst {@code null}. */
    static Path archivVon(URL manifest) {
        String s = manifest.toString();
        int bang = s.indexOf("!/");
        if (!s.startsWith("jar:file:") || bang < 0) {
            return null;
        }
        return Path.of(java.net.URI.create(s.substring(4, bang)));
    }

    private static void starten(List<Path> jars, String[] args) throws Throwable {
        String launcher = JAR_LAUNCHER;
        if (!jars.isEmpty()) {
            System.setProperty("loader.path",
                    jars.stream().map(p -> p.toAbsolutePath().toString()).collect(Collectors.joining(",")));
            launcher = PROPERTIES_LAUNCHER;
        }
        try {
            Class.forName(launcher).getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (InvocationTargetException ex) {
            throw ex.getCause();
        }
    }

    private static void log(String text) {
        System.out.println("[modul-lader] " + text);
    }
}
