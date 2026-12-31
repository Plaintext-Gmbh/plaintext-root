/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.StartpageResolver;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.settings.web.SetupSeite;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Karten 3042, 3448: the start page as a section of the page «Einstellungen» of ROOT ({@link SetupSeite}); storage and sanitizing lie
 * in {@link HomeSeite}. Advice, because {@link SetupSeite} belongs to a module that does not know the start page.
 */
@Controller
@ControllerAdvice(assignableTypes = SetupSeite.class)
@RequiredArgsConstructor
public class StartseiteSetup {

    private static final String SEITE = "/setup.html";
    private static final String STARTSEITE = "startseite";

    private final HomeSeite homeSeite;
    private final PlaintextSecurity security;
    private final ObjectProvider<MenuItemImpl> menue;

    /**
     * The section as shown or as typed.
     *
     * @param stand what was stored when the page was drawn; somebody else's change must not be overwritten
     * @param texte content per language, as typed
     * @param offen language whose preview was asked for, else {@code null}
     */
    public record Maske(String stand, String seite, boolean home, boolean dashboard, Map<String, String> texte, String offen) {

        /** Exactly what «Home» would show for this text. */
        public String vorschau(String sprache) {
            return HomeSeite.bereinigt(texte.get(sprache));
        }
    }

    /** A page of the menu that can be a start page; {@code titel} still in German. */
    public record Seite(String link, String titel, boolean imMenue) {
    }

    @ModelAttribute
    void zeige(Model model) {
        if (!security.ifGranted("ROLE_ROOT")) {
            return;
        }
        if (!(model.getAttribute(STARTSEITE) instanceof Maske)) {
            model.addAttribute(STARTSEITE, gespeichert());
        }
        model.addAttribute("sprachen", HomeSeite.SPRACHEN).addAttribute("maxLaenge", HomeSeite.MAX_LAENGE)
                .addAttribute("konfiguriert", homeSeite.seiteDerKonfiguration())
                .addAttribute("seiten", seiten(((Maske) Objects.requireNonNull(model.getAttribute(STARTSEITE))).seite()));
    }

    /** The former page; it stays behind {@code ROOT_ONLY_PAGES}. */
    @GetMapping("/startseite-setup.html")
    void alteAdresse(HttpServletRequest anfrage, HttpServletResponse antwort) throws IOException {
        antwort.sendRedirect(anfrage.getContextPath() + SEITE);
    }

    @PostMapping(value = SEITE, params = "aktion=startseite")
    String speichern(@RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        nurRoot();
        Maske maske = maske(werte, null);
        Meldung ablehnung = ablehnung(maske);
        if (ablehnung != null) {
            ziel.addFlashAttribute(STARTSEITE, maske); // what was typed stays
            return zurueck(ziel, ablehnung);
        }
        homeSeite.speichern(maske.seite(), maske.home(), maske.dashboard(), maske.texte());
        return zurueck(ziel, Meldung.info("Startseite gespeichert, sie gilt sofort."));
    }

    @PostMapping(value = SEITE, params = "vorschau")
    String vorschau(@RequestParam String vorschau, @RequestParam Map<String, String> werte, RedirectAttributes ziel) {
        nurRoot();
        ziel.addFlashAttribute(STARTSEITE, maske(werte, vorschau));
        return "redirect:" + SEITE;
    }

    @PostMapping(value = SEITE, params = "aktion=startseite-zuruecksetzen")
    String zuruecksetzen(RedirectAttributes ziel) {
        nurRoot();
        homeSeite.zuruecksetzen();
        return zurueck(ziel, Meldung.info("Zurückgesetzt, es gilt wieder die Konfiguration der Instanz."));
    }

    /** Why it cannot be saved, else {@code null}. */
    private Meldung ablehnung(Maske m) {
        if (!gespeichert().stand().equals(m.stand())) {
            return Meldung.fehler("Die Startseite wurde inzwischen geändert.", "Bitte die Seite neu laden und nochmals ändern.");
        }
        if (homeSeite.ablehnung(m.seite()) != null) {
            return Meldung.fehler("Diese Seite gibt es in dieser Anwendung nicht.", m.seite());
        }
        for (String sprache : HomeSeite.SPRACHEN) {
            int laenge = m.vorschau(sprache).length();
            if (laenge > HomeSeite.MAX_LAENGE) {
                return Meldung.fehler("Der Inhalt ist zu lang.", sprache + ": " + laenge + " / " + HomeSeite.MAX_LAENGE);
            }
        }
        boolean ohneText = m.vorschau(HomeSeite.VORGABE).isBlank();
        if (HomeSeite.HOME.equals(m.seite()) && ohneText) {
            return Meldung.fehler("Die eigene Seite braucht einen deutschen Inhalt, er gilt für alle Sprachen ohne eigenen Text.", null);
        }
        String wirksam = m.seite().isBlank() ? homeSeite.seiteDerKonfiguration() : m.seite();
        if (!m.dashboard() && (HomeSeite.istDashboard(StartpageResolver.safe(wirksam)) || HomeSeite.HOME.equals(wirksam) && ohneText)) {
            return Meldung.fehler("Ohne Dashboard braucht es eine andere Startseite. Zuerst oben eine Seite wählen.", null);
        }
        if (!m.home() && StartpageResolver.safe(wirksam).matches("home\\.x?html(\\?.*)?")) {
            return Meldung.fehler("Ohne Home braucht es eine andere Startseite. Zuerst oben eine Seite wählen.", null);
        }
        return null;
    }

    private Maske gespeichert() {
        Map<String, String> texte = new TreeMap<>();
        HomeSeite.SPRACHEN.forEach(s -> texte.put(s, homeSeite.inhaltFuerMaske(s)));
        String seite = homeSeite.gespeicherteSeite();
        boolean home = homeSeite.isHomeSichtbar();
        boolean dashboard = homeSeite.isDashboardSichtbar();
        return new Maske(Integer.toHexString(Objects.hash(seite, home, dashboard, texte)), seite, home, dashboard, texte, null);
    }

    private static Maske maske(Map<String, String> werte, String offen) {
        Map<String, String> texte = new TreeMap<>();
        HomeSeite.SPRACHEN.forEach(s -> texte.put(s, werte.getOrDefault("text_" + s, "")));
        return new Maske(werte.get("stand"), werte.getOrDefault("seite", ""), werte.containsKey("home"), werte.containsKey("dashboard"), texte, offen);
    }

    private List<Seite> seiten(String gewaehlt) {
        Map<String, Seite> seiten = new TreeMap<>();
        menue.stream().filter(m -> m.getCommand() != null && !m.getCommand().isBlank()).forEach(m -> {
            String link = m.getCommand().replaceFirst("\\.htm$", ".html");
            if (!StartpageResolver.DEFAULT_PAGE.equals(link) && !HomeSeite.HOME.equals(link) && homeSeite.ablehnung(link) == null) {
                seiten.putIfAbsent(link, new Seite(link, m.getTitle(), true));
            }
        });
        // Without its own entry the list would show another page for a saved one that no longer exists.
        if (!gewaehlt.isBlank() && !StartpageResolver.DEFAULT_PAGE.equals(gewaehlt) && !HomeSeite.HOME.equals(gewaehlt)) {
            seiten.putIfAbsent(gewaehlt, new Seite(gewaehlt, gewaehlt, false));
        }
        return List.copyOf(seiten.values());
    }

    private void nurRoot() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private static String zurueck(RedirectAttributes ziel, Meldung meldung) {
        ziel.addFlashAttribute("hinweis", meldung);
        return "redirect:" + SEITE;
    }
}
