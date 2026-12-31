/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import java.util.Map;

/**
 * Karte 3448: every field of a settings page brings along what it showed ({@code war_<field>}). Only what the person changed is
 * written: a value from «global» is not copied into the tenant, and what somebody else changed meanwhile stays.
 */
record Eingaben(Map<String, String> werte) {

    /** A switch that is off is missing in the request. */
    boolean an(String feld) {
        return "true".equals(werte.get(feld));
    }

    String text(String feld) {
        return werte.getOrDefault(feld, "").strip();
    }

    boolean schalterGeaendert(String feld) {
        return !String.valueOf(an(feld)).equals(werte.get("war_" + feld));
    }

    boolean textGeaendert(String feld) {
        return werte.containsKey(feld) && !text(feld).equals(werte.getOrDefault("war_" + feld, "").strip());
    }

    /** {@code null} for an empty field. */
    Long nummer(String feld) {
        String t = text(feld);
        try {
            return t.isEmpty() ? null : Long.valueOf(t);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Diese Auswahl gibt es nicht.");
        }
    }
}
