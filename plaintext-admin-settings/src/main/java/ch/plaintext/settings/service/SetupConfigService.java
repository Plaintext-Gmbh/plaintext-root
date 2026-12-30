/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.service;

import ch.plaintext.modules.ModulApiUmsetzung;

import ch.plaintext.settings.ISetupConfigService;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.repository.SetupConfigRepository;
import jakarta.inject.Named;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@Named("setupConfigService")
@Slf4j
@RequiredArgsConstructor
@ModulApiUmsetzung(beschreibung = "Reads the login and security settings that ROOT maintains under \"Root → Einstellungen\".",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.KEINE,
        hinweise = {"Without any entry: password management and session tracking on; OIDC redirect, root user, self-registration, reset link and e-mail sign-in off",
                "Karte 3388: password way, self-registration, password-reset link, e-mail sign-in (isMagicLinkEnabled) and session tracking answer for the whole application, the tenant argument is ignored"},
        beispiele = {})
public class SetupConfigService implements ISetupConfigService {

    private final SetupConfigRepository repository;

    /** Card 2042: {@code false} switches the password off for this instance, below the setting. */
    @Value("${plaintext.login.form:true}")
    private boolean formular = true;

    /** Karte 3156: on such an instance the e-mail way is always on. */
    @Value("#{'${plaintext.login.art:}' == 'email-code'}")
    private boolean emailCode;

    @Override
    public boolean isOidcAutoRedirectEnabled(String mandat) {
        return repository.findByMandat(mandat)
                .map(SetupConfig::isOidcAutoRedirectEnabled)
                .orElse(false);
    }

    @Override
    public Long getOidcAutoRedirectConfigId(String mandat) {
        return repository.findByMandat(mandat)
                .map(SetupConfig::getOidcAutoRedirectConfigId)
                .orElse(null);
    }

    /** Karte 3425: the way «Benutzername und Passwort», whole application, {@code mandat} is ignored; off = no password anywhere. */
    @Override
    public boolean isPasswordManagementEnabled(String mandat) {
        return formular && !isPasswordManagementDisabledAnywhere();
    }

    @Override
    public boolean isRootUserEnabled(String mandat) {
        // SECURITY (card 306): if a configuration is missing (fresh installation), the
        // root bootstrap user is OFF. Existing installations have a persisted row and
        // return its stored value -> their access stays untouched.
        return repository.findByMandat(mandat)
                .map(SetupConfig::isRootUserEnabled)
                .orElse(false);
    }

    // Karte 3388 (Entscheid Daniel 29.12.2026): the block «Zugang» moved from the tenant page to Root → Einstellungen and
    // counts for the whole application. The signatures keep their tenant argument for the modules; the answer is the same for
    // every tenant. A switch that was off by default is on as soon as one row says so (a tenant that switched it on did so
    // on purpose); recording, on by default, is off as soon as one row says so. So no instance gets a way that was closed.

    /** For the whole application, {@code mandat} is ignored (Karte 3388). */
    @Override
    public boolean isSelfRegistrationEnabled(String mandat) {
        return isSelfRegistrationEnabledAnywhere();
    }

    /** For the whole application, {@code mandat} is ignored (Karte 3388). */
    @Override
    public boolean isPasswordResetLinkEnabled(String mandat) {
        return isPasswordResetLinkEnabledAnywhere();
    }

    /**
     * The one switch «E-Mail-Adresse» of the login page (Karte 3388): on, every open account of every tenant gets the mail.
     * {@code mandat} is ignored; the former magic-link switch of the tenant counts only in rows from before the switch existed.
     */
    @Override
    public boolean isMagicLinkEnabled(String mandat) {
        return isEmailLoginEnabledAnywhere();
    }

    /** For the whole application, {@code mandat} is ignored (Karte 3388); without any row recording happens (Card 627). */
    @Override
    public boolean isSessionTrackingEnabled(String mandat) {
        return repository.findFirstBySessionTrackingEnabledFalse().isEmpty();
    }

    @Override
    public Long getSystemMailAccountId() {
        // The GLOBAL system account is system-wide (only ROOT configures it) -> first configuration with a value set.
        return repository.findFirstBySystemMailAccountIdNotNull()
                .map(SetupConfig::getSystemMailAccountId)
                .orElse(null);
    }

    public Optional<SetupConfig> findByMandat(String mandat) {
        return repository.findByMandat(mandat);
    }

    public Optional<SetupConfig> findFirstWithOidcAutoRedirect() {
        return repository.findFirstByOidcAutoRedirectEnabledTrue();
    }

