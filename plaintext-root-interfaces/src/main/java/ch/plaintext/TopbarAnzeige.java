/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext;

/**
 * Karte 3282: whether the top bar of the pages is shown to the current user. The bar holds the menu, so a module whose
 * users work without it asks here and offers its own links. In a page:
 * {@code #{topbarAnzeige == null or topbarAnzeige.sichtbar}}; no bean means the bar is shown.
 */
public interface TopbarAnzeige {

    /** {@code false} only if the active tenant switched the bar off and nothing makes this user keep it. */
    boolean isSichtbar();
}
