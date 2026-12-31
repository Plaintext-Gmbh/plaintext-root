/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.mailtemplate.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.mailtemplate.entity.MailTemplate;
import ch.plaintext.mailtemplate.service.MailTemplateService;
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
import java.util.Optional;

/**
 * Karte 3448: {@code mailtemplates.html}, the mail text overrides of the current tenant. Without an override the default in the
 * code applies ({@link MailTemplateService#render}). An entry is only looked up in the list of the tenant (Karte 3173).
 */
@Controller
@RequestMapping("/mailtemplates.html")
@RequiredArgsConstructor
public class MailTemplateSeite {

    private static final String ADRESSE = "/mailtemplates.html";
    private static final String ZUR_LISTE = "redirect:" + ADRESSE;
    private static final String MELDUNG = "meldung";
    private static final String FEHLT = "Eintrag nicht gefunden, die Liste hat sich geändert. Bitte neu laden.";

    /** Content of the dialog; {@code id} only decides about its title, saving goes by the key. {@code html}: {@code null} without the tick. */
    public record Formular(Long id, String templateKey, String betreff, String body, Boolean html) {
    }

    private final MailTemplateService service;
    private final PlaintextSecurity security;
    private final Tabellen tabellen;
    private final Tabelle<MailTemplate> tabelle = new Tabelle<>("mailtemplates", PagingVorgabe.unten(25),
            Spalte.<MailTemplate>wert(new TableColumn("key", "Template-Key", 250), MailTemplate::getTemplateKey).mitFilter(Filter.TEXT),
            Spalte.<MailTemplate>wert(new TableColumn("betreff", "Betreff", 290), MailTemplate::getBetreff),
            Spalte.<MailTemplate>wert(new TableColumn("format", "Format", 80), t -> t.isHtml() ? "HTML" : "Text").eigeneZelle(),
            Spalte.<MailTemplate>wert(new TableColumn("geaendert", "Geändert", 120), MailTemplate::getLastModifiedDate).eigeneZelle(),
            Spalte.<MailTemplate>knopf(TableColumn.knopfSpalte("bearbeiten", 44, "Bearbeiten", true)),
            Spalte.<MailTemplate>knopf(TableColumn.knopfSpalte("entfernen", 44, "Entfernen", true)));

    @GetMapping
    String liste(Model model) {
        List<MailTemplate> alle = overrides();
        model.addAttribute("adresse", ADRESSE).addAttribute("leer", alle.isEmpty()).addAttribute("tabelle", tabellen.sicht(tabelle, alle));
        return "mailtemplate/mailtemplates";
    }

    @GetMapping(params = "aktion=neu")
    String neu(Model model) {
        return dialog(new Formular(null, "", "", "", false), model);
    }

    @GetMapping(params = "aktion=bearbeiten")
    String bearbeiten(@RequestParam Long id, Model model) {
        Optional<MailTemplate> t = sichtbar(id);
        if (t.isEmpty()) {
            model.addAttribute(MELDUNG, Meldung.fehler(FEHLT, null));
            return liste(model);
        }
        return dialog(new Formular(id, t.get().getTemplateKey(), t.get().getBetreff(), t.get().getBody(), t.get().isHtml()), model);
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        pruefe();
        tabellen.aendere(tabelle, werte, ziel);
        return ZUR_LISTE;
    }

    /** Creates an override or updates the one with this key. After an error the dialog stays open with what was typed. */
    @PostMapping(params = "aktion=speichern")
    String speichern(Formular neu, Model model, RedirectAttributes ziel) {
        pruefe();
        String key = neu.templateKey() == null ? "" : neu.templateKey().strip();
        Meldung fehler;
        if (key.isEmpty()) {
            fehler = Meldung.fehler("Template-Key erforderlich.", null);
        } else if (neu.betreff() == null || neu.betreff().isBlank() || neu.body() == null || neu.body().isBlank()) {
            fehler = Meldung.fehler("Betreff und Body erforderlich.", null);
        } else {
            try {
                service.save(security.getMandat(), key, neu.betreff(), neu.body(), Boolean.TRUE.equals(neu.html()));
                ziel.addFlashAttribute(MELDUNG, Meldung.info("Mailtext gespeichert", key));
                return ZUR_LISTE;
            } catch (RuntimeException e) {
                fehler = Meldung.fehler("Fehler", FacesMessages.grund(e));
            }
        }
        model.addAttribute("fehler", fehler);
        return dialog(neu, model);
    }

    @PostMapping(params = "aktion=entfernen")
    String entfernen(@RequestParam Long id, RedirectAttributes ziel) {
        Optional<MailTemplate> t = sichtbar(id);
        Meldung meldung = Meldung.fehler(FEHLT, null);
        if (t.isPresent()) {
            try {
                service.deleteOverride(id);
                meldung = Meldung.info("Eigener Text entfernt, der Standardtext gilt wieder", t.get().getTemplateKey());
            } catch (RuntimeException e) {
                meldung = Meldung.fehler("Fehler", FacesMessages.grund(e));
            }
        }
        ziel.addFlashAttribute(MELDUNG, meldung);
        return ZUR_LISTE;
    }

    private String dialog(Formular inhalt, Model model) {
        model.addAttribute("formular", inhalt);
        return liste(model);
    }

    private Optional<MailTemplate> sichtbar(Long id) {
        return overrides().stream().filter(t -> id.equals(t.getId())).findFirst();
    }

    /** Checked here as well, not only by the rules for the address. */
    private List<MailTemplate> overrides() {
        pruefe();
        return service.getOverrides(security.getMandat());
    }

    private void pruefe() {
        if (!security.ifGranted("ROLE_ADMIN") && !security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
