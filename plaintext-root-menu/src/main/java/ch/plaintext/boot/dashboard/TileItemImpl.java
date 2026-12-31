/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.dashboard;

import ch.plaintext.MenuVisibilityProvider;
import ch.plaintext.boot.menu.ModuleRoleService;
import ch.plaintext.boot.menu.SecurityProvider;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.BeanFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Implementation of a dashboard tile – analogous to
 * {@link ch.plaintext.boot.menu.MenuItemImpl}. Holds the metadata of the {@code @DashboardTile}
 * annotation and decides on visibility (roles + {@link MenuVisibilityProvider}).
 *
 * @author plaintext.ch
 */
@Data
@Slf4j
public class TileItemImpl {

    private String id = "";
    private String title = "";
    private String icon = "";
    private String image = "";
    private String link = "";
    private int order = 100;
    private String menuTitle = "";
    private List<String> roles = new ArrayList<>();
    private SecurityProvider securityProvider;
    private MenuVisibilityProvider menuVisibilityProvider;
    private ModuleRoleService moduleRoleService;
    private BeanFactory beanFactory;

    /**
     * Returns the title against which the tenant-specific visibility is checked:
     * {@link #menuTitle} if set, otherwise {@link #title}.
     */
    public String getVisibilityTitle() {
        return (menuTitle == null || menuTitle.trim().isEmpty()) ? title : menuTitle;
    }

    /**
     * Configurable module role ({@code plaintext.menu.module-roles}): the tile is assigned to the
     * module menu through its {@link #link} — alternatively through its {@link #menuTitle} — and
     * therefore disappears consistently with the menu item. {@code admin}/{@code root} bypass the
     * check.
     *
     * @return {@code true} if no module role is required or the user holds it
     */
    private boolean isModuleRoleVisible() {
        if (moduleRoleService == null && beanFactory != null) {
            try {
                moduleRoleService = beanFactory.getBean(ModuleRoleService.class);
            } catch (Exception e) {
                log.debug("Kein ModuleRoleService verfügbar für Kachel '{}': {}", title, e.getMessage());
            }
        }
        if (moduleRoleService == null) {
            return true;
        }
        boolean visible = moduleRoleService.isAllowedForLink(link, getVisibilityTitle(), securityProvider);
        if (!visible) {
            log.debug("Modul-Rolle fehlt - Kachel '{}' ausgeblendet", title);
        }
        return visible;
    }

    public boolean isOn() {
        // Configurable module role: a tile disappears together with its module menu.
        return isRoleVisible() && isModuleRoleVisible() && isModuleSichtbar() && isMandateVisible();
    }

    private boolean isRoleVisible() {
        if (roles == null || roles.isEmpty() || securityProvider == null) {
            return true;
        }
        for (String role : roles) {
            String upperRole = role != null ? role.toUpperCase() : role;
            if (securityProvider.hasRole(upperRole)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Karte 2390 Teil 2: {@code <key>.zugriff.sichtbar=false} hides menu AND tiles (also for ROOT/ADMIN),
     * the page itself stays reachable by link.
     */
    private boolean isModuleSichtbar() {
        if (moduleRoleService != null && !moduleRoleService.isModuleSichtbarForLink(link, getVisibilityTitle())) {
            log.debug("Modul unsichtbar - Kachel '{}' ausgeblendet", title);
            return false;
        }
        return true;
    }

    /** Tenant-specific visibility; without a provider the tile stays visible. */
    private boolean isMandateVisible() {
        // Load the MenuVisibilityProvider lazily from the BeanFactory if needed
        if (menuVisibilityProvider == null && beanFactory != null) {
            try {
                menuVisibilityProvider = beanFactory.getBean(MenuVisibilityProvider.class);
                log.debug("Lazy-loaded MenuVisibilityProvider für Kachel: {}", title);
            } catch (Exception e) {
                log.debug("Kein MenuVisibilityProvider verfügbar für Kachel '{}': {}", title, e.getMessage());
            }
        }

        // Check the tenant-specific visibility if a provider is available
        if (menuVisibilityProvider != null) {
            String fullTitle = getVisibilityTitle();
            Set<String> keys = moduleRoleService == null ? Set.of() : moduleRoleService.getModuleKeysForLink(link);
            boolean visible = keys.isEmpty() ? menuVisibilityProvider.isMenuVisible(fullTitle)
                    : menuVisibilityProvider.isMenuVisible(fullTitle, keys);
            if (!visible) {
                log.debug("MenuVisibilityProvider hat Kachel ausgeblendet: {}", fullTitle);
            }
            return visible;
        }

        return true;
    }
}
