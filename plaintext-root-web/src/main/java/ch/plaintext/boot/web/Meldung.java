/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

/** Karte 3062 (Versuch): Meldung nach einer Aktion, als Flash-Attribut {@code meldung} an die nächste Seite. */
public record Meldung(boolean fehler, String titel, String text) {

    public static Meldung info(String titel) {
        return new Meldung(false, titel, null);
    }

    public static Meldung info(String titel, String text) {
        return new Meldung(false, titel, text);
    }

    public static Meldung fehler(String titel, String text) {
        return new Meldung(true, titel, text);
    }
}
