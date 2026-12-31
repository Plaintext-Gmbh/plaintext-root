/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.table.TableSettings;
import ch.plaintext.boot.table.TableSort;
import ch.plaintext.boot.table.TableState;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.Serializable;
import java.text.Collator;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Karte 3446: shows and adjusts a {@link Tabelle}. What a person sets up is calculated and saved by {@link TableSettings} and
 * {@link TableStateStore}, exactly as for {@code pt:tableSettings}: a page that moves here from JSF keeps every saved state.
 *
 * <p>Filter and page number live in the session, never in an address: names must not reach the history or an access log.</p>
 */
// shortcut: filters and sorts a loaded list, only one page is rendered; for tables too big to load pass the sheet to the database
@RequiredArgsConstructor
public class Tabellen {

    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.uuuu");
    private static final int MIN_BREITE = 44;
    private static final int MAX_BREITE = 2000;
    private static final int MAX_FILTERTEXT = 200;
    private static final int MAX_FILTERWERTE = 1000;
    private static final int MAX_PROFILNAME = 60;
    /** Saved widths are those of the content (PrimeFaces measured them so), the column here includes its padding. */
    private static final int INNENABSTAND = 28;

    private final ObjectProvider<TableStateStore> ablage;
    private final ObjectProvider<TableStateOwner> person;
    private final HttpServletRequest anfrage;

    /** Filter and page number, valid for one person in one tenant. */
    record Stand(String wem, Map<String, List<String>> filter, int blatt) implements Serializable {
    }

    /** A value of the selection filter. */
    public record Option(String wert, boolean gewaehlt) {
    }

    /** @param sortiert {@code ascending}, {@code descending} or {@code null}; {@code rang}: place among several sorted columns, otherwise 0 */
    public record Kopf(String schluessel, String titel, Integer breite, boolean sortierbar, String sortiert, int rang, Filter filter,
                       String text, List<Option> optionen, boolean eigen, boolean mobilAus, Function<Object, String> anzeige) {

        public String text(Object zeile) {
            return anzeige.apply(zeile);
        }

        public long gewaehlt() {
            return optionen.stream().filter(Option::gewaehlt).count();
        }
    }

    /** One line of the panel. */
    public record Zeile(String schluessel, String titel, boolean waehlbar, boolean pflicht, boolean sichtbar, boolean verschiebbar,
                        Integer breite) {
    }

    /** What {@code huelle/tabelle.html} renders. */
    public record Sicht<T>(String schluessel, TableSettings anzeige, List<Kopf> spalten, List<Zeile> panel, Blatt<T> blatt,
                           boolean gefiltert) {

        /** Sum of the columns, {@code null} as soon as one of them has no width: then the browser distributes them. */
        public Integer breite() {
            return spalten.stream().anyMatch(s -> s.breite() == null) ? null : spalten.stream().mapToInt(Kopf::breite).sum();
        }

        public boolean filterbar() {
            return spalten.stream().anyMatch(s -> s.filter() != Filter.KEINER);
        }
    }

    // ---------- show ----------

