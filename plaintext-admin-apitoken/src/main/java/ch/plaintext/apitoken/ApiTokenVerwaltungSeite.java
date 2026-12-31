/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

/**
 * Karte 3448: active API tokens of the tenant ({@code admin-api-token.html}) and of all tenants ({@code root-api-token.html}).
 * They can be invalidated, not deleted. A token is only looked up in the list the caller may see (Karte 3173).
 */
@Controller
public class ApiTokenVerwaltungSeite {

    private static final String ADMIN = "/admin-api-token.html";
    private static final String ROOT = "/root-api-token.html";
    private static final String VIEW = "apitoken/verwaltung";

    /** Never the token itself. {@code tage}: full days until it expires. */
    public record Zeile(Long id, String mandat, Long userId, String email, String name, LocalDateTime bis, long tage, boolean bald,
                        boolean abgelaufen, LocalDateTime zuletzt, long anzahl, LocalDateTime erstellt) {
    }

    private final ApiTokenService service;
    private final PlaintextSecurity security;
    private final Tabellen tabellen;
    private final Tabelle<Zeile> jeMandat = tabelle("adminApiToken", false);
    private final Tabelle<Zeile> alleMandate = tabelle("rootApiToken", true);

    public ApiTokenVerwaltungSeite(ApiTokenService service, PlaintextSecurity security, Tabellen tabellen) {
        this.service = service;
        this.security = security;
        this.tabellen = tabellen;
    }

    private static Tabelle<Zeile> tabelle(String schluessel, boolean mitMandat) {
        Stream<Spalte<Zeile>> mandat = mitMandat
                ? Stream.of(Spalte.<Zeile>wert(new TableColumn("mandat", "Mandat", 90), Zeile::mandat).mitFilter(Filter.AUSWAHL)) : Stream.empty();
        return new Tabelle<>(schluessel, PagingVorgabe.unten(20), Stream.concat(mandat, Stream.of(
                Spalte.<Zeile>wert(new TableColumn("benutzer", "Benutzer", 140), Zeile::email).mitFilter(Filter.TEXT).eigeneZelle(),
                Spalte.<Zeile>wert(new TableColumn("name", "Token-Name", 110, true, true), Zeile::name).mitFilter(Filter.TEXT),
                Spalte.<Zeile>wert(new TableColumn("bis", "Gültig bis", 130), Zeile::bis).eigeneZelle(),
                Spalte.<Zeile>wert(new TableColumn("zuletzt", "Zuletzt verwendet", 130), Zeile::zuletzt).eigeneZelle(),
                Spalte.<Zeile>wert(new TableColumn("anzahl", "Verwendet", 90), Zeile::anzahl).eigeneZelle(),
                Spalte.<Zeile>wert(new TableColumn("erstellt", "Erstellt", 120), Zeile::erstellt).eigeneZelle(),
                Spalte.<Zeile>knopf(TableColumn.knopfSpalte("aktion", 44, "Aktion", true)))).toList());
    }

    @GetMapping(ADMIN)
    String admin(Model model) {
        return zeige(false, model);
    }

    @GetMapping(ROOT)
    String root(Model model) {
        return zeige(true, model);
    }

    @PostMapping(path = ADMIN, params = "aktion=tabelle")
    String adminTabelle(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        pruefe(false);
        tabellen.aendere(jeMandat, werte, ziel);
        return "redirect:" + ADMIN;
    }

    @PostMapping(path = ROOT, params = "aktion=tabelle")
    String rootTabelle(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        pruefe(true);
        tabellen.aendere(alleMandate, werte, ziel);
        return "redirect:" + ROOT;
    }

    @PostMapping(path = ADMIN, params = "aktion=invalidieren")
    String adminInvalidieren(@RequestParam Long id, RedirectAttributes ziel) {
        return invalidiere(false, id, ziel);
    }

    @PostMapping(path = ROOT, params = "aktion=invalidieren")
    String rootInvalidieren(@RequestParam Long id, RedirectAttributes ziel) {
        return invalidiere(true, id, ziel);
    }

    private String zeige(boolean alle, Model model) {
        List<Zeile> zeilen = tokens(alle).stream().map(this::zeile).toList();
        model.addAttribute("alle", alle).addAttribute("adresse", alle ? ROOT : ADMIN).addAttribute("leer", zeilen.isEmpty())
                .addAttribute("tabelle", tabellen.sicht(alle ? alleMandate : jeMandat, zeilen));
        return VIEW;
    }

    private String invalidiere(boolean alle, Long id, RedirectAttributes ziel) {
        if (tokens(alle).stream().noneMatch(t -> id.equals(t.getId()))) {
            ziel.addFlashAttribute("meldung", Meldung.fehler("Eintrag nicht gefunden, die Liste hat sich geändert. Bitte neu laden.", null));
        } else {
            if (alle) {
                service.invalidateTokenByRoot(id);
            } else {
                service.invalidateTokenByAdmin(id, security.getMandat());
            }
            ziel.addFlashAttribute("meldung", Meldung.info("Token wurde invalidiert."));
        }
        return "redirect:" + (alle ? ROOT : ADMIN);
    }

    /** What the caller may see and invalidate; checked here as well, not only by the rules for the address. */
    private List<ApiToken> tokens(boolean alle) {
        pruefe(alle);
        if (alle) {
            return service.getAllTokensAllMandats();
        }
        String mandat = security.getMandat();
        return mandat == null ? List.of() : service.getAllTokensByMandat(mandat);
    }

    private void pruefe(boolean alle) {
        if (!security.ifGranted("ROLE_ROOT") && (alle || !security.ifGranted("ROLE_ADMIN"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private Zeile zeile(ApiToken t) {
        return new Zeile(t.getId(), t.getMandat(), t.getUserId(), t.getUserEmail() == null ? "-" : t.getUserEmail(),
                t.getTokenName() == null ? "Unbenannt" : t.getTokenName(), t.getExpiresAt(),
                t.getExpiresAt() == null ? 0 : Duration.between(LocalDateTime.now(), t.getExpiresAt()).toDays(),
                service.willExpireSoon(t, Duration.ofDays(7)), t.isExpired(), t.getLastUsedAt(), t.getUseCount(), t.getCreatedAt());
    }
}
