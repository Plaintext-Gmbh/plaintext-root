/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.boot.menu.MenuAnnotation;

/** Karte 2571: nur für root (Entscheid Daniel); ohne Menü sperrt der Page-Guard (STRICT) die Seite für alle anderen. */
@OhneAltesModul
@MenuAnnotation(
        menuId = "loeschung",
        title = "Lösch-Lebenszyklus",
        link = "loeschung.html",
        parent = "Root",
        order = 95,
        icon = "pi pi-trash",
        moduleId = LoeschungModuleDescriptor.MODUL,
        roles = {"ROOT"}
)
public class LoeschungMenu {
}
