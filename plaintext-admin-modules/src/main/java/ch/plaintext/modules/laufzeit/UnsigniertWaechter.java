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
        pruefen(System.getProperty(ModulAuswahl.UNSIGNIERT_GELADEN), env);
        snapshotsPruefen(System.getProperty(ModulAuswahl.SNAPSHOT_GELADEN), env, System.getenv());
    }

    /**
     * Karte 2611/2613: jeder geladene SNAPSHOT muss mit den Profilen, die Spring jetzt kennt, noch erlaubt sein (prod nur
     * fuer die Module in {@code PLAINTEXT_MODULE_SNAPSHOTS=erlaubt:<liste>}); sonst Start abgebrochen.
     */
    static void snapshotsPruefen(String geladen, Environment env, java.util.Map<String, String> umgebung) {
        if (geladen == null || geladen.isBlank()) {
            return;
        }
        String profile = String.join(",", env.getActiveProfiles());
        for (String nv : geladen.split(",")) {
            String name = nv.substring(0, nv.indexOf(':') < 0 ? nv.length() : nv.indexOf(':'));
            String nein = ModulAuswahl.snapshotVerweigert(name, umgebung, profile);
            if (nein != null) {
                throw new IllegalStateException("SNAPSHOT " + nv + " nicht erlaubt (" + nein + "): Start abgebrochen");
            }
        }
        log.warn("!!! SNAPSHOT, UNSIGNIERT geladen: {} (Profile {}) - ohne Signatur und sha256 !!!", geladen, profile);
    }

    static void pruefen(String geladen, Environment env) {
        if (geladen == null) {
            return;
        }
        if (env.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("unsignierte Module (" + geladen + ") mit Profil prod: Start abgebrochen");
        }
        log.warn("!!! ENTWICKLUNGSMODUS: unsignierte Module geladen ({}) - nur lokal (./traeger), NIE auf PROD !!!", geladen);
    }
}
