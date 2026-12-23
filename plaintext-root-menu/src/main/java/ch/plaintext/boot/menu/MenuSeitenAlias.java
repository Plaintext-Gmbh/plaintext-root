/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

/**
 * Optional bean: the menu page a detail page without a menu entry of its own belongs to (Karte 3087). The page
 * access guard knows it from its aliases, so the menu needs no second list.
 */
public interface MenuSeitenAlias {

    /** @return the canonical menu page for the view, the canonical view itself without an alias */
    String menuSeite(String viewId);
}
