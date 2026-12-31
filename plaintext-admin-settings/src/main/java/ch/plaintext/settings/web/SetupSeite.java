/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.anmeldung.AnmeldeWege.PasskeyPruefung;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.settings.web.AnmeldeSchalter.Schalter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.util.Map;

/**
 * Karten 3340, 3448: page «Einstellungen» of ROOT, for the whole application, without JSF. Every section saves and redraws only
 * itself, so what stands unsaved in another one stays. The start page is a section of the webapp ({@code StartseiteSetup}).
 */
@Slf4j
@Controller
@RequestMapping(SetupSeite.ADRESSE)
@RequiredArgsConstructor
public class SetupSeite {

    static final String ADRESSE = "/setup.html";
    /** Not the {@code meldung} of the shell: it lies outside of the section that is redrawn. */
    static final String HINWEIS = "hinweis";
    private static final String VERSUCHT = "versucht";

    private final PlaintextSecurity security;
    private final AnmeldeSchalter wege;
    private final SetupConfigService setup;
    private final ISettingsService settings;
    private final Schluessel schluessel;

    @ModelAttribute
    void nurRoot() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @GetMapping
    String seite(@RequestParam(required = false) String mailkonto, @RequestParam(required = false) String eintrag,
                 @RequestParam(required = false) String neu, @RequestParam(required = false) String tabelle, Model model) {
        SetupConfig app = setup.appweit();
        Long vorwahl = wege.vorwahl(mailkonto);
        model.addAttribute("adresse", ADRESSE).addAttribute("wege", wege).addAttribute("app", app).addAttribute("vorwahl", vorwahl)
                .addAttribute("mailkonto", vorwahl == null ? app.getSystemMailAccountId() : vorwahl)
                .addAttribute("oidcAuto", app.isOidcAutoRedirectEnabled() ? app.getOidcAutoRedirectConfigId() : null)
                .addAttribute("menueAlphabetisch", Boolean.TRUE.equals(settings.getBoolean(SettingsKeys.MENUE_ALPHABETISCH, SettingsKeys.MANDAT_GLOBAL)));
        schluessel.zeige(eintrag, neu != null, model);
        model.addAttribute("schluesselOffen", tabelle != null || model.containsAttribute("eingabe") || Boolean.TRUE.equals(model.getAttribute("bereichSchluessel")));
        return "einstellungen/setup";
    }

    /** Karte 3435: read by the menu on every page, so it holds at once. */
    @PostMapping(params = "aktion=menue")
    String menue(@RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        Eingaben e = new Eingaben(werte);
        return sichere(ziel, "Gespeichert, das Menü folgt ab der nächsten Seite.", () -> {
            if (e.schalterGeaendert("menueAlphabetisch")) {
                settings.setSetting(SettingsKeys.MENUE_ALPHABETISCH, SettingsKeys.MANDAT_GLOBAL, String.valueOf(e.an("menueAlphabetisch")),
                        "BOOLEAN", "Menüs alphabetisch sortieren (Root, Einstellungen)");
            }
        });
    }

    /** Card 627: recording is not a way in, so it has a button of its own; for every tenant (Karte 3388). */
    @PostMapping(params = "aktion=sitzungen")
    String sitzungen(@RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        Eingaben e = new Eingaben(werte);
        return sichere(ziel, "Sitzungs-Einstellungen gespeichert", () -> {
            if (e.schalterGeaendert("sessionTrackingEnabled")) {
                setup.speichereAppweit(security.getMandat(), c -> c.setSessionTrackingEnabled(e.an("sessionTrackingEnabled")));
            }
        });
    }

    @PostMapping(params = "aktion=anmeldung")
    String anmeldung(@RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        return sichere(ziel, "Login-Einstellungen gespeichert", () -> wege.weitere(new Eingaben(werte)));
    }

    @PostMapping(params = "aktion=schalten")
    String schalten(@RequestParam Schalter schalter, @RequestParam(defaultValue = "false") boolean an, RedirectAttributes ziel) {
        return sichere(ziel, null, () -> {
            if (wege.schalte(schalter, an)) {
                ziel.addFlashAttribute(HINWEIS, Meldung.info(FacesMessages.TITEL_ERFOLG, an ? "Eingeschaltet, gilt ab sofort." : "Ausgeschaltet, gilt ab sofort."));
            } else {
                ziel.addFlashAttribute(VERSUCHT, schalter.name());
            }
        });
    }

    @PostMapping(params = "aktion=vergessen")
    String vergessen(@RequestParam Schalter schalter, RedirectAttributes ziel) {
        return sichere(ziel, "Ausgeschaltet, gilt ab sofort.", () -> wege.vergiss(schalter));
    }

