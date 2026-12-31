/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.menu;

import ch.plaintext.boot.menu.MenuAnnotation;

/** Karte 3340: settings of the tenant; {@link SetupSubmenu} holds those of the whole application. */
@MenuAnnotation(
    title = "Einstellungen",
    link = "admin-einstellungen.html",
    parent = "Admin",
    order = 5,
    icon = "pi pi-cog",
    roles = {"ADMIN", "ROOT"},
    moduleId = "admin",
    menuId = "admin-einstellungen"
)
public class AdminEinstellungenMenu {
}
