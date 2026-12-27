/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Card 3280: the page «Adressen» as MCP tools, always for the tenant of the token. The annotation asks for the scope,
 * {@link AdressenService} for the role ADMIN or ROOT.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnClass(name = "org.springframework.ai.mcp.annotation.McpTool")
@ConditionalOnProperty("plaintext.adressen.endung")
public class MandatAdressenMcpTools {

    private final AdressenService service;

    @McpTool(name = "list_mandat_adressen", description = "Listet die eigenen Adressen des aktuellen Mandanten mit Stand (WARTET, AKTIV, "
            + "STILLGELEGT, ENTFERNT = nur noch reserviert) und Hauptadresse. ROOT sieht auch die gesperrten Namen gelöschter Mandanten. Erfordert Scope ADMIN sowie die Rolle ADMIN oder ROOT.")
    @PreAuthorize("hasAuthority('SCOPE_ADMIN')")
    public String listMandatAdressen() {
        return antwort(() -> {
            String liste = service.adressen().stream().map(a -> "- " + a.getAdresse() + " " + a.getStatus() + (a.isHaupt() ? " Hauptadresse" : "") + (a.isOhneMandat() ? " (Mandant gelöscht)" : ""))
                    .collect(Collectors.joining("\n"));
            return liste.isEmpty() ? "Keine eigene Adresse. Möglich sind Namen mit der Endung " + service.getEndung() : liste;
        });
    }

    @McpTool(name = "add_mandat_adresse", description = "Trägt eine eigene Adresse für den aktuellen Mandanten ein und prüft sie. Aktiv wird sie "
            + "erst, wenn sie zu dieser Installation führt, geprüft wird danach stündlich. Erfordert Scope ADMIN sowie die Rolle ADMIN oder ROOT.")
    @PreAuthorize("hasAuthority('SCOPE_ADMIN')")
    public String addMandatAdresse(@McpToolParam(description = "Name vor der festen Endung, z.B. studio-a, oder die ganze Adresse") String name) {
        return antwort(() -> {
            String adresse = service.hinzufuegen(name).getAdresse();
            return adresse + ": " + service.jetztPruefen(adresse);
        });
    }

    @McpTool(name = "check_mandat_adresse", description = "Prüft eine Adresse des aktuellen Mandanten sofort und schaltet sie ein, wenn sie zu "
            + "dieser Installation führt. Erfordert Scope ADMIN sowie die Rolle ADMIN oder ROOT.")
    @PreAuthorize("hasAuthority('SCOPE_ADMIN')")
    public String checkMandatAdresse(@McpToolParam(description = "ganze Adresse aus list_mandat_adressen") String adresse) {
        return antwort(() -> adresse + ": " + service.jetztPruefen(adresse));
    }

    @McpTool(name = "set_mandat_hauptadresse", description = "Bestimmt die Hauptadresse des aktuellen Mandanten, auf sie führen die Links in "
            + "Mails. Die Adresse muss aktiv sein. Erfordert Scope ADMIN sowie die Rolle ADMIN oder ROOT.")
    @PreAuthorize("hasAuthority('SCOPE_ADMIN')")
    public String setMandatHauptadresse(@McpToolParam(description = "ganze Adresse aus list_mandat_adressen") String adresse) {
        return antwort(() -> {
            service.alsHauptadresse(adresse);
            return adresse + " ist jetzt die Hauptadresse.";
        });
    }

    @McpTool(name = "delete_mandat_adresse", description = "Entfernt eine Adresse des aktuellen Mandanten. Sie zeigt danach nichts mehr. War sie "
            + "einmal aktiv, bleibt der Name für diesen Mandanten reserviert. Links in schon gesendeten Mails gehen nicht mehr. Erfordert Scope ADMIN sowie die Rolle ADMIN oder ROOT.")
    @PreAuthorize("hasAuthority('SCOPE_ADMIN')")
    public String deleteMandatAdresse(@McpToolParam(description = "ganze Adresse aus list_mandat_adressen") String adresse) {
        return antwort(() -> {
            service.entfernen(adresse);
            return adresse + " ist entfernt.";
        });
    }

    @McpTool(name = "release_mandat_adresse", description = "Gibt den reservierten Namen einer entfernten Adresse frei, danach kann ihn jeder "
            + "Mandant eintragen. Alte Links führen dann zu ihm. Erfordert Scope ADMIN sowie die Rolle ROOT.")
    @PreAuthorize("hasAuthority('SCOPE_ADMIN')")
    public String releaseMandatAdresse(@McpToolParam(description = "ganze Adresse aus list_mandat_adressen") String adresse) {
        return antwort(() -> {
            service.freigeben(adresse);
            return adresse + " ist wieder frei.";
        });
    }

    private static String antwort(Supplier<String> aktion) {
        try {
            return aktion.get();
        } catch (IllegalArgumentException | AccessDeniedException e) {
            return "FEHLER: " + e.getMessage();
        }
    }
}
