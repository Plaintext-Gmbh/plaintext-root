/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings;

import ch.plaintext.modules.ModulApi;

/**
 * Reads the login and security setup that ROOT maintains under <i>Root → Einstellungen</i>
 * (module {@code plaintext-admin-settings}): which login paths are on (OIDC auto-redirect, password,
 * e-mail address, self-registration, password reset, root user), whether sessions are tracked, whether
 * TOTP is enabled somewhere, and which system mail account sends auth mails. Callers outside the
 * settings module (login page, security filters) read through this contract instead of the entity.
 *
 * <p>Karte 3388 (29.12.2026): self-registration, password-reset link, the e-mail way and session tracking count for the
 * whole application. The {@code mandat} argument of those methods stays for the callers and is ignored.</p>
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.STABIL)
public interface ISetupConfigService {

    boolean isOidcAutoRedirectEnabled(String mandat);

    Long getOidcAutoRedirectConfigId(String mandat);

    /** Whole application (Karte 3425): the password way is open. Off = nobody signs in with one, sets or resets one. */
    boolean isPasswordManagementEnabled(String mandat);

    boolean isRootUserEnabled(String mandat);

    /** Whole application (Karte 3388): anybody may create an account, on the login page or with the first e-mail sign-in. Never while both ways are off. */
    boolean isSelfRegistrationEnabled(String mandat);

    /** Whole application (Karte 3388): «Passwort vergessen» sends a one-time link. Never while the password way is off. */
    boolean isPasswordResetLinkEnabled(String mandat);

    /**
     * The way «E-Mail-Adresse» of the login page (Karte 3388), the same as {@link #isEmailLoginEnabledAnywhere()}: on,
     * every open account gets code and link by mail, whatever its tenant. Name kept for the callers.
     */
    boolean isMagicLinkEnabled(String mandat);

    /**
     * Whether session information (table {@code USER_SESSION}) is recorded (Card 627), for the whole application
     * (Karte 3388): off as soon as one row says so. If no configuration exists, {@code true} applies: without a switch
     * everything was always recorded so far, and the existing behavior should not change silently.
     */
    boolean isSessionTrackingEnabled(String mandat);

    /**
     * Whether the TOTP/2FA feature has been enabled system-wide (in at least one tenant
     * configuration) through the page Root → Einstellungen. Complements the static property
     * {@code plaintext.security.totp.enabled}.
     */
    boolean isTotpEnabledAnywhere();

    /** Karte 3388: the way «Per E-Mail-Adresse anmelden» is on in at least one tenant. */
    boolean isEmailLoginEnabledAnywhere();

    /** Karte 3388: the way «OpenID Connect» is off in at least one tenant; off wins. */
    boolean isOidcLoginDisabledAnywhere();

    /**
     * The system-wide configured GLOBAL system mail account for auth mails (password reset / login
     * link / registration), or {@code null} if none is selected. GLOBAL accounts are system-wide
     * (ROOT only) – hence without a tenant.
     */
    Long getSystemMailAccountId();
}
