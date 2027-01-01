/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.boot.plugins.security.AnmeldeWegeImpl;
import ch.plaintext.boot.plugins.security.PasskeyAdresse;
import ch.plaintext.boot.plugins.security.PasskeyAnmeldung;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.web.LoginLink;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What {@code login.xhtml} shows. Karte 3388: first the ways as buttons ({@link #getWege()}), then the page of the chosen
 * one ({@link #getAnsicht()}): {@code ?weg=passwort} the form, {@code ?weg=oidc} the providers, e-mail under {@code /anmelden}.
 * Which ways exist says {@link AnmeldeWegeImpl}; the link parameters of Karte 2608 only hide.
 */
@Component("loginSetupBean")
@Slf4j
public class LoginSetupBean implements Serializable {

    static final String WAHL = "wahl";
    static final String PASSWORT = "passwort";
    static final String OIDC = "oidc";
    static final String EMAIL = "email";
    /** Karte 3388 (Teil 2): the button on top, and the view «welcome back» when the browser remembers this way. */
    static final String PASSKEY = "passkey";
    private static final String NUTZBAR = LoginSetupBean.class.getName() + ".nutzbar";

    @Autowired
    private transient SetupConfigService setupConfigService;

    @Autowired
    private transient AnmeldeWegeImpl wege;
    @Autowired
    private transient PasskeyAdresse passkeyAdresse;

    @Autowired(required = false)
    private transient OidcConfigService oidcConfigService;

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
     * bleiben wie konfiguriert; der Modus blendet nur aus.
     */
    @Value("${plaintext.login.modus:beide}")
    private String standardModus = LoginLink.MODUS_BEIDE;

    /** Karte 3156: {@code email-code} = one field for the address, then code or link; empty = the page as before. */
    @Value("${plaintext.login.art:}")
    private String art = "";

    /** Karte 3453: the card is the side for staff then, new accounts come from the own pages under {@code /anmelden}. */
    @Value("${plaintext.email-anmeldung.admin-link:false}")
    private boolean adminLink;

    /** For modules: one way to the sign-in, no separate «Konto anlegen». */
    public boolean isEmailCodeActive() {
        return "email-code".equals(art);
    }

    String param(String name) {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? a.getRequest().getParameter(name) : null;
    }

    private static HttpServletRequest request() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    /** Teil 2: the way is on, and the page is opened under the passkey address, not under a tenant address (Karte 3280). */
    public boolean isPasskeyActive() {
        return wege.offen(Weg.PASSKEY) && passkeyAdresse.hier(request());
    }

    /**
     * The cookie {@link PasskeyAnmeldung#COOKIE} says this browser signed in with a passkey last time. Never after
     * {@code ?error}, {@code ?logout} or an explicit {@code ?weg=}: a failed or ended sign-in must not start again.
     */
    boolean passkeyGemerkt() {
        HttpServletRequest r = request();
        if (r == null || r.getCookies() == null || param("error") != null || param("logout") != null || param("weg") != null) {
            return false;
        }
        for (Cookie c : r.getCookies()) {
            if (PasskeyAnmeldung.COOKIE.equals(c.getName()) && PasskeyAnmeldung.COOKIE_WERT.equals(c.getValue())) {
                return true;
            }
        }
        return false;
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

    /** Karte 3388: a link to a page of this login keeps modus, lang and theme of a login link (Karte 2608). */
    public String link(String basis) {
        StringBuilder sb = new StringBuilder(basis);
        for (String name : List.of("modus", "lang", "theme")) {
            String wert = switch (name) {
                case "modus" -> LoginLink.modus(param(name));
                case "lang" -> LoginLink.sprache(param(name));
                default -> LoginLink.theme(param(name));
            };
            if (wert != null) {
                sb.append(sb.indexOf("?") < 0 ? '?' : '&').append(name).append('=').append(wert);
            }
        }
        return sb.toString();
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

    /** Once per request: four small queries, and the page asks many times. */
    @SuppressWarnings("unchecked")
    private Set<Weg> nutzbar() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return wege.nutzbar();
        }
        Object cached = attrs.getAttribute(NUTZBAR, RequestAttributes.SCOPE_REQUEST);
        if (cached == null) {
            cached = wege.nutzbar();
            attrs.setAttribute(NUTZBAR, cached, RequestAttributes.SCOPE_REQUEST);
        }
        return (Set<Weg>) cached;
    }

    public boolean isPasswordManagementActive() {
        return nutzbar().contains(Weg.PASSWORT);
    }

    public boolean isEmailActive() {
        return nutzbar().contains(Weg.EMAIL);
    }

    public boolean isOidcActive() {
        return nutzbar().contains(Weg.OIDC);
    }

    /** The ways the page offers, in the order of the buttons; the modus of a login link hides (Karte 2608). */
    public List<String> getWege() {
        List<String> liste = new ArrayList<>();
        if (isLokalSichtbar() && isPasskeyActive()) {
            liste.add(PASSKEY);
        }
        if (isLokalSichtbar() && isEmailActive()) {
            liste.add(EMAIL);
        }
        if (isLokalSichtbar() && isPasswordManagementActive()) {
            liste.add(PASSWORT);
        }
        if (isOidcSichtbar() && isOidcActive()) {
            liste.add(OIDC);
        }
        return liste;
    }

    /**
     * {@code wahl} = the buttons, {@code passwort} = the form, {@code oidc} = the providers to choose from. A single way
     * opens at once, and after a wrong password the form stays, with its message.
     */
    public String getAnsicht() {
        List<String> offen = getWege();
        String weg = param("weg");
        boolean einziger = offen.size() == 1;
        if (offen.contains(PASSKEY) && passkeyGemerkt()) {
            return PASSKEY;
        }
        if (offen.contains(PASSWORT) && (PASSWORT.equals(weg) || einziger || "true".equals(param("error")))) {
            return PASSWORT;
        }
        if (offen.contains(OIDC) && getEinzigerAnbieter() == null && (OIDC.equals(weg) || einziger)) {
            return OIDC;
        }
        return WAHL;
    }

    /** The one active provider: its button leads there at once and carries its own label (null with none or several). */
    public OidcConfig getEinzigerAnbieter() {
        if (oidcConfigService == null) {
            return null;
        }
        List<OidcConfig> aktiv = oidcConfigService.getActiveConfigs();
        return aktiv.size() == 1 ? aktiv.get(0) : null;
    }

    public boolean isSelfRegistrationActive() {
        if (adminLink && isEmailCodeActive()) {
            return false;
        }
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

    /** The provider the login page redirects to: the one chosen in the setup, else the single one (card 2042). */
    public String getOidcAutoRedirectRegistrationId() {
        try {
            if (!isOidcActive()) {
                return null; // Karte 3388: switched off means no redirect either
            }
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
