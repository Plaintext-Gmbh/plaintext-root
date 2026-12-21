/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.lader;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Karte 1608: Module per Auswahl aus signierten Registries (Ed25519).
 *
 * <ul>
 *   <li>{@code module/auswahl.yaml} (geschrieben von der Seite, nur ROOT): Name und Version oder {@code latest},
 *       optional {@code registry: <name>} (Karte 2377, ROOT-9: nur aus dieser Registry; ohne Angabe die erste mit
 *       passender Version). Was nicht drinsteht, ist deaktiviert.</li>
 *   <li>{@code config/module-quellen.txt} (Instanz-Konfig): {@code schluessel ed25519 <base64 X.509>},
 *       {@code registry <name> <url>}, optional {@code eingebettet ueberschreibbar}.</li>
 *   <li>Registry = Textdatei {@value #INDEX_KOPF} mit einer Zeile je Jar:
 *       {@code <modul|api> <name> <version> root-min=.. sha256=.. [braucht=a:1,b:2] datei=<relativ> signatur=<base64>}.
 *       Signiert ist {@link Zeile#nachricht()}: Inhalt (sha256), Name, Version, root-min, braucht. Nicht der Ort.</li>
 * </ul>
 * Ohne gueltige Signatur eines konfigurierten Schluessels wird kein Jar geladen, egal aus welcher Registry.
 */
public final class ModulAuswahl {

    public static final String AUSWAHL = "auswahl.yaml";
    /**
     * Karte 1618: Verzeichnis der Auswahl, wenn es nicht das Modulverzeichnis ist. Blue/green: beide Slots teilen so EINE
     * Auswahl (was die Seite schreibt, gilt auch nach dem naechsten Slotwechsel); Cache, Stand und Status bleiben je Slot.
     */
    public static final String AUSWAHL_VERZEICHNIS_ENV = "PLAINTEXT_MODULE_AUSWAHL_VERZEICHNIS";
    public static final String AUSWAHL_VORHER = "auswahl.yaml.vorher";
    public static final String STAND = "stand.txt";
    public static final String STATUS = "status.txt";
    public static final String QUELLEN = "module-quellen.txt";
    /** Karte 2408: Quellen aus der Oberflaeche (neben {@code auswahl.yaml}, schreibt die App; nie ein Passwort darin). */
    public static final String QUELLEN_UI = "quellen-ui.txt";
    /** Karte 2408: von der App vorgeladen, je UI-Quelle {@code <name>/index.txt} (signierte Zeilen) und deren Jars. */
    public static final String VORBEREITET = "vorbereitet";
    public static final String KONFIG_ENV = "PLAINTEXT_KONFIG_VERZEICHNIS";
    public static final String STANDARD_KONFIG = "/data/config";
    public static final String EINGEBETTET_ENV = "PLAINTEXT_MODULE_EINGEBETTET";
    public static final String STANDARD_EINGEBETTET = "/huelle/module-eingebettet";
    public static final String EINGEBETTET_INDEX = "index.txt";
    public static final String LATEST = "latest";
    static final String INDEX_KOPF = "plaintext-modul-index 1";
    static final String SIGNATUR_KOPF = "plaintext-modul-signatur-1";
    /** Karte 1610: Signatur-Wert einer unsignierten Zeile (nur Entwicklungsmodus, siehe {@link #entwicklungsmodusVerweigert}). */
    public static final String UNSIGNIERT = "UNSIGNIERT";
    static final String UNSIGNIERT_ENV = "PLAINTEXT_MODULE_UNSIGNIERT";
    static final String UNSIGNIERT_WERT = "entwicklung";
    /** System-Property, die der Lader setzt, wenn er unsignierte Module geladen hat (name:version,...). */
    public static final String UNSIGNIERT_GELADEN = "plaintext.module.unsigniert-geladen";
    /**
     * Karte 2611: SNAPSHOT-Kanal. Eine Wahl {@code <x>-SNAPSHOT} kommt direkt aus Reposilite {@code snapshots}, ohne
     * Signatur und ohne sha256, nur mit Freigabe ({@value #SNAPSHOTS_ENV}={@value #SNAPSHOTS_WERT} oder System-Property
     * {@value #SNAPSHOTS_PROPERTY}=true) und nie mit Profil prod. Die Zeile entsteht nur im Lader, nie aus einem Index.
     */
    public static final String SNAPSHOT_SIGNATUR = "SNAPSHOT";
    public static final String SNAPSHOT_REGISTRY = "snapshots";
    public static final String SNAPSHOTS_ENV = "PLAINTEXT_MODULE_SNAPSHOTS";
    public static final String SNAPSHOTS_WERT = "erlaubt";
    public static final String SNAPSHOTS_PROPERTY = "plaintext.module.snapshots-erlaubt";
    /**
     * Karte 2613 (Entscheid Daniel 02.12.2026): {@code PLAINTEXT_MODULE_SNAPSHOTS=erlaubt:<modul>[,<modul>]} erlaubt GENAU
     * diese Module als SNAPSHOT, auch mit Profil prod (app: bookmarks). Andere SNAPSHOTs bleiben abgelehnt.
     */
    static final String SNAPSHOTS_LISTE_PRAEFIX = SNAPSHOTS_WERT + ":";
    /** Karte 2613: System-Property mit den geladenen SNAPSHOTs (name:version,...) fuer den UnsigniertWaechter. */
    public static final String SNAPSHOT_GELADEN = "plaintext.module.snapshot-geladen";
    private static final String SNAPSHOT_ENDUNG = "-SNAPSHOT";
    private static final String HTTPS = "https";
    private static final String REGISTRY = "registry";

    /** Karte 1743 (Sonar java:S1192): Schluessel der Indexzeilen als Konstanten, nie als Literal.
     *  Kommt einer dazu, gehoert er hierher — Parser, Indexformat und Fehlermeldung nutzen denselben Wert. */
    static final String SCHLUESSEL_ROOT_MIN = "root-min";
    static final String SCHLUESSEL_SHA256 = "sha256";
    static final String SCHLUESSEL_SIGNATUR = "signatur";
    /** Karte 2406: sha256 des zugehoerigen {@code -sources.jar}, wenn die Ablage es mithochgeladen hat. */
    static final String SCHLUESSEL_QUELLEN = "quellen";
    private static final Set<String> ZEILEN_SCHLUESSEL = Set.of(SCHLUESSEL_ROOT_MIN, SCHLUESSEL_SHA256,
            "braucht", "bibliotheken", "datei", SCHLUESSEL_SIGNATUR, SCHLUESSEL_QUELLEN);
    private static final Pattern BIBLIOTHEK = Pattern.compile("([a-z][a-z0-9_-]*(?:\\.[a-z0-9_-]+)*+):([A-Za-z0-9][A-Za-z0-9_.-]*):([0-9][A-Za-z0-9_.-]*)@([0-9a-f]{64})");
    private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/=]+");

    /**
     * Ein Eintrag der Auswahl; {@code version} ist eine feste Version oder {@link #LATEST}; {@code registry} ist
     * {@code null} (erste Registry mit passender Version) oder der Name einer Registry aus {@code module-quellen.txt}.
     */
    public record Wahl(String name, String version, String registry) {
        public Wahl(String name, String version) {
            this(name, version, null);
        }
    }

    /** Erlaubte Registry-Namen in der Auswahl: wie in {@code module-quellen.txt}, ohne Leerraum. */
    private static final Pattern REGISTRY_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]*");

    /**
     * Eine Zeile eines Registry-Index. {@code registry}/{@code index} sagen, woher sie kam.
     * Art {@code bib}: Ort einer Fremd-Bibliothek ({@code name} = gruppe:artifact), ohne eigene Signatur; ihr sha256
     * steht in der signierten Liste {@code bibliotheken} des Moduls ({@code gruppe:artifact:version@sha256}).
     *
     * <p>{@code quellen} (Karte 2406): sha256 des zugehoerigen {@code -sources.jar} oder {@code null}, wenn die
     * Ablage keine Quellen mithochgeladen hat. Gehoert zum signierten Inhalt; beim Parsieren alter Indexe
     * fehlt es einfach — ohne {@code quellen} bleibt {@link #nachricht()} byte-identisch zum Bestand.
     */
    public record Zeile(String art, String name, String version, String rootMin, String sha256, String quellen,
                        List<String> braucht,
                        List<String> bibliotheken, String datei, String signatur, String registry, URI index) {

        /** Der signierte Text (Inhalt, Name, Version, root-min, sha256, [quellen,] braucht und die Bibliotheken samt sha256). */
        public String nachricht() {
            return SIGNATUR_KOPF + "\n" + art + "\n" + name + "\n" + version + "\n" + rootMin + "\n" + sha256 + "\n"
                    + (quellen == null ? "" : quellen + "\n")
                    + String.join(",", braucht) + "\n" + String.join(",", bibliotheken) + "\n";
        }

        public boolean istBibliothek() {
            return "bib".equals(art);
        }

        public boolean istModul() {
            return "modul".equals(art);
        }

        /** Zeile im Indexformat (fuer stand.txt und den eingebetteten Index). */
        public String alsIndexZeile() {
            if (istBibliothek()) {
                return "bib " + name + " " + version + " datei=" + datei;
            }
            return art + " " + name + " " + version + " root-min=" + rootMin + " sha256=" + sha256
                    + (quellen == null ? "" : " quellen=" + quellen)
                    + (braucht.isEmpty() ? "" : " braucht=" + String.join(",", braucht))
                    + (bibliotheken.isEmpty() ? "" : " bibliotheken=" + String.join(",", bibliotheken))
                    + " datei=" + datei + " signatur=" + signatur;
        }

        /** Artefaktname ohne Gruppe. */
        String artefakt() {
            return istBibliothek() ? name.substring(name.indexOf(':') + 1) : name;
        }

        String dateiname() {
            return artefakt() + "-" + version + ".jar";
        }

        /** Als Eintrag fuer die bestehenden Pruefungen des Laders (Stueckliste = braucht + Bibliotheken). */
        ModulKonfig.Eintrag eintrag(boolean bibliothek) {
            if (istBibliothek()) {
                return new ModulKonfig.Eintrag(name.substring(0, name.indexOf(':')), artefakt(), version, sha256, null,
                        List.of(), true);
            }
            List<String> stueck = new ArrayList<>(braucht.stream().map(b -> ModulKonfig.STANDARD_GRUPPE + ":" + b).toList());
            bibliotheken.forEach(b -> stueck.add(b.substring(0, b.indexOf('@'))));
            return new ModulKonfig.Eintrag(ModulKonfig.STANDARD_GRUPPE, name, version, sha256, rootMin,
                    List.copyOf(stueck), bibliothek);
        }
    }

    /**
     * Karte 1618: {@code anmeldungEnv} = Name einer Umgebungsvariable mit {@code benutzer:passwort} (z.B. der Token einer
     * Nextcloud-Freigabe); dann geht HTTP Basic an diese Registry. Der Wert steht nie in der Datei, der URL oder im Log.
     */
    public record Registry(String name, URI url, String anmeldungEnv) {
        public Registry(String name, URI url) {
            this(name, url, null);
        }
    }

    static final String ANMELDUNG_PRAEFIX = "anmeldung-env=";
    static final java.util.regex.Pattern ANMELDUNG = java.util.regex.Pattern.compile("anmeldung-env=[A-Z][A-Z0-9_]{0,63}");

    public record Quellen(List<PublicKey> schluessel, List<Registry> registries, boolean eingebettetUeberschreibbar) {
    }

    /** Was alle Registries anbieten, mit Fehler je Registry (fuer Lader und Seite). */
    public record Angebot(List<Zeile> zeilen, Map<String, String> fehler) {
    }

    private ModulAuswahl() {
    }

    // ------------------------------------------------------------------------------------------ Dateien lesen

    /** Liest {@code module-quellen.txt}; fehlt die Datei, gibt es weder Schluessel noch Registries. */
    public static Quellen quellenLesen(Path datei) throws IOException {
        if (!Files.isRegularFile(datei)) {
            return new Quellen(List.of(), List.of(), false);
        }
        List<PublicKey> schluessel = new ArrayList<>();
        List<Registry> registries = new ArrayList<>();
        boolean ueberschreibbar = false;
        int nr = 0;
        for (String roh : Files.readAllLines(datei, StandardCharsets.UTF_8)) {
            nr++;
            String z = ohneKommentar(roh).strip();
            if (z.isEmpty()) {
                continue;
            }
            String[] t = z.split("\\s+");
            if (t.length == 3 && t[0].equals("schluessel") && t[1].equals("ed25519")) {
                schluessel.add(schluessel(t[2], datei + ":" + nr));
            } else if (t.length == 2 && t[0].equals("eingebettet") && t[1].equals("ueberschreibbar")) {
                ueberschreibbar = true;
            } else if (t.length >= 3 && t[0].equals(REGISTRY)) {
                registries.add(registryParsen(t, registries, datei, nr));
            } else {
                throw unbekannteZeile(datei, nr);
            }
        }
        return new Quellen(List.copyOf(schluessel), List.copyOf(registries), ueberschreibbar);
    }

    /**
     * Karte 2408 (Entscheid chef (227), Variante A): haengt die Quellen aus {@code quellen-ui.txt} im Modulverzeichnis
     * an. Deren Zugang liegt im Secret-Store der App, die beim Speichern Index und Jars holt, prueft und unter
     * {@code vorbereitet/<name>/} ablegt; der Lader liest darum nie das Netz, sondern dieses Verzeichnis als
     * file:-Registry (je Slot in den eigenen Cache, sha256 und Signatur wie bei jeder Registry). Fehlt es (noch kein
     * Modul dieser Quelle gespeichert), bleibt die Quelle beim Start weg (Karte 2456); nennt die Auswahl sie trotzdem,
     * scheitert das Aufloesen und es gilt der letzte gute Stand.
     * Bei gleichem Namen gilt {@code module-quellen.txt}.
     */
    public static Quellen mitUiQuellen(Quellen datei, Path auswahlVerzeichnis) throws IOException {
        Path ui = auswahlVerzeichnis.resolve(QUELLEN_UI);
        if (!Files.isRegularFile(ui)) {
            return datei;
        }
        Quellen u = quellenLesen(ui);
        if (u.eingebettetUeberschreibbar()) {
            throw new IllegalArgumentException(ui + ": 'eingebettet ueberschreibbar' nur in " + QUELLEN);
        }
        List<PublicKey> schluessel = new ArrayList<>(datei.schluessel());
        schluessel.addAll(u.schluessel());
        List<Registry> registries = new ArrayList<>(datei.registries());
        for (Registry r : u.registries()) {
            if (r.anmeldungEnv() != null || !HTTPS.equals(r.url().getScheme())) {
                throw new IllegalArgumentException(ui + ": Registry '" + r.name()
                        + "' nur mit https und ohne anmeldung-env (der Zugang liegt im Secret-Store der App)");
            }
            if (registries.stream().anyMatch(d -> d.name().equals(r.name()))) {
                System.out.println("[modul-lader] Quelle '" + r.name() + "' aus " + QUELLEN_UI + " ignoriert: "
                        + QUELLEN + " hat eine gleichnamige");
                continue;
            }
            Path index = auswahlVerzeichnis.resolve(VORBEREITET).resolve(r.name()).resolve(EINGEBETTET_INDEX);
            // Karte 2456: vorgeladen wird erst mit «Auswahl speichern» und einem Modul dieser Quelle; bis dahin ist sie kein
            // Fehler (sonst meldete jeder Start «Registry-Fehler … vorbereitet/<name>/index.txt»), sondern leer.
            if (!Files.isRegularFile(index)) {
                System.out.println("[modul-lader] Quelle '" + r.name() + "' aus " + QUELLEN_UI + " noch nicht vorgeladen"
                        + " (kein Modul daraus gespeichert) - beim Start uebergangen");
                continue;
            }
            registries.add(new Registry(r.name(), index.toUri()));
        }
        return new Quellen(List.copyOf(schluessel), List.copyOf(registries), datei.eingebettetUeberschreibbar());
    }

    /** Eine {@code registry}-Zeile mit Format-, Adress- und Doppelungspruefung ({@code t[0]} ist "registry"). */
    private static Registry registryParsen(String[] t, List<Registry> registries, Path datei, int nr) {
        if (!(t.length == 3 || t.length == 4 && ANMELDUNG.matcher(t[3]).matches())
                || !ModulKonfig.NAME.matcher(t[1]).matches()) {
            throw unbekannteZeile(datei, nr);
        }
        URI u = URI.create(t[2]);
        String anmeldung = t.length == 4 ? t[3].substring(ANMELDUNG_PRAEFIX.length()) : null;
        if (anmeldung != null && !HTTPS.equals(u.getScheme())) {
            throw new IllegalArgumentException(datei + ":" + nr + ": Anmeldung nur mit einer https-Adresse");
        }
        boolean netz = (HTTPS.equals(u.getScheme()) || "http".equals(u.getScheme())) && u.getHost() != null;
        if (!netz && !"file".equals(u.getScheme())) {
            throw new IllegalArgumentException(datei + ":" + nr + ": Registry braucht eine http(s)- oder file-Adresse");
        }
        if (registries.stream().anyMatch(r -> r.name().equals(t[1]))) {
            throw new IllegalArgumentException(datei + ":" + nr + ": Registry '" + t[1] + "' doppelt");
        }
        return new Registry(t[1], u, anmeldung);
    }

    private static IllegalArgumentException unbekannteZeile(Path datei, int nr) {
        return new IllegalArgumentException(datei + ":" + nr + ": unbekannte Zeile (erlaubt: 'schluessel ed25519 <base64>', "
                + "'registry <name> <url> [anmeldung-env=<VARIABLE>]', 'eingebettet ueberschreibbar')");
    }

    static PublicKey schluessel(String base64, String wo) {
        try {
            return KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalArgumentException(wo + ": kein Ed25519-Schluessel (X.509, Base64): " + ex.getMessage());
        }
    }

    /** Parser fuer {@code auswahl.yaml}; gleiche enge YAML-Teilmenge wie {@link ModulKonfig}. */
    public static List<Wahl> auswahlParsen(String text, String quelle) {
        List<Map<String, String>> roh = new ArrayList<>();
        boolean kopf = false;
        int nr = 0;
        for (String zeile : text.split("\r?\n", -1)) {
            nr++;
            String z = ohneKommentar(zeile);
            if (z.isBlank()) {
                continue;
            }
            if (!kopf) {
                if (z.equals("auswahl: []")) {
                    return List.of();
                }
                if (!z.equals("auswahl:")) {
                    throw new IllegalArgumentException(quelle + ":" + nr + ": erwartet 'auswahl:' als erste Zeile");
                }
                kopf = true;
                continue;
            }
            eintragZeile(z, quelle, nr, roh);
        }
        if (!kopf) {
            throw new IllegalArgumentException(quelle + ": leer, erwartet 'auswahl:'");
        }
        Set<String> namen = new LinkedHashSet<>();
        List<Wahl> out = new ArrayList<>();
        for (Map<String, String> m : roh) {
            out.add(wahlAus(m, quelle, namen));
        }
        return List.copyOf(out);
    }

    /** Eine Eintragszeile ({@code "  - name: x"} beginnt einen Eintrag, {@code "    version: y"} fuellt ihn); genau 'name' und 'version' je Eintrag. */
    private static void eintragZeile(String z, String quelle, int nr, List<Map<String, String>> roh) {
        Map<String, String> aktuell;
        String rest;
        if (z.startsWith("  - ")) {
            aktuell = new LinkedHashMap<>();
            roh.add(aktuell);
            rest = z.substring(4);
        } else if (z.startsWith("    ") && !z.startsWith("     ") && !roh.isEmpty()) {
            aktuell = roh.get(roh.size() - 1);
            rest = z.substring(4);
        } else {
            throw new IllegalArgumentException(quelle + ":" + nr + ": Einrueckung passt nicht");
        }
        int dp = rest.indexOf(':');
        String k = dp > 0 ? rest.substring(0, dp).strip() : "";
        if (!(k.equals("name") || k.equals("version") || k.equals(REGISTRY))
                || aktuell.put(k, rest.substring(dp + 1).strip()) != null) {
            throw new IllegalArgumentException(quelle + ":" + nr
                    + ": erwartet je Eintrag genau 'name' und 'version', optional 'registry'");
        }
    }

    private static Wahl wahlAus(Map<String, String> m, String quelle, Set<String> namen) {
        String n = m.get("name");
        String v = m.get("version");
        if (n == null || !ModulKonfig.NAME.matcher(n).matches()) {
            throw new IllegalArgumentException(quelle + ": ungueltiger Name '" + n + "'");
        }
        if (v == null || !(v.equals(LATEST) || ModulKonfig.VERSION.matcher(v).matches())) {
            throw new IllegalArgumentException(quelle + ": Modul '" + n + "', ungueltige Version '" + v + "'");
        }
        if (!namen.add(n)) {
            throw new IllegalArgumentException(quelle + ": Modul '" + n + "' doppelt");
        }
        String r = m.get(REGISTRY);
        if (r != null && !REGISTRY_NAME.matcher(r).matches()) {
            throw new IllegalArgumentException(quelle + ": Modul '" + n + "', ungueltiger Registry-Name '" + r + "'");
        }
        return new Wahl(n, v, r);
    }

    /** Text fuer {@code auswahl.yaml}; wird vor dem Schreiben mit {@link #auswahlParsen} geprueft. */
    public static String auswahlText(List<Wahl> wahl, String kommentar) {
        StringBuilder sb = new StringBuilder("# ").append(kommentar.replaceAll("[\r\n]", " ")).append('\n');
        if (wahl.isEmpty()) {
            return sb.append("auswahl: []\n").toString();
        }
        sb.append("auswahl:\n");
        wahl.forEach(w -> {
            sb.append("  - name: ").append(w.name()).append("\n    version: ").append(w.version()).append('\n');
            if (w.registry() != null) {
                sb.append("    registry: ").append(w.registry()).append('\n');
            }
        });
        String text = sb.toString();
        auswahlParsen(text, AUSWAHL);
        return text;
    }

    /** Parser fuer einen Index (Registry, {@code stand.txt}, eingebetteter Index). */
    static List<Zeile> indexParsen(String text, String registry, URI index) {
        List<Zeile> out = new ArrayList<>();
        boolean kopf = false;
        int nr = 0;
        for (String roh : text.split("\r?\n", -1)) {
            nr++;
            String z = ohneKommentar(roh).strip();
            if (z.isEmpty()) {
                continue;
            }
            String wo = registry + ":" + nr;
            if (!kopf) {
                if (!z.equals(INDEX_KOPF)) {
                    throw new IllegalArgumentException(wo + ": erwartet '" + INDEX_KOPF + "' als erste Zeile");
                }
                kopf = true;
                continue;
            }
            out.add(indexZeileParsen(z, wo, registry, index));
        }
        if (!kopf) {
            throw new IllegalArgumentException(registry + ": leer, erwartet '" + INDEX_KOPF + "'");
        }
        return List.copyOf(out);
    }

    /** Eine Indexzeile: {@code bib} (nur Ort einer Fremd-Bibliothek) oder {@code modul}/{@code api} (signiert). */
    private static Zeile indexZeileParsen(String z, String wo, String registry, URI index) {
        String[] t = z.split("\\s+");
        if (t.length < 4 || !(t[0].equals("modul") || t[0].equals("api") || t[0].equals("bib"))) {
            throw new IllegalArgumentException(wo + ": erwartet '<modul|api|bib> <name> <version> schluessel=wert ...'");
        }
        Map<String, String> w = schluesselWerte(t, wo);
        String datei = dateiPruefen(w.get("datei"), wo);
        String version = pruefe(t[2], ModulKonfig.VERSION, "Version", wo);
        if (t[0].equals("bib")) {
            return bibZeile(t, w, version, datei, wo, registry, index);
        }
        return modulZeile(t, w, version, datei, wo, registry, index);
    }

    /** Die {@code schluessel=wert}-Paare ab Token 3; unbekannter oder doppelter Schluessel ist ein Fehler. */
    private static Map<String, String> schluesselWerte(String[] t, String wo) {
        Map<String, String> w = new LinkedHashMap<>();
        for (int i = 3; i < t.length; i++) {
            int gl = t[i].indexOf('=');
            String k = gl > 0 ? t[i].substring(0, gl) : t[i];
            if (!ZEILEN_SCHLUESSEL.contains(k) || w.put(k, t[i].substring(gl + 1)) != null) {
                throw new IllegalArgumentException(wo + ": Schluessel '" + k + "' unbekannt oder doppelt");
            }
        }
        return w;
    }

    private static String dateiPruefen(String datei, String wo) {
        if (datei == null || datei.isEmpty() || datei.contains("://") || datei.startsWith("/") || datei.contains("\\")) {
            throw new IllegalArgumentException(wo + ": 'datei' muss ein relativer Pfad sein");
        }
        return datei;
    }

    private static Zeile bibZeile(String[] t, Map<String, String> w, String version, String datei, String wo,
                                  String registry, URI index) {
        if (w.size() != 1 || !BIBLIOTHEK.matcher(t[1] + ":" + version + "@" + "0".repeat(64)).matches()) {
            throw new IllegalArgumentException(wo + ": erwartet 'bib <gruppe:artifact> <version> datei=<relativ>'");
        }
        return new Zeile("bib", t[1], version, null, null, null, List.of(), List.of(), datei, null, registry, index);
    }

    private static Zeile modulZeile(String[] t, Map<String, String> w, String version, String datei, String wo,
                                    String registry, URI index) {
        String name = pruefe(t[1], ModulKonfig.NAME, "Name", wo);
        String rootMin = pruefe(w.get(SCHLUESSEL_ROOT_MIN), ModulKonfig.ROOT_VERSION, SCHLUESSEL_ROOT_MIN, wo);
        String sha = pruefe(w.get(SCHLUESSEL_SHA256), ModulKonfig.SHA256, SCHLUESSEL_SHA256, wo);
        String quellen = w.get(SCHLUESSEL_QUELLEN);
        if (quellen != null) {
            quellen = pruefe(quellen, ModulKonfig.SHA256, SCHLUESSEL_QUELLEN, wo);
        }
        String sig = pruefe(w.get(SCHLUESSEL_SIGNATUR), BASE64, SCHLUESSEL_SIGNATUR, wo);
        if (SNAPSHOT_SIGNATUR.equals(sig)) { // Karte 2611: diese Marke setzt nur der Lader selbst, nie ein Index
            throw new IllegalArgumentException(wo + ": 'signatur=" + SNAPSHOT_SIGNATUR + "' ist in keinem Index erlaubt");
        }
        List<String> bibs = bibliothekenWerte(w.getOrDefault("bibliotheken", ""), wo);
        List<String> braucht = brauchtWerte(w.getOrDefault("braucht", ""), wo);
        return new Zeile(t[0], name, version, rootMin, sha, quellen, List.copyOf(braucht), List.copyOf(bibs), datei, sig,
                registry, index);
    }

    private static List<String> bibliothekenWerte(String roh, String wo) {
        List<String> bibs = new ArrayList<>();
        for (String teil : roh.isEmpty() ? new String[0] : roh.split(",")) {
            if (!BIBLIOTHEK.matcher(teil).matches()) {
                throw new IllegalArgumentException(wo + ": 'bibliotheken' erwartet gruppe:artifact:version@sha256[,...]");
            }
            bibs.add(teil);
        }
        return bibs;
    }

    private static List<String> brauchtWerte(String roh, String wo) {
        List<String> braucht = new ArrayList<>();
        for (String teil : roh.isEmpty() ? new String[0] : roh.split(",")) {
            String[] nv = teil.split(":", -1);
            if (nv.length != 2 || !ModulKonfig.NAME.matcher(nv[0]).matches() || !ModulKonfig.VERSION.matcher(nv[1]).matches()) {
                throw new IllegalArgumentException(wo + ": 'braucht' erwartet name:version[,name:version]");
            }
            braucht.add(teil);
        }
        return braucht;
    }

    /** Liest alle Registries; eine nicht erreichbare oder kaputte Registry steht in {@link Angebot#fehler()}. */
    static Angebot angebot(Quellen q, ModulQuelle quelle) {
        return angebot(q, quelle, System.getenv());
    }

    static Angebot angebot(Quellen q, ModulQuelle quelle, Map<String, String> umgebung) {
        List<Zeile> zeilen = new ArrayList<>();
        Map<String, String> fehler = new LinkedHashMap<>();
        for (Registry r : q.registries()) {
            try {
                if (r.anmeldungEnv() != null) {
                    String wert = umgebung.get(r.anmeldungEnv());
                    if (wert == null || !wert.contains(":")) {
                        throw new IllegalStateException("Anmeldung: Umgebungsvariable " + r.anmeldungEnv()
                                + " fehlt oder ohne ':' (erwartet benutzer:passwort)");
                    }
                    quelle.anmeldung(r.url(), wert);
                }
                zeilen.addAll(indexParsen(quelle.text(r.url()), r.name(), r.url()));
            } catch (Exception ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                fehler.put(r.name(), ex.getMessage());
            }
        }
        return new Angebot(List.copyOf(zeilen), fehler);
    }

    /**
     * Karte 2408 Teil 2, fuer die App: Angebot der UI-Quellen, je Name mit {@code benutzer:passwort} aus dem
     * Secret-Store der App (nie aus einer Datei oder Umgebung). Fehlt ein Zugang, steht die Quelle in den Fehlern.
     */
    public static Angebot angebot(List<Registry> uiQuellen, Map<String, String> zugaenge) {
        List<Registry> mitZugang = uiQuellen.stream().map(r -> new Registry(r.name(), r.url(), r.name())).toList();
        return angebot(new Quellen(List.of(), mitZugang, false), new ModulQuelle(), zugaenge);
    }

    /** Fuer die Seite: Angebot aller Registries aus {@code module-quellen.txt} im Konfig-Verzeichnis. */
    public static Angebot angebot(Path konfigVerzeichnis) throws IOException {
        return angebot(quellenLesen(konfigVerzeichnis.resolve(QUELLEN)), new ModulQuelle());
    }

    // ------------------------------------------------------------------------------------------ Signatur

    /** true, wenn einer der Schluessel die Zeile signiert hat. */
    public static boolean signaturGueltig(Zeile z, List<PublicKey> schluessel) {
        byte[] sig;
        try {
            sig = Base64.getDecoder().decode(z.signatur());
        } catch (IllegalArgumentException ex) {
            return false;
        }
        for (PublicKey k : schluessel) {
            try {
                Signature s = Signature.getInstance("Ed25519");
                s.initVerify(k);
                s.update(z.nachricht().getBytes(StandardCharsets.UTF_8));
                if (s.verify(sig)) {
                    return true;
                }
            } catch (GeneralSecurityException ex) {
                // naechster Schluessel; eine kaputte Signatur ist einfach ungueltig
            }
        }
        return false;
    }

    static void signaturPruefen(Zeile z, List<PublicKey> schluessel) {
        signaturPruefen(z, schluessel, System.getenv(), System.getProperty("spring.profiles.active"));
    }

    static void signaturPruefen(Zeile z, List<PublicKey> schluessel, Map<String, String> env, String profilProperty) {
        if (z.istBibliothek()) {
            return; // gedeckt durch die Signatur des Moduls (sha256 in dessen Liste 'bibliotheken')
        }
        if (istSnapshot(z)) {
            String nein = snapshotVerweigert(z.name(), env, profilProperty);
            if (nein != null) {
                throw new SnapshotAbgelehnt("SNAPSHOT " + z.name() + " " + z.version() + " abgelehnt: " + nein);
            }
            System.out.println("[modul-lader] !!! SNAPSHOT, UNSIGNIERT: " + z.name() + " " + z.version()
                    + " ohne Signatur und sha256 (" + SNAPSHOTS_ENV + "=" + env.get(SNAPSHOTS_ENV) + ") !!!");
            merken(SNAPSHOT_GELADEN, z);
            return;
        }
        if (UNSIGNIERT.equals(z.signatur())) {
            String nein = entwicklungsmodusVerweigert(z, env, profilProperty);
            if (nein != null) {
                throw new IllegalStateException("unsigniertes Modul " + z.name() + " " + z.version() + " aus Registry '"
                        + z.registry() + "' abgelehnt: " + nein);
            }
            System.out.println("[modul-lader] !!! ENTWICKLUNGSMODUS: UNSIGNIERTES Modul " + z.name() + " " + z.version()
                    + " aus " + z.index() + " geladen - nur lokal (./traeger), NIE auf PROD !!!");
            merken(UNSIGNIERT_GELADEN, z);
            return;
        }
        if (schluessel.isEmpty()) {
            throw new IllegalStateException("kein Signatur-Schluessel konfiguriert (" + QUELLEN
                    + ": 'schluessel ed25519 ...'): ohne ihn wird kein Modul geladen");
        }
        if (!signaturGueltig(z, schluessel)) {
            throw new IllegalStateException("Signatur ungueltig: " + z.name() + " " + z.version() + " aus Registry '"
                    + z.registry() + "' - nicht geladen");
        }
    }

    /**
     * Karte 1610: Eine Zeile mit {@code signatur=UNSIGNIERT} ist nur erlaubt, wenn ALLES gilt: Umgebung
     * {@code PLAINTEXT_MODULE_UNSIGNIERT=entwicklung}, kein Profil {@code prod} (Umgebung und System-Property; die
     * Spring-Seite prueft das Profil nach dem Start noch einmal, siehe {@link #UNSIGNIERT_GELADEN}) und die Zeile
     * kommt aus einer {@code file:}-Registry. Sonst der Grund der Ablehnung.
     */
    static String entwicklungsmodusVerweigert(Zeile z, Map<String, String> env, String profilProperty) {
        if (!UNSIGNIERT_WERT.equals(env.get(UNSIGNIERT_ENV))) {
            return "Entwicklungsmodus aus (" + UNSIGNIERT_ENV + "=" + UNSIGNIERT_WERT + " fehlt)";
        }
        if (prodAktiv(env, profilProperty)) {
            return "Profil prod aktiv - unsignierte Module nie auf PROD";
        }
        if (z.index() == null || !"file".equals(z.index().getScheme())) {
            return "nur aus einer file:-Registry, nicht aus " + z.index();
        }
        return null;
    }

    private static boolean prodAktiv(Map<String, String> env, String profilProperty) {
        for (String profile : new String[] {env.get("SPRING_PROFILES_ACTIVE"), profilProperty}) {
            for (String p : profile == null ? new String[0] : profile.split(",")) {
                if (p.strip().equalsIgnoreCase("prod")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Karte 1610/2611: fuer den {@code UnsigniertWaechter} (zweite Sperre nach dem Spring-Start), jedes Jar einmal. */
    private static void merken(String property, Zeile z) {
        String bisher = System.getProperty(property);
        String nv = z.name() + ":" + z.version();
        if (bisher == null || bisher.isEmpty()) {
            System.setProperty(property, nv);
        } else if (!java.util.Arrays.asList(bisher.split(",")).contains(nv)) {
            System.setProperty(property, bisher + "," + nv);
        }
    }

    /** Karte 2611: Version aus dem SNAPSHOT-Kanal ({@code x-SNAPSHOT}). */
    public static boolean istSnapshot(String version) {
        return version != null && version.endsWith(SNAPSHOT_ENDUNG);
    }

    /** Karte 2611: eine Zeile des SNAPSHOT-Kanals (nur vom Lader erzeugt, siehe {@link #snapshotZeile}). */
    public static boolean istSnapshot(Zeile z) {
        return SNAPSHOT_SIGNATUR.equals(z.signatur());
    }

    /**
     * Karte 2611/2613: null = SNAPSHOT von {@code modul} erlaubt, sonst der Grund.
     * <ul>
     *   <li>{@value #SNAPSHOTS_ENV}={@code erlaubt:a,b}: genau die Module a und b, auch mit Profil prod (Entscheid Daniel
     *       02.12.2026, app/bookmarks), jedes andere abgelehnt;</li>
     *   <li>{@value #SNAPSHOTS_ENV}={@value #SNAPSHOTS_WERT} oder System-Property {@value #SNAPSHOTS_PROPERTY}=true: jedes
     *       Modul, aber nie mit Profil prod;</li>
     *   <li>sonst abgelehnt.</li>
     * </ul>
     */
    public static String snapshotVerweigert(String modul, Map<String, String> env, String profilProperty) {
        String wert = env.get(SNAPSHOTS_ENV);
        if (wert != null && wert.startsWith(SNAPSHOTS_LISTE_PRAEFIX)) {
            List<String> liste = java.util.Arrays.stream(wert.substring(SNAPSHOTS_LISTE_PRAEFIX.length()).split(","))
                    .map(String::strip).filter(n -> ModulKonfig.NAME.matcher(n).matches()).toList();
            return liste.contains(modul) ? null
                    : "'" + modul + "' steht nicht in " + SNAPSHOTS_ENV + "=" + SNAPSHOTS_LISTE_PRAEFIX + String.join(",", liste);
        }
        if (prodAktiv(env, profilProperty)) {
            return "Profil prod aktiv - SNAPSHOT-Module nie auf PROD";
        }
        if (!SNAPSHOTS_WERT.equals(env.get(SNAPSHOTS_ENV)) && !"true".equals(System.getProperty(SNAPSHOTS_PROPERTY))) {
            return "SNAPSHOT-Kanal auf dieser Instanz nicht freigegeben (" + SNAPSHOTS_ENV + "=" + SNAPSHOTS_WERT + " fehlt)";
        }
        return null;
    }

    /** Karte 2611: Freigabe wie beim Start (Umgebung, System-Property {@code spring.profiles.active}). */
    public static String snapshotVerweigert(String modul) {
        return snapshotVerweigert(modul, System.getenv(), System.getProperty("spring.profiles.active"));
    }

    /**
     * Karte 2611: Zeile einer SNAPSHOT-Wahl. Ohne sha256 (die Jar wird bei jedem Start neu geholt), ohne braucht und
     * Bibliotheken, root-min = Huelle (ungeprueft). Signatur = {@link #SNAPSHOT_SIGNATUR}, die kein Index tragen darf.
     */
    static Zeile snapshotZeile(String name, String version, ModulLader.Huelle huelle) {
        return new Zeile("modul", name, version, huelle.version(), null, null, List.of(), List.of(), null,
                SNAPSHOT_SIGNATUR, SNAPSHOT_REGISTRY, null);
    }

    /** Karte 2611: SNAPSHOT-Versionen eines Moduls in Reposilite (fuer die Seite). */
    public static List<String> snapshotVersionen(String name) throws IOException, InterruptedException {
        return new ModulQuelle().snapshotVersionen(name);
    }

    // ------------------------------------------------------------------------------------------ Aufloesen

    /** Karte 2593: Versionskonflikt (Modul oder Bibliothek zweimal in verschiedenen Versionen). */
    static final class Versionskonflikt extends IllegalStateException {
        Versionskonflikt(String text) {
            super(text);
        }
    }

    /** Karte 2611: SNAPSHOT ohne Freigabe; mit {@code ausgelassen} faellt nur dieses Modul raus (laut, Status TEILWEISE). */
    static final class SnapshotAbgelehnt extends IllegalStateException {
        SnapshotAbgelehnt(String text) {
            super(text);
        }
    }

    /**
     * Karte 2621 (Entscheid Daniel 06.12.2026): die Wahl passt nicht zur Huelle (root-min hoeher, bei {@code latest}
     * keine passende Version). Mit {@code ausgelassen} faellt nur diese Wahl raus (laut, Status TEILWEISE).
     */
    static final class PasstNichtZurHuelle extends IllegalStateException {
        PasstNichtZurHuelle(String text) {
            super(text);
        }
    }

    /**
     * Karte 2981 (Entscheid Daniel 21.12.2026): eine gewaehlte oder per braucht verlangte Version steht in keiner
     * Registry, obwohl alle Registries geantwortet haben (Wettlauf Release / Auswahl). Kein Rueckfall: jeder aeltere
     * Stand scheitert an den Flyway-Migrationen, die der andere Slot schon angewandt hat (Karte 2343).
     */
    static final class VersionFehlt extends IllegalStateException {
        final String name;
        final String version;
        /** die in der Auswahl genannte Registry, sonst null (alle). */
        final String registry;

        VersionFehlt(String text, String name, String version, String registry) {
            super(text);
            this.name = name;
            this.version = version;
            this.registry = registry;
        }
    }

    /** Karte 2981: nur mit antwortenden Registries ist «fehlt» sicher; sonst bleibt der Rueckfall (kein Netz). */
    private static IllegalStateException fehlt(String text, Angebot angebot, String name, String version, String registry) {
        return angebot.fehler().isEmpty() ? new VersionFehlt(text, name, version, registry)
                : new IllegalStateException(text + fehlerText(angebot));
    }

    /** Strenge Fassung (festes Image): jeder Konflikt bricht ab. */
    static List<Zeile> aufloesen(List<Wahl> wahl, Angebot angebot, List<PublicKey> schluessel,
                                 ModulLader.Huelle huelle, boolean latestErlaubt) {
        return aufloesen(wahl, angebot, schluessel, huelle, latestErlaubt, null);
    }

    /** Die Zeile zu einer Wahl: SNAPSHOT, {@code latest} (hoechste zur Huelle passende) oder die feste Version. */
    private static Zeile gewaehlteZeile(Wahl w, Angebot angebot, ModulLader.Huelle huelle, boolean latestErlaubt) {
        // ROOT-9: mit registry nur aus dieser; ohne die erste mit passender Version (bisheriges Verhalten)
        List<Zeile> kandidaten = angebot.zeilen().stream()
                .filter(z -> z.istModul() && z.name().equals(w.name()))
                .filter(z -> w.registry() == null || w.registry().equals(z.registry())).toList();
        if (istSnapshot(w.version())) {
            if (!latestErlaubt) {
                throw new IllegalArgumentException("'" + w.name() + "' " + w.version()
                        + ": SNAPSHOT nicht im festen Image (nur zur Startzeit mit Freigabe)");
            }
            return snapshotMitBibliotheken(w, kandidaten, huelle);
        }
        if (LATEST.equals(w.version())) {
            if (!latestErlaubt) {
                throw new IllegalArgumentException("'" + w.name() + "': 'latest' ist hier nicht erlaubt (festes Image braucht feste Versionen)");
            }
            return hoechstePassende(kandidaten, huelle).orElseThrow(() -> keineLatest(w, kandidaten, angebot, huelle));
        }
        return festeVersion(w, kandidaten, angebot, huelle);
    }

    private static Optional<Zeile> hoechstePassende(List<Zeile> kandidaten, ModulLader.Huelle huelle) {
        return kandidaten.stream().filter(k -> rootMinPasst(k.rootMin(), huelle) == null)
                .max(Comparator.comparing(Zeile::version, ModulAuswahl::versionVergleich));
    }

    /**
     * Karte 2724: Stueckliste (bibliotheken) vom neuesten zur Huelle passenden Release desselben Moduls (signiert);
     * ohne Release leer wie bisher. Sonst fehlen einem SNAPSHOT mit Fremd-Jars (pdfbox, ical4j ...) die Klassen.
     * braucht NICHT: der Release kann andere Vertrags-/Modulversionen verlangen als die Auswahl (app-Lauf 2273:
     * auszahlungen-api 3.2.0 gegen 3.1.4, files 1.3.10 gegen den gewaehlten SNAPSHOT).
     */
    private static Zeile snapshotMitBibliotheken(Wahl w, List<Zeile> kandidaten, ModulLader.Huelle huelle) {
        Zeile s = snapshotZeile(w.name(), w.version(), huelle);
        return hoechstePassende(kandidaten, huelle)
                .map(rel -> new Zeile(s.art(), s.name(), s.version(), s.rootMin(), null, null, s.braucht(),
                        rel.bibliotheken(), null, s.signatur(), s.registry(), s.index()))
                .orElse(s);
    }

    private static IllegalStateException keineLatest(Wahl w, List<Zeile> kandidaten, Angebot angebot, ModulLader.Huelle huelle) {
        String wo = w.registry() == null ? "in den Registries" : "in Registry '" + w.registry() + "'";
        return kandidaten.isEmpty()
                ? fehlt("'" + w.name() + "' latest: keine Version " + wo, angebot, w.name(), LATEST, w.registry())
                : new PasstNichtZurHuelle("'" + w.name() + "' latest: keine zur Huelle " + huelle.version()
                + " passende Version " + wo + fehlerText(angebot));
    }

    private static Zeile festeVersion(Wahl w, List<Zeile> kandidaten, Angebot angebot, ModulLader.Huelle huelle) {
        String wo = w.registry() == null ? "in keiner Registry" : "nicht in Registry '" + w.registry() + "'";
        Zeile z = kandidaten.stream().filter(k -> k.version().equals(w.version())).findFirst()
                .orElseThrow(() -> fehlt("'" + w.name() + "' " + w.version() + " steht " + wo, angebot, w.name(), w.version(), w.registry()));
        String grund = rootMinPasst(z.rootMin(), huelle);
        if (grund != null) {
            throw new PasstNichtZurHuelle("'" + w.name() + "' " + w.version() + ": " + grund);
        }
        return z;
    }

    /**
     * Legt je Wahl die Zeile fest (feste Version oder {@code latest}) und loest {@code braucht} auf.
     * Jede gewaehlte Zeile muss gueltig signiert sein und zur Huelle passen, sonst Fehler (kein stilles
     * Ausweichen auf eine aeltere Version).
     * Karte 2593: Ist {@code ausgelassen} nicht null, laesst ein {@link Versionskonflikt} nur DIESE Wahl samt ihren
     * braucht-Zielen aus (Grund in {@code ausgelassen}), statt die ganze Auswahl zu verwerfen (Stoerung 2592).
     */
    static List<Zeile> aufloesen(List<Wahl> wahl, Angebot angebot, List<PublicKey> schluessel,
                                 ModulLader.Huelle huelle, boolean latestErlaubt, List<String> ausgelassen) {
        Map<String, Zeile> ergebnis = new LinkedHashMap<>();
        for (Wahl w : wahl) {
            Zeile z;
            try {
                z = gewaehlteZeile(w, angebot, huelle, latestErlaubt);
            } catch (PasstNichtZurHuelle ex) {
                if (ausgelassen == null) {
                    throw ex;
                }
                System.out.println("[modul-lader] !!! MODUL AUSGELASSEN: " + w.name() + " " + w.version() + ": "
                        + ex.getMessage() + " - die uebrigen Module laden weiter !!!");
                ausgelassen.add(w.name() + ":" + w.version() + " (" + ex.getMessage() + ")");
                continue;
            }
            if (ausgelassen == null) {
                hinzufuegen(z, angebot, schluessel, ergebnis);
                continue;
            }
            Map<String, Zeile> versuch = new LinkedHashMap<>(ergebnis);
            try {
                hinzufuegen(z, angebot, schluessel, versuch);
                bibliotheken(List.copyOf(versuch.values()), angebot.zeilen());
                ergebnis.clear();
                ergebnis.putAll(versuch);
            } catch (Versionskonflikt | SnapshotAbgelehnt ex) {
                System.out.println("[modul-lader] !!! MODUL AUSGELASSEN: " + w.name() + " " + z.version() + ": "
                        + ex.getMessage() + " - die uebrigen Module laden weiter !!!");
                ausgelassen.add(w.name() + ":" + z.version() + " (" + ex.getMessage() + ")");
            }
        }
        List<Zeile> mitBibliotheken = new ArrayList<>(ergebnis.values());
        mitBibliotheken.addAll(bibliotheken(List.copyOf(ergebnis.values()), angebot.zeilen()));
        return List.copyOf(mitBibliotheken);
    }

    /**
     * Fremd-Bibliotheken der Module: Ort aus der {@code bib}-Zeile derselben Registry, sha256 aus der signierten
     * Liste des Moduls. Zwei Module mit derselben Bibliothek in verschiedenen Versionen (oder Hashes): Abbruch,
     * nie still eine nehmen.
     */
    static List<Zeile> bibliotheken(List<Zeile> module, List<Zeile> alle) {
        Map<String, Zeile> je = new LinkedHashMap<>();
        Map<String, String> von = new LinkedHashMap<>();
        for (Zeile m : module) {
            for (String b : m.bibliotheken()) {
                java.util.regex.Matcher x = BIBLIOTHEK.matcher(b);
                if (!x.matches()) {
                    throw new IllegalStateException("'" + m.name() + "': Bibliothek '" + b + "' unlesbar");
                }
                String ga = x.group(1) + ":" + x.group(2);
                Zeile da = je.get(ga);
                if (da != null) {
                    if (!da.version().equals(x.group(3)) || !da.sha256().equals(x.group(4))) {
                        throw new Versionskonflikt("Versionskonflikt: Bibliothek " + ga + " verlangt '" + von.get(ga)
                                + "' als " + da.version() + ", '" + m.name() + "' als " + x.group(3)
                                + " - ein gemeinsamer Klassenpfad kann nur eine haben");
                    }
                    continue;
                }
                Zeile ort = bibliothekOrt(m, ga, x.group(3), alle);
                je.put(ga, new Zeile("bib", ga, x.group(3), null, x.group(4), null, List.of(), List.of(), ort.datei(), null,
                        ort.registry(), ort.index()));
                von.put(ga, m.name());
            }
        }
        return List.copyOf(je.values());
    }

    private static Zeile bibliothekOrt(Zeile m, String ga, String version, List<Zeile> alle) {
        return alle.stream().filter(z -> z.istBibliothek() && z.name().equals(ga) && z.version().equals(version)
                        // Karte 2724: ein SNAPSHOT hat keine eigene Registry, der Ort kommt aus jeder (sha256 signiert vom Release)
                        && (istSnapshot(m) || z.registry().equals(m.registry()))).findFirst()
                .orElseThrow(() -> new IllegalStateException("'" + m.name() + "' braucht Bibliothek " + ga + ":"
                        + version + ", Registry '" + m.registry() + "' hat dafuer keine 'bib'-Zeile"));
    }

    /**
     * Liefert die Huelle dieselbe Bibliothek, gilt ihre Fassung: gleiche Version = nicht nachladen, andere Version =
     * Abbruch mit klarer Meldung (frueher: still uebersprungen, z.B. jcommander 1.72 statt 1.85).
     */
    static List<Zeile> gegenHuelle(List<Zeile> zeilen, Path huelle) throws IOException {
        if (huelle == null || !Files.isRegularFile(huelle)) {
            return zeilen;
        }
        Map<String, String> libs = new LinkedHashMap<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(huelle.toFile())) {
            zip.stream().map(java.util.zip.ZipEntry::getName)
                    .filter(n -> n.startsWith("BOOT-INF/lib/") && n.endsWith(".jar"))
                    .forEach(n -> libs.put(n.substring(13, n.length() - 4), n));
        }
        List<Zeile> out = new ArrayList<>();
        for (Zeile z : zeilen) {
            if (!z.istBibliothek()) {
                out.add(z);
                continue;
            }
            if (libs.containsKey(z.artefakt() + "-" + z.version())) {
                System.out.println("[modul-lader] Bibliothek " + z.name() + ":" + z.version() + " liefert die Huelle");
                continue;
            }
            for (String l : libs.keySet()) {
                if (l.startsWith(z.artefakt() + "-") && l.length() > z.artefakt().length() + 1
                        && Character.isDigit(l.charAt(z.artefakt().length() + 1))) {
                    throw new IllegalStateException("Versionskonflikt: Bibliothek " + z.name() + " verlangt " + z.version()
                            + ", die Huelle liefert " + l.substring(z.artefakt().length() + 1) + " - nicht geladen");
                }
            }
            out.add(z);
        }
        return List.copyOf(out);
    }

    private static void hinzufuegen(Zeile z, Angebot angebot, List<PublicKey> schluessel, Map<String, Zeile> ergebnis) {
        signaturPruefen(z, schluessel);
        Zeile da = ergebnis.get(z.name());
        if (da != null) {
            if (da.version().equals(z.version())) {
                return;
            }
            if (istSnapshot(da)) { // Karte 2611: wer einen SNAPSHOT waehlt, will ihn auch fuer braucht= anderer Module
                System.out.println("[modul-lader] !!! WARNUNG: '" + z.name() + "' " + z.version() + " verlangt, geladen wird "
                        + "der gewaehlte SNAPSHOT " + da.version() + " !!!");
                return;
            }
            if (z.name().endsWith("-api") && gleicheLinie(da.version(), z.version())) {
                // Karte 2593: Vertraege (-api; im Index Art "modul") einer Linie (major.minor) sind abwaertskompatibel,
                // die hoehere gilt fuer alle (Stoerung 2592: kalenderhost-api 3.0.6 aus der Basis, 3.0.4 aus braucht=).
                Zeile hoeher = versionVergleich(da.version(), z.version()) >= 0 ? da : z;
                System.out.println("[modul-lader] !!! WARNUNG: '" + z.name() + "' verlangt in " + da.version() + " und "
                        + z.version() + " - geladen wird " + hoeher.version() + " (gleiche Linie) !!!");
                ergebnis.put(z.name(), hoeher);
                return;
            }
            throw new Versionskonflikt("'" + z.name() + "' zweimal in verschiedenen Versionen (" + da.version()
                    + ", " + z.version() + ")");
        }
        ergebnis.put(z.name(), z);
        for (String b : z.braucht()) {
            String[] nv = b.split(":");
            Zeile dep = angebot.zeilen().stream()
                    .filter(k -> k.name().equals(nv[0]) && k.version().equals(nv[1])).findFirst()
                    .orElseThrow(() -> fehlt("'" + z.name() + "' braucht " + b + ", das steht in keiner Registry", angebot, nv[0], nv[1], null));
            hinzufuegen(dep, angebot, schluessel, ergebnis);
        }
    }

    /** Karte 2593: gleiche Linie = gleiche major.minor (3.0.4 und 3.0.6 ja, 3.0.6 und 3.1.0 nein). */
    static boolean gleicheLinie(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        return x.length >= 2 && y.length >= 2 && x[0].equals(y[0]) && x[1].equals(y[1]);
    }

    private static String fehlerText(Angebot a) {
        return a.fehler().isEmpty() ? "" : " (Registry-Fehler: " + a.fehler() + ")";
    }

    /**
     * null = passt, sonst der Grund. Regel aus 1598: Eine v2-Huelle 2.M.m beruht auf v1 1.M.0; ein 1.x-root-min
     * muss darum &lt;= 1.M.0 sein. Dazu &gt;= Kompatibel-Ab.
     */
    public static String rootMinPasst(String rootMin, ModulLader.Huelle huelle) {
        int[] r = zahlen(rootMin);
        int[] h = zahlen(huelle.version());
        if (r[0] == 1 && h[0] == 2) {
            if (ModulKonfig.vergleiche(rootMin, "1." + h[1] + ".0") > 0) {
                return SCHLUESSEL_ROOT_MIN + " " + rootMin + " > v1-Basis 1." + h[1] + ".0 der Huelle " + huelle.version();
            }
        } else if (r[0] == h[0]) {
            if (ModulKonfig.vergleiche(rootMin, huelle.version()) > 0) {
                return SCHLUESSEL_ROOT_MIN + " " + rootMin + " > Huelle " + huelle.version();
            }
        } else {
            return SCHLUESSEL_ROOT_MIN + " " + rootMin + " passt zu keiner Linie der Huelle " + huelle.version();
        }
        if (ModulKonfig.vergleiche(rootMin, huelle.kompatibelAb()) < 0) {
            return SCHLUESSEL_ROOT_MIN + " " + rootMin + " < Kompatibel-Ab " + huelle.kompatibelAb();
        }
        return null;
    }

    private static int[] zahlen(String v) {
        String[] t = v.split("\\.");
        return new int[]{Integer.parseInt(t[0]), Integer.parseInt(t[1]), Integer.parseInt(t[2])};
    }

    /** Vergleicht Versionen Teil fuer Teil, Zahlen numerisch (2.2028.0 &lt; 3.0.0, 3.0.10 &gt; 3.0.9). */
    public static int versionVergleich(String a, String b) {
        String[] x = a.split("[.-]");
        String[] y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            String p = i < x.length ? x[i] : "0";
            String q = i < y.length ? y[i] : "0";
            int c = p.matches("\\d+") && q.matches("\\d+")
                    ? new java.math.BigInteger(p).compareTo(new java.math.BigInteger(q)) : p.compareTo(q);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    // ------------------------------------------------------------------------------------------ Laden

    /** Ziel der Datei einer Zeile; muss am Ursprung (Schema, Host, Port) ihres Index bleiben. */
    static URI adresse(Zeile z) {
        URI ziel = z.index().resolve(z.datei()).normalize();
        URI i = z.index();
        if (!i.getScheme().equals(ziel.getScheme()) || !java.util.Objects.equals(i.getHost(), ziel.getHost())
                || i.getPort() != ziel.getPort()) {
            throw new IllegalArgumentException("'" + z.name() + "': Datei ausserhalb der Registry: " + ziel);
        }
        return ziel;
    }

    /** Jar in den Cache (oder aus dem Cache), sha256 gegen die signierte Zeile. */
    static Path bereitstellen(Zeile z, Path cache, ModulQuelle quelle, boolean herunterladen)
            throws IOException, InterruptedException {
        Path ziel = cache.resolve(z.dateiname());
        if (istSnapshot(z)) { // Karte 2611: bei jedem Start neu, ohne sha256-Abgleich
            if (!herunterladen) {
                throw new IllegalStateException(z.dateiname() + ": SNAPSHOT nur zur Startzeit aus Reposilite");
            }
            String[] geholt = quelle.snapshotLaden(z.name(), z.version(), ziel);
            System.out.println("[modul-lader] SNAPSHOT geholt: " + z.name() + " " + z.version() + " = " + geholt[0]
                    + " (sha256 " + geholt[1] + ", ungeprueft)");
            return ziel;
        }
        if (Files.isRegularFile(ziel)) {
            if (ModulQuelle.sha256(ziel).equals(z.sha256())) {
                return ziel;
            }
            if (!herunterladen) {
                throw new IllegalStateException(z.dateiname() + ": sha256 passt nicht zur signierten Zeile");
            }
            Files.delete(ziel);
        } else if (!herunterladen) {
            throw new IllegalStateException(z.dateiname() + " fehlt");
        }
        Path temp = cache.resolve("." + z.dateiname() + "." + UUID.randomUUID() + ".tmp");
        try {
            String ist = quelle.laden(adresse(z), temp, "Modul '" + z.name() + "'");
            if (!ist.equals(z.sha256())) {
                throw new IllegalStateException("'" + z.name() + "' " + z.version() + ": sha256 " + ist
                        + " passt nicht zur signierten Zeile (" + z.sha256() + ") - nicht geladen");
            }
            Files.move(temp, ziel, StandardCopyOption.ATOMIC_MOVE);
            return ziel;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Karte 2408 Teil 2: ruft die App beim Speichern auf, mit dem Zugang aus ihrem Secret-Store (der Lader kennt ihn
     * nie). Holt den Index der UI-Quelle {@code r} per HTTP Basic, loest die Wahlen gegen diese Quelle allein auf
     * ({@code braucht}, Bibliotheken), laedt jede Datei, prueft Signatur und sha256 wie der Lader und legt Index und
     * Jars nach {@code vorbereitet/<name>/}: erst vollstaendig daneben, dann umbenannt; ein Fehler laesst den
     * bisherigen Stand stehen. Die https-Pflicht prueft der Aufrufer (und {@link #mitUiQuellen}).
     */
    public static List<Zeile> vorladen(Path auswahlVerzeichnis, Registry r, String benutzerPasswort, List<PublicKey> schluessel,
                                       List<Wahl> wahl, ModulLader.Huelle huelle) throws IOException, InterruptedException {
        return vorladen(auswahlVerzeichnis, r, benutzerPasswort, schluessel, wahl, huelle, new ModulQuelle());
    }

    static List<Zeile> vorladen(Path auswahlVerzeichnis, Registry r, String benutzerPasswort, List<PublicKey> schluessel,
                                List<Wahl> wahl, ModulLader.Huelle huelle, ModulQuelle quelle)
            throws IOException, InterruptedException {
        quelle.anmeldung(r.url(), benutzerPasswort);
        List<Zeile> angebot = indexParsen(quelle.text(r.url()), r.name(), r.url());
        List<Wahl> hier = wahl.stream().filter(w -> !istSnapshot(w.version())) // Karte 2611: SNAPSHOT holt nur der Lader
                .map(w -> new Wahl(w.name(), w.version(), null)).toList();
        List<Zeile> soll = aufloesen(hier, new Angebot(angebot, Map.of()), schluessel, huelle, true);
        Path ziel = auswahlVerzeichnis.resolve(VORBEREITET).resolve(r.name());
        Path neu = ziel.resolveSibling("." + r.name() + "." + UUID.randomUUID());
        try {
            Files.createDirectories(neu);
            for (Zeile z : soll) {
                Path d = neu.resolve(z.datei()).normalize();
                if (!d.startsWith(neu)) {
                    throw new IllegalArgumentException("'" + z.name() + "': Datei ausserhalb von " + neu);
                }
                Files.createDirectories(d.getParent());
                String ist = quelle.laden(adresse(z), d, "'" + z.name() + "' " + z.version());
                if (!ist.equals(z.sha256())) {
                    throw new IllegalStateException("'" + z.name() + "' " + z.version() + ": sha256 " + ist
                            + " passt nicht zur signierten Zeile (" + z.sha256() + ") - nicht vorgeladen");
                }
            }
            atomarSchreiben(neu.resolve(EINGEBETTET_INDEX), indexText(soll, "vorgeladen von der App fuer Quelle " + r.name()));
            if (Files.exists(ziel)) {
                Path alt = ziel.resolveSibling("." + r.name() + ".alt." + UUID.randomUUID());
                Files.move(ziel, alt, StandardCopyOption.ATOMIC_MOVE);
                loeschen(alt);
            }
            Files.move(neu, ziel, StandardCopyOption.ATOMIC_MOVE);
            return soll;
        } finally {
            loeschen(neu);
        }
    }

    /** Ein Verzeichnis samt Inhalt; fehlt es, nichts. */
    public static void loeschen(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (java.util.stream.Stream<Path> s = Files.walk(p)) {
            for (Path x : s.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(x);
            }
        }
    }

    /** Eintraege fuer die bestehenden Pruefungen (api/braucht-Ziele sind Bibliotheken). */
    static List<ModulKonfig.Eintrag> eintraege(List<Zeile> zeilen) {
        Set<String> gebraucht = new LinkedHashSet<>();
        zeilen.forEach(z -> z.braucht().forEach(b -> gebraucht.add(b.split(":")[0])));
        return zeilen.stream().map(z -> z.eintrag(z.istBibliothek() || gebraucht.contains(z.name()))).toList();
    }

    static String indexText(List<Zeile> zeilen, String kommentar) {
        StringBuilder sb = new StringBuilder(INDEX_KOPF).append("\n# ").append(kommentar).append('\n');
        // Karte 2611: SNAPSHOT-Zeilen nie in einen Index (stand.txt, eingebettet, vorgeladen): die bleiben signiert
        zeilen.stream().filter(z -> !istSnapshot(z)).forEach(z -> sb.append(z.alsIndexZeile()).append('\n'));
        return sb.toString();
    }

    static void atomarSchreiben(Path ziel, String text) throws IOException {
        Path temp = ziel.resolveSibling("." + ziel.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            Files.writeString(temp, text, StandardCharsets.UTF_8);
            Files.move(temp, ziel, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** {@code status.txt}: was beim letzten Start geschah (liest die Seite). */
    static void statusSchreiben(Path verzeichnis, String ergebnis, String grund, List<Zeile> geladen) {
        statusSchreiben(verzeichnis, ergebnis, grund, geladen.stream().map(z -> z.name() + ":" + z.version()).toList(),
                geladen.stream().filter(ModulAuswahl::istSnapshot).map(z -> z.name() + ":" + z.version()).toList());
    }

    /** Karte 2626: Status des {@code module.yaml}-Wegs ({@code name:version} je Eintrag, kein SNAPSHOT-Kanal). */
    static void statusSchreibenKonfig(Path verzeichnis, String ergebnis, String grund, List<String> geladen) {
        statusSchreiben(verzeichnis, ergebnis, grund, geladen, List.of());
    }

    private static void statusSchreiben(Path verzeichnis, String ergebnis, String grund, List<String> geladen,
                                        List<String> snapshots) {
        String text = "zeit=" + OffsetDateTime.now() + "\nergebnis=" + ergebnis + "\ngrund="
                + (grund == null ? "" : grund.replaceAll("[\r\n]", " ")) + "\ngeladen=" + String.join(",", geladen) + "\n";
        if (!snapshots.isEmpty()) { // Karte 2611: sichtbar fuer Seite und lader-status
            text += "snapshot=" + String.join(",", snapshots) + "\n";
        }
        try {
            atomarSchreiben(verzeichnis.resolve(STATUS), text);
        } catch (IOException ex) {
            System.out.println("[modul-lader] " + STATUS + " nicht schreibbar: " + ex.getMessage());
        }
    }

    /** Liest {@code status.txt} als Schluessel/Wert (fuer die Seite); leer, wenn es sie nicht gibt. */
    public static Map<String, String> statusLesen(Path verzeichnis) throws IOException {
        Path p = verzeichnis.resolve(STATUS);
        Map<String, String> m = new LinkedHashMap<>();
        if (Files.isRegularFile(p)) {
            for (String z : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                int i = z.indexOf('=');
                if (i > 0) {
                    m.put(z.substring(0, i), z.substring(i + 1));
                }
            }
        }
        return m;
    }

    static Optional<String> lesen(Path p) throws IOException {
        return Files.isRegularFile(p) ? Optional.of(Files.readString(p, StandardCharsets.UTF_8)) : Optional.empty();
    }

    private static String pruefe(String wert, Pattern muster, String was, String wo) {
        if (wert == null || !muster.matcher(wert).matches()) {
            throw new IllegalArgumentException(wo + ": ungueltiger Wert fuer '" + was + "': " + wert);
        }
        return wert;
    }

    private static String ohneKommentar(String zeile) {
        int i = zeile.indexOf('#');
        return (i >= 0 ? zeile.substring(0, i) : zeile).stripTrailing();
    }
}
