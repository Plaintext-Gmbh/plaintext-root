/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Guide to the menu control, text only (Karte 3448). No menu entry of its own, it opens from the pages it explains; ROOT only through
 * {@code ROOT_ONLY_PAGES}.
 */
@Controller
public class MenuAnleitungSeite {

    @GetMapping("/menuesteuerung-anleitung.html")
    String zeige() {
        return "menuesteuerung/menuesteuerung-anleitung";
    }
}
