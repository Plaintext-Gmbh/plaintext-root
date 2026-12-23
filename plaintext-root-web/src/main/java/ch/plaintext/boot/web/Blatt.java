/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import java.util.List;

/**
 * Karte 3062 (Versuch): ein Blatt einer Liste für {@code huelle/bausteine :: blaettern}.
 *
 * @param zeilen  Einträge dieses Blatts
 * @param nr      Blattnummer ab 1, auf den gültigen Bereich begrenzt
 * @param groesse Zeilen pro Blatt: 20, 50 oder 100
 * @param total   Einträge insgesamt
 */
// shortcut: schneidet eine geladene Liste, bei Tausenden Zeilen auf Page aus Spring Data umstellen
public record Blatt<T>(List<T> zeilen, int nr, int groesse, int total) {

    public static <T> Blatt<T> von(List<T> alle, int nr, int groesse) {
        int g = groesse == 50 || groesse == 100 ? groesse : 20;
        int n = Math.clamp(nr, 1, Math.max(1, Math.ceilDiv(alle.size(), g)));
        return new Blatt<>(alle.subList((n - 1) * g, Math.min(n * g, alle.size())), n, g, alle.size());
    }

    public int getLetztes() {
        return Math.max(1, Math.ceilDiv(total, groesse));
    }
}