    /** @param alle every row the caller may see, in the order that applies until somebody sorts */
    public <T> Sicht<T> sicht(Tabelle<T> tabelle, List<T> alle) {
        TableSettings anzeige = anzeige(tabelle);
        List<Spalte<T>> sichtbar = sichtbar(tabelle, anzeige);
        Stand stand = stand(tabelle);
        Map<String, List<String>> filter = new LinkedHashMap<>();
        Map<String, List<String>> werte = new LinkedHashMap<>();
        List<T> zeilen = alle;
        for (Spalte<T> s : sichtbar) {
            List<String> gesucht = s.filter() == Filter.KEINER ? List.of() : stand.filter().getOrDefault(s.schluessel(), List.of());
            if (s.filter() == Filter.AUSWAHL) {
                List<String> vorhanden = alle.stream().map(z -> text(s, z)).distinct().sorted(Collator.getInstance(Locale.GERMAN)).toList();
                werte.put(s.schluessel(), vorhanden);
                gesucht = gesucht.stream().filter(new HashSet<>(vorhanden)::contains).toList(); // a value that is gone would empty the table
            }
            if (!gesucht.isEmpty()) {
                filter.put(s.schluessel(), gesucht);
                zeilen = gefiltert(s, zeilen, gesucht);
            }
        }
        List<TableSort> sortierung = sortierung(anzeige, sichtbar);
        zeilen = sortiert(sichtbar, zeilen, sortierung);

        List<Kopf> koepfe = sichtbar.stream().map(s -> kopf(s, anzeige, sortierung, filter, werte)).toList();
        List<Zeile> panel = anzeige.getOrderedColumns().stream().map(c -> new Zeile(c.getKey(), anzeige.columnLabel(c.getKey()), c.isWaehlbar(),
                c.isRequired(), immerSichtbar(c) || anzeige.isVisible(c.getKey()), c.isVerschiebbar(), pixel(anzeige, c.getKey()))).toList();
        return new Sicht<>(tabelle.schluessel(), anzeige, koepfe, panel, blatt(tabelle, anzeige, stand, zeilen), !filter.isEmpty());
    }

    /** The state of the table for this person, e.g. for values of the page that belong into the profile ({@code setPageValue}). */
    public TableSettings anzeige(Tabelle<?> tabelle) {
        List<TableColumn> spalten = tabelle.spalten().stream().filter(s -> s.darf().getAsBoolean()).map(Spalte::stamm).toList();
        TableSettings anzeige = new TableSettings(tabelle.schluessel(), spalten.stream().anyMatch(c -> c.getDefaultWidth() > 0), tabelle.blaettern());
        anzeige.init(ablage.getIfAvailable(), spalten);
        return anzeige;
    }

    private static boolean immerSichtbar(TableColumn c) {
        return c.isRequired() || !c.isWaehlbar();
    }

    private static <T> List<Spalte<T>> sichtbar(Tabelle<T> tabelle, TableSettings anzeige) {
        Map<String, Spalte<T>> alle = tabelle.spalten().stream().collect(Collectors.toMap(Spalte::schluessel, s -> s));
        return anzeige.getOrderedColumns().stream().filter(c -> immerSichtbar(c) || anzeige.isVisible(c.getKey()))
                .map(c -> alle.get(c.getKey())).toList();
    }

    private static <T> Kopf kopf(Spalte<T> s, TableSettings anzeige, List<TableSort> sortierung, Map<String, List<String>> filter,
                                 Map<String, List<String>> werte) {
        String key = s.schluessel();
        List<String> gesucht = filter.getOrDefault(key, List.of());
        TableSort sort = sortierung.stream().filter(o -> key.equals(o.getColumn())).findFirst().orElse(null);
        Integer px = pixel(anzeige, key);
        String richtung = null;
        if (sort != null) {
            richtung = sort.isDescending() ? "descending" : "ascending";
        }
        @SuppressWarnings("unchecked") // the rows of a view are those of its table
        Function<Object, String> zelle = z -> text(s, (T) z);
        return new Kopf(key, s.stamm().getLabel(), px == null ? null : px + INNENABSTAND, s.wert() != null, richtung,
                sortierung.size() > 1 ? sortierung.indexOf(sort) + 1 : 0, s.filter(), s.filter() == Filter.TEXT && !gesucht.isEmpty() ? gesucht.getFirst() : "",
                werte.getOrDefault(key, List.of()).stream().map(w -> new Option(w, gesucht.contains(w))).toList(),
                s.eigen(), s.mobilAus(), zelle);
    }

    private static Integer pixel(TableSettings anzeige, String key) {
        String breite = anzeige.breite(key);
        try {
            return breite == null ? null : Math.max(MIN_BREITE, Math.round(Float.parseFloat(breite.replace("px", "").trim())));
        } catch (NumberFormatException e) { // an old state in another unit
            return null;
        }
    }