    public boolean isPasswordManagementDisabledAnywhere() {
        return repository.findFirstByPasswordManagementEnabledFalse().isPresent();
    }

    /** Karte 3425: belongs to the password or, without it, to the e-mail way; with both off the stored switch has no effect. */
    public boolean isSelfRegistrationEnabledAnywhere() {
        return repository.findFirstBySelfRegistrationEnabledTrue().isPresent()
                && (isPasswordManagementEnabled(DEFAULT)
                || (emailCode || isEmailLoginEnabledAnywhere()) && getSystemMailAccountId() != null);
    }

    /** Karte 3425: belongs to the password; with that way off the stored switch has no effect. */
    public boolean isPasswordResetLinkEnabledAnywhere() {
        return repository.findFirstByPasswordResetLinkEnabledTrue().isPresent() && isPasswordManagementEnabled(DEFAULT);
    }


    @Override
    public boolean isTotpEnabledAnywhere() {
        return repository.findFirstByTotpEnabledTrue().isPresent();
    }

    @Override
    public boolean isEmailLoginEnabledAnywhere() {
        return repository.emailLoginEnabledAnywhere();
    }

    @Override
    public boolean isOidcLoginDisabledAnywhere() {
        return repository.findFirstByOidcLoginEnabledFalse().isPresent();
    }

    /** Karte 3388 (Teil 2): one row with the switch on turns the passkey way on, like the other ways. */
    public boolean isPasskeyLoginEnabledAnywhere() {
        return repository.findFirstByPasskeyLoginEnabledTrue().isPresent();
    }

    @Transactional
    public SetupConfig save(SetupConfig config) {
        SetupConfig saved = repository.save(config);
        log.info("SetupConfig saved: id={}, mandat={}, oidcRedirect={}, rootUser={}, totp={}",
                saved.getId(), saved.getMandat(), saved.isOidcAutoRedirectEnabled(), saved.isRootUserEnabled(), saved.isTotpEnabled());
        return saved;
    }

    /** The start of the application reads the root user from this row. */
    private static final String DEFAULT = "default";

    /**
     * What is stored for the whole application (Karte 3340): the readers look for one row of any tenant
     * that has the switch set, so the page must not show only the row of the active tenant. A detached copy.
     */
    public SetupConfig appweit() {
        SetupConfig app = new SetupConfig();
        // Switched off, the provider chosen last stays remembered for the next time.
        repository.findAll().stream().map(SetupConfig::getOidcAutoRedirectConfigId).filter(java.util.Objects::nonNull)
                .findFirst().ifPresent(app::setOidcAutoRedirectConfigId);
        findFirstWithOidcAutoRedirect().ifPresent(c -> {
            app.setOidcAutoRedirectEnabled(true);
            app.setOidcAutoRedirectConfigId(c.getOidcAutoRedirectConfigId());
        });
        app.setPasswordManagementEnabled(!isPasswordManagementDisabledAnywhere());
        app.setRootUserEnabled(isRootUserEnabled(DEFAULT));
        app.setTotpEnabled(isTotpEnabledAnywhere());
        app.setSystemMailAccountId(getSystemMailAccountId());
        // Karte 3388: the ways of the login page, as they take effect
        app.setEmailLoginEnabled(isEmailLoginEnabledAnywhere());
        app.setOidcLoginEnabled(!isOidcLoginDisabledAnywhere());
        app.setPasskeyLoginEnabled(isPasskeyLoginEnabledAnywhere());
        // Karte 3388: the former block «Zugang», now for the whole application
        app.setSelfRegistrationEnabled(repository.findFirstBySelfRegistrationEnabledTrue().isPresent()); // as stored, see above
        app.setPasswordResetLinkEnabled(repository.findFirstByPasswordResetLinkEnabledTrue().isPresent());
        app.setSessionTrackingEnabled(isSessionTrackingEnabled(DEFAULT));
        return app;
    }

    /** Writes the same value into every row, otherwise a row of another tenant would keep a switch on that shows «off». */
    @Transactional
    public void speichereAppweit(String mandat, java.util.function.Consumer<SetupConfig> werte) {
        getOrCreate(mandat);
        getOrCreate(DEFAULT);
        repository.findAll().forEach(config -> {
            werte.accept(config);
            save(config);
        });
    }

    @Transactional
    public SetupConfig getOrCreate(String mandat) {
        return repository.findByMandat(mandat).orElseGet(() -> {
            SetupConfig config = new SetupConfig();
            config.setMandat(mandat);
            return repository.save(config);
        });
    }
}
