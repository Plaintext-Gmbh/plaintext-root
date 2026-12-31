/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.web.Meldung;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Karte 3448: {@code loeschung.html} (Karte 2571). ROOT is checked at every display and every action, not only by the menu. */
@OhneAltesModul
@Controller
@RequestMapping("/loeschung.html")
@RequiredArgsConstructor
public class LoeschungSeite {

    private static final String ADRESSE = "/loeschung.html";
    private static final String MELDUNG = "meldung";
    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.of("Europe/Zurich"));

    /** {@code zustand}: word to translate; {@code seit}: its date, {@code offboarding}: when it follows; {@code grund}: word to
     *  translate, why the next deadline runs; {@code null} without one. */
    public record Zeile(String kunde, int personen, String erfasst, String anmeldung, String bezahltBis, String gekuendigt, String zustand,
                        String seit, String offboarding, String grund, String naechster, boolean ausgenommen, boolean offen, String protokoll) {
    }

    private final LoeschungDienst dienst;
    private final LoeschungProperties p;
    private final PlaintextSecurity security;

    @GetMapping
    String liste(Model model) {
        model.addAttribute("adresse", ADRESSE).addAttribute("aktiv", p.isAktiv()).addAttribute("zeilen", zeilen());
        return "loeschung/loeschung";
    }

    @PostMapping(params = "aktion=lauf")
    String lauf(RedirectAttributes ziel) {
        root();
        List<String> bericht = dienst.lauf(Instant.now());
        ziel.addFlashAttribute(MELDUNG, Meldung.info(p.isAktiv() ? "Lauf ausgeführt" : "Probelauf, nichts verschickt",
                bericht.isEmpty() ? "nichts fällig" : String.join("; ", bericht)));
        return "redirect:" + ADRESSE;
    }

    @PostMapping(params = "aktion=anfragen")
    String anfragen(@RequestParam String kunde, RedirectAttributes ziel) {
        return tue(kunde, () -> dienst.frageAn(kunde, Instant.now()), "Anfrage verschickt", ziel);
    }

    @PostMapping(params = "aktion=kuendigen")
    String kuendigen(@RequestParam String kunde, RedirectAttributes ziel) {
        return tue(kunde, () -> dienst.kuendigung(kunde, Instant.now()), "Kündigung erfasst", ziel);
    }

    @PostMapping(params = "aktion=kuendigung-zurueck")
    String kuendigungZurueck(@RequestParam String kunde, RedirectAttributes ziel) {
        return tue(kunde, () -> dienst.kuendigung(kunde, null), "Kündigung zurückgenommen", ziel);
    }

    /** The button names its target: a stale tab must not take the protection away again (Karte 3173). */
    @PostMapping(params = "aktion=ausnehmen")
    String ausnehmen(@RequestParam String kunde, @RequestParam boolean ja, RedirectAttributes ziel) {
        return tue(kunde, () -> dienst.ausnehmen(kunde, ja), ja ? "Ausgenommen" : "Nicht mehr ausgenommen", ziel);
    }

    /** Cannot be undone, so the name of the tenant has to be typed. */
    @PostMapping(params = "aktion=offboarding")
    String offboarding(@RequestParam String kunde, @RequestParam String bestaetigung, RedirectAttributes ziel) {
        root();
        if (!kunde.equals(bestaetigung.strip())) {
            ziel.addFlashAttribute(MELDUNG, Meldung.fehler("Nicht gelöscht: Der eingetippte Mandant stimmt nicht überein.", kunde));
            return "redirect:" + ADRESSE;
        }
        return tue(kunde, () -> dienst.offboarding(kunde, Instant.now()), "Export verschickt, Mandant gelöscht", ziel);
    }

    /** Only an open row of the list: the name comes from the browser (Karte 3173). */
    private String tue(String kunde, Runnable aktion, String ok, RedirectAttributes ziel) {
        Meldung meldung;
        if (zeilen().stream().noneMatch(z -> z.offen() && z.kunde().equals(kunde))) {
            meldung = Meldung.fehler("Eintrag nicht gefunden, die Liste hat sich geändert. Bitte neu laden.", null);
        } else {
            try {
                aktion.run();
                meldung = Meldung.info(ok, kunde);
            } catch (RuntimeException e) {
                meldung = Meldung.fehler("Fehler", FacesMessages.grund(e));
            }
        }
        ziel.addFlashAttribute(MELDUNG, meldung);
        return "redirect:" + ADRESSE;
    }

    private List<Zeile> zeilen() {
        root();
        return dienst.uebersicht(Instant.now()).stream().map(this::zeile).toList();
    }

    private Zeile zeile(LoeschungDienst.Uebersicht u) {
        LoeschungSpeicher.Zeile z = u.zeile();
        String zustand = "aktiv";
        Instant seit = null;
        if (z.geloescht() != null) {
            zustand = "gelöscht";
            seit = z.geloescht();
        } else if (z.ausgenommen()) {
            zustand = "ausgenommen";
        } else if (z.angefragt() != null) {
            zustand = "angefragt";
            seit = z.angefragt();
        }
        return new Zeile(z.kunde(), u.benutzer(), d(z.erfasst()), d(z.letzteAnmeldung()), d(u.bezahltBis()), d(z.gekuendigt()), zustand,
                seit == null ? null : d(seit), "angefragt".equals(zustand) ? d(seit.plus(p.getBedenkzeit())) : null,
                u.naechster().map(f -> switch (f.ausloeser()) {
                    case KUENDIGUNG -> "Kündigung";
                    case INAKTIVITAET -> "Inaktivität";
                    case GRATIS -> "Gratis";
                }).orElse(null),
                u.naechster().map(f -> d(f.am())).orElse("–"), z.ausgenommen(), z.geloescht() == null, z.protokoll());
    }

    private void root() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private static String d(Instant i) {
        return i == null ? "–" : D.format(i);
    }
}
