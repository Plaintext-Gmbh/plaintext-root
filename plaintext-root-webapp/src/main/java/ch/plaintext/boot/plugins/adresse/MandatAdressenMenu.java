/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;


import ch.plaintext.boot.menu.MenuAnnotation;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/** Card 3280, only on instances with one address per tenant. */
@MenuAnnotation(
    title = "Adressen",
    link = "mandat-adressen.html",
    parent = "Admin",
    order = 62,
    icon = "pi pi-globe",
    roles = {"ADMIN", "ROOT"}
)
@ConditionalOnProperty("plaintext.adressen.endung")
public class MandatAdressenMenu {
}
