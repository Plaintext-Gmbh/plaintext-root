/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Karte 3448: tenants and the home tenant of every user, a page for ROOT without JSF ({@link MandateMenu}). */
@Slf4j
@Controller
@RequestMapping("/mandate.html")
@RequiredArgsConstructor
public class MandateSeite {

    private static final String ADRESSE = "/mandate.html";

    private static final Tabelle<MyUserEntity> TABELLE = new Tabelle<>("mandate", PagingVorgabe.unten(20),
            Spalte.wert(new TableColumn("username", "Benutzername", 260), MyUserEntity::getUsername).mitFilter(Filter.TEXT).eigeneZelle(),
            Spalte.wert(new TableColumn("mandat", "Mandat", 220), MyUserEntity::getMandat).mitFilter(Filter.TEXT).eigeneZelle(),
            Spalte.wert(new TableColumn("startpage", "Startseite", 200), MyUserEntity::getStartpage).mitFilter(Filter.TEXT).nichtAmTelefon());

    private final PlaintextSecurity security;
    private final MyUserRepository konten;
    private final UserMandateRepository zusatzMandate;
    private final MandateMenuConfigRepository menueKonfigurationen;
    private final Tabellen tabellen;

    /** The reason is shown to the person. */
    static class Abgelehnt extends RuntimeException {
        Abgelehnt(String grund) {
            super(grund);
        }
    }