    private <T> Blatt<T> blatt(Tabelle<T> tabelle, TableSettings anzeige, Stand stand, List<T> zeilen) {
        if (!anzeige.isPaginator()) {
            return new Blatt<>(zeilen, 1, Math.max(1, zeilen.size()), zeilen.size());
        }
        int groesse = anzeige.getSeitengroesse();
        int gewuenscht = tabelle.schluessel().equals(anfrage.getParameter("tabelle")) ? ganzzahl(anfrage.getParameter("seite"), stand.blatt()) : stand.blatt();
        int nr = Math.clamp(gewuenscht, 1, Math.max(1, Math.ceilDiv(zeilen.size(), groesse)));
        if (nr != stand.blatt()) {
            merke(tabelle, new Stand(stand.wem(), stand.filter(), nr));
        }
        return new Blatt<>(zeilen.subList((nr - 1) * groesse, Math.min(nr * groesse, zeilen.size())), nr, groesse, zeilen.size());
    }

    // ---------- values, filter, order ----------

    private static <T> String text(Spalte<T> s, T zeile) {
        Object wert = s.wert() == null ? null : s.wert().apply(zeile);
        if (wert instanceof LocalDate d) {
            return DATUM.format(d);
        }
        return wert == null ? "" : wert.toString();
    }

    private static <T> List<T> gefiltert(Spalte<T> s, List<T> zeilen, List<String> gesucht) {
        if (s.filter() == Filter.AUSWAHL) {
            return zeilen.stream().filter(z -> gesucht.contains(text(s, z))).toList();
        }
        String teil = gesucht.getFirst().toLowerCase(Locale.ROOT);
        return zeilen.stream().filter(z -> text(s, z).toLowerCase(Locale.ROOT).contains(teil)).toList();
    }

    /** Only visible columns with a value: an old state may name others. */
    private static <T> List<TableSort> sortierung(TableSettings anzeige, List<Spalte<T>> sichtbar) {
        List<TableSort> gespeichert = anzeige.getState().getSortBy();
        return gespeichert == null ? List.of() : gespeichert.stream().filter(Objects::nonNull)
                .filter(o -> sichtbar.stream().anyMatch(s -> s.wert() != null && s.schluessel().equals(o.getColumn()))).toList();
    }

    private static <T> List<T> sortiert(List<Spalte<T>> sichtbar, List<T> zeilen, List<TableSort> sortierung) {
        Collator sprache = Collator.getInstance(Locale.GERMAN);
        Comparator<T> ordnung = null;
        for (TableSort sort : sortierung) {
            Spalte<T> s = sichtbar.stream().filter(k -> k.schluessel().equals(sort.getColumn())).findFirst().orElseThrow();
            Comparator<Object> werte = (a, b) -> vergleiche(a, b, sprache);
            Comparator<T> naechste = Comparator.comparing(z -> leerAlsNull(s.wert().apply(z)),
                    Comparator.nullsLast(sort.isDescending() ? werte.reversed() : werte)); // empty ones last, either way
            ordnung = ordnung == null ? naechste : ordnung.thenComparing(naechste);
        }
        return ordnung == null ? zeilen : zeilen.stream().sorted(ordnung).toList();
    }

    private static Object leerAlsNull(Object wert) {
        return wert instanceof String s && s.isBlank() ? null : wert;
    }

    @SuppressWarnings("unchecked") // both values come from the same column
    private static int vergleiche(Object a, Object b, Collator sprache) {
        return a instanceof String s && b instanceof String t ? sprache.compare(s, t) : ((Comparable<Object>) a).compareTo(b);
    }

    // ---------- adjust ----------

