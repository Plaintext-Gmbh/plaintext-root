/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.sessions.entity.UserSession;
import ch.plaintext.sessions.service.HttpSessionRegistry;
import ch.plaintext.sessions.service.SessionAuditServiceImpl;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * Karte 3448: {@code sessions.html}, the active sessions. ROOT sees and ends all of them, ADMIN those of the own tenant without
 * the ones of ROOT accounts (Karte 3050). The page never holds a session id, only the number of the row.
 */
@Controller
@RequestMapping("/sessions.html")
@RequiredArgsConstructor
@Slf4j
public class SitzungenSeite {

    private static final String ADRESSE = "/sessions.html";

    private final SessionAuditServiceImpl service;
    private final PlaintextSecurity security;
    private final Tabellen tabellen;
    private final Tabelle<UserSession> tabelle = new Tabelle<>("sitzungen", PagingVorgabe.aus(),
            Spalte.<UserSession>wert(new TableColumn("userId", "User ID", 60), UserSession::getUserId).nichtAmTelefon(),
            Spalte.<UserSession>wert(new TableColumn("username", "Benutzername", 160, true, true), UserSession::getUsername).mitFilter(Filter.TEXT),
            Spalte.<UserSession>wert(new TableColumn("mandat", "Mandat", 90), UserSession::getMandat).mitFilter(Filter.AUSWAHL),
            Spalte.<UserSession>wert(new TableColumn("aktiv", "Aktiv", 50), UserSession::getActive).eigeneZelle(),
            Spalte.<UserSession>wert(new TableColumn("anmeldung", "Anmeldung", 125), UserSession::getLoginTime).eigeneZelle(),
            Spalte.<UserSession>wert(new TableColumn("aktivitaet", "Letzte Aktivität", 125), UserSession::getLastActivityTime).eigeneZelle(),
            Spalte.<UserSession>wert(new TableColumn("userAgent", "User Agent", 130), UserSession::getUserAgent).eigeneZelle(),
            Spalte.knopf(TableColumn.knopfSpalte("details", 44, "Details anzeigen", true)),
            Spalte.knopf(TableColumn.knopfSpalte("abmelden", 44, "Abmelden", true)));

    @GetMapping
    String liste(@RequestParam(required = false) Long id, Model model) {
        List<UserSession> sitzungen = erlaubte();
        model.addAttribute("adresse", ADRESSE).addAttribute("tabelle", tabellen.sicht(tabelle, sitzungen))
                .addAttribute("details", finde(sitzungen, id).orElse(null));
        return "sessions/sitzungen";
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        pruefe();
        tabellen.aendere(tabelle, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    /** The list in the browser may be old: what the caller may end is looked up again. */
    @PostMapping(params = "aktion=abmelden")
    String abmelden(@RequestParam Long id, HttpSession eigene, RedirectAttributes ziel) {
        UserSession gewaehlt = finde(erlaubte(), id).orElse(null);
        if (gewaehlt == null) {
            ziel.addFlashAttribute("meldung", Meldung.fehler("Sitzung ist nicht mehr aktiv", null));
            return "redirect:" + ADRESSE;
        }
        String eigeneId = eigene.getId();
        try {
            service.forceLogout(gewaehlt, eigeneId);
        } catch (RuntimeException e) {
            log.error("Error forcing logout", e);
            ziel.addFlashAttribute("meldung", Meldung.fehler("Abmeldung fehlgeschlagen", null));
            return "redirect:" + ADRESSE;
        }
        if (gewaehlt.getSessionId().equals(HttpSessionRegistry.hash(eigeneId))) {
            return "redirect:/login.html"; // this session is gone, nothing can be put into it any more
        }
        ziel.addFlashAttribute("meldung", Meldung.info("Benutzer wurde abgemeldet"));
        return "redirect:" + ADRESSE;
    }

    private static Optional<UserSession> finde(List<UserSession> sitzungen, Long id) {
        return sitzungen.stream().filter(s -> s.getId().equals(id)).findFirst();
    }

    private List<UserSession> erlaubte() {
        pruefe();
        return security.ifGranted("ROLE_ROOT") ? service.getAllActiveSessions() : service.getActiveSessionsByMandat(security.getMandat());
    }

    private void pruefe() {
        if (!security.ifGranted("ROLE_ADMIN") && !security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
