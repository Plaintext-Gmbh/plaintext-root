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
 * ({@code META-INF/tags}) des Klassenpfads: ein Knopf, Link oder eigenes Tag mit Aktion INNERHALB
 * einer Tabelle oder Wiederholung, dessen Aktion die Zeile oder ihren Index liest ({@code row} ist die
 * Vorgabe von {@code pt:tabelle}) oder sie per
 * {@code f:setPropertyActionListener} uebergibt. Ein {@code f:param} daneben aendert daran nichts. Gefundene Dateien muessen in der Offenen Liste
 * stehen ({@code zeilenklick-offene-seiten.txt} neben dieser Klasse) — jede behobene Seite faellt
 * aus der Liste, der Test zwingt zum Aufrauemen.</p>
 *
 * <p><b>Laufumfang (Karte 3173).</b> Der Test liegt bewusst im webapp-Modul
 * und NICHT in plaintext-root-archtests: sonst liefen Module mit noch offenen Seiten (Stufe 2)
 * bei jedem Root-Bump rot. Mit Stufe 2 wandert er in die geteilten Archtests.</p>
 *
 * <p><b>Was er NICHT misst</b>: Eingabefelder in Zeilen, die erst mit dem ganzen Formular gespeichert werden.</p>
 */
class ZeilenklickAufloesungRegelTest {

    private static final ResourcePatternResolver RESOURCEN =
            new PathMatchingResourcePatternResolver(ZeilenklickAufloesungRegelTest.class.getClassLoader());

    /** Rest eines öffnenden Tags; ein &gt; in einem Attributwert beendet ihn nicht. */
    private static final String TAG_REST = "\\b[^>\"]*+(?:\"[^\"]*+\"[^>\"]*+)*+>";
    /** Alles, was Zeilen wiederholt. */
    private static final Pattern TABLE = Pattern.compile(
            "<(p:dataTable|p:treeTable|p:tree|p:dataList|p:dataView|h:dataTable|pt:tabelle|pt:table|ui:repeat|c:forEach)" + TAG_REST);
    /** Namen, die je Zeile neu belegt werden: die Zeile selbst und ihr Index. */
    private static final Pattern VAR = Pattern.compile("\\b(?:var|rowIndexVar|varStatus)=\"(\\w+)\"");
    /** Knöpfe, Links und eigene Tags (pt:deleteButton, fw:loeschen …). */
    private static final Pattern KNOPF = Pattern.compile(
            "<([ph]:command(?:Button|Link)|(?!(?:p|h|f|ui|c|cc):)\\w+:\\w+)" + TAG_REST);
    private static final Pattern ACTION = Pattern.compile("\\saction(?:Listener)?=\"#\\{([^\"}]+)\\}\"");
    private static final Pattern FELD = Pattern.compile("<([ph]:(?:select|input|toggle|password|datePicker|spinner|rating|autoComplete|triState|chips|slider|knob|colorPicker|textEditor|signature)\\w*)" + TAG_REST);
    private static final Pattern LISTENER = Pattern.compile("<[pf]:ajax\\b[^>]*?\\slistener=\"#\\{([^\"}]+)\\}\"");
    private static final Pattern WERT = Pattern.compile("\\svalue=\"#\\{([^\"}]+)\\}\"");
    private static final Pattern SETZT = Pattern.compile("<f:setPropertyActionListener\\b[^>]*?\\bvalue=\"#\\{([^\"}]+)\\}\"");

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
    static List<String> scan(String pfad, String roh) {
        String text = Pattern.compile("<!--.*?-->", Pattern.DOTALL).matcher(roh).replaceAll("");
        Set<String> funde = new LinkedHashSet<>(); // verschachtelte Listen melden einen Knopf nur einmal
        Matcher tm = TABLE.matcher(text);
        while (tm.find()) {
            String tag = tm.group();
            Set<String> zeilenNamen = new LinkedHashSet<>();
            Matcher vm = VAR.matcher(tag);
            while (vm.find()) {
                zeilenNamen.add(vm.group(1));
            }
            if (tm.group(1).startsWith("pt:tab") && !tag.contains(" var=\"")) {
                zeilenNamen.add("row"); // Vorgabe von pt:tabelle
            }
            String block = element(text, tm.start(), tm.group(1));
            scanBlock(pfad, block, zeilenNamen, funde);
            scanFelder(pfad, block, zeilenNamen, funde);
        }
        return List.copyOf(funde);
    }

    private static void scanBlock(String pfad, String block, Set<String> zeilenNamen, Set<String> funde) {
        Matcher km = KNOPF.matcher(block);
        while (km.find()) {
            Matcher am = ACTION.matcher(km.group());
            String action = am.find() ? am.group(1).strip() : "";
            Matcher sm = SETZT.matcher(element(block, km.start(), km.group(1)));
            // Ein f:param daneben hilft nicht, wenn die Aktion trotzdem die Zeile liest.
            if (liestZeile(action, zeilenNamen) || sm.results().anyMatch(m -> liestZeile(m.group(1), zeilenNamen))) {
                funde.add(kurzPfad(pfad) + " :: " + action);
            }
        }
    }

