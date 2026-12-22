/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

/**
 * Optional bean: the link the rendered menu shows for the current user instead of the registered one
 * (Karte 3005, «Home»). Only the rendering changes: the page guard reads the registered link as permission.
 */
public interface MenuLinkZiel {

    /** @return the link to render, {@code link} itself if nothing is to change */
    String anzeigeLink(String link);
}
