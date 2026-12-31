/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.oberflaeche.FarbeJeMandat;
import ch.plaintext.boot.plugins.jsf.oberflaeche.TopbarJeMandat;
import ch.plaintext.boot.plugins.jsf.userprofile.ThemeColorProvider;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.settings.entity.BrandingLogo;
import ch.plaintext.settings.service.BrandingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Karten 3340, 3448: page «Einstellungen» of the active tenant for ADMIN and ROOT, without JSF. Reading, writing and the right to
 * do so lie in {@link TopbarJeMandat} and {@link FarbeJeMandat}; logo, language switch and footer are for ROOT only.
 */
@Slf4j
@Controller
@RequestMapping(AdminEinstellungenSeite.ADRESSE)
@RequiredArgsConstructor
public class AdminEinstellungenSeite {

    static final String ADRESSE = "/admin-einstellungen.html";
    /** Choice «Eigene»: the colour comes from the field beside it. */
    static final String EIGENE = "eigene";
    private static final String VORGABE_HEX = "#2E7D32";
    private static final List<String> THEMEN = List.of("light", "dark");
    private static final List<String> ICONS = List.of("pi pi-globe", "pi pi-language", "pi pi-flag", "pi pi-comments", "pi pi-bookmark");

    private final TopbarJeMandat topbar;
    private final FarbeJeMandat farbeJeMandat;
    private final ThemeColorProvider farben;
    private final UserPreferencesBackingBean benutzer;
    private final BrandingService branding;
    private final BrandingBean brandingBean;
    private final PlaintextSecurity security;

    /** A logo as the page shows it. */
    public record Logo(String thema, boolean da, int breite, int hoehe) {
    }

