/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.web.BenutzerVerwaltung.Abgelehnt;
import ch.plaintext.boot.plugins.security.web.BenutzerVerwaltung.Eingabe;
import ch.plaintext.boot.plugins.security.web.BenutzerVerwaltung.EntzugBestaetigen;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Formular;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Karte 3446: the user administration, a page without JSF (docs/ui/THYMELEAF_PAGES.md). No menu entry, it hangs in the header;
 * {@code ADMIN_PAGES} admits ADMIN and ROOT only. What somebody may do is decided by {@link BenutzerVerwaltung} alone.
 */
@Controller
@RequestMapping("/useradmin.html")
public class BenutzerSeite {

    private static final String ADRESSE = "/useradmin.html";
    private static final String MELDUNG = "meldung";

    private final BenutzerVerwaltung verwaltung;
    private final Tabellen tabellen;
    /** Key and column keys are part of the stored settings of every person and must stay as they are. */
    private final Tabelle<MyUserEntity> tabelle;

    public BenutzerSeite(BenutzerVerwaltung verwaltung, Tabellen tabellen) {
        this.verwaltung = verwaltung;
        this.tabellen = tabellen;
        this.tabelle = new Tabelle<>("useradmin", PagingVorgabe.beides(200),
                Spalte.wert(new TableColumn("id", "ID", 50), MyUserEntity::getId).nichtAmTelefon(),
                Spalte.wert(new TableColumn("username", "Benutzername", 200), MyUserEntity::getUsername).mitFilter(Filter.TEXT).eigeneZelle(),
                Spalte.wert(new TableColumn("mandat", "Mandat", 100), MyUserEntity::getMandat).mitFilter(Filter.AUSWAHL),
                Spalte.knopf(new TableColumn("bearbeiten", "Bearbeiten", 80, true, true)),
                Spalte.knopf(new TableColumn("sperre", "Sperre", 60)),
                Spalte.knopf(new TableColumn("remember", "Rem.Me", 70)),
                Spalte.<MyUserEntity>knopf(new TableColumn("impersonate", "Impersonate", 90)).nur(verwaltung::isRoot),
                Spalte.wert(new TableColumn("vorname", "Vorname", 100), MyUserEntity::getVorname).mitFilter(Filter.TEXT),
                Spalte.wert(new TableColumn("nachname", "Nachname", 100), MyUserEntity::getNachname).mitFilter(Filter.TEXT),
                Spalte.wert(new TableColumn("startpage", "Startseite", 100), MyUserEntity::getStartpage).mitFilter(Filter.TEXT).nichtAmTelefon());
    }

    @InitBinder("konto")
    void felder(WebDataBinder binder) {
        Formular.binde(binder, "username", "vorname", "nachname", "passwordless", "rollen", "mandat", "zusatz", "startpage");
    }

    // ---------- show ----------

    /** @param id opens the account, also from the settings (Karte 3425) */
    @GetMapping
    String liste(@RequestParam(required = false) Long id, Model model) {
        if (id != null) {
            try {
                MyUserEntity konto = verwaltung.konto(id);
                dialog(model, konto, verwaltung.eingabe(konto), verwaltung.stand(konto));
            } catch (Abgelehnt e) {
                model.addAttribute(MELDUNG, Meldung.fehler(FacesMessages.TITEL_FEHLER, e.getMessage()));
            }
        }
        return seite(model);
    }

    @GetMapping(params = "neu")
    String neu(Model model) {
        dialog(model, null, verwaltung.eingabe(null), "");
        return seite(model);
    }

