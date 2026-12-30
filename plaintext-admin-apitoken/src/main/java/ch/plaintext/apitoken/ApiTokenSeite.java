/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.web.Formular;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.mcpfreigabe.McpWerkzeugVerzeichnis;
import ch.plaintext.verbindung.Verbindungen;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Karte 3403: the own API tokens, a page without JSF (docs/ui/THYMELEAF_PAGES.md). The menu entry is {@link ApiTokenMenu}.
 *
 * <p>Karte 2991: the plaintext of a token is shown exactly once. {@link #erstellen} and {@link #erneuern} therefore answer
 * the POST with the page itself. The usual redirect with a flash attribute would put the token into the session.</p>
 */
@Controller
@RequestMapping(ApiTokenSeite.ADRESSE)
@RequiredArgsConstructor
@Slf4j
public class ApiTokenSeite {

    static final String ADRESSE = "/api-token.html";
    static final int NAME_MAX = 80; // api_token.description holds 100 characters, "JWT API Token - " included
    private static final String FREI = "frei";
    private static final String VIEW = "apitoken/api-token";

    private final ApiTokenService service;
    /** Caps the scope by the roles of the user (Karten 1363, 1365). */
    private final ApiTokenScopeDeckel scopeDeckel;
    private final PlaintextSecurity security;
    /** Karte 3194: without plaintext-modul-freigabe there is no page to publish the expiry dates on. */
    private final ObjectProvider<Verbindungen> verbindungen;
    /** Karte 3385: the MCP tool groups of this instance; absent where no MCP server runs. */
    private final ObjectProvider<McpWerkzeugVerzeichnis> werkzeugVerzeichnis;

    @Value("${plaintext.baseurl:http://localhost:8080}")
    private String baseUrl;

    @Value("${plaintext.apitoken.endpoint:/api}")
    private String endpunkt;

    /** Form of a new token. The defaults are what is issued when a field does not arrive, so the scope starts with the narrowest (Karte 504). */
    @Data
    public static class Neu {
        private String name;
        private String scope = "READ";
        /** Days, or {@code frei}: then {@link #tage} counts. */
        private String dauer = String.valueOf(JwtTokenService.DEFAULT_VALIDITY_DAYS);
        private Integer tage = JwtTokenService.DEFAULT_VALIDITY_DAYS;
        private List<String> module = new ArrayList<>();
    }

    /** A token in the list, never its plaintext. {@code tage}: calendar days until it expires. */
    public record Zeile(Long id, String name, String email, String scope, String darf, List<String> module, LocalDateTime bis,
                        long tage, boolean bald, boolean abgelaufen, LocalDateTime zuletzt, long anzahl, LocalDateTime erstellt) {
    }

    /** The one and only display of a token. */
    public record Einmal(String titel, String jwt, String curl, Zeile zeile) {
    }

    @InitBinder("neu")
    void felder(WebDataBinder binder) {
        Formular.binde(binder, "name", "scope", "dauer", "tage", "module");
    }

    @ModelAttribute("neu")
    Neu neu() {
        return new Neu();
    }

    @GetMapping
    String liste(Model model) {
        model.addAttribute("adresse", ADRESSE).addAttribute("tokens", zeilen())
                .addAttribute("kalender", verbindungen.getIfAvailable() != null);
        return VIEW;
    }

    @GetMapping(params = "aktion=neu")
    String dialog(Model model) {
        model.addAttribute("dialog", true).addAttribute("scopes", erlaubteScopes()).addAttribute("module", module())
                .addAttribute("nameMax", NAME_MAX).addAttribute("tageMin", JwtTokenService.MIN_VALIDITY_DAYS)
                .addAttribute("tageMax", JwtTokenService.MAX_VALIDITY_DAYS);
        return liste(model);
    }

    @PostMapping(params = "aktion=erstellen")
    String erstellen(@ModelAttribute("neu") Neu neu, BindingResult fehler, Model model, HttpServletResponse antwort) {
        Long person = person();
        // The page only offers what is allowed; these checks cover a manipulated request (Karten 1363, 1365, 3385).
        List<String> erlaubt = erlaubteScopes();
        String scope = neu.getScope() == null ? "" : neu.getScope().toUpperCase(Locale.ROOT);
        List<String> gruppen = neu.getModule() == null ? List.of() : neu.getModule();
        Integer tage = tage(neu);
        if (neu.getName() == null) {
            fehler.rejectValue("name", "leer", "Bitte einen Namen für das Token eingeben.");
        } else if (neu.getName().length() > NAME_MAX) {
            fehler.rejectValue("name", "lang", "Der Name ist zu lang.");
        }
        if (!erlaubt.contains(scope)) {
            log.warn("API token scope {} refused for user {}: roles allow only {}", scope.replaceAll("\\W", "_"), person, erlaubt);
            fehler.rejectValue("scope", "rolle", "Dieser Zugriff ist für Ihre Rollen nicht erlaubt.");
        }
        if (!fehler.hasFieldErrors("tage")
                && (tage == null || tage < JwtTokenService.MIN_VALIDITY_DAYS || tage > JwtTokenService.MAX_VALIDITY_DAYS)) {
            fehler.rejectValue("tage", "bereich", "Bitte 7 bis 365 Tage eingeben.");
        }
        if (!module().containsAll(gruppen)) {
            fehler.rejectValue("module", "unbekannt", "Unbekanntes Modul in der Auswahl.");
        }
        if (fehler.hasErrors()) {
            return dialog(model);
        }
        try {
            String jwt = service.createToken(person, security.getMandat(), neu.getName(), security.getUser(), tage, scope, gruppen);
            return zeigeEinmal("Token erstellt", jwt, neu.getName(), model, antwort);
        } catch (IllegalStateException e) {
            // An expired token keeps its name until it is renewed or revoked.
            boolean vergeben = zeilen().stream().anyMatch(z -> neu.getName().equals(z.name()));
            fehler.rejectValue("name", "abgelehnt", vergeben
                    ? "Diesen Namen hat schon eines Ihrer Tokens. Erneuern Sie jenes oder wählen Sie einen anderen Namen."
                    : FacesMessages.grund(e));
            return dialog(model);
        }
    }

    /** Keeps name, scope, modules and lifetime (Karten 2992, 3385); the old token stops working at once. */
    @PostMapping(params = "aktion=erneuern")
    String erneuern(@RequestParam Long id, Model model, HttpServletResponse antwort) {
        Long person = person();
        ApiToken alt = eigenes(id);
        // Karte 2992: whoever lost ADMIN must not get an ADMIN token back by renewing an old one.
        if (alt.getScope() != null && !erlaubteScopes().contains(alt.getScope().toUpperCase(Locale.ROOT))) {
            return nichtErneuert("Dieser Zugriff ist für Ihre Rollen nicht mehr erlaubt. Bitte ein neues Token erstellen.", model);
        }
        try {
            String jwt = service.regenerateToken(id, person, security.getMandat(), security.getUser());
            return zeigeEinmal("Ihr Token ist erneuert", jwt, alt.getTokenName(), model, antwort);
        } catch (IllegalStateException | IllegalArgumentException e) {
            return nichtErneuert(FacesMessages.grund(e), model);
        }
    }

    @PostMapping(params = "aktion=widerrufen")
    String widerrufen(@RequestParam Long id, RedirectAttributes ziel) {
        service.invalidateToken(eigenes(id).getId(), person(), security.getMandat());
        ziel.addFlashAttribute("meldung", Meldung.info("Token widerrufen"));
        return "redirect:" + ADRESSE;
    }

    private String nichtErneuert(String grund, Model model) {
        model.addAttribute("meldung", Meldung.fehler("Nicht erneuert", grund));
        return liste(model);
    }

    private String zeigeEinmal(String titel, String jwt, String name, Model model, HttpServletResponse antwort) {
        antwort.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        Zeile zeile = zeilen().stream().filter(z -> !z.abgelaufen() && z.name().equals(name)).findFirst().orElse(null);
        model.addAttribute("einmal", new Einmal(titel, jwt,
                "curl -H \"Authorization: Bearer " + jwt + "\" " + baseUrl + endpunkt, zeile));
        return liste(model);
    }

    /** The only way from an id to a token: another person's or tenant's token does not exist for the caller (Karte 3173). */
    private ApiToken eigenes(Long id) {
        return tokens().stream().filter(t -> id.equals(t.getId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Long person() {
        Long id = security.getId();
        if (id == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return id;
    }

    private List<ApiToken> tokens() {
        Long id = security.getId();
        return id == null ? List.of() : service.getAllTokens(id, security.getMandat());
    }

    /** What expires next comes first, expired tokens last. */
    private List<Zeile> zeilen() {
        return tokens().stream().map(this::zeile).sorted(Comparator.comparing(Zeile::abgelaufen)
                .thenComparing(Zeile::bis, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    private Zeile zeile(ApiToken t) {
        LocalDateTime bis = t.getExpiresAt();
        return new Zeile(t.getId(), t.getTokenName() == null ? "Unbenannt" : t.getTokenName(), t.getUserEmail(), t.getScope(),
                darf(t.getScope()), ApiToken.moduleAus(t.getMcpModule()).stream().sorted().toList(), bis,
                bis == null ? 0 : ChronoUnit.DAYS.between(LocalDate.now(), bis.toLocalDate()),
                service.willExpireSoon(t, Duration.ofDays(7)), t.isExpired(), t.getLastUsedAt(), t.getUseCount(), t.getCreatedAt());
    }

    /** Karte 2992: {@code null} = row from before the scope column, its token may carry any scope. EINTRAGEN is the old name of WRITE. */
    static String darf(String scope) {
        return switch (scope == null ? "" : scope.toUpperCase(Locale.ROOT)) {
            case "READ", "SESSION" -> "Nur lesen";
            case "WRITE", "EINTRAGEN" -> "Lesen und ändern";
            case "ADMIN" -> "Alles, auch löschen";
            default -> "Zugriff unbekannt";
        };
    }

    /** {@code null} = no number. */
    private static Integer tage(Neu neu) {
        if (FREI.equals(neu.getDauer())) {
            return neu.getTage();
        }
        try {
            return Integer.valueOf(neu.getDauer());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private List<String> erlaubteScopes() {
        return scopeDeckel.waehlbareScopes(security.getAuthentication().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toList());
    }

    /** Empty = no choice: no MCP server, or nothing here would enforce the list. */
    private List<String> module() {
        McpWerkzeugVerzeichnis v = werkzeugVerzeichnis.getIfAvailable();
        return v == null || !service.istModulbegrenzungMoeglich() ? List.of() : List.copyOf(v.werkzeugeJeGruppe().keySet());
    }
}
