/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.web.LoginLink;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.Serializable;
import java.util.List;
import java.util.Optional;

@Component("loginSetupBean")
@Slf4j
public class LoginSetupBean implements Serializable {

    @Autowired
    private transient SetupConfigService setupConfigService;

    @Autowired(required = false)
    private transient OidcConfigService oidcConfigService;

    /** Card 2042: false hides the built-in username/password form (default true = status quo). */
    @Value("${plaintext.login.form:true}")
    private boolean formular = true;

    /**
     * Card 2042: with the form hidden and exactly ONE active OIDC provider, the login page goes straight to
     * it (default false = status quo). Two or more providers: no redirect. The page never redirects after
     * ?error or ?logout (login.xhtml), so a failed or ended sign-in does not loop.
     */
    @Value("${plaintext.login.auto-redirect-single-idp:false}")
    private boolean autoRedirectEinzigerIdp;

    /**
     * Karte 2478: optionaler Hinweis auf der Login-Seite, z. B. die öffentlichen Zugänge einer Demo
     * ("Demo-Zugang: demo/demo, Root: root/root"). Leer (Vorgabe) = der Hinweis erscheint nirgends;
     * nur Instanzen setzen ihn bewusst (öffentliche, reset-fähige Demos). Der Text steht absichtlich
     * AUSSERHALB der i18n-Übersetzungen — er ist instanzspezifisch, nicht sprachabhängig.
     */
    @Value("${plaintext.login.demo-hinweis:}")
    private String demoHinweis;

    /**
     * Karte 2608: was die Login-Seite ohne {@code ?modus=} zeigt: oidc | lokal | beide. Die Wege selbst
     * (Formular, Magic Link, OIDC-Konfigurationen) bleiben wie bisher konfiguriert; der Modus blendet nur aus.
     */
    @Value("${plaintext.login.modus:beide}")
    private String standardModus = LoginLink.MODUS_BEIDE;

    /** Karte 3156: {@code email-code} = one field for the address, then code or link; empty = the page as before. */
    @Value("${plaintext.login.art:}")
    private String art = "";

    /** For modules: one way to the sign-in, no separate «Konto anlegen». */
    public boolean isEmailCodeActive() {
        return "email-code".equals(art);
    }

    String param(String name) {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? a.getRequest().getParameter(name) : null;
    }

    /** Karte 2608: Modus aus dem Link, sonst {@code oidc}, wenn der Link einen Anbieter nennt, sonst der Standard der Instanz. */
    public String getModus() {
        String ausLink = LoginLink.modus(param("modus"));
        if (ausLink != null) {
            return ausLink;
        }
        if (LoginLink.idp(param("idp")) != null) {
            return LoginLink.MODUS_OIDC;
        }
        String standard = LoginLink.modus(standardModus);
        return standard != null ? standard : LoginLink.MODUS_BEIDE;
    }

    public boolean isLokalSichtbar() {
        return !LoginLink.MODUS_OIDC.equals(getModus());
    }

    public boolean isOidcSichtbar() {
        return !LoginLink.MODUS_LOKAL.equals(getModus());
    }

    /** Karte 2608: Parameter, die an /oauth2/authorization/{id} weitergehen (idp, theme, lang), z. B. "?idp=google". */
    public String getOidcWeiter() {
        return LoginLink.weiter(this::param);
    }

    public String getDemoHinweis() {
        return demoHinweis == null ? "" : demoHinweis.trim();
    }

    public boolean isDemoHinweisActive() {
        return !getDemoHinweis().isEmpty();
    }

    public boolean isOidcAutoRedirectActive() {
        return getOidcAutoRedirectRegistrationId() != null;
    }

    public boolean isPasswordManagementActive() {
        if (!formular) {
            return false;
        }
        try {
            return !setupConfigService.isPasswordManagementDisabledAnywhere();
        } catch (Exception e) {
            log.debug("Error checking password management: {}", e.getMessage());
            return true;
        }
    }

    public boolean isSelfRegistrationActive() {
        try {
            return setupConfigService.isSelfRegistrationEnabledAnywhere();
        } catch (Exception e) {
            log.debug("Error checking self-registration: {}", e.getMessage());
            return false;
        }
    }

    public boolean isPasswordResetLinkActive() {
        try {
            return setupConfigService.isPasswordResetLinkEnabledAnywhere();
        } catch (Exception e) {
            log.debug("Error checking password-reset link: {}", e.getMessage());
            return false;
        }
    }

    public boolean isMagicLinkActive() {
        try {
            return setupConfigService.isMagicLinkEnabledAnywhere();
        } catch (Exception e) {
            log.debug("Error checking magic-link: {}", e.getMessage());
            return false;
        }
    }

    /** The provider the login page redirects to: the one chosen in the setup, else the single one (card 2042). */
    public String getOidcAutoRedirectRegistrationId() {
        try {
            String modus = getModus();
            boolean ausLink = LoginLink.modus(param("modus")) != null || LoginLink.idp(param("idp")) != null;
            if (ausLink && !LoginLink.MODUS_OIDC.equals(modus)) {
                return null; // Karte 2608: ?modus=lokal|beide zeigt die Seite, statt weiterzuleiten
            }
            String gewaehlt = gewaehlterIdp();
            if (gewaehlt == null && LoginLink.MODUS_OIDC.equals(modus) && oidcConfigService != null) {
                List<OidcConfig> aktiv = oidcConfigService.getActiveConfigs();
                return aktiv.size() == 1 ? aktiv.get(0).getRegistrationId() : null;
            }
            return gewaehlt != null ? gewaehlt : einzigerIdp();
        } catch (Exception e) {
            log.debug("Error getting OIDC redirect registration ID: {}", e.getMessage());
            return null;
        }
    }

    private String gewaehlterIdp() {
        Optional<SetupConfig> config = setupConfigService.findFirstWithOidcAutoRedirect();
        if (config.isEmpty()) {
            return null;
        }
        Long configId = config.get().getOidcAutoRedirectConfigId();
        if (configId == null || oidcConfigService == null) {
            return null;
        }
        return oidcConfigService.findAll().stream()
                .filter(c -> c.getId().equals(configId) && c.isEnabled())
                .map(OidcConfig::getRegistrationId)
                .findFirst()
                .orElse(null);
    }

    private String einzigerIdp() {
        if (!autoRedirectEinzigerIdp || oidcConfigService == null || isPasswordManagementActive()) {
            return null;
        }
        List<OidcConfig> aktiv = oidcConfigService.getActiveConfigs();
        return aktiv.size() == 1 ? aktiv.get(0).getRegistrationId() : null;
    }
}
