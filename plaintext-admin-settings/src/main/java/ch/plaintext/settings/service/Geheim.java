/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.service;

import java.util.Locale;
import java.util.stream.Stream;

/** Karte 3448: settings whose value is a secret by the name of the key; it never reaches a page, a message or the log. */
public final class Geheim {

    private static final String VERWEIS = "-secret";

    private Geheim() {
    }

    /** {@code wert} decides only about {@code speicher.files.passwort-secret = speicher.files.passwort}: a name in the secret store. */
    public static boolean ist(String schluessel, String wert) {
        String k = schluessel == null ? "" : schluessel.strip().toLowerCase(Locale.ROOT);
        return Stream.of("passwort", "password", "token", "secret").anyMatch(k::endsWith)
                && !(k.startsWith("speicher.") && wert != null && k.equals(wert + VERWEIS));
    }
}
