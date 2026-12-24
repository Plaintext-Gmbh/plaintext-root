/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.boot.StartpageResolver;
import ch.plaintext.boot.web.HomeSeite;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Menu entry «Dashboard», only for users whose «Home» leads elsewhere (Karte 3005, ADR 0012). A bean instead
 * of {@code @MenuAnnotation}, because its visibility depends on the start page of the user. An application
 * with its own top-level «Dashboard» (fwtool) keeps that one.
 */
@Component
@SuppressWarnings("java:S2160") // the providers are no part of the identity, equals stays that of MenuItemImpl
public class DashboardMenu extends MenuItemImpl {

    private static final String TITEL = "Dashboard";

    private final ObjectProvider<HomeSeite> homeSeite;
    private final ObjectProvider<MenuItemImpl> alle;

    public DashboardMenu(ObjectProvider<HomeSeite> homeSeite, ObjectProvider<MenuItemImpl> alle) {
        this.homeSeite = homeSeite;
        this.alle = alle;
        setTitle(TITEL);
        setCommand(StartpageResolver.DEFAULT_PAGE);
        setOrder(11);
        setIcon("pi pi-th-large");
        setMenuId("root-dashboard");
    }

    @Override
    public boolean isSichtbar() {
        return homeSeite.getObject().isDashboardSichtbar()
                && !StartpageResolver.DEFAULT_PAGE.equals(homeSeite.getObject().ziel())
                && alle.stream().noneMatch(m -> m != this && TITEL.equals(m.getTitle()) && m.getParent().isBlank());
    }
}
