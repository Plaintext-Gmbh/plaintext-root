/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.boot.web.HomeSeite;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Home menu item. {@code home.html} shows the start page of the user or instance (ADR 0012), not always the dashboard.
 * A bean like {@link DashboardMenu}, because ROOT can switch it off (Karte 3334).
 */
@Component
@SuppressWarnings("java:S2160") // the provider is no part of the identity, equals stays that of MenuItemImpl
public class HomeMenu extends MenuItemImpl {

    private final ObjectProvider<HomeSeite> homeSeite;

    public HomeMenu(ObjectProvider<HomeSeite> homeSeite) {
        this.homeSeite = homeSeite;
        setTitle("Home");
        setCommand("home.html");
        setOrder(10);
        setIcon("pi pi-home");
    }

    @Override
    public boolean isSichtbar() {
        return homeSeite.getObject().isHomeSichtbar();
    }
}
