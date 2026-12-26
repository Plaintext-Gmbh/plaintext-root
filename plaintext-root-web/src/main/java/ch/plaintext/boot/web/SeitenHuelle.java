/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.menu.MenuMarkierung;
import ch.plaintext.boot.menu.MenuModelBuilder;
import ch.plaintext.boot.menu.MenuSeitenAlias;
import ch.plaintext.boot.menu.PrimefacesMenuItem;
import ch.plaintext.boot.menu.PrimefacesSubmenu;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.primefaces.model.menu.MenuElement;
import org.primefaces.model.menu.MenuItem;
import org.primefaces.model.menu.MenuModel;
import org.primefaces.model.menu.Submenu;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.UrlPathHelper;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Karte 3159: what the templates in {@code templates/huelle} need, the counterpart of {@link MenuBean}. */
@RequiredArgsConstructor
public class SeitenHuelle {

    /** Supplied by the notifications module; root does not know its type. */
    static final String GLOCKE = "notificationTopbarBean";

    private final ObjectProvider<MenuModelBuilder> menue;
    private final ObjectProvider<MenuSeitenAlias> alias;
    private final BeanFactory beans;

    /** A menu entry without PrimeFaces types; {@code kinder} is {@code null} for a link, {@code aktiv} marks the open page and its path. */
    public record Punkt(String titel, String icon, String url, List<Punkt> kinder, boolean aktiv) {
    }

    /** Menu of the logged-in user with the open page marked. */
    public List<Punkt> menue() {
        String pfad = pfad();
        MenuModel model = menue.getObject().buildMenuModel();
        MenuSeitenAlias a = alias.getIfAvailable();
        Map<String, String> parameter = anfrage().getParameterMap().entrySet().stream()
                .filter(e -> e.getValue().length > 0).collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue()[0]));
        MenuMarkierung.markiere(model, a == null ? pfad : a.menuSeite(pfad), parameter);
        return punkte(model.getElements());
    }

    /**
     * Address of the page within the application, e.g. {@code /vertraege.html}. The frame asks for it on every page, also
     * without the menu (Karte 3282).
     *
     * @throws IllegalStateException if the address does not end in .html: the page access guard checks page
     *                               extensions only, any other address would be open to every logged-in user
     */
    public String pfad() {
        String pfad = UrlPathHelper.defaultInstance.getPathWithinApplication(anfrage());
        if (!pfad.endsWith(".html")) {
            throw new IllegalStateException("Adresse einer Seite muss auf .html enden (Seitenschutz): " + pfad);
        }
        return pfad;
    }

    public String kontext() {
        return anfrage().getContextPath();
    }

    /** Bean of the notification bell, {@code null} without the module. */
    public Object glocke() {
        return beans.containsBean(GLOCKE) ? beans.getBean(GLOCKE) : null;
    }

    private static HttpServletRequest anfrage() {
        return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
    }

    private static List<Punkt> punkte(List<MenuElement> elemente) {
        return elemente.stream().filter(MenuElement::isRendered).map(SeitenHuelle::punkt).toList();
    }

    private static Punkt punkt(MenuElement e) {
        if (e instanceof Submenu s) {
            return new Punkt(s.getLabel(), s.getIcon(), "#", punkte(s.getElements()), s instanceof PrimefacesSubmenu p && p.isAktiv());
        }
        MenuItem m = (MenuItem) e;
        return new Punkt(String.valueOf(m.getValue()), m.getIcon(), m.getUrl(), null, m instanceof PrimefacesMenuItem p && p.isAktiv());
    }
}
