/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.apitoken.ApiTokenService;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import ch.plaintext.boot.plugins.security.magiclink.MagicLinkService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController;
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.boot.plugins.security.totp.TotpAuthenticationService;
import ch.plaintext.boot.plugins.security.totp.TotpService;
import ch.plaintext.settings.ISetupConfigService;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <h2>Why field injection stays here (java:S6813, card 1273)</h2>
 *
 * <p>This bean is <b>session-scoped and serializable</b> — the one case in which constructor
 * injection is the wrong answer. On a deserialization <b>no constructor runs</b>: a service
 * field set only through the
 * constructor stays {@code null} forever, and being {@code final} nothing can set it afterwards,
 * not even the context. A {@code NotSerializableException} would thereby turn into a permanent
 * {@code NullPointerException} (cards 915/1246). Field injection ({@code @Autowired}, not
 * {@code final}) lets the context refill the field after a deserialization — that is the house
 * rule, and {@code PlaintextSessionBeanSerialisierbarTest} enforces it as a build-breaking
 * guard.</p>
 *
 * <p>{@code java:S6813} demands the exact opposite at these fields, so both cannot hold at once.
 * The guard wins: it protects against a defect that is silent and permanent, the rule protects a
 * style. The suppression sits on the class because every injected service of such a bean falls
 * under the house rule — card 1273 carries the measurement and the decision.</p>
 */
