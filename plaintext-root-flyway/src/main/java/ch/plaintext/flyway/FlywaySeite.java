/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.flyway;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.stream.IntStream;

/** Karte 3448: {@code flyway.html}, the migrations of the database. Entries can be deleted. ROOT only. */
@Controller
@RequestMapping("/flyway.html")
@RequiredArgsConstructor
public class FlywaySeite {

    private static final String ADRESSE = "/flyway.html";

    /** {@code nr}: place in the history. */
    public record Zeile(int nr, FlywaySchemaHistory eintrag) {
    }

    private final FlywayService service;
    private final PlaintextSecurity security;
    private final Tabellen tabellen;
    private final Tabelle<Zeile> tabelle = new Tabelle<>("flyway", PagingVorgabe.beides(100),
            Spalte.<Zeile>wert(new TableColumn("nr", "Nr", 44), Zeile::nr),
            Spalte.<Zeile>wert(new TableColumn("erfolgreich", "Erfolgreich", 96), z -> z.eintrag().getSuccess()).eigeneZelle(),
            Spalte.<Zeile>wert(new TableColumn("beschreibung", "Beschreibung", 135), z -> z.eintrag().getDescription()).mitFilter(Filter.TEXT),
            Spalte.<Zeile>wert(new TableColumn("version", "Version", 90, true, true), z -> z.eintrag().getVersion()),
            Spalte.<Zeile>wert(new TableColumn("datei", "Datei", 130), z -> z.eintrag().getScript()).eigeneZelle(),
            Spalte.<Zeile>wert(new TableColumn("ausgefuehrt", "Ausgeführt", 96), z -> z.eintrag().getInstalledOn()).eigeneZelle(),
            Spalte.<Zeile>wert(new TableColumn("von", "Ausgeführt von", 96), z -> z.eintrag().getInstalledBy()),
            Spalte.<Zeile>wert(new TableColumn("rang", "Rang", 54), z -> z.eintrag().getInstalledRank()),
            Spalte.<Zeile>wert(new TableColumn("typ", "Typ", 45), z -> z.eintrag().getType()),
            Spalte.knopf(TableColumn.knopfSpalte("aktion", 44, "Aktionen", true)));

    @GetMapping
    String liste(Model model) {
        List<FlywaySchemaHistory> alle = eintraege();
        model.addAttribute("adresse", ADRESSE).addAttribute("tabelle", tabellen.sicht(tabelle,
                IntStream.range(0, alle.size()).mapToObj(i -> new Zeile(i + 1, alle.get(i))).toList()));
        return "flyway/flyway";
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        pruefe();
        tabellen.aendere(tabelle, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    /** Only an entry of the list (Karte 3173). The service just logs an error, so the list tells whether it worked. */
    @PostMapping(params = "aktion=loeschen")
    String loeschen(@RequestParam Integer rang, RedirectAttributes ziel) {
        Meldung meldung;
        if (!vorhanden(rang)) {
            meldung = Meldung.fehler("Eintrag nicht gefunden, die Liste hat sich geändert. Bitte neu laden.", null);
        } else {
            service.deleteHistoryEntry(rang);
            meldung = vorhanden(rang) ? Meldung.fehler("Der Migrationseintrag wurde nicht gelöscht.", null)
                    : Meldung.info("Migrationseintrag gelöscht");
        }
        ziel.addFlashAttribute("meldung", meldung);
        return "redirect:" + ADRESSE;
    }

    private boolean vorhanden(Integer rang) {
        return eintraege().stream().anyMatch(e -> rang.equals(e.getInstalledRank()));
    }

    private List<FlywaySchemaHistory> eintraege() {
        pruefe();
        return service.infoFromDatabase();
    }

    private void pruefe() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
