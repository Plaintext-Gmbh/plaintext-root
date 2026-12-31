/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.web;

import ch.plaintext.MenuRegistry;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.i18n.service.I18nService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Locale;

/**
 * Translations of every text the applications show, a page without JSF (Karte 3448, docs/ui/THYMELEAF_PAGES.md). Menu entry:
 * {@link ch.plaintext.i18n.menu.I18nTranslationsMenu}, CSV download: {@link I18nExportController}.
 */
@Slf4j
@Controller
@RequestMapping("/i18n-translations.html")
@RequiredArgsConstructor
public class UebersetzungenSeite {

    private static final String ADRESSE = "/i18n-translations.html";
    private static final String GESCHEITERT = "Speichern fehlgeschlagen";
    /** Session attribute: the language shown, stays until the person signs out. */
    static final String SPRACHE = UebersetzungenSeite.class.getName() + ".sprache";

    private static final Tabelle<I18nTranslation> TABELLE = new Tabelle<>("i18n-translations", PagingVorgabe.beides(20),
            Spalte.wert(new TableColumn("defaultLabel", "Default Label", 300), I18nTranslation::getDefaultLabel).mitFilter(Filter.TEXT),
            Spalte.wert(new TableColumn("language", "Sprache", 100), I18nTranslation::getLanguageCode),
            Spalte.wert(new TableColumn("translation", "Übersetzung", 360), I18nTranslation::getTranslatedText).eigeneZelle(),
            Spalte.knopf(new TableColumn("aktionen", "Aktionen", 110, true, false, false)));

    private final I18nService i18nService;
    private final I18nExportController csv;
    private final PlaintextSecurity security;
    private final ObjectProvider<MenuRegistry> menuRegistry;
    private final Tabellen tabellen;

