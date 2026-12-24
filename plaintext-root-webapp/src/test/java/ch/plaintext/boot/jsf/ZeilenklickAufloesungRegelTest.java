/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.jsf;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3173 (Stufe 3): Zeilenaktionen in Tabellen muessen den Eintragsschluessel render-zeitfest
 * mitschicken — nicht ueber die Zeile aufloesen.
 *
 * <p><b>Der Defekt.</b> {@code action="#{bean.bearbeiten(row)}} wird beim Klick serverseitig ueber
 * den Zeilenindex gegen die aktuelle Liste aufgeloest. Zwei Tabs und eine geaenderte Liste genuegen,
 * damit der Klick den falschen Eintrag trifft — auch beim Loeschen. Beleg: der
 * Zwei-Tabs-Browser-Test {@code ZeilenklickZweiTabsPlaywrightIT} in diesem Modul
 * (Karte 3173). Sicher ist nur, wer den Schluessel als {@code f:param} mit dem KNOPP selbst
 * mitschickt ({@code pt:zeilenAktion}, {@code pt:deleteButton key=...}) und im Bean nur in der
 * sichtbaren Liste sucht ({@code ZeilenSchluessel}).</p>
 *
 * <p><b>Was er misst.</b> Alle Views ({@code META-INF/resources}, rekursiv) und Tag-Dateien
 * ({@code META-INF/tags}) des Klassenpfads: ein {@code p:commandButton/Link} INNERHALB einer
 * Tabelle, dessen Aktion die Zeilenvariable referenziert oder ein {@code setPropertyActionListener}
 * auf {@code selected} setzt, ohne dass ein {@code f:param} im eigenen Element liegt — der
 * Umkreis eines Nachbarknopfs zaehlt nicht. Gefundene Dateien muessen in der Offenen Liste
 * stehen ({@code zeilenklick-offene-seiten.txt} neben dieser Klasse) — jede behobene Seite faellt
 * aus der Liste, der Test zwingt zum Aufrauemen.</p>
 *
 * <p><b>Laufumfang (Karte 3173).</b> Der Test liegt bewusst im webapp-Modul
 * und NICHT in plaintext-root-archtests: sonst liefen Module mit noch offenen Seiten (Stufe 2)
 * bei jedem Root-Bump rot. Mit Stufe 2 wandert er in die geteilten Archtests.</p>
 *
 * <p><b>Was er NICHT misst</b> (dokumentiert in der Offenen Liste): Zeilen-Eingabewerte ueber
 * {@code p:ajax}-Wertbindungen (z.B. {@code p:toggleSwitch}) — dafuer braucht es ein eigenes
 * Muster (Stufe 2).</p>
 */
class ZeilenklickAufloesungRegelTest {

    private static final ResourcePatternResolver RESOURCEN =
            new PathMatchingResourcePatternResolver(ZeilenklickAufloesungRegelTest.class.getClassLoader());

    private static final Pattern TABLE = Pattern.compile(
            "<(?:p:dataTable|pt:tabelle|pt:table)\\b[^>]*>");
    private static final Pattern TABLE_ENDE = Pattern.compile(
            "</(?:p:dataTable|pt:tabelle|pt:table)>");
    private static final Pattern VAR = Pattern.compile("\\bvar=\"(\\w+)\"");
    private static final Pattern ACTION = Pattern.compile(
            "<p:command(?:Button|Link)\\b[^>]*?action(?:Listener)?=\"#\\{([^\"}]+)\\}\"", Pattern.DOTALL);
    private static final Pattern SET_PROPERTY_SELECTED = Pattern.compile(
            "f:setPropertyActionListener[^>]*target=\"#\\{[^}]*selected");

    @Test
    @DisplayName("Keine Tabellen-Zeilenaktion loest ueber die Zeile auf (Offene Liste ausgenommen)")
    void keineZeilenaktionOhneSchluessel() throws IOException {
        Set<String> offen = offeneListe();
        List<String> funde = new ArrayList<>();
        int gescannt = 0;
        for (String ort : new String[] {"classpath*:META-INF/resources/**/*.xhtml",
                                        "classpath*:META-INF/tags/*.xhtml"}) {
            for (Resource r : RESOURCEN.getResources(ort)) {
                if (!r.isReadable()) {
                    continue;
                }
                gescannt++;
                String text = lese(r);
                for (String fund : scan(r.getURL().toString(), text)) {
                    if (offen.stream().noneMatch(fund::contains)) {
                        funde.add(fund);
                    }
                }
            }
        }
        assertTrue(gescannt > 0, "Der Test hat keine einzige xhtml-Datei gefunden — so prueft er nichts");
        assertEquals(List.of(), funde, () -> "Zeilenaktionen ohne render-zeitfesten Schluessel gefunden"
                + " (Karte 3173). Beheben mit pt:zeilenAktion / pt:deleteButton key=... und"
                + " ZeilenSchluessel im Bean; nur dokumentierte Ausnahmen gehoeren in eine Datei"
                + " zeilenklick-offene-seiten.txt auf dem eigenen Klassenpfad");
    }

    private static String lese(Resource r) throws IOException {
        try (InputStream in = r.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Funde einer Datei als "pfad :: aktion". */
    private static List<String> scan(String pfad, String text) {
        List<String> funde = new ArrayList<>();
        List<MatchResult> starts = new ArrayList<>();
        Matcher tm = TABLE.matcher(text);
        while (tm.find()) {
            starts.add(tm.toMatchResult());
        }
        for (int i = 0; i < starts.size(); i++) {
            int pos = starts.get(i).start();
            String tag = starts.get(i).group();
            Matcher vm = VAR.matcher(tag);
            String var = vm.find() ? vm.group(1) : null;
            Matcher ende = TABLE_ENDE.matcher(text.substring(pos));
            String block = ende.find() ? text.substring(pos, pos + ende.end()) : text.substring(pos);
            funde.addAll(scanBlock(pfad, block, var));
        }
        return funde;
    }

    private static List<String> scanBlock(String pfad, String block, String var) {
        List<String> funde = new ArrayList<>();
        Matcher am = ACTION.matcher(block);
        while (am.find()) {
            String action = am.group(1).strip();
            String element = eigenesElement(block, am.start());
            if (element.contains("<f:param")) {
                continue; // Schluessel wird render-zeitfest mitgeschickt
            }
            if (!istZeilenbezogen(action, element, var)) {
                continue;
            }
            funde.add(kurzPfad(pfad) + " :: " + action);
        }
        return funde;
    }

    /**
     * Das eigene Element des Kommandos: oeffnender Tag bis zum schliessenden {@code </p:command…>},
     * bei Selbstschliesser nur der Tag selbst. Ein f:param NEBEN dem Knopf (anderer Spaltenknopf,
     * bis zu 400 Zeichen entfernt) gehoert nicht dazu.
     */
    private static String eigenesElement(String block, int start) {
        int tagEnde = block.indexOf('>', start);
        if (tagEnde < 0) {
            return block.substring(start);
        }
        boolean selbstschliessend = tagEnde > 0 && block.charAt(tagEnde - 1) == '/';
        if (selbstschliessend) {
            return block.substring(start, tagEnde + 1);
        }
        Matcher zu = Pattern.compile("</p:command(?:Button|Link)>").matcher(block);
        if (zu.find(tagEnde)) {
            return block.substring(start, zu.end());
        }
        return block.substring(start, tagEnde + 1);
    }

    private static boolean istZeilenbezogen(String action, String element, String var) {
        String arg = "";
        int klammerAuf = action.indexOf('(');
        if (klammerAuf >= 0 && action.endsWith(")")) {
            arg = action.substring(klammerAuf + 1, action.length() - 1).strip();
        }
        if (var != null && (Pattern.compile("\\b" + Pattern.quote(var) + "\\.").matcher(action).find()
                || Pattern.compile("\\b" + Pattern.quote(var) + "\\b\\s*[)\\]]").matcher(action).find())) {
            return true;
        }
        if (arg.equals(var)) {
            return true;
        }
        if (SET_PROPERTY_SELECTED.matcher(element).find()) {
            return true;
        }
        return false;
    }

    /** Pfad ab META-INF, damit Funde lesbar und in der Offenen Liste auffindbar sind. */
    private static String kurzPfad(String url) {
        int idx = url.indexOf("META-INF/");
        return idx >= 0 ? url.substring(idx) : url;
    }

    /**
     * Die Offene Liste: Pfad-Suffixe (pro Zeile), Kommentare mit #. ALLE Dateien dieses Namens
     * auf dem Klassenpfad werden zusammengefuehrt — ein Consumer kann seine noch offenen Seiten
     * in einer eigenen {@code zeilenklick-offene-seiten.txt} dokumentieren, ohne das Jar zu
     * aendern (Karte 3173, Stufe 2: Module arbeiten ihre Seiten ab und streichen sie dort).
     */
    private static Set<String> offeneListe() throws IOException {
        Set<String> eintraege = new LinkedHashSet<>();
        int kopien = 0;
        var alle = ZeilenklickAufloesungRegelTest.class.getClassLoader()
                .getResources("zeilenklick-offene-seiten.txt");
        while (alle.hasMoreElements()) {
            kopien++;
            try (InputStream in = alle.nextElement().openStream()) {
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                for (String zeile : text.split("\n")) {
                    String eintrag = zeile.strip();
                    if (!eintrag.isEmpty() && !eintrag.startsWith("#")) {
                        eintraege.add(eintrag);
                    }
                }
            }
        }
        assertTrue(kopien > 0, "Keine Kopie der Offenen Liste (zeilenklick-offene-seiten.txt) gefunden");
        return eintraege;
    }
}
