/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.web;

import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Overview of the menu lists of all tenants, a page without JSF (Karte 3448, docs/ui/THYMELEAF_PAGES.md). */
@Controller
@RequestMapping("/mandatemenu.html")
@RequiredArgsConstructor
@MenuAnnotation(
    icon = "pi pi-list",
    title = "Menüsteuerung",
    parent = "Root",
    link = "mandatemenu.html",
    order = 65,
    roles = {"ROOT"},
    moduleId = "root", // the key it already has through the menu «Root»; another one could lock the page
    menuId = "root_menuesteuerung" // the id derived so far, ROLE_MENU roles and placements refer to it
)
public class MandateMenuSeite {

    static final String ADRESSE = "/mandatemenu.html";
    private static final Tabelle<MenueAuswahl> TABELLE = new Tabelle<>("mandatemenu", PagingVorgabe.unten(10),
            Spalte.wert(new TableColumn("mandat", "Mandatsname", 160), MenueAuswahl::mandat).mitFilter(Filter.TEXT),
            Spalte.wert(new TableColumn("modus", "Modus", 90), MenueAuswahl::whitelist).eigeneZelle(),
            Spalte.wert(new TableColumn("anzahl", "Anzahl Menüs", 90), MenueAuswahl::anzahl).nichtAmTelefon(),
            Spalte.wert(new TableColumn("menues", "Konfigurierte Menüs", 390), MenueAuswahl::text).mitFilter(Filter.TEXT).eigeneZelle(),
            Spalte.knopf(TableColumn.knopfSpalte("pt-aktionen", 140)));

    private final MenueAuswahlen auswahlen;
    private final Tabellen tabellen;

    @ModelAttribute
    void nurRoot() {
        auswahlen.nurRoot();
    }

    @GetMapping
    String zeige(Model model) {
        model.addAttribute("tabelle", tabellen.sicht(TABELLE, auswahlen.alle()));
        return "menuesteuerung/mandatemenu";
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(TABELLE, werte, ziel);
        return "redirect:" + ADRESSE;
    }
}
