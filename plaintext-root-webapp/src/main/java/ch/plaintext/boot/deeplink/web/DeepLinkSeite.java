/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.deeplink.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.deeplink.DeepLinkService;
import ch.plaintext.boot.deeplink.DeepLinkTarget;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.TreeSet;

/**
 * Karten 345, 3448: overview «Deep-Links» for ROOT ({@link DeepLinkMenu}), without JSF.
 *
 * <p>It lists the <b>registered targets</b>, not links that were sent: a deep link is an address, not a token, and nothing is stored.
 * The generator below is string work and grants nothing; whoever opens the link runs through the same checks as everybody else.</p>
 */
@Controller
@RequestMapping("/deeplinks.html")
@RequiredArgsConstructor
public class DeepLinkSeite {

    private static final String ADRESSE = "/deeplinks.html";

    private static final Tabelle<DeepLinkTarget> TABELLE = new Tabelle<>("deeplinks", PagingVorgabe.unten(20),
            Spalte.wert(new TableColumn("typ", "Typ", 140), DeepLinkTarget::getType).mitFilter(Filter.TEXT),
            Spalte.wert(new TableColumn("bezeichnung", "Bezeichnung", 180), DeepLinkTarget::getLabel).mitFilter(Filter.TEXT),
            Spalte.wert(new TableColumn("seite", "Ziel-Seite", 180), DeepLinkTarget::getView),
            Spalte.wert(new TableColumn("parameter", "Parameter", 120), DeepLinkTarget::getParamName),
            Spalte.wert(new TableColumn("muster", "Link-Muster", 380), DeepLinkSeite::muster));

    private final DeepLinkService deepLinks;
    private final PlaintextSecurity security;
    private final Tabellen tabellen;

    @GetMapping
    String seite(@RequestParam(required = false) String typ, @RequestParam(required = false) String mandat,
                 @RequestParam(defaultValue = "1") String id, Model model) {
        model.addAttribute("adresse", ADRESSE).addAttribute("tabelle", tabellen.sicht(TABELLE, deepLinks.getTargets()))
                .addAttribute("ziele", deepLinks.getTargets()).addAttribute("mandate", new TreeSet<>(security.getAllowedMandate()))
                .addAttribute("typ", typ).addAttribute("mandat", mandat).addAttribute("id", id);
        if (typ != null) {
            try {
                model.addAttribute("link", deepLinks.buildAbsoluteLink(typ, mandat, id));
            } catch (IllegalArgumentException e) {
                model.addAttribute("meldung", Meldung.fehler("Link konnte nicht erzeugt werden", e.getMessage()));
            }
        }
        return "deeplink/deeplinks";
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(TABELLE, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    static String muster(DeepLinkTarget ziel) {
        return DeepLinkService.DEEPLINK_PATH + "?type=" + ziel.getType() + "&mandat=<mandat>&id=<" + ziel.getParamName() + ">";
    }
}
