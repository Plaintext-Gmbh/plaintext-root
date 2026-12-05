/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.modules.ModuleDescriptor;
import org.springframework.stereotype.Component;

/** Meldet den Lösch-Lebenszyklus an die Modul-Verwaltung (Root | Module), Karte 2571. */
@OhneAltesModul
@Component
public class LoeschungModuleDescriptor implements ModuleDescriptor {

    public static final String MODUL = "loeschung";

    @Override
    public String moduleId() {
        return MODUL;
    }

    @Override
    public String displayName() {
        return "Lösch-Lebenszyklus";
    }
}
