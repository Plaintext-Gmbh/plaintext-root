/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package beispiel;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

/** Karte 3446: page with an adjustable table, built the way docs/ui/ADJUSTABLE_TABLE.md describes it. */
@Controller
@RequestMapping("/beispieltabelle.html")
@MenuAnnotation(title = "Beispieltabelle", link = "beispieltabelle.html", icon = "pi pi-table", moduleId = "beispiel",
        menuId = "beispieltabelle", roles = {"BEISPIEL"})
public class TabellenSeite {

    public record Person(int id, String name, String ort, LocalDate eintritt, String lohn) {
    }

    public static final List<Person> PERSONEN = IntStream.rangeClosed(1, 3000).mapToObj(i -> new Person(i,
            (i == 7 ? "Zoë Äbi " : "Person ") + i, List.of("Bern", "Zürich", "Genf").get(i % 3), LocalDate.of(2020, 1, 1).plusDays(i), "geheim-" + i)).toList();

    private final Tabellen tabellen;
    private final Tabelle<Person> tabelle;

    public TabellenSeite(Tabellen tabellen, PlaintextSecurity security) {
        this.tabellen = tabellen;
        this.tabelle = new Tabelle<>("beispieltabelle", PagingVorgabe.unten(20),
                Spalte.<Person>wert(new TableColumn("id", "Id", 60), Person::id).nichtAmTelefon(),
                Spalte.<Person>wert(new TableColumn("name", "Name", 200, true, true), Person::name).mitFilter(Filter.TEXT).eigeneZelle(),
                Spalte.<Person>wert(new TableColumn("ort", "Ort", 120), Person::ort).mitFilter(Filter.AUSWAHL),
                Spalte.<Person>wert(new TableColumn("eintritt", "Eintritt", 120), Person::eintritt),
                Spalte.<Person>wert(new TableColumn("lohn", "Lohn", 120), Person::lohn).mitFilter(Filter.TEXT).nur(() -> security.ifGranted("ROOT")),
                Spalte.knopf(TableColumn.knopfSpalte("aktion", 60, "Aktion", true)));
    }

    @GetMapping
    String liste(Model model) {
        model.addAttribute("tabelle", tabellen.sicht(tabelle, PERSONEN));
        return "beispiel/tabelle";
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(tabelle, werte, ziel);
        return "redirect:/beispieltabelle.html";
    }
}
