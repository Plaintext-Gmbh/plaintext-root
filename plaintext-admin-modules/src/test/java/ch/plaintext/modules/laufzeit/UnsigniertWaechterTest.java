/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.modules.laufzeit;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 1610: unsignierte Module nie mit Profil prod, auch wenn prod erst aus einer Konfig-Datei kommt. */
class UnsigniertWaechterTest {

    @Test
    void prodMitUnsigniertenModulenBrichtAb() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        assertThatThrownBy(() -> UnsigniertWaechter.pruefen("plaintext-z-a:1.0.0", env))
                .hasMessageContaining("Profil prod: Start abgebrochen");
    }

    @Test
    void ohneProdOderOhneUnsignierteModuleLaeuft() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        assertThatCode(() -> UnsigniertWaechter.pruefen(null, prod)).doesNotThrowAnyException();
        assertThatCode(() -> UnsigniertWaechter.pruefen("plaintext-z-a:1.0.0", new MockEnvironment())).doesNotThrowAnyException();
    }

    /** Karte 2613: auf prod nur SNAPSHOTs der ausdruecklich genannten Module. */
    @Test
    void snapshotAufProdNurAusDerListe() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        java.util.Map<String, String> liste = java.util.Map.of("PLAINTEXT_MODULE_SNAPSHOTS", "erlaubt:plaintext-modul-bookmarks");
        assertThatCode(() -> UnsigniertWaechter.snapshotsPruefen("plaintext-modul-bookmarks:1.2.0-SNAPSHOT", prod, liste))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> UnsigniertWaechter.snapshotsPruefen(
                "plaintext-modul-bookmarks:1.2.0-SNAPSHOT,plaintext-modul-wiki:3.1.0-SNAPSHOT", prod, liste))
                .hasMessageContaining("plaintext-modul-wiki").hasMessageContaining("Start abgebrochen");
        assertThatThrownBy(() -> UnsigniertWaechter.snapshotsPruefen("plaintext-modul-bookmarks:1.2.0-SNAPSHOT", prod,
                java.util.Map.of("PLAINTEXT_MODULE_SNAPSHOTS", "erlaubt"))).hasMessageContaining("Profil prod");
        assertThatCode(() -> UnsigniertWaechter.snapshotsPruefen(null, prod, java.util.Map.of())).doesNotThrowAnyException();
    }
}
