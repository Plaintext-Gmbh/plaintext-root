/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * The menu list of one tenant (Karte 3448). The form carries the whole choice, nothing waits in the session: two tabs cannot mix up their
 * tenants. The buttons above the list answer with the changed form and store nothing.
 */
@Slf4j
@Controller
@RequestMapping("/mandatemenudetail.html")
@RequiredArgsConstructor
public class MandateMenuDetailSeite {

    private final MenueAuswahlen auswahlen;
    private final MandateMenuVisibilityService service;

    @ModelAttribute
    void nurRoot() {
        auswahlen.nurRoot();
    }

    @GetMapping
    String zeige(@RequestParam(required = false) String mandat, Model model) {
        MenueAuswahl auswahl = mandat == null ? neu("") : vorhanden(mandat);
        return seite(auswahl, mandat == null, auswahl.stand(), model);
    }

    private String seite(MenueAuswahl auswahl, boolean neu, String stand, Model model) {
        List<String> module = auswahlen.module();
        List<String> menuepunkte = auswahlen.menuepunkte();
        Set<String> tote = auswahl.ohneEntsprechung(waehlbar(module, menuepunkte));
        if (!neu) { // those the person has just unticked stay in sight until they are saved
            tote.addAll(vorhanden(auswahl.mandat()).ohneEntsprechung(waehlbar(module, menuepunkte)));
        }
        model.addAttribute("auswahl", auswahl).addAttribute("neu", neu).addAttribute("stand", stand).addAttribute("module", module)
                .addAttribute("menuepunkte", menuepunkte).addAttribute("tote", tote);
        if (neu) {
            model.addAttribute("mandate", auswahlen.mandate());
        }
        return "menuesteuerung/mandatemenudetail";
    }

    @PostMapping(params = "aktion=alle")
    String alle(@RequestParam MultiValueMap<String, String> werte, Model model) {
        MenueAuswahl auswahl = gesendet(werte);
        Set<String> alle = auswahl.ohneEntsprechung(waehlbar());
        alle.addAll(waehlbar());
        return seite(auswahl.mit(auswahl.whitelist(), alle), istNeu(werte), werte.getFirst("stand"), model);
    }

    @PostMapping(params = "aktion=keine")
    String keine(@RequestParam MultiValueMap<String, String> werte, Model model) {
        MenueAuswahl auswahl = gesendet(werte);
        return seite(auswahl.mit(auswahl.whitelist(), Set.of()), istNeu(werte), werte.getFirst("stand"), model);
    }

    @PostMapping(params = "aktion=umkehren")
    String umkehren(@RequestParam MultiValueMap<String, String> werte, Model model) {
        MenueAuswahl auswahl = gesendet(werte);
        return seite(auswahl.mit(auswahl.whitelist(), auswahl.umgekehrt(waehlbar())), istNeu(werte), werte.getFirst("stand"), model);
    }

    /** Turns mode and choice around. */
    @PostMapping(params = "aktion=modus")
    String modus(@RequestParam MultiValueMap<String, String> werte, Model model) {
        MenueAuswahl auswahl = gesendet(werte);
        return seite(auswahl.mit(!auswahl.whitelist(), auswahl.umgekehrt(waehlbar())), istNeu(werte), werte.getFirst("stand"), model);
    }

    @PostMapping(params = "aktion=speichern")
    String speichern(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel, Model model) {
        MenueAuswahl auswahl = gesendet(werte);
        boolean neu = istNeu(werte);
        String stand = werte.getFirst("stand");
        MenueAuswahl gespeichert = auswahlen.von(auswahl.mandat());
        String fehler = null;
        if (auswahl.mandat().isEmpty()) {
            fehler = "Mandatsname darf nicht leer sein.";
        } else if (gespeichert != null && !gespeichert.stand().equals(stand)) {
            fehler = neu ? "Dieses Mandat hat schon eine Menükonfiguration. Bitte bearbeiten Sie sie in der Übersicht."
                    : "Der Eintrag wurde inzwischen geändert. Bitte öffnen Sie ihn neu.";
        } else {
            try {
                service.saveConfig(auswahl.mandat(), new HashSet<>(auswahl.eintraege()), auswahl.whitelist());
                return zurUebersicht("Menükonfiguration gespeichert.", ziel);
            } catch (RuntimeException e) {
                log.error("Error saving mandate menu configuration", e);
                fehler = "Fehler beim Speichern: " + FacesMessages.grund(e);
            }
        }
        model.addAttribute("meldung", Meldung.fehler(FacesMessages.TITEL_FEHLER, fehler));
        return seite(auswahl, neu, stand, model);
    }

    @PostMapping(params = "aktion=loeschen")
    String loeschen(@RequestParam String mandat, RedirectAttributes ziel) {
        if (!vorhanden(mandat).vorhanden()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            service.deleteConfig(service.getOrCreateConfig(mandat));
            return zurUebersicht("Menükonfiguration gelöscht.", ziel);
        } catch (RuntimeException e) {
            log.error("Error deleting mandate menu configuration", e);
            ziel.addFlashAttribute("meldung", Meldung.fehler(FacesMessages.TITEL_FEHLER, "Fehler beim Löschen: " + FacesMessages.grund(e)));
            return "redirect:" + MandateMenuSeite.ADRESSE;
        }
    }

    private static String zurUebersicht(String text, RedirectAttributes ziel) {
        ziel.addFlashAttribute("meldung", Meldung.info(FacesMessages.TITEL_ERFOLG, text));
        return "redirect:" + MandateMenuSeite.ADRESSE;
    }

    /**
     * The choice in the form; entries that neither the page offers nor the tenant has are dropped. Read from the map: bound to a
     * collection, Spring would split a single title at its comma.
     */
    private MenueAuswahl gesendet(MultiValueMap<String, String> werte) {
        String mandat = werte.getFirst("mandat");
        MenueAuswahl auswahl = istNeu(werte) ? neu(Objects.requireNonNullElse(mandat, "")) : vorhanden(mandat);
        Set<String> erlaubt = new HashSet<>(waehlbar());
        erlaubt.addAll(auswahl.eintraege());
        Set<String> gewaehlt = new TreeSet<>(werte.getOrDefault("eintrag", List.of()));
        gewaehlt.retainAll(erlaubt);
        return auswahl.mit(Boolean.parseBoolean(werte.getFirst("whitelist")), gewaehlt);
    }

    private static boolean istNeu(MultiValueMap<String, String> werte) {
        return Boolean.parseBoolean(werte.getFirst("neu"));
    }

    /** Lower case, as the menu looks the tenant up. */
    private static MenueAuswahl neu(String mandat) {
        return MenueAuswahl.von(mandat.trim().toLowerCase(Locale.ROOT), null);
    }

    /** The only way from a name to a tenant: an unknown one answers 404. */
    private MenueAuswahl vorhanden(String mandat) {
        MenueAuswahl auswahl = auswahlen.von(mandat);
        if (auswahl == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return auswahl;
    }

    private Set<String> waehlbar() {
        return waehlbar(auswahlen.module(), auswahlen.menuepunkte());
    }

    private static Set<String> waehlbar(List<String> module, List<String> menuepunkte) {
        Set<String> alle = new TreeSet<>(module);
        alle.addAll(menuepunkte);
        return alle;
    }
}