    @ModelAttribute
    void nurVerwalter() {
        if (!topbar.isSetzbar()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    /** @param farbe with {@code hex}: only for the preview while choosing */
    @GetMapping
    String seite(@RequestParam(required = false) String farbe, @RequestParam(required = false) String hex, Model model) {
        String mandat = security.getMandat();
        FarbeJeMandat.Stand stand = farbeJeMandat.stand();
        String gespeichert = stand.farbe() == null ? "" : stand.farbe();
        String jetzt = farbe != null ? farbe : gespeichert.startsWith("#") ? EIGENE : gespeichert;
        String wert = FarbeJeMandat.istGueltig(hex) ? hex : gespeichert.startsWith("#") ? gespeichert : VORGABE_HEX;
        model.addAttribute("adresse", ADRESSE).addAttribute("mandat", mandat).addAttribute("topbar", topbar.isEingeschaltet())
                .addAttribute("farbe", jetzt).addAttribute("hex", wert).addAttribute("gespeichert", gespeichert)
                .addAttribute("eigeneErlaubt", stand.eigeneErlaubt()).addAttribute("vorschau", vorschau(jetzt, wert))
                .addAttribute("root", istRoot());
        if (istRoot()) {
            model.addAttribute("logos", THEMEN.stream().map(t -> logo(mandat, t)).toList()).addAttribute("icons", ICONS)
                    .addAttribute("i18nEnabled", branding.isI18nEnabled(mandat)).addAttribute("i18nIcon", branding.getI18nIcon(mandat))
                    .addAttribute("footerText", branding.getFooterText(mandat)).addAttribute("showVersion", branding.isShowVersion(mandat))
                    .addAttribute("showRootVersion", branding.isShowRootVersion(mandat))
                    .addAttribute("showBuildTimestamp", branding.isShowBuildTimestamp(mandat)).addAttribute("jetzt", System.currentTimeMillis());
        }
        return "einstellungen/admin-einstellungen";
    }

    /** CSS variables of the chosen colour; only a valid one, the value goes into a {@code <style>}. */
    private String vorschau(String farbe, String hex) {
        if (EIGENE.equals(farbe)) {
            return farben.css("custom", benutzer.getDarkMode(), hex);
        }
        return FarbeJeMandat.istGueltig(farbe) ? farben.css(farbe, benutzer.getDarkMode(), null) : "";
    }

    private Logo logo(String mandat, String thema) {
        return branding.getLogo(mandat, thema).map(l -> new Logo(thema, true, oder(l.getLogoWidth(), 180), oder(l.getLogoHeight(), 40))).orElse(new Logo(thema, false, 180, 40));
    }

    /** Answered with the whole page: colour and top bar lie outside of the form. */
    @PostMapping(params = "aktion=mandat")
    String speichern(@RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        Eingaben e = new Eingaben(werte);
        String farbe = EIGENE.equals(e.text("farbe")) ? e.text("hex") : e.text("farbe");
        boolean neueFarbe = !farbe.equalsIgnoreCase(e.text("war_farbe"));
        try {
            if (neueFarbe) {
                farbeJeMandat.setzeFarbe(farbe);
            }
            if (e.schalterGeaendert("eigeneErlaubt")) {
                farbeJeMandat.setzeEigeneErlaubt(e.an("eigeneErlaubt"));
            }
            if (e.schalterGeaendert("topbar")) {
                topbar.setze(e.an("topbar"));
            }
            ziel.addFlashAttribute("meldung", Meldung.info(FacesMessages.TITEL_ERFOLG, "Gespeichert, gilt für alle ab der nächsten Seite."));
        } catch (IllegalArgumentException ex) {
            ziel.addFlashAttribute("meldung", Meldung.fehler(FacesMessages.TITEL_FEHLER, FacesMessages.grund(ex)));
        }
        return "redirect:" + ADRESSE;
    }

    // ── Only ROOT ───────────────────────────────────────────────────────────────────────────────────

    @PostMapping(params = "aktion=logo")
    String logoSpeichern(@RequestParam String thema, @RequestParam int breite, @RequestParam int hoehe,
                         @RequestParam(required = false) MultipartFile datei, RedirectAttributes ziel) {
        String mandat = security.getMandat();
        boolean hochladen = datei != null && !datei.isEmpty();
        return nurRoot(ziel, name(thema) + (hochladen ? "-Logo hochgeladen" : "-Logo: Dimensionen gespeichert"), () -> {
            if (breite < 20 || breite > 500 || hoehe < 10 || hoehe > 200) {
                throw new IllegalArgumentException("Breite 20 bis 500, Höhe 10 bis 200 Pixel.");
            }
            if (hochladen) {
                branding.saveLogo(mandat, thema, inhalt(datei), datei.getContentType(), datei.getOriginalFilename(), breite, hoehe);
                return;
            }
            BrandingLogo logo = branding.getLogo(mandat, thema).orElseThrow(() -> new IllegalArgumentException("Keine Datei ausgewählt"));
            if (oder(logo.getLogoWidth(), 0) != breite || oder(logo.getLogoHeight(), 0) != hoehe) {
                logo.setLogoWidth(breite);
                logo.setLogoHeight(hoehe);
                branding.updateLogoDimensions(logo);
            }
        });
    }

    @PostMapping(params = "aktion=logo-entfernen")
    String logoEntfernen(@RequestParam String thema, RedirectAttributes ziel) {
        return nurRoot(ziel, name(thema) + "-Logo gelöscht", () -> branding.deleteLogo(security.getMandat(), thema));
    }

    @PostMapping(params = "aktion=sprache")
    String sprache(@RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        Eingaben e = new Eingaben(werte);
        return nurRoot(ziel, "Spracheinstellungen gespeichert", () -> {
            if (e.textGeaendert("i18nIcon") && !ICONS.contains(e.text("i18nIcon"))) {
                throw new IllegalArgumentException("Diese Auswahl gibt es nicht.");
            }
            branding.saveI18nSettings(security.getMandat(), e.schalterGeaendert("i18nEnabled") ? e.an("i18nEnabled") : null,
                    e.textGeaendert("i18nIcon") ? e.text("i18nIcon") : null);
        });
    }

    @PostMapping(params = "aktion=fusszeile")
    String fusszeile(@RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        Eingaben e = new Eingaben(werte);
        return nurRoot(ziel, "Footer-Einstellungen gespeichert", () -> branding.saveFooterSettings(security.getMandat(),
                e.textGeaendert("footerText") ? e.text("footerText") : null,
                e.schalterGeaendert("showVersion") ? e.an("showVersion") : null,
                e.schalterGeaendert("showRootVersion") ? e.an("showRootVersion") : null,
                e.schalterGeaendert("showBuildTimestamp") ? e.an("showBuildTimestamp") : null));
    }

    private String nurRoot(RedirectAttributes ziel, String erfolg, Runnable was) {
        if (!istRoot()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        try {
            was.run();
            brandingBean.refresh();
            ziel.addFlashAttribute(SetupSeite.HINWEIS, Meldung.info(FacesMessages.TITEL_ERFOLG, erfolg));
        } catch (IllegalArgumentException e) {
            ziel.addFlashAttribute(SetupSeite.HINWEIS, Meldung.fehler(FacesMessages.TITEL_FEHLER, FacesMessages.grund(e)));
        } catch (RuntimeException e) {
            log.error("Erscheinungsbild nicht gespeichert", e);
            ziel.addFlashAttribute(SetupSeite.HINWEIS, Meldung.fehler(FacesMessages.TITEL_FEHLER, "Speichern fehlgeschlagen"));
        }
        return "redirect:" + ADRESSE;
    }

    private static int oder(Integer wert, int vorgabe) {
        return wert == null ? vorgabe : wert;
    }

    private static String name(String thema) {
        if (!THEMEN.contains(thema)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return "light".equals(thema) ? "Light" : "Dark";
    }

    private static byte[] inhalt(MultipartFile datei) {
        try {
            return datei.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Upload fehlgeschlagen", e);
        }
    }

    private boolean istRoot() {
        return security.ifGranted("ROLE_ROOT");
    }
}
