/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.magiclink;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Karte 2622: festes Testkonto je Instanz fuer Rauchtests und Agenten im Browser.
 * Aus, solange nicht alle drei Werte gesetzt sind (Standard). Gesetzt wird es je Instanz in der
 * Umgebung ({@code PLAINTEXT_TESTKONTO_BENUTZER}, {@code _MANDAT}, {@code _SCHLUESSEL_SHA256}).
 */
@Component
@ConfigurationProperties(prefix = "plaintext.testkonto")
@Data
public class TestkontoProperties {

    /** Login-Adresse des Testkontos. */
    private String benutzer = "";

    /** Eigener Mandant nur fuer das Testkonto; darf keine anderen Benutzer haben. */
    private String mandat = "";

    /** SHA-256 (hex) des Schluessels, der einen Einmal-Link ausstellt. Der Schluessel selbst steht nur im Vault. */
    private String schluesselSha256 = "";

    /**
     * Karte 2651: Modulrollen, die das Testkonto zusaetzlich tragen darf ({@code PLAINTEXT_TESTKONTO_MODULROLLEN},
     * z. B. {@code bookmarks}). Nur Werte aus {@code plaintext.menu.module-roles}; admin, root, terminal und die
     * Rollen strenger Module werden abgelehnt.
     */
    private List<String> modulrollen = new ArrayList<>();

    /** Gueltigkeit eines Einmal-Links. */
    private Duration ttl = Duration.ofMinutes(5);

    public boolean isAktiv() {
        return !isLeer(benutzer) && !isLeer(mandat) && !isLeer(schluesselSha256);
    }

    private static boolean isLeer(String s) {
        return s == null || s.isBlank();
    }
}
