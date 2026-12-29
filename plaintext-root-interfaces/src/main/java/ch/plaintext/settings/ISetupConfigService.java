/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings;

import ch.plaintext.modules.ModulApi;

/**
 * Reads the per-tenant login and security setup that ROOT maintains under <i>Root → Einstellungen</i>
 * (module {@code plaintext-admin-settings}): which login paths are on (OIDC auto-redirect, password,
 * magic link, self-registration, password reset, root user), whether sessions are tracked, whether
 * TOTP is enabled somewhere, and which system mail account sends auth mails. Callers outside the
 * settings module (login page, security filters) read through this contract instead of the entity.
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.STABIL)
public interface ISetupConfigService {

    boolean isOidcAutoRedirectEnabled(String mandat);

    Long getOidcAutoRedirectConfigId(String mandat);

    boolean isPasswordManagementEnabled(String mandat);

    boolean isRootUserEnabled(String mandat);

    boolean isSelfRegistrationEnabled(String mandat);

    boolean isPasswordResetLinkEnabled(String mandat);

    boolean isMagicLinkEnabled(String mandat);

    /**
     * Whether session information (table {@code USER_SESSION}) is recorded for this tenant
     * (Card 627). If no configuration exists, {@code true} applies: without a switch everything
     * was always recorded so far, and the existing behavior should not change silently.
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