    @PostMapping(params = "aktion=mailkonto")
    String mitMailkonto(@RequestParam Schalter schalter, @RequestParam(required = false) Long konto, RedirectAttributes ziel) {
        ziel.addFlashAttribute(VERSUCHT, schalter.name()); // refused: the field stays open
        return sichere(ziel, "Eingeschaltet, gilt ab sofort.", () -> wege.mitMailkonto(schalter, konto));
    }

    @PostMapping(params = "aktion=passkey")
    String passkey(@RequestParam(defaultValue = "") String passkeyAdresse, @RequestParam(required = false) String bestaetigt, RedirectAttributes ziel) {
        return sichere(ziel, null, () -> {
            ziel.addFlashAttribute(VERSUCHT, Schalter.PASSKEY.name()).addFlashAttribute("passkeyEingabe", passkeyAdresse);
            PasskeyPruefung frage = wege.passkeyMitAdresse(passkeyAdresse, bestaetigt);
            if (frage == null) {
                ziel.addFlashAttribute(VERSUCHT, "").addFlashAttribute(HINWEIS, Meldung.info(FacesMessages.TITEL_ERFOLG, "Eingeschaltet, gilt ab sofort."));
            } else {
                ziel.addFlashAttribute("rueckfrage", frage);
            }
        });
    }

    // ── All keys ────────────────────────────────────────────────────────────────────────────────────

    @PostMapping(params = "aktion=tabelle")
    String tabelle(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        schluessel.richteEin(werte, ziel);
        return zuSchluesseln(ziel);
    }

    @PostMapping(params = "aktion=suchen")
    String suchen(@RequestParam(defaultValue = "") String suche, RedirectAttributes ziel) {
        schluessel.suche(suche);
        return zuSchluesseln(ziel);
    }

    @PostMapping(params = "aktion=eintrag")
    String eintragSpeichern(Schluessel.Eingabe eingabe, RedirectAttributes ziel) {
        zuSchluesseln(ziel);
        return sichere(ziel, "Einstellung gespeichert", () -> {
            try {
                schluessel.speichere(eingabe);
            } catch (RuntimeException e) {
                ziel.addFlashAttribute("eingabe", eingabe.ohneGeheimnis());
                throw e;
            }
        });
    }

    @PostMapping(params = "aktion=eintrag-loeschen")
    String eintragLoeschen(@RequestParam String key, @RequestParam String mandat, RedirectAttributes ziel) {
        zuSchluesseln(ziel);
        return sichere(ziel, "Einstellung gelöscht", () -> schluessel.loesche(key, mandat));
    }

    /** The value goes into the secret store and nowhere else, not even back into the field. */
    @PostMapping(params = "aktion=geheimnis")
    String geheimnis(@RequestParam(defaultValue = "") String speicher, @RequestParam(defaultValue = "") String feld,
                     @RequestParam(defaultValue = "") String geheimnis, RedirectAttributes ziel) {
        zuSchluesseln(ziel);
        ziel.addFlashAttribute("speicher", speicher).addFlashAttribute("feld", feld);
        return sichere(ziel, null, () -> {
            String secret = schluessel.setzeGeheimnis(speicher, feld, geheimnis);
            ziel.addFlashAttribute(HINWEIS, Meldung.info("Gespeichert", secret + " im Secret-Store, Verweis " + secret + "-secret in settings"));
        });
    }

    private static String zuSchluesseln(RedirectAttributes ziel) {
        ziel.addFlashAttribute("bereichSchluessel", true);
        return zurueck();
    }

    private static String zurueck() {
        return "redirect:" + ADRESSE;
    }

    /** Refusals ({@link IllegalStateException}) are sentences for the person; everything else goes to the log only. */
    private static String sichere(RedirectAttributes ziel, String erfolg, Runnable was) {
        try {
            was.run();
            if (erfolg != null) {
                ziel.addFlashAttribute(HINWEIS, Meldung.info(FacesMessages.TITEL_ERFOLG, erfolg));
            }
        } catch (IllegalStateException e) {
            ziel.addFlashAttribute(HINWEIS, Meldung.fehler(FacesMessages.TITEL_FEHLER, FacesMessages.grund(e)));
        } catch (AccessDeniedException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Einstellungen nicht gespeichert: {}", e.getClass().getName()); // the text of a database error can hold the value
            ziel.addFlashAttribute(HINWEIS, Meldung.fehler(FacesMessages.TITEL_FEHLER, "Speichern fehlgeschlagen"));
        }
        return zurueck();
    }

    /** Karte 3340: the former page «Settings»; it stays behind {@code ROOT_ONLY_PAGES}. */
    @Controller
    static class AlteAdresse {
        @GetMapping("/settings.html")
        void umleiten(HttpServletRequest anfrage, HttpServletResponse antwort) throws IOException {
            antwort.sendRedirect(anfrage.getContextPath() + ADRESSE);
        }
    }
}
