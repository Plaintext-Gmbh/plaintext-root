/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.ModuleRoleService;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/** What overview and detail page of the menu control share. */
@Component
@RequiredArgsConstructor
class MenueAuswahlen {

    private final MandateMenuVisibilityService service;
    private final PlaintextSecurity security;
    private final ObjectProvider<ModuleRoleService> modulRollen;

    /** Before every display and every action, the detail page has no menu entry of its own. */
    void nurRoot() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new AccessDeniedException("ROOT only");
        }
    }

    /** All known tenants, those without a stored configuration too: they see everything. */
    List<MenueAuswahl> alle() {
        Map<String, MandateMenuConfig> gespeichert = service.getAllConfigs().stream()
                .collect(Collectors.toMap(MandateMenuConfig::getMandateName, Function.identity()));
        return mandate().stream().map(m -> MenueAuswahl.von(m, gespeichert.get(m))).toList();
    }

    MenueAuswahl von(String mandat) {
        return alle().stream().filter(a -> a.mandat().equals(mandat)).findFirst().orElse(null);
    }

    Set<String> mandate() {
        Set<String> namen = new TreeSet<>(security.getAllMandate());
        namen.add("default");
        return namen;
    }

    List<String> module() {
        ModuleRoleService rollen = modulRollen.getIfAvailable();
        return rollen == null ? List.of() : rollen.getKnownModuleKeys().stream().map(MandateMenuConfig::moduleEntryOf).filter(e -> !e.isEmpty())
                .distinct().toList();
    }

    List<String> menuepunkte() {
        return service.getAllMenuTitles().stream().distinct().toList();
    }
}
