/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.service;

import ch.plaintext.settings.ISetupConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Card 627: the switch for the recording, read here since Karte 3258. */
@ExtendWith(MockitoExtension.class)
class SessionAuditWriterTest {

    @Mock
    private SessionAuditServiceImpl sessionAuditService;
    @Mock
    private ObjectProvider<ISetupConfigService> setupConfigProvider;
    @Mock
    private ISetupConfigService setupConfigService;

    private SessionAuditWriter writer;

    @BeforeEach
    void setUp() {
        writer = new SessionAuditWriter(sessionAuditService, setupConfigProvider);
    }

    @Test
    void schalterAusZeichnetNichtAuf() {
        when(setupConfigProvider.getIfAvailable()).thenReturn(setupConfigService);
        when(setupConfigService.isSessionTrackingEnabled("mandat_a")).thenReturn(false);

        writer.schreibe(7L, "sess", null, "Firefox/1.0", "mandat_a");

        verifyNoInteractions(sessionAuditService);
    }

    @Test
    void schalterAnZeichnetAuf() {
        when(setupConfigProvider.getIfAvailable()).thenReturn(setupConfigService);
        when(setupConfigService.isSessionTrackingEnabled("mandat_a")).thenReturn(true);

        writer.schreibe(7L, "sess", null, "Firefox/1.0", "mandat_a");

        verify(sessionAuditService).updateOrCreate(7L, "sess", null, "Firefox/1.0");
    }

    /** Application without the module {@code plaintext-admin-settings}: record as before the card. */
    @Test
    void ohneSettingsModulWirdAufgezeichnet() {
        writer.schreibe(8L, "sess", null, "curl/8.0", "mandat_a");

        verify(sessionAuditService).updateOrCreate(8L, "sess", null, "curl/8.0");
    }

    /** An error while reading the switch must not silently end the recording. */
    @Test
    void schalterNichtLesbarZeichnetAuf() {
        when(setupConfigProvider.getIfAvailable()).thenReturn(setupConfigService);
        when(setupConfigService.isSessionTrackingEnabled("mandat_a")).thenThrow(new IllegalStateException("no connection"));

        writer.schreibe(9L, "sess", null, "curl/8.0", "mandat_a");

        verify(sessionAuditService).updateOrCreate(9L, "sess", null, "curl/8.0");
    }
}
