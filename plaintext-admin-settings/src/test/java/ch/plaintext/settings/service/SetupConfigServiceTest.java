/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.service;

import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.repository.SetupConfigRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SetupConfigServiceTest {

    @Mock
    private SetupConfigRepository repository;

    @InjectMocks
    private SetupConfigService service;

    @Test
    void isTotpEnabledAnywhereTrueWhenAnyConfigHasFlag() {
        SetupConfig config = new SetupConfig();
        config.setMandat("default");
        config.setTotpEnabled(true);
        when(repository.findFirstByTotpEnabledTrue()).thenReturn(Optional.of(config));

        assertThat(service.isTotpEnabledAnywhere()).isTrue();
    }

    @Test
    void isTotpEnabledAnywhereFalseWhenNoConfigHasFlag() {
        when(repository.findFirstByTotpEnabledTrue()).thenReturn(Optional.empty());

        assertThat(service.isTotpEnabledAnywhere()).isFalse();
    }

    // Card 306: the root bootstrap default for fresh installations is OFF.
    @Test
    void isRootUserEnabledFalseWhenNoConfigExists() {
        when(repository.findByMandat("default")).thenReturn(Optional.empty());

        assertThat(service.isRootUserEnabled("default")).isFalse();
    }

    @Test
    void isRootUserEnabledReflectsPersistedValueForExistingInstall() {
        SetupConfig config = new SetupConfig();
        config.setMandat("default");
        config.setRootUserEnabled(true); // existing installation deliberately has the root user active
        when(repository.findByMandat("default")).thenReturn(Optional.of(config));

        assertThat(service.isRootUserEnabled("default")).isTrue();
    }

    // Card 627: the direction of the default is the core of it — without a configuration, recording
    // happens. A reversed default would silently switch it off for every tenant without a
    // SETUP_CONFIG row, and nobody would notice, because nothing fails.
    @Test
    void isSessionTrackingEnabledTrueWhenNoConfigExists() {
        when(repository.findFirstBySessionTrackingEnabledFalse()).thenReturn(Optional.empty());

        assertThat(service.isSessionTrackingEnabled("default")).isTrue();
    }

    // Karte 3388: for the whole application; a tenant that switched recording off did so on purpose, so off wins.
    @Test
    void isSessionTrackingEnabledFalseWhenSwitchedOffInOneRow() {
        SetupConfig config = new SetupConfig();
        config.setMandat("zweit");
        config.setSessionTrackingEnabled(false);
        when(repository.findFirstBySessionTrackingEnabledFalse()).thenReturn(Optional.of(config));

        assertThat(service.isSessionTrackingEnabled("default")).isFalse();
    }

    // Karte 3388: registration, reset link and the e-mail way are off by default, so one row on means on for every tenant.
    @Test
    void zugangSchalterGeltenFuerJedesMandat() {
        SetupConfig config = new SetupConfig();
        config.setMandat("zweit");
        config.setSelfRegistrationEnabled(true);
        when(repository.findFirstBySelfRegistrationEnabledTrue()).thenReturn(Optional.of(config));
        when(repository.findFirstByPasswordResetLinkEnabledTrue()).thenReturn(Optional.empty());
        when(repository.emailLoginEnabledAnywhere()).thenReturn(true);

        assertThat(service.isSelfRegistrationEnabled("default")).isTrue();
        assertThat(service.isPasswordResetLinkEnabled("zweit")).isFalse();
        assertThat(service.isMagicLinkEnabled("default")).as("the one switch «E-Mail-Adresse»").isTrue();
    }

    @Test
    void neueSetupConfigZeichnetAuf() {
        // The entity default decides for freshly created configurations (getOrCreate).
        assertThat(new SetupConfig().isSessionTrackingEnabled()).isTrue();
    }

    /** Karte 3425: the two switches below a way have no effect while no way they belong to is on, whatever is stored. */
    @ParameterizedTest(name = "Passwort {0}, E-Mail {1}, email-code {2}, Mailkonto {3}, Formular {4}")
    @CsvSource({
            "true,  false, false, true,  true,  true,  true",
            "true,  false, false, false, true,  true,  true",
            "false, true,  false, true,  true,  true,  false",
            "false, false, false, true,  true,  false, false",
            "false, true,  false, false, true,  false, false",
            "false, false, true,  true,  true,  true,  false",
            "true,  false, false, true,  false, false, false"})
    void unterpunkteWirkenNurMitIhremWeg(boolean passwort, boolean email, boolean emailCode, boolean mailkonto, boolean formular,
                                         boolean registrierung, boolean reset) {
        SetupConfig c = new SetupConfig();
        c.setMandat("default");
        c.setSystemMailAccountId(mailkonto ? 1L : null);
        ReflectionTestUtils.setField(service, "emailCode", emailCode);
        ReflectionTestUtils.setField(service, "formular", formular);
        lenient().when(repository.findFirstBySelfRegistrationEnabledTrue()).thenReturn(Optional.of(c));
        lenient().when(repository.findFirstByPasswordResetLinkEnabledTrue()).thenReturn(Optional.of(c));
        lenient().when(repository.findFirstByPasswordManagementEnabledFalse()).thenReturn(passwort ? Optional.empty() : Optional.of(c));
        lenient().when(repository.emailLoginEnabledAnywhere()).thenReturn(email);
        lenient().when(repository.findByMandat("default")).thenReturn(Optional.of(c));
        lenient().when(repository.findFirstBySystemMailAccountIdNotNull()).thenReturn(mailkonto ? Optional.of(c) : Optional.empty());
        lenient().when(repository.findAll()).thenReturn(java.util.List.of(c));

        assertThat(service.isSelfRegistrationEnabled("zweit")).isEqualTo(registrierung);
        assertThat(service.isPasswordResetLinkEnabled("zweit")).isEqualTo(reset);
        assertThat(service.appweit().isSelfRegistrationEnabled() && service.appweit().isPasswordResetLinkEnabled())
                .as("gespeichert bleibt gespeichert").isTrue();
    }
}
