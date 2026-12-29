/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

@Entity
@Table(name = "SETUP_CONFIG")
@Data
@EntityListeners(AuditingEntityListener.class)
public class SetupConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String mandat;

    @Column(name = "OIDC_AUTO_REDIRECT_ENABLED", nullable = false)
    private boolean oidcAutoRedirectEnabled = false;

    @Column(name = "OIDC_AUTO_REDIRECT_CONFIG_ID")
    private Long oidcAutoRedirectConfigId;

    @Column(name = "PASSWORD_MANAGEMENT_ENABLED", nullable = false)
    private boolean passwordManagementEnabled = true;

    // SECURITY (card 306): the default for NEWLY created configurations (fresh installations) is
    // OFF — no automatic root bootstrap user any more. Existing installations already have a
    // persisted SETUP_CONFIG row with their stored value and stay unaffected by this.
    @Column(name = "ROOT_USER_ENABLED", nullable = false)
    private boolean rootUserEnabled = false;

    // Karte 3388 (29.12.2026): the former block «Zugang» of the tenant page counts for the whole application; ROOT writes the
    // same value into every row (SetupConfigService.speichereAppweit), the readers take one row with the switch on.
    @Column(name = "SELF_REGISTRATION_ENABLED", nullable = false)
    private boolean selfRegistrationEnabled = false;

    @Column(name = "PASSWORD_RESET_LINK_ENABLED", nullable = false)
    private boolean passwordResetLinkEnabled = false;

    /** No longer read on its own (Karte 3388): the way «E-Mail-Adresse» below replaces it. Kept for old rows, see there. */
    @Column(name = "MAGIC_LINK_ENABLED", nullable = false)
    private boolean magicLinkEnabled = false;

    @Column(name = "TOTP_ENABLED", nullable = false)
    private boolean totpEnabled = false;

    /**
     * Karte 3388: the way «Per E-Mail-Adresse anmelden» of the login page; on in one row = on. {@code null} only in rows
     * from before the switch existed: there the magic-link switch of the tenant counts, until ROOT saves the switch once.
     * The one switch for the mail: on, every open account of every tenant gets code and link.
     */
    @Column(name = "EMAIL_LOGIN_ENABLED")
    private Boolean emailLoginEnabled = Boolean.FALSE;

    /** Karte 3388: the way «OpenID Connect» of the login page; off in one row = off. */
    @Column(name = "OIDC_LOGIN_ENABLED", nullable = false)
    private boolean oidcLoginEnabled = true;

    /** Karte 3388 (Teil 2): the passkey way, off after the update; it never counts as a usable way (AnmeldeWege). */
    @Column(name = "PASSKEY_LOGIN_ENABLED", nullable = false)
    private boolean passkeyLoginEnabled = false;

    // Card 627: recording of the session information (USER_SESSION). Default ON — today recording
    // happens without a switch, and the existing behaviour must not change silently because of
    // this rework. Karte 3388: for the whole application, off as soon as one row says so.
    @Column(name = "SESSION_TRACKING_ENABLED", nullable = false)
    private boolean sessionTrackingEnabled = true;

    /** GLOBAL mailbox account (id) for system/auth mails (password reset/login link/registration); null = not configured. */
    @Column(name = "SYSTEM_MAIL_ACCOUNT_ID")
    private Long systemMailAccountId;

    @CreatedBy
    @Column(name = "CREATED_BY")
    private String createdBy;

    @CreatedDate
    @Column(name = "CREATED_DATE")
    private LocalDateTime createdDate;

    @LastModifiedBy
    @Column(name = "LAST_MODIFIED_BY")
    private String lastModifiedBy;

    @LastModifiedDate
    @Column(name = "LAST_MODIFIED_DATE")
    private LocalDateTime lastModifiedDate;
}