    /** Felder, die sofort speichern: der Wert landet vor dem Listener in der Zeile, darum pt:zeilenFeld. */
    private static void scanFelder(String pfad, String block, Set<String> zeilenNamen, Set<String> funde) {
        Matcher fm = FELD.matcher(block);
        while (fm.find()) {
            String feld = element(block, fm.start(), fm.group(1));
            Matcher lm = LISTENER.matcher(feld);
            if (!lm.find() || feld.contains("<pt:zeilenFeld ")) {
                continue;
            }
            Matcher wert = WERT.matcher(fm.group());
            if (liestZeile(lm.group(1), zeilenNamen) || (wert.find() && liestZeile(wert.group(1), zeilenNamen))) {
                funde.add(kurzPfad(pfad) + " :: " + lm.group(1).strip());
            }
        }
    }

    /** Das Element ab {@code start} bis zu seinem schliessenden Tag; gleichnamige darin zählen mit. */
    private static String element(String text, int start, String name) {
        Matcher m = Pattern.compile("<(/?)" + Pattern.quote(name) + TAG_REST).matcher(text);
        int tiefe = 0;
        int ab = start;
        while (m.find(ab)) {
            if (!m.group(1).isEmpty()) {
                tiefe--;
            } else if (!m.group().endsWith("/>")) {
                tiefe++;
            }
            if (tiefe <= 0) {
                return text.substring(start, m.end());
            }
            ab = m.end();
        }
        return text.substring(start);
    }

    private static boolean liestZeile(String action, Set<String> zeilenNamen) {
        return zeilenNamen.stream().anyMatch(n ->
                Pattern.compile("(?<![\\w.'])" + Pattern.quote(n) + "\\b(?!')").matcher(action).find());
    }

    @Test
    @DisplayName("Der Scan erkennt jede Schreibweise einer Zeilenaktion")
    void scanErkenntDieSchreibweisen() {
        for (String schlecht : List.of(
                "<pt:tabelle value='x'><p:commandButton action=\"#{b.edit(row)}\"/></pt:tabelle>",
                "<pt:tabelle value='x'><pt:deleteButton action=\"#{b.weg(row)}\" update=\"fm\"/></pt:tabelle>",
                "<p:dataTable var=\"z\" rendered=\"#{a > 1}\"><p:commandLink action=\"#{b.edit(z.id, true)}\"/></p:dataTable>",
                "<p:dataTable var=\"z\" rowIndexVar=\"i\"><p:commandButton action=\"#{b.weg(i)}\"/></p:dataTable>",
                "<p:dataTable var=\"z\"><p:commandLink><f:setPropertyActionListener target=\"#{b.selected}\" value=\"#{z}\"/></p:commandLink></p:dataTable>",
                "<p:dataTable var=\"z\"><h:selectBooleanCheckbox value=\"#{z.an}\"><f:ajax listener=\"#{b.speichern(z)}\"/></h:selectBooleanCheckbox></p:dataTable>",
                "<p:dataTable var=\"z\"><p:inputText value=\"#{z.name}\"><p:ajax listener=\"#{b.speichern}\"/></p:inputText></p:dataTable>",
                "<ui:repeat var=\"a\"><ui:repeat var=\"b\"/><h:commandButton action=\"#{x.weg(a)}\"/></ui:repeat>",
                "<p:dataTable var=\"z\"><p:commandButton action=\"#{b.edit(z)}\"><f:param name=\"n\" value=\"1\"/></p:commandButton></p:dataTable>")) {
            assertEquals(1, scan("x", schlecht).size(), schlecht);
        }
        for (String gut : List.of(
                "<pt:tabelle value='x'><pt:zeilenAktion action=\"#{b.editBySchluessel()}\" key=\"#{row.id}\"/></pt:tabelle>",
                "<p:dataTable var=\"z\"><p:commandButton action=\"#{b.weg(param.z)}\"/></p:dataTable>",
                "<p:dataTable var=\"z\"><p:toggleSwitch value=\"#{z.an}\"><pt:zeilenFeld key=\"#{z.id}\"/><p:ajax listener=\"#{b.speichern(z)}\"/></p:toggleSwitch></p:dataTable>",
                "<p:dataTable var=\"z\"/><p:commandButton action=\"#{b.neu(z)}\"/>",
                "<p:dataTable var=\"z\"><!-- <p:commandButton action=\"#{b.edit(z)}\"/> --></p:dataTable>")) {
            assertEquals(List.of(), scan("x", gut), gut);
        }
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
