/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.modules.laufzeit;

import ch.plaintext.lader.ModulAuswahl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Karte 1610: zweite Sperre des Entwicklungsmodus. Der Lader sieht vor dem Start nur Umgebung und
 * System-Property; ein Profil {@code prod} aus einer Konfig-Datei kennt erst Spring. Hat der Lader unsignierte
 * Module geladen ({@link ModulAuswahl#UNSIGNIERT_GELADEN}) und ist {@code prod} aktiv: Start abgebrochen.
 */
@Slf4j
@Component
public class UnsigniertWaechter {

    public UnsigniertWaechter(Environment env) {
        pruefen(System.getProperty(ModulAuswahl.UNSIGNIERT_GELADEN), env, System.getenv());
    }

    static void pruefen(String geladen, Environment env) {
        pruefen(geladen, env, java.util.Map.of());
    }

    /** Karte 2613: mit Profil prod duerfen nur SNAPSHOTs der Module aus PLAINTEXT_MODULE_SNAPSHOTS_PROD geladen sein. */
    static void pruefen(String geladen, Environment env, java.util.Map<String, String> umgebung) {
        if (geladen == null) {
            return;
        }
        if (env.acceptsProfiles(Profiles.of("prod"))) {
            java.util.List<String> verboten = java.util.Arrays.stream(geladen.split(",")).filter(nv -> {
                int i = nv.lastIndexOf(':');
                return !(i > 0 && ModulAuswahl.istSnapshot(nv.substring(i + 1))
                        && ModulAuswahl.snapshotAufProd(umgebung, nv.substring(0, i)));
            }).toList();
            if (!verboten.isEmpty()) {
                throw new IllegalStateException("unsignierte Module (" + String.join(",", verboten) + ") mit Profil prod: Start abgebrochen");
            }
            log.warn("!!! SNAPSHOT AUF PROD: {} per {} ausdruecklich zugelassen (Karte 2613) !!!", geladen,
                    ModulAuswahl.SNAPSHOTS_PROD_ENV);
            return;
        }
        log.warn("!!! ENTWICKLUNGSMODUS: unsignierte Module geladen ({}) - nur lokal (./traeger), NIE auf PROD !!!", geladen);
    }
}