    /** Before every display and every action: the menu entry lets ADMIN in as well, the page has always been for ROOT only. */
    @ModelAttribute
    void nurRoot() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new AccessDeniedException("ROOT only");
        }
    }

    @GetMapping
    String zeige(@RequestParam(required = false) String sprache, @RequestParam(required = false) Long bearbeiten, @RequestParam(required = false) String dialog,
                 HttpSession sitzung, Model model) {
        if (sprache != null) {
            sitzung.setAttribute(SPRACHE, sprache);
        }
        if (bearbeiten != null) {
            I18nTranslation eintrag = eintrag(bearbeiten);
            model.addAttribute("eintrag", eintrag).addAttribute("uebersetzung", eintrag.getTranslatedText()).addAttribute("stand", stand(eintrag));
        }
        return seite(dialog, sitzung, model);
    }

    private String seite(String dialog, HttpSession sitzung, Model model) {
        String gewaehlt = (String) sitzung.getAttribute(SPRACHE);
        List<I18nTranslation> zeilen = List.of();
        try {
            zeilen = gewaehlt == null || gewaehlt.isBlank() ? i18nService.getAllTranslations() : i18nService.getTranslationsByLanguage(gewaehlt);
        } catch (RuntimeException e) {
            log.error("Error loading translations", e);
            model.addAttribute("meldung", Meldung.fehler(FacesMessages.TITEL_FEHLER, "Daten konnten nicht geladen werden"));
        }
        model.addAttribute("sprachen", i18nService.getAvailableLanguages()).addAttribute("gewaehlt", gewaehlt).addAttribute("dialog", dialog)
                .addAttribute("tabelle", tabellen.sicht(TABELLE, zeilen));
        if ("neu".equals(dialog)) {
            MenuRegistry menue = menuRegistry.getIfAvailable();
            model.addAttribute("vorschlaege", menue == null ? List.of() : menue.getAllMenuTitles().stream().distinct().sorted().toList());
        }
        return "i18n/uebersetzungen";
    }

    /** A text that somebody changed after the dialog was opened must not be overwritten. */
    private static String stand(I18nTranslation eintrag) {
        return Integer.toHexString(String.valueOf(eintrag.getTranslatedText()).hashCode());
    }

    // shortcut: searches the loaded list like the table; a findById in I18nService once the table pages in the database
    private I18nTranslation eintrag(Long id) {
        return i18nService.getAllTranslations().stream().filter(t -> id.equals(t.getId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(TABELLE, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    /** An entry that exists for this label and language is replaced. */
    @PostMapping(params = "aktion=neu")
    String neu(@RequestParam String label, @RequestParam String sprache, @RequestParam String uebersetzung, HttpSession sitzung,
               RedirectAttributes ziel, Model model) {
        String fehler = null;
        if (label.isBlank()) {
            fehler = "Default Label ist erforderlich";
        } else if (!i18nService.getAvailableLanguages().contains(sprache)) {
            fehler = "Sprache ist erforderlich";
        } else if (uebersetzung.isBlank()) {
            fehler = "Übersetzung ist erforderlich";
        } else if (speichere(label.trim(), sprache, uebersetzung.trim())) {
            return zurueck(Meldung.info(FacesMessages.TITEL_ERFOLG, "Übersetzung gespeichert"), ziel);
        }
        model.addAttribute("fehler", fehler == null ? GESCHEITERT : fehler).addAttribute("label", label).addAttribute("neueSprache", sprache)
                .addAttribute("uebersetzung", uebersetzung);
        return seite("neu", sitzung, model);
    }

    @PostMapping(params = "aktion=aendern")
    String aendern(@RequestParam Long id, @RequestParam String stand, @RequestParam String uebersetzung, HttpSession sitzung,
                   RedirectAttributes ziel, Model model) {
        I18nTranslation eintrag = eintrag(id);
        String fehler = null;
        if (!stand(eintrag).equals(stand)) {
            fehler = "Der Eintrag wurde inzwischen geändert. Bitte öffnen Sie ihn neu.";
        } else if (uebersetzung.isBlank()) {
            fehler = "Übersetzung ist erforderlich";
        } else if (speichere(eintrag.getDefaultLabel(), eintrag.getLanguageCode(), uebersetzung)) {
            return zurueck(Meldung.info(FacesMessages.TITEL_ERFOLG, "Übersetzung aktualisiert"), ziel);
        }
        model.addAttribute("fehler", fehler == null ? GESCHEITERT : fehler).addAttribute("eintrag", eintrag).addAttribute("stand", stand)
                .addAttribute("uebersetzung", uebersetzung);
        return seite(null, sitzung, model);
    }

    private boolean speichere(String label, String sprache, String text) {
        try {
            i18nService.saveTranslation(label, sprache, text.replace("\r\n", "\n"));
            return true;
        } catch (RuntimeException e) {
            log.error("Error saving translation", e);
            return false;
        }
    }

    @PostMapping(params = "aktion=loeschen")
    String loeschen(@RequestParam Long id, RedirectAttributes ziel) {
        eintrag(id);
        try {
            i18nService.deleteTranslation(id);
            return zurueck(Meldung.info(FacesMessages.TITEL_ERFOLG, "Übersetzung gelöscht"), ziel);
        } catch (RuntimeException e) {
            log.error("Error deleting translation", e);
            return zurueck(Meldung.fehler(FacesMessages.TITEL_FEHLER, "Löschen fehlgeschlagen"), ziel);
        }
    }

    @PostMapping(params = "aktion=cache")
    String cacheLeeren(RedirectAttributes ziel) {
        i18nService.clearCache();
        return zurueck(Meldung.info(FacesMessages.TITEL_ERFOLG, "Cache geleert und neu geladen"), ziel);
    }

    @PostMapping(params = "aktion=import")
    String importieren(@RequestParam(required = false) MultipartFile datei, RedirectAttributes ziel) {
        return zurueck(importiere(datei), ziel);
    }

    private Meldung importiere(MultipartFile datei) {
        if (datei == null || datei.isEmpty()) {
            return Meldung.fehler(FacesMessages.TITEL_WARNUNG, "Datei ist leer");
        }
        String name = String.valueOf(datei.getOriginalFilename()).toLowerCase(Locale.ROOT);
        if (!name.endsWith(".csv") && !name.endsWith(".txt")) {
            return Meldung.fehler("Falsche Datei", "Bitte eine Datei mit der Endung .csv oder .txt wählen.");
        }
        try {
            I18nExportController.ImportResult ergebnis = csv.importiere(datei.getInputStream());
            if (ergebnis.abgebrochen()) {
                return Meldung.fehler(FacesMessages.TITEL_FEHLER, "CSV Import fehlgeschlagen: " + ergebnis.errors().getFirst());
            }
            return Meldung.info("Import abgeschlossen", ergebnis.imported() + " importiert, " + ergebnis.skipped() + " übersprungen");
        } catch (Exception e) {
            return Meldung.fehler(FacesMessages.TITEL_FEHLER, "CSV Import fehlgeschlagen: " + FacesMessages.grund(e));
        }
    }

    private static String zurueck(Meldung meldung, RedirectAttributes ziel) {
        ziel.addFlashAttribute("meldung", meldung);
        return "redirect:" + ADRESSE;
    }
}
