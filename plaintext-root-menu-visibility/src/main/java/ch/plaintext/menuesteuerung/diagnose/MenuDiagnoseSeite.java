/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.diagnose;

import ch.plaintext.MenuRegistry;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuRegistryImpl;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * Diagnostics view of menu visibility (root only), a page without JSF (Karte 3448, docs/ui/THYMELEAF_PAGES.md).
 *
 * <p>Shows every menu item with the four filters from {@code MenuItemImpl.isOn()} — role,
 * module role, module active, tenant — and, per row, the concrete reason whenever one of them
 * says no. In impersonation mode this is the view of the impersonated user, because the menu
 * items query the {@code SecurityProvider} of the running session. Every display evaluates anew.</p>
 *
 * @author info@plaintext.ch
 * @since 1.608.0
 */
@Slf4j
@Controller
@RequestMapping("/menudiagnose.html")
@MenuAnnotation(
        icon = "pi pi-search",
        title = "Menü-Diagnose",
        parent = "Root",
        link = "menudiagnose.html",
        order = 66,
        roles = {"ROOT"},
        moduleId = "root", // the key it already has through the menu «Root»; another one could lock the page
        menuId = "root_menue_diagnose" // the id derived so far, ROLE_MENU roles and placements refer to it
)
public class MenuDiagnoseSeite {

    private static final String ADRESSE = "/menudiagnose.html";
    private static final String KEINE_ANGABE = "—";
    /** Session attribute: only the hidden menu items, stays switched on until the person signs out. */
    static final String NUR_AUSGEBLENDETE = MenuDiagnoseSeite.class.getName() + ".nurAusgeblendete";

    private final MenuRegistry menuRegistry;
    private final MenuDiagnoseService diagnoseService;
    private final PlaintextSecurity plaintextSecurity;
    private final Tabellen tabellen;
    private final Tabelle<MenuDiagnoseZeile> tabelle = new Tabelle<>("menudiagnose", PagingVorgabe.beides(50),
            Spalte.wert(new TableColumn("menuepunkt", "Menüpunkt", 230), MenuDiagnoseZeile::titel).mitFilter(Filter.TEXT).eigeneZelle(),
            Spalte.wert(new TableColumn("modulkeys", "Modul-Keys", 110), MenuDiagnoseZeile::modulKeysText),
            Spalte.wert(new TableColumn("rolle", "Rolle", 100), MenuDiagnoseZeile::rolleOk).eigeneZelle(),
            Spalte.wert(new TableColumn("modulrolle", "Modul-Rolle", 110), MenuDiagnoseZeile::modulRolleOk).eigeneZelle(),
            Spalte.wert(new TableColumn("modulaktiv", "Modul aktiv", 95), MenuDiagnoseZeile::modulOk).eigeneZelle(),
            Spalte.wert(new TableColumn("mandant", "Mandant", 115), MenuDiagnoseZeile::mandantOk).eigeneZelle(),
            Spalte.wert(new TableColumn("sichtbar", "Sichtbar", 115), MenuDiagnoseZeile::sichtbar).eigeneZelle());

    /**
     * @param menuRegistry      supplies the registered menu items
     * @param visibilityService supplies the reason given by the tenant filter
     * @param plaintextSecurity supplies user, tenant and impersonation state
     * @param tabellen          the adjustable table
     */
    public MenuDiagnoseSeite(MenuRegistry menuRegistry, MandateMenuVisibilityService visibilityService,
                             PlaintextSecurity plaintextSecurity, Tabellen tabellen) {
        this.menuRegistry = menuRegistry;
        this.diagnoseService = new MenuDiagnoseService(visibilityService);
        this.plaintextSecurity = plaintextSecurity;
        this.tabellen = tabellen;
    }

    @GetMapping
    String zeige(HttpSession sitzung, Model model) {
        String mandant = oderStrich(plaintextSecurity.getMandat());
        boolean nur = Boolean.TRUE.equals(sitzung.getAttribute(NUR_AUSGEBLENDETE));
        List<MenuDiagnoseZeile> alle = diagnoseService.analysiereAlle(menuePunkte(), mandant);
        model.addAttribute("mandant", mandant).addAttribute("benutzer", oderStrich(plaintextSecurity.getUser()))
                .addAttribute("impersonate", plaintextSecurity.isImpersonating()).addAttribute("nurAusgeblendete", nur)
                .addAttribute("anzahlSichtbar", alle.stream().filter(MenuDiagnoseZeile::sichtbar).count()).addAttribute("gesamt", alle.size())
                .addAttribute("tabelle", tabellen.sicht(tabelle, nur ? alle.stream().filter(z -> !z.sichtbar()).toList() : alle));
        return "menuesteuerung/menudiagnose";
    }

    @PostMapping(params = "aktion=nur-ausgeblendete")
    String nurAusgeblendete(@RequestParam(defaultValue = "false") boolean an, HttpSession sitzung) {
        sitzung.setAttribute(NUR_AUSGEBLENDETE, an);
        return "redirect:" + ADRESSE;
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(tabelle, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    /**
     * The registered menu items. As in the {@code PageAccessGuardService}, obtained via
     * {@link MenuRegistryImpl#getAllMenuItemsImpl()} to avoid classloader problems inside the
     * Spring Boot JAR.
     */
    private List<MenuItemImpl> menuePunkte() {
        if (menuRegistry instanceof MenuRegistryImpl impl) {
            return impl.getAllMenuItemsImpl();
        }
        log.warn("Menue-Diagnose: MenuRegistry ist kein MenuRegistryImpl ({}) — keine Auswertung moeglich",
                menuRegistry == null ? "null" : menuRegistry.getClass().getName());
        return List.of();
    }

    private static String oderStrich(String wert) {
        return wert == null || wert.isBlank() ? KEINE_ANGABE : wert;
    }
}
