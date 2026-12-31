/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.sessions.entity.UserSession;
import ch.plaintext.sessions.model.SessionAttribute;
import ch.plaintext.sessions.repository.UserSessionRepository;
import ch.plaintext.sessions.service.HttpSessionRegistry;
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

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Karte 3448: {@code sessioninsights.html}, names, types and sizes of what a session holds, never the values. ROOT only. */
@Controller
@RequestMapping("/sessioninsights.html")
@RequiredArgsConstructor
@Slf4j
@MenuAnnotation(
    title = "Session Insights",
    link = "sessioninsights.html",
    parent = "Root",
    order = 110,
    icon = "pi pi-chart-bar",
    roles = {"ROOT"},
    moduleId = "root", // the key it already has from its parent menu: a new one could lock the page
    menuId = "root_session_insights" // the id derived so far, ROLE_MENU roles and placements refer to it
)
public class SitzungsInhaltSeite {

    private static final String ADRESSE = "/sessioninsights.html";
    /** The forms of the table do not carry the choice, so it stays in the session of the viewer: a row number, no session id (Karte 3050). */
    static final String AUSWAHL = "sessioninsights.auswahl";

    private final UserSessionRepository repository;
    private final HttpSessionRegistry registry;
    private final PlaintextSecurity security;
    private final Tabellen tabellen;
    private final Tabelle<SessionAttribute> tabelle = new Tabelle<>("sitzungsInhalt", PagingVorgabe.beides(25),
            Spalte.<SessionAttribute>wert(new TableColumn("name", "Name", 420, true, true), SessionAttribute::getName).mitFilter(Filter.TEXT),
            Spalte.<SessionAttribute>wert(new TableColumn("typ", "Typ", 200), SessionAttribute::getType).mitFilter(Filter.TEXT),
            Spalte.<SessionAttribute>wert(new TableColumn("bytes", "Grösse (Bytes)", 90), SessionAttribute::getSizeInBytes).eigeneZelle(),
            Spalte.<SessionAttribute>wert(new TableColumn("groesse", "Grösse", 70), SessionAttribute::getSizeInBytes).eigeneZelle());

    /** @param id row of the session to look at, 0 for the own one, nothing for the last choice */
    @GetMapping
    String zeige(@RequestParam(required = false) Long id, HttpSession eigene, Model model) {
        pruefe();
        if (id != null) {
            eigene.setAttribute(AUSWAHL, id);
        }
        List<UserSession> aktive = repository.findAllByActive(true);
        String eigenerHash = HttpSessionRegistry.hash(eigene.getId());
        Long eigeneZeile = aktive.stream().filter(s -> eigenerHash.equals(s.getSessionId())).map(UserSession::getId).findFirst().orElse(null);
        Long gewaehlt = eigene.getAttribute(AUSWAHL) instanceof Long l && l != 0 ? l : eigeneZeile;

        List<SessionAttribute> inhalt = Objects.equals(gewaehlt, eigeneZeile) ? inhalt(eigene) : fremderInhalt(gewaehlt);
        if (inhalt == null) {
            eigene.removeAttribute(AUSWAHL); // the next visit shows the own session again
        }
        List<SessionAttribute> zeilen = inhalt == null ? List.of() : inhalt;
        model.addAttribute("adresse", ADRESSE).addAttribute("aktive", aktive).addAttribute("gewaehlt", gewaehlt)
                .addAttribute("weg", inhalt == null).addAttribute("anzahl", zeilen.size())
                .addAttribute("gesamt", SessionAttribute.formatSize(zeilen.stream().mapToLong(SessionAttribute::getSizeInBytes).sum()))
                .addAttribute("tabelle", tabellen.sicht(tabelle, zeilen));
        return "sessions/inhalt";
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        pruefe();
        tabellen.aendere(tabelle, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    /** @return {@code null} if the session is gone */
    private List<SessionAttribute> fremderInhalt(Long zeile) {
        try {
            return repository.findById(zeile).flatMap(s -> registry.getSession(s.getSessionId())).map(SitzungsInhaltSeite::inhalt).orElse(null);
        } catch (IllegalStateException e) { // ended in this moment
            return null;
        }
    }

    /** Largest first. */
    private static List<SessionAttribute> inhalt(HttpSession sitzung) {
        List<SessionAttribute> alle = new ArrayList<>();
        for (String name : Collections.list(sitzung.getAttributeNames())) {
            Object wert = sitzung.getAttribute(name);
            alle.add(new SessionAttribute(name, wert, groesse(wert)));
        }
        alle.sort(Comparator.comparingLong(SessionAttribute::getSizeInBytes).reversed());
        return alle;
    }

    private static long groesse(Object wert) {
        if (wert == null) {
            return 0;
        }
        try (ByteArrayOutputStream puffer = new ByteArrayOutputStream(); ObjectOutputStream aus = new ObjectOutputStream(puffer)) {
            aus.writeObject(wert);
            aus.flush();
            return puffer.size();
        } catch (Exception e) {
            log.warn("Could not serialize object of type {}: {}", wert.getClass().getName(), e.getMessage());
            return wert.getClass().getName().length() + 100L; // estimate
        }
    }

    private void pruefe() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
