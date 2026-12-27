/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.settings.RootUserToggleEvent;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Karte 3243: a refused deletion of the root user leaves the stored login settings as they were. */
@ExtendWith(MockitoExtension.class)
class SetupRootUserSchalterTest {

    @Mock
    private PlaintextSecurity security;
    @Mock
    private SetupConfigService setupConfigService;
    @Mock
    private ApplicationContext applicationContext;
    @InjectMocks
    private SetupBackingBean bean;

    @Test
    void abgelehntesAusschaltenSpeichertNichtsUndStelltDenSchalterZurueck() {
        SetupConfig config = new SetupConfig();
        config.setRootUserEnabled(true);
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(setupConfigService.appweit()).thenReturn(config);
        doThrow(new IllegalStateException("abgelehnt")).when(applicationContext).publishEvent(any(RootUserToggleEvent.class));
        bean.setRootUserEnabled(false);

        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.saveLoginSettings();
        }

        assertThat(config.isRootUserEnabled()).isTrue();
        assertThat(bean.isRootUserEnabled()).isTrue();
        verify(setupConfigService, never()).speichereAppweit(any(), any());
    }
}
