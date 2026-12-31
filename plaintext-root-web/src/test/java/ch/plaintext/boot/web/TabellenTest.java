/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.table.TableSort;
import ch.plaintext.boot.table.TableState;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen.Kopf;
import ch.plaintext.boot.web.Tabellen.Sicht;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3446: what the person set up, what a request may change and what never reaches the page. */
class TabellenTest {

    private record Person(int id, String name, String ort, String lohn) {
    }

    private static final List<Person> ALLE = List.of(new Person(1, "Muster", "Bern", "c"), new Person(2, "Äbi", "Genf", "b"),
            new Person(3, "Zoller", "Bern", "a"), new Person(4, "", "Genf", "d"));

    private String wer = "anna";
    private String mandat = "alpha";
    private boolean darfLohn;
    private final Map<String, TableState> ablage = new HashMap<>();
    private final MockHttpSession sitzung = new MockHttpSession();
    private final MockHttpServletRequest anfrage = new MockHttpServletRequest();
    private final RedirectAttributesModelMap ziel = new RedirectAttributesModelMap();
    private final Tabellen tabellen;

    private final Tabelle<Person> tabelle = new Tabelle<>("personen", PagingVorgabe.unten(20),
            Spalte.<Person>wert(new TableColumn("id", "Id", 60), Person::id),
            Spalte.<Person>wert(new TableColumn("name", "Name", 200, true, true), Person::name).mitFilter(Filter.TEXT),
            Spalte.<Person>wert(new TableColumn("ort", "Ort", 100), Person::ort).mitFilter(Filter.AUSWAHL),
            Spalte.<Person>wert(new TableColumn("lohn", "Lohn", 100), Person::lohn).mitFilter(Filter.TEXT).nur(() -> darfLohn),
            Spalte.knopf(TableColumn.knopfSpalte("aktion", 60)));

    TabellenTest() {
        anfrage.setSession(sitzung);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("ablage", new TableStateStore() {
            @Override
            public TableState load(String seite) {
                return ablage.get(wer + "/" + mandat + "/" + seite);
            }

            @Override
            public void save(String seite, TableState stand) {
                ablage.put(wer + "/" + mandat + "/" + seite, stand);
            }
        });
        beans.addBean("person", new TableStateOwner() {
            @Override
            public String getUser() {
                return wer;
            }

            @Override
            public String getMandat() {
                return mandat;
            }
        });
        tabellen = new Tabellen(beans.getBeanProvider(TableStateStore.class), beans.getBeanProvider(TableStateOwner.class), anfrage);
    }

    private void aendere(String was, String... paare) {
        LinkedMultiValueMap<String, String> werte = new LinkedMultiValueMap<>();
        werte.add("tabelle", "personen");
        werte.add("was", was);
        for (int i = 0; i < paare.length; i += 2) {
            werte.add(paare[i], paare[i + 1]);
        }
        tabellen.aendere(tabelle, werte, ziel);
    }

    private Sicht<Person> sicht() {
        return tabellen.sicht(tabelle, ALLE);
    }

    private List<Integer> ids() {
        return sicht().blatt().zeilen().stream().map(Person::id).toList();
    }

    private List<String> spalten() {
        return sicht().spalten().stream().map(Kopf::schluessel).toList();
    }

    private TableState gespeichert() {
        return ablage.get(wer + "/" + mandat + "/personen");
    }

    @Test
    void sortiertNachSpracheUndLeereZuletzt() {
        assertEquals(List.of(1, 2, 3, 4), ids(), "Reihenfolge der Seite, solange niemand sortiert");
        aendere("sortieren", "spalte", "name");
        assertEquals(List.of(2, 1, 3, 4), ids());
        assertEquals("ascending", sicht().spalten().get(1).sortiert());
        aendere("sortieren", "spalte", "name");
        assertEquals(List.of(3, 1, 2, 4), ids(), "leere auch absteigend zuletzt");
        aendere("sortieren", "spalte", "ort");
        aendere("sortieren", "spalte", "id", "dazu", "true");
        aendere("sortieren", "spalte", "id", "dazu", "true");
        assertEquals(List.of(3, 1, 4, 2), ids(), "Ort aufsteigend, darin Id absteigend");
        assertEquals(List.of("ort", "id"), gespeichert().getSortBy().stream().map(TableSort::getColumn).toList());
    }