@Component
@Data
@Scope("session")
@SuppressWarnings("java:S6813") // begruendet im Klassenkommentar oben (Karte 1273) — nicht umbauen
public class MyUserInfoBackingBean implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Client-Id des {@code p:messages} im Passwort-Bereich von {@code myuser.xhtml}. */
    private static final String PASSWORT_MELDUNGEN = "passwordMessages";

    // Feldinjektion, nicht Konstruktorinjektion (Karte 1269). Diese Bohne ist session-scoped und
    // serialisierbar: bei einer Deserialisierung laeuft KEIN Konstruktor. Als `final` gesetzte
    // Dienste blieben danach dauerhaft null, und final liesse sich auch nachtraeglich nicht mehr
    // setzen — aus einer NotSerializableException wuerde eine dauerhafte NullPointerException
    // (Karten 915/1246). Ueber @Autowired fuellt der Kontext die Felder nach dem Aufwachen wieder.
    // Das ist die Hausregel; java:S6813 gilt hier bewusst nicht.
    @Autowired
    private transient MyUserRepository userRepository;
    @Autowired
    private transient PlaintextSecurity plaintextSecurity;
    @Autowired
    private transient ISetupConfigService setupConfigService;
    @Autowired
    private transient TotpService totpService;
    @Autowired
    private transient TotpAuthenticationService totpAuthenticationService;
    @Autowired
    private transient PlaintextSecurityProperties securityProperties;
    @Autowired
    private transient MagicLinkService magicLinkService;
    @Autowired
    private transient AnmeldedatenWiderruf anmeldedatenWiderruf;
    @Autowired
    private transient ApiTokenService apiTokenService;

    /**
     * SECURITY (card 314, item 7): the central {@link PasswordEncoder} bean instead of a local
     * {@code new BCryptPasswordEncoder()}. The local call would have kept the Spring default cost
     * factor 10, while the bean in {@code PlaintextSecurityConfig} stands at 12 — the
     * cost factors would therefore have drifted apart depending on the code path.
     */
    @Autowired
    private transient PasswordEncoder passwordEncoder;

    // Advanced mode flag (activated via Ctrl+Shift+D)
    private boolean advancedMode = false;

    // Password change fields
    private String currentPassword;
    private String newPassword;
    private String confirmPassword;

    /** Karte 3059: active API tokens to review after a password change; empty = nothing to ask. */
    private List<TokenZeile> tokensZurPruefung = new ArrayList<>();

    /** One API token of the account, in any of its tenants. */
    public record TokenZeile(Long id, String name, String mandat, LocalDateTime zuletzt, LocalDateTime gueltigBis)
            implements Serializable { }

    // === TOTP / 2FA self-service state ===
    /** Secret held during the setup (not activated yet). */
    private String totpSetupSecret;
    /** Data URI of the QR code for the setup. */
    private String totpQrCodeDataUri;
    /** Confirmation code entered by the user. */
    private String totpConfirmationCode;
    /** Password for confirmation when deactivating. */
    private String totpDisablePassword;
    /** Plaintext recovery codes shown once (only directly after activation). */
    private List<String> generatedRecoveryCodes = new ArrayList<>();

    public String getUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() != null) {
            if (auth.getPrincipal() instanceof org.springframework.security.core.userdetails.User user) {
                return user.getUsername();
            }
            return auth.getName();
        }
        return "N/A";
    }

    public List<String> getRoles() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getAuthorities() != null) {
            return auth.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .filter(a -> a.startsWith("ROLE_"))
                    .collect(Collectors.toList());
        }
        return new ArrayList<>();
    }

    public List<String> getProperties() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getAuthorities() != null) {
            return auth.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .filter(a -> a.startsWith("PROPERTY_"))
                    .collect(Collectors.toList());
        }
        return new ArrayList<>();
    }

    public String getMandat() {
        return getProperties().stream()
                .filter(p -> p.startsWith("PROPERTY_MANDAT_"))
                .map(p -> p.substring("PROPERTY_MANDAT_".length()))
                .findFirst()
                .orElse("N/A");
    }

    public String getStartpage() {
        return getProperties().stream()
                .filter(p -> p.startsWith("PROPERTY_STARTPAGE_"))
                .map(p -> p.substring("PROPERTY_STARTPAGE_".length()))
                .findFirst()
                .orElse("N/A");
    }

    /**
     * Returns the user's startpage with fallback to index.html.
     * If startpage is null, empty, or "N/A", returns "index.html".
     * Otherwise returns the configured startpage with faces-redirect.
     */
    public String getStartpageOrDefault() {
        String startpage = getStartpage();

        if (startpage == null || startpage.trim().isEmpty() || "N/A".equalsIgnoreCase(startpage)) {
            return "/index.html?faces-redirect=true";
        }

        // Ensure .xhtml or .html extension
        if (!startpage.endsWith(".xhtml") && !startpage.endsWith(".html")) {
            startpage = startpage + ".xhtml";
        }

        // Add leading slash if not present
        if (!startpage.startsWith("/")) {
            startpage = "/" + startpage;
        }

        return startpage + "?faces-redirect=true";
    }

    public String getMyUserId() {
        return getProperties().stream()
                .filter(p -> p.startsWith("PROPERTY_MYUSERID_"))
                .map(p -> p.substring("PROPERTY_MYUSERID_".length()))
                .findFirst()
                .orElse("N/A");
    }

    public boolean isAuthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated();
    }

    public boolean isAccountNonExpired() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof org.springframework.security.core.userdetails.User u) {
            return u.isAccountNonExpired();
        }
        return false;
    }

    public boolean isAccountNonLocked() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof org.springframework.security.core.userdetails.User u) {
            return u.isAccountNonLocked();
        }
        return false;
    }

    public boolean isCredentialsNonExpired() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof org.springframework.security.core.userdetails.User u) {
            return u.isCredentialsNonExpired();
        }
        return false;
    }

    public boolean isEnabled() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof org.springframework.security.core.userdetails.User u) {
            return u.isEnabled();
        }
        return false;
    }

    /**
     * Checks if password management is enabled for the current user's mandat.
     */
    public boolean isPasswordManagementEnabled() {
        return setupConfigService == null || setupConfigService.isPasswordManagementEnabled(getMandat());
    }

    /**
     * Generates a magic link and sends it to the e-mail address of the logged-in user.
     */
    public void sendMagicLinkToSelf() {
        FacesContext context = FacesContext.getCurrentInstance();
        String username = getUsername();
        HttpServletRequest request = (HttpServletRequest) context.getExternalContext().getRequest();
        boolean sent = magicLinkService.generateAndSend(username, request);
        if (sent) {
            FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Anmelde-Link (Magic-Link) an deine E-Mail-Adresse gesendet.");
        } else {
            FacesMessages.warn("Warnung", "Magic-Link konnte nicht gesendet werden (Feature deaktiviert oder kein System-Mailkonto konfiguriert).");
        }
    }

    /**
     * Navigates to the user's configured startpage or falls back to index.html.
     * This method is used by JSF navigation from the access-denied page.
     */
    public String navigateToStartpage() {
        if (plaintextSecurity != null) {
            return plaintextSecurity.getStartpageOrDefault();
        }
        return "/index.html?faces-redirect=true";
    }

    /**
     * Toggles the advanced mode (activated via Ctrl+Shift+D).
     * Shows additional fields like Account Status, Weitere Eigenschaften, and Rolle zuweisen.
     */
    public void toggleAdvancedMode() {
        this.advancedMode = !this.advancedMode;

        // Pass the new state to JavaScript via callback parameter
        org.primefaces.PrimeFaces.current().ajax().addCallbackParam("advancedModeEnabled", this.advancedMode);
    }

    /**
     * Karte 3156: signed in with the code or link of an e-mail. An account created that way has no password its owner
     * knows, and whoever forgot it comes the same way: the mailbox is proven, as with the password-reset link.
     * Only for that very account: not after another sign-in in the same session, never while impersonating.
     */
    public boolean isPerEmailAngemeldet() {
        Object bewiesen = FacesContext.getCurrentInstance().getExternalContext().getSessionMap().get(EmailAnmeldungController.PER_EMAIL);
        return bewiesen != null && bewiesen.equals(getUsername()) && !plaintextSecurity.isImpersonating();
    }

    /**
     * Changes the password for the current user.
     */
    public void changePassword() {
        FacesContext context = FacesContext.getCurrentInstance();

        // Validate input
        boolean perEmail = isPerEmailAngemeldet();
        if (!perEmail && (currentPassword == null || currentPassword.trim().isEmpty())) {
            FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Bitte geben Sie Ihr aktuelles Passwort ein.");
            return;
        }

        if (newPassword == null || newPassword.trim().isEmpty()) {
            FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Bitte geben Sie ein neues Passwort ein.");
            return;
        }

        if (confirmPassword == null || confirmPassword.trim().isEmpty()) {
            FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Bitte bestätigen Sie das neue Passwort.");
            return;
        }

        if (!newPassword.equals(confirmPassword)) {
            FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Die neuen Passwörter stimmen nicht überein.");
            return;
        }

        // Get current user
        String username = getUsername();
        if (username == null || "N/A".equals(username)) {
            FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Benutzer konnte nicht ermittelt werden.");
            return;
        }

        MyUserEntity user = userRepository.findByUsername(username);
        if (user == null) {
            FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Benutzer nicht gefunden.");
            return;
        }

        // Verify current password
        if (!perEmail && !passwordEncoder.matches(currentPassword, user.getPassword())) {
            FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Das aktuelle Passwort ist nicht korrekt.");
            return;
        }

        // Update password
        user.setPassword(passwordEncoder.encode(newPassword));
        // Card 306: a possibly forced change (root initial password) is hereby done.
        user.setMustChangePassword(false);
        userRepository.save(user);
        // Card 1495 (S-5): whoever knew the old password must not stay logged in elsewhere.
        anmeldedatenWiderruf.passwortGeaendert(user.getId(), username);
        ladeTokensZurPruefung(user.getId());

        // Clear fields
        currentPassword = null;
        newPassword = null;
        confirmPassword = null;

        FacesMessages.feld(PASSWORT_MELDUNGEN, FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Passwort wurde erfolgreich geändert.");
    }

    private void ladeTokensZurPruefung(Long userId) {
        // The event above has already ended the connections a module manages, so their tokens no longer show up here.
        tokensZurPruefung = new ArrayList<>(apiTokenService.getAktiveTokensAllerMandate(userId).stream()
                .map(t -> new TokenZeile(t.getId(), t.getTokenName(), t.getMandat(), t.getLastUsedAt(), t.getExpiresAt()))
                .toList());
    }

    /** Revokes one of the listed tokens; an id that is not in the list does nothing. */
    public void widerrufeToken(Long tokenId) {
        MyUserEntity user = currentUserOrNull();
        if (user == null) {
            return;
        }
        tokensZurPruefung.stream().filter(t -> t.id().equals(tokenId)).findFirst()
                .ifPresent(t -> apiTokenService.invalidateToken(t.id(), user.getId(), t.mandat()));
        ladeTokensZurPruefung(user.getId());
    }

    /** {@link #widerrufeToken} for the token whose id the clicked row sent along (Karte 3173). */
    public void widerrufeTokenBySchluessel() {
        tokensZurPruefung.stream().filter(t -> ZeilenSchluessel.ist(t.id())).findFirst()
                .ifPresentOrElse(t -> widerrufeToken(t.id()), ZeilenSchluessel::fehltMeldung);
    }

    /** "Keep the remaining tokens": closes the question. */
    public void behalteTokens() {
        tokensZurPruefung = new ArrayList<>();
    }

    // ===================================================================================
    // TOTP / two-factor authentication (self-service)
    // Only visible/active if plaintext.security.totp.enabled=true AND the user is not
    // passwordless (OIDC only).
    // ===================================================================================

    /** Whether the 2FA section should be displayed at all (feature on + local user). */
    public boolean isTotpFeatureAvailable() {
        if (securityProperties == null || !securityProperties.getTotp().isEnabled()) {
            return false;
        }
        MyUserEntity user = currentUserOrNull();
        return user != null && !user.isPasswordless();
    }

    /** Whether the current user has 2FA activated. */
    public boolean isTotpEnabled() {
        MyUserEntity user = currentUserOrNull();
        return user != null && user.isTotpEnabled();
    }

    /**
     * Starts the setup: generates a fresh secret + QR code. Does NOT activate 2FA
     * yet (only after the code has been confirmed), so that nobody locks themselves out by accident.
     */
    public void beginTotpSetup() {
        FacesContext context = FacesContext.getCurrentInstance();
        if (!isTotpFeatureAvailable()) {
            addTotpMessage(context, FacesMessage.SEVERITY_WARN, "Zwei-Faktor-Authentifizierung ist nicht verfügbar.");
            return;
        }
        String username = getUsername();
        this.totpSetupSecret = totpService.generateSecret();
        this.totpQrCodeDataUri = totpService.generateQrCodeDataUri(totpSetupSecret, username);
        this.totpConfirmationCode = null;
        this.generatedRecoveryCodes = new ArrayList<>();
    }

    /** Aborts a running setup (discard the secret). */
    public void cancelTotpSetup() {
        this.totpSetupSecret = null;
        this.totpQrCodeDataUri = null;
        this.totpConfirmationCode = null;
    }

    /**
     * Completes the setup: checks the confirmation code against the held secret,
     * activates 2FA and shows the recovery codes ONCE.
     */
    public void confirmTotpSetup() {
        FacesContext context = FacesContext.getCurrentInstance();
        if (!isTotpFeatureAvailable() || totpSetupSecret == null) {
            addTotpMessage(context, FacesMessage.SEVERITY_ERROR, "Es läuft keine Einrichtung. Bitte erneut starten.");
            return;
        }
        List<String> codes = totpAuthenticationService.confirmAndEnable(getUsername(), totpSetupSecret, totpConfirmationCode);
        if (codes == null) {
            addTotpMessage(context, FacesMessage.SEVERITY_ERROR, "Der Code ist nicht korrekt. Bitte erneut versuchen.");
            return;
        }
        // Card 1495 (S-5): logins made with the password alone (remember-me, other sessions) end here,
        // otherwise they would keep the account open without the second factor.
        anmeldedatenWiderruf.widerrufe(getUsername());
        // Setup completed successfully.
        this.generatedRecoveryCodes = codes;
        this.totpSetupSecret = null;
        this.totpQrCodeDataUri = null;
        this.totpConfirmationCode = null;
        addTotpMessage(context, FacesMessage.SEVERITY_INFO,
                "Zwei-Faktor-Authentifizierung aktiviert. Bitte speichern Sie Ihre Recovery-Codes jetzt.");
    }

    /**
     * Deactivates 2FA after password confirmation. The password prevents an already
     * logged-in attacker (a foreign open session) from silently switching off the second factor.
     */
    public void disableTotp() {
        FacesContext context = FacesContext.getCurrentInstance();
        if (!isTotpFeatureAvailable() || !isTotpEnabled()) {
            addTotpMessage(context, FacesMessage.SEVERITY_WARN, "Zwei-Faktor-Authentifizierung ist nicht aktiv.");
            return;
        }
        MyUserEntity user = currentUserOrNull();
        if (user == null || totpDisablePassword == null
                || !passwordEncoder.matches(totpDisablePassword, user.getPassword())) {
            addTotpMessage(context, FacesMessage.SEVERITY_ERROR, "Das Passwort ist nicht korrekt.");
            return;
        }
        totpAuthenticationService.disable(getUsername());
        this.totpDisablePassword = null;
        this.generatedRecoveryCodes = new ArrayList<>();
        addTotpMessage(context, FacesMessage.SEVERITY_INFO, "Zwei-Faktor-Authentifizierung wurde deaktiviert.");
    }

    private MyUserEntity currentUserOrNull() {
        if (userRepository == null) {
            return null;
        }
        String username = getUsername();
        if (username == null || "N/A".equals(username)) {
            return null;
        }
        return userRepository.findByUsername(username);
    }

    private void addTotpMessage(FacesContext context, FacesMessage.Severity severity, String detail) {
        if (context != null) {
            FacesMessages.feld("totpMessages", severity, "2FA", detail);
        }
    }
}
