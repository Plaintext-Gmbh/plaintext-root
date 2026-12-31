/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import ch.plaintext.boot.plugins.adresse.MandatAdresse.Status;
import ch.plaintext.boot.web.Meldung;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * Karten 3280, 3448: page «Adressen», without JSF. Every rule, also who may do what in which tenant, is in {@link AdressenService},
 * shared with the MCP tools.
 */
@Controller
@RequestMapping("/mandat-adressen.html")
@RequiredArgsConstructor
public class MandatAdressenSeite {

    private static final String ADRESSE = "/mandat-adressen.html";

    private final AdressenService service;

    @GetMapping
    String liste(Model model) {
        model.addAttribute("adresse", ADRESSE).addAttribute("adressen", service.isAn() ? service.adressen() : List.of())
                .addAttribute("endung", service.getEndung()).addAttribute("darfFreigeben", service.isDarfFreigeben());
        return "adresse/mandat-adressen";
    }

    @PostMapping(params = "aktion=hinzufuegen")
    String hinzufuegen(@RequestParam(defaultValue = "") String name, RedirectAttributes ziel) {
        String adresse;
        try {
            adresse = service.hinzufuegen(name).getAdresse();
        } catch (IllegalArgumentException e) {
            ziel.addFlashAttribute("eingabe", name);
            return abgelehnt(e, ziel); // not thrown: the handler would get attributes of its own, without the input
        }
        return zurueck(ziel, text(service.jetztPruefen(adresse)));
    }

    @PostMapping(params = "aktion=pruefen")
    String pruefen(@RequestParam String name, RedirectAttributes ziel) {
        return zurueck(ziel, text(service.jetztPruefen(name)));
    }

    @PostMapping(params = "aktion=hauptadresse")
    String alsHauptadresse(@RequestParam String name, RedirectAttributes ziel) {
        service.alsHauptadresse(name);
        return zurueck(ziel, "Die Links in Mails führen jetzt auf diese Adresse.");
    }

    @PostMapping(params = "aktion=entfernen")
    String entfernen(@RequestParam String name, RedirectAttributes ziel) {
        service.entfernen(name);
        return zurueck(ziel, "Die Adresse ist entfernt.");
    }

    @PostMapping(params = "aktion=freigeben")
    String freigeben(@RequestParam String name, RedirectAttributes ziel) {
        service.freigeben(name);
        return zurueck(ziel, "Die Adresse ist wieder frei für alle.");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    String abgelehnt(IllegalArgumentException e, RedirectAttributes ziel) {
        ziel.addFlashAttribute("meldung", Meldung.fehler("Fehler", e.getMessage()));
        return "redirect:" + ADRESSE;
    }

    private static String text(Status status) {
        return status == Status.AKTIV ? "Die Adresse ist aktiv."
                : "Die Adresse führt noch nicht hierher. Wir prüfen sie jede Stunde und schalten sie dann ein.";
    }

    private static String zurueck(RedirectAttributes ziel, String text) {
        ziel.addFlashAttribute("meldung", Meldung.info(text));
        return "redirect:" + ADRESSE;
    }
}