    private String seite(Model model) {
        if (!verwaltung.darfVerwalten()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        model.addAttribute("adresse", ADRESSE).addAttribute("tabelle", tabellen.sicht(tabelle, verwaltung.sichtbare()))
                .addAttribute("gemerkte", verwaltung.gemerkteAnmeldungen()).addAttribute("verwaltung", verwaltung);
        return "benutzer/useradmin";
    }

    /** @param gespeichert {@code null} for a new account */
    private void dialog(Model model, MyUserEntity gespeichert, Eingabe eingabe, String stand) {
        boolean root = verwaltung.isRoot();
        model.addAttribute("dialog", true).addAttribute("gespeichert", gespeichert).addAttribute("konto", eingabe).addAttribute("stand", stand)
                .addAttribute("root", root).addAttribute("passwortWeg", verwaltung.isPasswortWeg())
                .addAttribute("rollen", verwaltung.waehlbareRollen(gespeichert))
                .addAttribute("mandate", root ? verwaltung.waehlbareMandate(gespeichert) : null)
                .addAttribute("passkeys", gespeichert == null ? 0 : verwaltung.passkeys(gespeichert))
                .addAttribute("linkMoeglich", gespeichert != null && !gespeichert.isPasswordless() && verwaltung.isEmailWeg());
    }

    // ---------- actions ----------

    @PostMapping(params = "aktion=speichern")
    String speichern(@RequestParam(required = false) Long id, @RequestParam(defaultValue = "") String stand,
                     @RequestParam(defaultValue = "") String passwort, @RequestParam(required = false) String bestaetigt,
                     @ModelAttribute("konto") Eingabe konto, Model model, RedirectAttributes ziel) {
        try {
            verwaltung.speichere(id, konto, passwort, stand, bestaetigt);
        } catch (Abgelehnt e) {
            model.addAttribute("fehler", e.getMessage());
        } catch (EntzugBestaetigen e) {
            model.addAttribute("entzug", e.getMessage());
        }
        if (!model.containsAttribute("fehler") && !model.containsAttribute("entzug")) {
            return zurueck(ziel, "Benutzer erfolgreich gespeichert.");
        }
        // The password is never sent back, it has to be typed again.
        model.addAttribute("passwortNochmals", !passwort.isEmpty() && !konto.isPasswordless());
        dialog(model, id == null ? null : verwaltung.konto(id), konto, stand);
        return seite(model);
    }

    @PostMapping(params = "aktion=loeschen")
    String loeschen(@RequestParam Long id, RedirectAttributes ziel) {
        try {
            verwaltung.loesche(id);
        } catch (Abgelehnt e) {
            throw e;
        } catch (RuntimeException e) { // other data may still hang on the account
            throw new Abgelehnt("Fehler beim Löschen des Benutzers: " + FacesMessages.grund(e));
        }
        return zurueck(ziel, "Benutzer erfolgreich gelöscht.");
    }

    @PostMapping(params = "aktion=sperren")
    String sperren(@RequestParam Long id, RedirectAttributes ziel) {
        verwaltung.sperre(id, true);
        return zurueck(ziel, "Konto gesperrt.");
    }

    @PostMapping(params = "aktion=entsperren")
    String entsperren(@RequestParam Long id, RedirectAttributes ziel) {
        verwaltung.sperre(id, false);
        return zurueck(ziel, "Konto entsperrt.");
    }

    @PostMapping(params = "aktion=vergessen")
    String vergessen(@RequestParam Long id, RedirectAttributes ziel) {
        verwaltung.vergissAnmeldung(id);
        return zurueck(ziel, "«Angemeldet bleiben» aufgehoben.");
    }

    @PostMapping(params = "aktion=link")
    String linkSenden(@RequestParam Long id, RedirectAttributes ziel) {
        verwaltung.sendeLink(id);
        ziel.addAttribute("id", id);
        return zurueck(ziel, "Link zum Anmelden gesendet.");
    }

    /** The header shows the other person afterwards, so the browser loads the start page as a whole instead of its content. */
    @PostMapping(params = "aktion=wechseln")
    ResponseEntity<Void> wechseln(@RequestParam Long id, HttpServletRequest anfrage) {
        verwaltung.wechsleZu(id);
        String start = anfrage.getContextPath() + "/index.html";
        return anfrage.getHeader("HX-Request") == null
                ? ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", start).build()
                : ResponseEntity.ok().header("HX-Redirect", start).build();
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(tabelle, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    @ExceptionHandler(Abgelehnt.class)
    String abgelehnt(Abgelehnt e, RedirectAttributes ziel) {
        ziel.addFlashAttribute(MELDUNG, Meldung.fehler(FacesMessages.TITEL_FEHLER, e.getMessage()));
        return "redirect:" + ADRESSE;
    }

    private static String zurueck(RedirectAttributes ziel, String text) {
        ziel.addFlashAttribute(MELDUNG, Meldung.info(FacesMessages.TITEL_ERFOLG, text));
        return "redirect:" + ADRESSE;
    }
}