    @Test
    void filtertNurWasZurAuswahlStehtUndVergisstBeimWechselDerPerson() {
        aendere("filtern", "filter_name", " OLL ", "filter_id", "1", "filter_gibtsnicht", "x");
        assertEquals(List.of(3), ids());
        assertTrue(sicht().gefiltert());
        aendere("filtern", "filter_ort", "Genf");
        assertEquals(List.of(2, 4), ids());
        assertEquals(1, sicht().spalten().get(2).gewaehlt());
        assertEquals(List.of(1), tabellen.sicht(tabelle, ALLE.subList(0, 1)).blatt().zeilen().stream().map(Person::id).toList(),
                "ein Wert, den es nicht mehr gibt, filtert nicht");
        mandat = "beta";
        assertEquals(4, ids().size(), "anderer Mandant, eigener Filter");
        mandat = "alpha";
        assertEquals(2, ids().size());
        wer = "bert";
        assertEquals(4, ids().size());
        wer = "anna";
        aendere("filter-loeschen");
        assertEquals(4, ids().size());
    }

    @Test
    void ausgeblendeteSpalteFiltertUndSortiertNicht() {
        aendere("filtern", "filter_ort", "Genf");
        aendere("sortieren", "spalte", "ort");
        aendere("einstellen", "sichtbar", "id");
        assertEquals(List.of("id", "name", "aktion"), spalten());
        assertEquals(List.of(1, 2, 3, 4), ids());
    }

    @Test
    void verboteneSpalteErscheintNirgendsUndNimmtNichtsAn() {
        assertFalse(spalten().contains("lohn"));
        assertTrue(sicht().panel().stream().noneMatch(z -> z.schluessel().equals("lohn")));
        aendere("filtern", "filter_lohn", "a");
        assertEquals(4, ids().size(), "sonst liesse sich der Wert erraten");
        assertThrows(ResponseStatusException.class, () -> aendere("sortieren", "spalte", "lohn"));
        assertThrows(ResponseStatusException.class, () -> aendere("sortieren", "spalte", "aktion"));
        assertThrows(ResponseStatusException.class, () -> aendere("sortieren"));
        assertThrows(ResponseStatusException.class, () -> aendere("erfunden"));
        aendere("einstellen", "sichtbar", "lohn", "breite_lohn", "300");
        assertFalse(spalten().contains("lohn"));

        darfLohn = true;
        aendere("sortieren", "spalte", "lohn");
        assertEquals(List.of(3, 2, 1, 4), ids());
        darfLohn = false;
        assertEquals(List.of(1, 2, 3, 4), ids(), "Recht entzogen: der gemerkte Stand verrät die Reihenfolge nicht mehr");
    }

    @Test
    void reihenfolgeBreiteUndSichtbarkeitWerdenGeprueftUndGespeichert() {
        aendere("einstellen", "reihe", "ort", "reihe", "name", "reihe", "id", "reihe", "aktion", "sichtbar", "ort", "sichtbar", "id",
                "sichtbar", "aktion", "breite_ort", "333", "breite_id", "5", "breite_name", "abc", "unten", "on", "hoehe", "250");
        assertEquals(List.of("ort", "name", "id", "aktion"), spalten());
        assertEquals(Map.of("ort", "333px"), gespeichert().getColumnWidths(), "nur gültige Zahlen, keine Vorgaben festgeschrieben");
        assertEquals(250, tabellen.anzeige(tabelle).getListenHoehe());
        aendere("einstellen", "reihe", "ort", "reihe", "erfunden", "sichtbar", "ort", "breite_ort", "", "unten", "on");
        assertEquals(List.of("ort", "name"), spalten().subList(0, 2), "unvollständige Reihenfolge zählt nicht, Pflichtspalte bleibt");
        assertTrue(gespeichert().getColumnWidths().isEmpty(), "leer heisst Vorgabe");
        aendere("standard");
        assertTrue(spalten().contains("id"));
    }

