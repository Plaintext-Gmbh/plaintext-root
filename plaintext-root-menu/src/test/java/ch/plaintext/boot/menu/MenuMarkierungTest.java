/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.primefaces.model.menu.DefaultMenuModel;
import org.primefaces.model.menu.MenuElement;
import org.primefaces.model.menu.MenuModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Karte 3087: which entry belongs to the open page, and which submenus lie above it. */
class MenuMarkierungTest {

    private final PrimefacesMenuItem home = eintrag("home.html");
    private final PrimefacesSubmenu slides = submenu("Slides", eintrag("praesentation.html"), eintrag("diashows.htm"));
    private final PrimefacesSubmenu tief = submenu("Tief", eintrag("mannschaft-liste.htm"), eintrag("abo.html"), eintrag("abo-einstellungen.html"));
    private final PrimefacesSubmenu verwaltung = submenu("Verwaltung", eintrag("liste.html"), eintrag("liste.html?typ=a"),
            eintrag("liste.html?typ=a&art=b"), eintrag("mandatemenu.html"), tief, eintrag(""));

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "/praesentation.xhtml, praesentation.html, Slides",
            "/Diashows.xhtml, diashows.htm, Slides",
            "/mandatemenudetail.xhtml, mandatemenu.html, Verwaltung",
            "/mannschaft-details.xhtml, mannschaft-liste.htm, Verwaltung>Tief",
            "/abo-detail.xhtml, abo.html, Verwaltung>Tief",
            "/abo-einstellungen-neu.xhtml, abo-einstellungen.html, Verwaltung>Tief",
            "/home.xhtml, home.html, ''",
            "/myuser.xhtml, -, ''",
            "/mannschaftsbus.xhtml, -, ''",
            "-, -, ''"})
    void eintragUndObermenues(String seite, String link, String pfad) {
        assertEquals(link == null ? List.of() : List.of(link), markiert(seite, Map.of()));
        assertEquals(pfad, pfad());
    }

    @ParameterizedTest
    @CsvSource({"x, y, liste.html", "typ, a, liste.html?typ=a", "typ, c, liste.html"})
    void parameterEntscheidenZwischenGleichenSeiten(String name, String wert, String link) {
        assertEquals(List.of(link), markiert("/liste.xhtml", Map.of(name, wert)));
    }

    @Test
    void derGenauesteGewinnt() {
        assertEquals(List.of("liste.html?typ=a&art=b"), markiert("/liste.xhtml", Map.of("typ", "a", "art", "b", "seite", "2")));
    }

    @Test
    void homeZeigtAufDieStartseite_derEigeneEintragGehtVor() {
        home.setUrl("praesentation.html");
        assertEquals(List.of("praesentation.html"), markiert("/praesentation.xhtml", Map.of()));
        assertEquals("Slides", pfad());
    }

    @Test
    void homeWirdMarkiert_wennDieSeiteKeinenEigenenEintragHat() {
        home.setUrl("index.html");
        assertEquals(List.of("index.html"), markiert("/index.xhtml", Map.of()));
    }

    private List<String> markiert(String seite, Map<String, String> parameter) {
        MenuModel model = new DefaultMenuModel();
        model.getElements().addAll(List.of(home, slides, verwaltung));
        MenuMarkierung.markiere(model, seite, parameter);
        List<String> links = new ArrayList<>();
        sammle(model.getElements(), links);
        return links;
    }

    private static void sammle(List<MenuElement> elemente, List<String> links) {
        for (MenuElement e : elemente) {
            if (e instanceof PrimefacesSubmenu s) {
                sammle(s.getElements(), links);
            } else if (e instanceof PrimefacesMenuItem i && i.isAktiv()) {
                links.add(i.getUrl());
            }
        }
    }

    private String pfad() {
        return String.join(">", List.of(slides, verwaltung, tief).stream()
                .filter(PrimefacesSubmenu::isAktiv).map(PrimefacesSubmenu::getLabel).toList());
    }

    private static PrimefacesMenuItem eintrag(String link) {
        MenuItemImpl item = new MenuItemImpl();
        item.setTitle(link);
        item.setCommand(link);
        return new PrimefacesMenuItem(item);
    }

    private static PrimefacesSubmenu submenu(String titel, MenuElement... kinder) {
        MenuItemImpl item = new MenuItemImpl();
        item.setTitle(titel);
        PrimefacesSubmenu submenu = new PrimefacesSubmenu(item);
        submenu.getElements().addAll(List.of(kinder));
        return submenu;
    }
}
