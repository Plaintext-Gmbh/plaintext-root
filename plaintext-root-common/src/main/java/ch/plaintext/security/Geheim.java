/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.security;

import java.util.List;
import java.util.Locale;

/**
 * Karten 307, 3448: which names mean a secret, for the settings pages and the data management alike. Such a value reaches no page, message or log.
 */
public final class Geheim {

    private static final String VERWEIS = "-secret";
    /**
     * By the end of the name, because modules put something in front ({@code imapPassword}, {@code publicToken}); lower case and without
     * separators: {@code api-key}, {@code api.key}, {@code api_key} and {@code apiKey} are the same name.
     */
    private static final List<String> ENDUNGEN = List.of("passwort", "password", "kennwort", "token", "secret", "apikey", "privatekey", "webhookkey",
            "autologinkey", "credential", "credentials", "hash", "encrypted", "chiffre", "sessionid", "recoverycodes", "ticketcode", "tokensignal");

    private Geheim() {
    }

    /** A field or key whose value nobody may see. */
    public static boolean ist(String name) {
        String n = name == null ? "" : name.strip().toLowerCase(Locale.ROOT).replaceAll("[._-]", "");
        return ENDUNGEN.stream().anyMatch(n::endsWith);
    }

    /** A setting; {@code speicher.files.passwort-secret = speicher.files.passwort} is no secret but its name in the secret store. */
    public static boolean ist(String schluessel, String wert) {
        String k = schluessel == null ? "" : schluessel.strip().toLowerCase(Locale.ROOT);
        return ist(k) && !(k.startsWith("speicher.") && wert != null && k.equals(wert + VERWEIS));
    }
}