    @Test
    void profileNehmenDenStandMit() {
        aendere("profil-neu", "name", "  ");
        assertTrue(((Meldung) ziel.getFlashAttributes().get("meldung")).fehler());
        aendere("einstellen", "sichtbar", "id", "unten", "on");
        aendere("profil-neu", "name", "Kurz");
        assertEquals("Profil angelegt", ((Meldung) ziel.getFlashAttributes().get("meldung")).titel());
        aendere("profil-neu", "name", "Kurz");
        assertTrue(((Meldung) ziel.getFlashAttributes().get("meldung")).fehler());
        aendere("profil", "profil", "Standard");
        aendere("alle-ein"); // a change belongs to the selected profile, as in pt:tableSettings
        aendere("profil", "profil", "erfunden");
        assertTrue(spalten().contains("ort"));
        aendere("profil", "profil", "Kurz");
        assertFalse(spalten().contains("ort"));
        aendere("profil-loeschen");
        assertFalse(tabellen.anzeige(tabelle).getProfileNames().contains("Kurz"));
        assertFalse(spalten().contains("ort"), "nur das Profil ist weg, nicht die Einstellung");
    }

    @Test
    void blaettertAufDemServerUndMerktDasBlatt() {
        List<Person> viele = IntStream.rangeClosed(1, 45).mapToObj(i -> new Person(i, "P" + i, "Bern", "x")).toList();
        anfrage.setParameter("tabelle", "personen");
        anfrage.setParameter("seite", "2");
        assertEquals(21, tabellen.sicht(tabelle, viele).blatt().zeilen().getFirst().id());
        anfrage.removeAllParameters();
        assertEquals(2, tabellen.sicht(tabelle, viele).blatt().nr(), "nach einer Aktion auf derselben Seite");
        anfrage.setParameter("seite", "3");
        assertEquals(2, tabellen.sicht(tabelle, viele).blatt().nr(), "Blatt einer anderen Tabelle der Seite");
        anfrage.setParameter("tabelle", "personen");
        anfrage.setParameter("seite", "quatsch");
        assertEquals(2, tabellen.sicht(tabelle, viele).blatt().nr());
        aendere("zeilen", "zeilen", "7");
        assertEquals(20, tabellen.sicht(tabelle, viele).blatt().groesse(), "nur angebotene Grössen");
        aendere("einstellen", "sichtbar", "id");
        Blatt<Person> alles = tabellen.sicht(tabelle, viele).blatt();
        assertEquals(45, alles.zeilen().size(), "ohne Blättern alle Zeilen");
        assertEquals(1, alles.getLetztes());
    }

    @Test
    void aenderungFuerEineAndereTabelleBleibtOhneWirkung() {
        LinkedMultiValueMap<String, String> werte = new LinkedMultiValueMap<>(Map.of("tabelle", List.of("andere"), "was", List.of("alle-aus")));
        tabellen.aendere(tabelle, werte, ziel);
        assertEquals(4, spalten().size());
        assertTrue(ziel.getFlashAttributes().isEmpty());
    }

    @Test
    void beschreibungFehlerhafterTabellenFaelltAuf() {
        TableColumn a = new TableColumn("a", "A", 0);
        assertThrows(IllegalArgumentException.class, () -> new Tabelle<Person>("x y", PagingVorgabe.aus()));
        assertThrows(IllegalArgumentException.class, () -> new Tabelle<>("x", PagingVorgabe.aus(), Spalte.<Person>knopf(a), Spalte.knopf(a)));
        Spalte<Person> knopf = Spalte.knopf(a);
        assertThrows(IllegalStateException.class, () -> knopf.mitFilter(Filter.TEXT));
        assertNull(tabellen.sicht(new Tabelle<>("ohne", PagingVorgabe.aus(), knopf), ALLE).breite());
    }
}
