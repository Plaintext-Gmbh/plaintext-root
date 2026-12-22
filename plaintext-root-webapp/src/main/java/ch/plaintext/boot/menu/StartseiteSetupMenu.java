/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

/** Karte 3042: choose and design the start page of the instance, next to «Setup» and with the same role. */
@MenuAnnotation(
    title = "Startseite",
    link = "startseite-setup.html",
    parent = "Root",
    order = 3,
    icon = "pi pi-home",
    roles = {"ROOT"},
    menuId = "startseite-setup"
)
public class StartseiteSetupMenu {
}
