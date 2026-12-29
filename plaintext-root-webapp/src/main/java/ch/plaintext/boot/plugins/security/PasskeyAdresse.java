/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.framework.EigeneAdresse;
import ch.plaintext.boot.plugins.adresse.AdressenService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Karte 3388 (Teil 2): the one address passkeys of this instance are bound to. A passkey is created for a relying party
 * id (the host) and works only there, so the id has to be the same at every sign-in: it comes from the configuration
 * ({@code plaintext.login.passkey.adresse}, else {@code plaintext.app.ownhost}) and not from the request. Under a tenant
 * address (Karte 3280) the login page shows no passkey button ({@link #hier}).
 */
@Component
public class PasskeyAdresse {

    @Value("${plaintext.login.passkey.adresse:${plaintext.app.ownhost:}}")
    private String adresse = "";

    private final AdressenService adressen;

    public PasskeyAdresse(AdressenService adressen) {
        this.adressen = adressen;
    }

    /** {@code https://host[:port]} without a trailing slash, or {@code null} when nothing usable is configured. */
    public String origin() {
        String a = EigeneAdresse.ohneEndSlash(adresse);
        return rpId(a) == null ? null : a;
    }

    /** The host of {@link #origin()}, the relying party id; {@code null} when not configured. */
    public String rpId() {
        return rpId(EigeneAdresse.ohneEndSlash(adresse));
    }

    public boolean konfiguriert() {
        return rpId() != null;
    }

    /**
     * Is the way offered for this request? Only with an address, and not under a tenant address (Karte 3280): there the
     * passkey would belong to another relying party. The host is never read from the request (Karte 1068), the lookup
     * is {@link AdressenService#ort}.
     */
    public boolean hier(HttpServletRequest request) {
        return konfiguriert() && request != null && adressen.ort(request).mandat() == null;
    }

    private static String rpId(String a) {
        if (a == null || a.isBlank() || !a.contains("://")) {
            return null;
        }
        try {
            String host = URI.create(a).getHost();
            return host == null || host.isBlank() ? null : host;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
