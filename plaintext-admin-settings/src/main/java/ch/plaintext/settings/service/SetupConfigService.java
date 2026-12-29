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
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@Named("setupConfigService")
@Slf4j
@RequiredArgsConstructor
@ModulApiUmsetzung(beschreibung = "Reads the login and security settings that ROOT maintains under \"Root → Einstellungen\".",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.KEINE,
        hinweise = {"Without an entry for the tenant: password management and session tracking on; OIDC redirect, root user, self-registration, reset link and magic link off"},
        beispiele = {})
public class SetupConfigService implements ISetupConfigService {

    private final SetupConfigRepository repository;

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

    @Override
    public boolean isPasswordManagementEnabled(String mandat) {
        return repository.findByMandat(mandat)
                .map(SetupConfig::isPasswordManagementEnabled)
                .orElse(true);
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

    @Override
    public boolean isSelfRegistrationEnabled(String mandat) {
        return repository.findByMandat(mandat)
                .map(SetupConfig::isSelfRegistrationEnabled)
                .orElse(false);
    }

    @Override
    public boolean isPasswordResetLinkEnabled(String mandat) {
        return repository.findByMandat(mandat)
                .map(SetupConfig::isPasswordResetLinkEnabled)
                .orElse(false);
    }

    @Override
    public boolean isMagicLinkEnabled(String mandat) {
        return repository.findByMandat(mandat)
                .map(SetupConfig::isMagicLinkEnabled)
                .orElse(false);
    }

    @Override
    public boolean isSessionTrackingEnabled(String mandat) {
        // Card 627: if a configuration is missing, recording happens — that is how it was before the switch.
        return repository.findByMandat(mandat)
                .map(SetupConfig::isSessionTrackingEnabled)
                .orElse(true);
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

    public boolean isSelfRegistrationEnabledAnywhere() {
        return repository.findFirstBySelfRegistrationEnabledTrue().isPresent();
    }

    public boolean isPasswordResetLinkEnabledAnywhere() {
        return repository.findFirstByPasswordResetLinkEnabledTrue().isPresent();
    }

    public boolean isMagicLinkEnabledAnywhere() {
        return repository.findFirstByMagicLinkEnabledTrue().isPresent();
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
     * What counts for the whole application, as it takes effect (Karte 3340): the readers look for one row of any tenant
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
