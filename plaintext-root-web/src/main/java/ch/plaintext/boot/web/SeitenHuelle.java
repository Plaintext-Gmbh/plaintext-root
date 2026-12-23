/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.menu.MenuModelBuilder;
import lombok.RequiredArgsConstructor;
import org.primefaces.model.menu.MenuElement;
import org.primefaces.model.menu.MenuItem;
import org.primefaces.model.menu.Submenu;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

/** Karte 3062 (Versuch): was {@code templates/huelle/seite.html} an Daten braucht. */
@RequiredArgsConstructor
public class SeitenHuelle {

    private final ObjectProvider<MenuModelBuilder> menue;

    /** Ein Menüpunkt ohne PrimeFaces-Typen; {@code kinder} ist {@code null} bei einem Link. */
    public record Punkt(String titel, String icon, String url, List<Punkt> kinder) {
    }

    /**
     * Menü des angemeldeten Benutzers.
     *
     * @throws IllegalStateException wenn die Adresse nicht auf .html endet: der PageAccessGuardFilter prüft
     *                               nur Seitenendungen, jede andere Adresse wäre für alle Angemeldeten offen
     */
    public List<Punkt> menue() {
        String pfad = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest().getRequestURI();
        if (!pfad.endsWith(".html")) {
            throw new IllegalStateException("Adresse einer Seite muss auf .html enden (Seitenschutz): " + pfad);
        }
        return punkte(menue.getObject().buildMenuModel().getElements());
    }

    private static List<Punkt> punkte(List<MenuElement> elemente) {
        return elemente.stream().filter(MenuElement::isRendered).map(SeitenHuelle::punkt).toList();
    }

    private static Punkt punkt(MenuElement e) {
        if (e instanceof Submenu s) {
            return new Punkt(s.getLabel(), s.getIcon(), "#", punkte(s.getElements()));
        }
        MenuItem m = (MenuItem) e;
        return new Punkt(String.valueOf(m.getValue()), m.getIcon(), m.getUrl(), null);
    }
}
