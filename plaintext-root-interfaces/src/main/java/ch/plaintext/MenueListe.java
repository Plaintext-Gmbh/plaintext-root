/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext;

import ch.plaintext.modules.ModulApi;

import java.util.Collection;

/**
 * The menu list of a tenant for modules (Karte 3443): a module that shares something with another tenant can show its
 * own menus there. Whether they are visible says {@link MenuVisibilityProvider#isMenuVisibleForMandate(String, Collection, String)}.
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.NEU)
public interface MenueListe {

    /**
     * Shows the menus of a module in a tenant and leaves every other entry of the list and its mode alone. Without
     * effect when they are visible already. Roles are not granted. Whether the tenant itself may be used is the
     * caller's check.
     *
     * @param mandat   the tenant
     * @param modulKey the module key of the menus, e.g. {@code wiki}
     * @param menues   the full titles of the menus, e.g. {@code "Wiki | Seiten"}
     * @throws IllegalStateException    when the signed-in user is not ROOT; nothing is stored
     * @throws IllegalArgumentException without tenant or module key
     */
    void einblenden(String mandat, String modulKey, Collection<String> menues);
}