    /** Before every request of this page, on top of {@code ROOT_ONLY_PAGES}. */
    @ModelAttribute
    void nurRoot() {
        if (!security.ifGranted("ROLE_root")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @GetMapping
    String liste(Model model) {
        model.addAttribute("adresse", ADRESSE).addAttribute("mandate", mandate()).addAttribute("aktiv", security.getMandat())
                .addAttribute("ich", security.getId()).addAttribute("tabelle", tabellen.sicht(TABELLE, konten.findAll()));
        return "mandat/mandate";
    }

    private Set<String> mandate() {
        return new TreeSet<>(security.getAllMandate());
    }

    @PostMapping(params = "aktion=erstellen")
    String erstellen(@RequestParam(defaultValue = "") String name, RedirectAttributes ziel) {
        String mandat = name.trim().toLowerCase(Locale.ROOT);
        if (mandat.isEmpty()) {
            throw new Abgelehnt("Mandatname darf nicht leer sein.");
        }
        if (mandate().contains(mandat)) {
            throw new Abgelehnt("Mandat existiert bereits.");
        }
        if (menueKonfigurationen.existsByMandateName(mandat)) {
            throw new Abgelehnt("Mandat existiert bereits in der Datenbank.");
        }
        MandateMenuConfig neu = new MandateMenuConfig();
        neu.setMandateName(mandat);
        try {
            menueKonfigurationen.save(neu);
        } catch (RuntimeException e) {
            log.error("Error creating mandat", e);
            throw new Abgelehnt("Fehler beim Erstellen des Mandats: " + FacesMessages.grund(e));
        }
        log.info("Saved new mandat '{}' to database", mandat);
        return zurueck(ziel, FacesMessages.TITEL_ERFOLG, "Mandat '" + mandat + "' erstellt.");
    }

    /** @param bisher tenant the page showed: somebody else's change in the meantime is not overwritten */
    @PostMapping(params = "aktion=zuordnen")
    String zuordnen(@RequestParam Long id, @RequestParam(defaultValue = "") String mandat, @RequestParam(defaultValue = "") String bisher,
                    RedirectAttributes ziel) {
        MyUserEntity konto = konten.findById(id).orElseThrow(() -> new Abgelehnt("Diesen Benutzer gibt es nicht mehr."));
        if (!Objects.requireNonNullElse(konto.getMandat(), "").equals(bisher)) {
            throw new Abgelehnt("Das Mandat dieses Benutzers wurde inzwischen geändert.");
        }
        if (!mandat.isEmpty() && !mandate().contains(mandat)) {
            throw new Abgelehnt("Dieses Mandat gibt es nicht.");
        }
        try {
            konto.setMandat(mandat);
            konten.save(konto);
        } catch (RuntimeException e) { // also Karte 3442: the tenant of the invented people
            log.error("Error saving user mandat", e);
            throw new Abgelehnt("Fehler beim Speichern: " + FacesMessages.grund(e));
        }
        log.debug("Updated mandat for user {} to {}", Log.mail(konto.getUsername()), mandat);
        return zurueck(ziel, "Gespeichert", "Mandat für Benutzer " + konto.getUsername() + " aktualisiert.");
    }

    /**
     * Removes a tenant from the administration of the framework: its menu configuration, and with it the entry in the list. The
     * business data lies in the applications, root does not know their tables, so the page says that it stays.
     */
    @PostMapping(params = "aktion=entfernen")
    String entfernen(@RequestParam String name, RedirectAttributes ziel) {
        if ("default".equalsIgnoreCase(name)) {
            throw new Abgelehnt("Das Default-Mandat kann nicht entfernt werden.");
        }
        int zugeordnet = zugeordneteBenutzer(name);
        if (zugeordnet > 0) {
            throw new Abgelehnt("Mandat kann nicht entfernt werden: " + zugeordnet + " Benutzer sind ihm noch zugeordnet "
                    + "(Heimat-Mandant oder Zusatz-Mandant).");
        }
        MandateMenuConfig konfiguration = menueKonfigurationen.findByMandateNameIgnoreCase(name)
                .orElseThrow(() -> new Abgelehnt("Dieses Mandat gibt es nicht."));
        try {
            menueKonfigurationen.delete(konfiguration);
        } catch (RuntimeException e) {
            log.error("Menuekonfiguration des Mandats '{}' konnte nicht entfernt werden", konfiguration.getMandateName(), e);
            throw new Abgelehnt("Fehler beim Entfernen: " + FacesMessages.grund(e));
        }
        log.info("Mandat '{}' aus der Verwaltung entfernt (Menuekonfiguration geloescht, Fachdaten unberuehrt)", konfiguration.getMandateName());
        return zurueck(ziel, "Entfernt", "Mandat '" + name + "' aus der Verwaltung entfernt: Menükonfiguration gelöscht, "
                + "Mandat aus der Auswahlliste genommen. Fachdaten der Anwendung bleiben bestehen und müssen separat bereinigt werden.");
    }

    /**
     * Membership comes in two forms, the home tenant (a role) and {@code user_mandate}, in the stored data with differing case. A person
     * with both counts once, a record without a name counts by itself.
     */
    int zugeordneteBenutzer(String mandat) {
        Set<Object> betroffen = new HashSet<>();
        for (MyUserEntity konto : konten.findAll()) {
            if (mandat.equalsIgnoreCase(konto.getMandat())) {
                betroffen.add(kennung(konto.getUsername()));
            }
        }
        for (UserMandate zuordnung : zusatzMandate.findByMandatIgnoreCase(mandat)) { // a failure ends the request, nothing is removed
            betroffen.add(kennung(zuordnung.getUsername()));
        }
        return betroffen.size();
    }

    private static Object kennung(String username) {
        return username == null || username.isBlank() ? new Object() : username.toLowerCase(Locale.ROOT);
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(TABELLE, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    @ExceptionHandler(Abgelehnt.class)
    String abgelehnt(Abgelehnt e, RedirectAttributes ziel) {
        ziel.addFlashAttribute("meldung", Meldung.fehler(FacesMessages.TITEL_FEHLER, e.getMessage()));
        return "redirect:" + ADRESSE;
    }

    private static String zurueck(RedirectAttributes ziel, String titel, String text) {
        ziel.addFlashAttribute("meldung", Meldung.info(titel, text));
        return "redirect:" + ADRESSE;
    }
}
