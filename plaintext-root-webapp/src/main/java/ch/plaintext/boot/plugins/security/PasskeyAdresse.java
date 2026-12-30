/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.adresse.AdressenService;
import ch.plaintext.framework.EigeneAdresse;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Karte 3388 (Teil 2): the one address passkeys of this instance are bound to. A passkey is created for a relying party
 * id (the host) and works only there, so the id has to be the same at every sign-in: it comes from the configuration
 * ({@code plaintext.login.passkey.adresse}, else {@code plaintext.app.ownhost}), else from what ROOT entered beside the
 * switch (Karte 3425), and never from the request. {@code plaintext.baseurl} is only proposed there: it counts once ROOT
 * has confirmed it. Under a tenant address (Karte 3280) the login page shows no passkey button ({@link #hier}).
 */
@Component
public class PasskeyAdresse {

    @Value("${plaintext.login.passkey.adresse:${plaintext.app.ownhost:}}")
    private String adresse = "";

    @Value("${plaintext.baseurl:}")
    private String baseurl = "";

    private final AdressenService adressen;
    private final ObjectProvider<ISettingsService> settings;

    public PasskeyAdresse(AdressenService adressen, ObjectProvider<ISettingsService> settings) {
        this.adressen = adressen;
        this.settings = settings;
    }

    /** {@code https://host[:port]} without a trailing slash, or {@code null} when nothing usable is there. */
    public String origin() {
        String fest = ausKonfiguration();
        return fest != null ? fest : eingetragen();
    }

    /** The host of {@link #origin()}, the relying party id; {@code null} when there is none. */
    public String rpId() {
        String origin = origin();
        return origin == null ? null : URI.create(origin).getHost();
    }

    public boolean konfiguriert() {
        return origin() != null;
    }

    /** The configuration of the instance says it; what ROOT entered does not count then. */
    public boolean fest() {
        return ausKonfiguration() != null;
    }

    /** What the field beside the switch starts with, empty when nothing is worth proposing. */
    public String vorschlag() {
        String eingetragen = eingetragen();
        String vorschlag = eingetragen != null ? eingetragen : EigeneAdresse.oeffentlich(baseurl);
        return vorschlag == null ? "" : vorschlag;
    }

    /**
     * Is the way offered for this request? Only with an address, and not under a tenant address (Karte 3280): there the
     * passkey would belong to another relying party. The host is never read from the request (Karte 1068), the lookup
     * is {@link AdressenService#ort}.
     */
    public boolean hier(HttpServletRequest request) {
        return konfiguriert() && request != null && adressen.ort(request).mandat() == null;
    }

    boolean offenUnter(HttpServletRequest request, String host) {
        return adressen.offenUnter(request, host);
    }

    private String ausKonfiguration() {
        String origin = EigeneAdresse.origin(adresse); // browsers know passkeys only with https, and on localhost
        return origin == null || !origin.startsWith("https://") && !"localhost".equals(URI.create(origin).getHost()) ? null : origin;
    }

    private String eingetragen() {
        ISettingsService service = settings.getIfAvailable();
        return service == null ? null : EigeneAdresse.oeffentlich(service.getString(SettingsKeys.LOGIN_PASSKEY_ADRESSE, SettingsKeys.MANDAT_GLOBAL));
    }
}