    /**
     * Takes over one change from {@code huelle/tabelle.html}; the page calls it from {@code @PostMapping(params = "aktion=tabelle")}
     * and redirects to itself. A change for another table of the page is left alone.
     */
    public void aendere(Tabelle<?> tabelle, MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        if (!tabelle.schluessel().equals(werte.getFirst("tabelle"))) {
            return;
        }
        TableSettings anzeige = anzeige(tabelle);
        String was = Objects.requireNonNullElse(werte.getFirst("was"), "");
        Meldung meldung = null;
        switch (was) {
            case "einstellen" -> einstellen(anzeige, werte);
            case "alle-ein" -> anzeige.alleSpaltenEin();
            case "alle-aus" -> anzeige.alleSpaltenAus();
            case "standard" -> anzeige.standardSpalten();
            case "zeilen" -> {
                zeilenProSeite(anzeige, werte.getFirst("zeilen"));
                anzeige.persist();
                merke(tabelle, new Stand(wem(), stand(tabelle).filter(), 1));
            }
            case "sortieren" -> sortieren(tabelle, anzeige, werte.getFirst("spalte"), "true".equals(werte.getFirst("dazu")));
            case "filtern" -> merke(tabelle, new Stand(wem(), filter(tabelle, werte), 1));
            case "filter-loeschen" -> merke(tabelle, new Stand(wem(), Map.of(), 1));
            case "profil" -> profil(anzeige, werte.getFirst("profil"));
            case "profil-neu" -> meldung = profilNeu(anzeige, werte.getFirst("name"));
            case "profil-loeschen" -> anzeige.deleteProfile();
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (meldung != null) {
            ziel.addFlashAttribute("meldung", meldung);
        }
        if ("true".equals(werte.getFirst("offen"))) {
            ziel.addFlashAttribute("tabelleOffen", tabelle.schluessel());
        }
    }

    /** The whole panel at once. Only what differs is stored, otherwise today's defaults would become everybody's own setting. */
    private static void einstellen(TableSettings anzeige, MultiValueMap<String, String> werte) {
        List<String> bisher = anzeige.getSpaltenReihenfolge();
        List<String> reihe = werte.getOrDefault("reihe", List.of());
        if (!reihe.equals(bisher) && reihe.size() == bisher.size() && new HashSet<>(reihe).equals(new HashSet<>(bisher))) {
            anzeige.setSpaltenReihenfolge(reihe);
        }
        List<String> sichtbar = werte.getOrDefault("sichtbar", List.of());
        for (TableColumn c : anzeige.getColumns()) {
            boolean an = immerSichtbar(c) || sichtbar.contains(c.getKey());
            if (an != anzeige.isVisible(c.getKey())) {
                anzeige.setVisible(c.getKey(), an);
            }
            breite(anzeige, c.getKey(), werte.getFirst("breite_" + c.getKey()));
        }
        boolean oben = werte.containsKey("oben");
        if (oben != anzeige.isPaginatorOben()) {
            anzeige.setPaginatorOben(oben);
        }
        boolean unten = werte.containsKey("unten");
        if (unten != anzeige.isPaginatorUnten()) {
            anzeige.setPaginatorUnten(unten);
        }
        zeilenProSeite(anzeige, werte.getFirst("zeilen"));
        TableState stand = anzeige.getState();
        int hoehe = ganzzahl(werte.getFirst("hoehe"), 0);
        if (hoehe >= 100 && hoehe <= 4000) {
            stand.setListenHoehe(hoehe);
        }
        anzeige.persist();
    }

    /** Empty: back to the default of the page. Anything but a number in range is dropped. */
    private static void breite(TableSettings anzeige, String key, String wert) {
        if (wert == null || !anzeige.isMitBreiten()) {
            return;
        }
        int px = ganzzahl(wert, 0);
        if (wert.isBlank()) {
            anzeige.getState().getColumnWidths().remove(key);
        } else if (px >= MIN_BREITE && px <= MAX_BREITE && !Objects.equals(px, pixel(anzeige, key))) {
            anzeige.getState().getColumnWidths().put(key, px + "px");
        }
    }

    private static void zeilenProSeite(TableSettings anzeige, String wert) {
        int zeilen = ganzzahl(wert, 0);
        if (anzeige.getSeitengroessen().contains(zeilen) && zeilen != anzeige.getSeitengroesse()) {
            anzeige.setSeitengroesse(zeilen);
        }
    }

    /** @param dazu keep the other sorted columns (Ctrl or Shift with the click) */
    private static <T> void sortieren(Tabelle<T> tabelle, TableSettings anzeige, String key, boolean dazu) {
        List<Spalte<T>> sichtbar = sichtbar(tabelle, anzeige);
        if (sichtbar.stream().noneMatch(s -> s.wert() != null && s.schluessel().equals(key))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        List<TableSort> bisher = sortierung(anzeige, sichtbar);
        boolean absteigend = bisher.stream().anyMatch(o -> key.equals(o.getColumn()) && !o.isDescending());
        TableSort neu = new TableSort(key, key, absteigend);
        List<TableSort> liste = new ArrayList<>(dazu ? bisher : List.of());
        liste.replaceAll(o -> key.equals(o.getColumn()) ? neu : o);
        if (!liste.contains(neu)) {
            liste.add(neu);
        }
        anzeige.getState().setSortBy(liste);
        anzeige.persist();
    }

    private static Map<String, List<String>> filter(Tabelle<?> tabelle, MultiValueMap<String, String> werte) {
        Map<String, List<String>> filter = new LinkedHashMap<>();
        for (Spalte<?> s : tabelle.spalten()) {
            if (s.filter() == Filter.KEINER || !s.darf().getAsBoolean()) {
                continue;
            }
            List<String> gesucht = werte.getOrDefault("filter_" + s.schluessel(), List.of()).stream()
                    .map(w -> s.filter() == Filter.TEXT ? w.strip() : w)
                    .filter(w -> w.length() <= MAX_FILTERTEXT && (s.filter() == Filter.AUSWAHL || !w.isEmpty())).limit(MAX_FILTERWERTE).toList();
            if (!gesucht.isEmpty()) {
                filter.put(s.schluessel(), new ArrayList<>(gesucht));
            }
        }
        return filter;
    }

    private static void profil(TableSettings anzeige, String name) {
        if (anzeige.getProfileNames().contains(name)) {
            anzeige.setSelectedProfile(name);
            anzeige.onProfileSelected();
        }
    }

    private static Meldung profilNeu(TableSettings anzeige, String eingabe) {
        String name = eingabe == null ? "" : eingabe.strip();
        if (name.isEmpty() || name.length() > MAX_PROFILNAME) {
            return Meldung.fehler("Profil nicht angelegt", "Bitte einen Namen mit höchstens 60 Zeichen eingeben.");
        }
        if (anzeige.getProfileNames().contains(name)) {
            return Meldung.fehler("Profil nicht angelegt", "Ein Profil mit diesem Namen gibt es schon.");
        }
        anzeige.setNewProfileName(name);
        anzeige.createProfile();
        return Meldung.info("Profil angelegt");
    }

    // ---------- filter and page number in the session ----------

    private String wem() {
        TableStateOwner p = person.getIfAvailable();
        return p == null ? "/" : p.getUser() + "/" + p.getMandat();
    }

    private Stand stand(Tabelle<?> tabelle) {
        HttpSession sitzung = anfrage.getSession(false);
        return sitzung != null && sitzung.getAttribute(name(tabelle)) instanceof Stand s && s.wem().equals(wem()) ? s : new Stand(wem(), Map.of(), 1);
    }

    private void merke(Tabelle<?> tabelle, Stand stand) {
        anfrage.getSession().setAttribute(name(tabelle), stand);
    }

    private static String name(Tabelle<?> tabelle) {
        return Tabellen.class.getName() + "." + tabelle.schluessel();
    }

    private static int ganzzahl(String wert, int sonst) {
        try {
            return wert == null ? sonst : Integer.parseInt(wert.strip());
        } catch (NumberFormatException e) {
            return sonst;
        }
    }
}
