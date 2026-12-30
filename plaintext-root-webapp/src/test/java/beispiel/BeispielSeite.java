/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package beispiel;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.boot.web.Blatt;
import ch.plaintext.boot.web.Formular;
import ch.plaintext.boot.web.Meldung;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriUtils;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Karte 3159: page without JSF for the tests, built the way docs/ui/THYMELEAF_PAGES.md describes it. Outside
 * {@code ch.plaintext}, so that only tests that import it and scan {@code beispiel} for the menu know it.
 */
@Controller
@RequestMapping(BeispielSeite.ADRESSE)
@RequiredArgsConstructor
@MenuAnnotation(title = "Beispiel", link = "beispiel.html", icon = "pi pi-star", moduleId = "beispiel", menuId = "beispiel",
        roles = {"BEISPIEL"})
public class BeispielSeite {

    public static final String ADRESSE = "/beispiel.html";

    @Data
    public static class Eintrag {
        private Long id;
        private String mandat;
        private String name;
        private Long kontaktId;
        private LocalDate beginn;
    }

    public final Map<Long, Eintrag> daten = new ConcurrentSkipListMap<>();
    private final PlaintextSecurity security;

    @InitBinder("eintrag")
    void felder(WebDataBinder binder) {
        Formular.binde(binder, "name", "kontaktId", "beginn");
    }

    /** The only way from an id to an entry: another tenant's entry does not exist for the caller. A copy, the form is not checked yet. */
    @ModelAttribute("eintrag")
    Eintrag eintrag(@RequestParam(required = false) Long id) {
        if (id == null) {
            return new Eintrag();
        }
        Eintrag e = daten.get(id);
        if (e == null || !e.getMandat().equalsIgnoreCase(security.getMandat())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Eintrag kopie = new Eintrag();
        BeanUtils.copyProperties(e, kopie);
        return kopie;
    }

    @ModelAttribute("filter")
    String filter(@RequestParam(defaultValue = "") String filter) {
        return filter;
    }

    @GetMapping
    String liste(@RequestParam(defaultValue = "1") int seite, @RequestParam(defaultValue = "20") int zeilen, Model model) {
        List<Eintrag> eigene = daten.values().stream().filter(e -> e.getMandat().equalsIgnoreCase(security.getMandat())).toList();
        // a parameter of its own that has to survive paging
        String filter = model.getAttribute("filter") instanceof String f && !f.isEmpty() ? "?filter=" + UriUtils.encode(f, StandardCharsets.UTF_8) : "";
        model.addAttribute("adresse", ADRESSE + filter).addAttribute("blatt", Blatt.von(eigene, seite, zeilen));
        return "beispiel/beispiel";
    }

    @GetMapping(params = "aktion=bearbeiten")
    String dialog(@RequestParam(defaultValue = "1") int seite, @RequestParam(defaultValue = "20") int zeilen, Model model) {
        model.addAttribute("dialog", true).addAttribute("kontakte", IntStream.rangeClosed(1, 300).boxed()
                .collect(Collectors.toMap(i -> (long) i, i -> (i == 42 ? "Zoë Müller " : "Kontakt ") + i, (a, b) -> a, java.util.TreeMap::new)));
        return liste(seite, zeilen, model);
    }

    @PostMapping(params = "aktion=speichern")
    String speichern(@RequestParam(defaultValue = "1") int seite, @RequestParam(defaultValue = "20") int zeilen,
                     @ModelAttribute("eintrag") Eintrag eintrag, BindingResult fehler, Model model, RedirectAttributes ziel) {
        if (eintrag.getName() == null) {
            fehler.rejectValue("name", "leer", "Name darf nicht leer sein.");
        }
        if (fehler.hasErrors()) {
            return dialog(seite, zeilen, model);
        }
        if (eintrag.getId() == null) {
            eintrag.setId(daten.keySet().stream().mapToLong(Long::longValue).max().orElse(0) + 1);
            eintrag.setMandat(security.getMandat());
        }
        daten.put(eintrag.getId(), eintrag);
        return zurueck(seite, zeilen, ziel, "Gespeichert");
    }

    @PostMapping(params = "aktion=loeschen")
    String loeschen(@RequestParam(defaultValue = "1") int seite, @RequestParam(defaultValue = "20") int zeilen,
                    @RequestParam Long id, RedirectAttributes ziel) {
        daten.remove(eintrag(id).getId());
        return zurueck(seite, zeilen, ziel, "Gelöscht");
    }

    private static String zurueck(int seite, int zeilen, RedirectAttributes ziel, String text) {
        ziel.addAttribute("seite", seite).addAttribute("zeilen", zeilen).addFlashAttribute("meldung", Meldung.info(text));
        return "redirect:" + ADRESSE;
    }
}
