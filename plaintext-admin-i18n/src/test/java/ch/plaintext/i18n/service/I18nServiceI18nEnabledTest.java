/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.service;

import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import ch.plaintext.i18n.repository.I18nTranslationRepository;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Assignment from Daniel, 29.08.2026: the setup switch "Sprachwechsel anzeigen" ({@code branding.i18n.enabled}
 * per tenant) must really switch the language selector off. Previously {@code isI18nEnabled()} read
 * only the old global key {@code i18n.enabled} — the topbar icon stayed even when set to "off".
 */
@DisplayName("I18nService.isI18nEnabled: Setup-Schalter des Mandanten gilt")
class I18nServiceI18nEnabledTest {

    private ISettingsService settings;
    private I18nService service;
    private MockedStatic<PlaintextSecurityHolder> holder;

    @BeforeEach
    void setUp() {
        settings = mock(ISettingsService.class);
        service = new I18nService(mock(I18nTranslationRepository.class), mock(I18nSeedImporter.class));
        ReflectionTestUtils.setField(service, "settingsService", settings);
        holder = mockStatic(PlaintextSecurityHolder.class);
        holder.when(PlaintextSecurityHolder::getMandat).thenReturn("guild42");
    }

    @AfterEach
    void tearDown() {
        holder.close();
    }

    @Test
    @DisplayName("Im Setup ausgeschaltet: aus — der alte globale Schluessel wird gar nicht gefragt")
    void setupAusGewinnt() {
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED, "guild42")).thenReturn(false);

        assertFalse(service.isI18nEnabled());
        verify(settings, never()).getBoolean(SettingsKeys.I18N_ENABLED_LEGACY);
    }

    @Test
    @DisplayName("Im Setup eingeschaltet: an, auch wenn der alte Schluessel aus sagt")
    void setupAnGewinnt() {
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED, "guild42")).thenReturn(true);
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED_LEGACY)).thenReturn(false);

        assertTrue(service.isI18nEnabled());
    }

    @Test
    @DisplayName("Ohne Setup-Wert zaehlt der alte Schluessel")
    void ohneSetupWertAlterSchluessel() {
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED, "guild42")).thenReturn(null);
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED_LEGACY)).thenReturn(false);

        assertFalse(service.isI18nEnabled());
    }

    @Test
    @DisplayName("Ohne jeden Wert: an (Standard)")
    void ohneWerteAn() {
        // Explicitly null: otherwise a Mockito mock returns false for Boolean, not "no value".
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED, "guild42")).thenReturn(null);
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED_LEGACY)).thenReturn(null);

        assertTrue(service.isI18nEnabled());
    }

    @Test
    @DisplayName("Ohne Mandant (z.B. Login-Seite): nur der alte Schluessel, sonst an")
    void ohneMandant() {
        holder.when(PlaintextSecurityHolder::getMandat).thenReturn(null);
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED_LEGACY)).thenReturn(false);

        assertFalse(service.isI18nEnabled());
        verify(settings, never()).getBoolean(SettingsKeys.I18N_ENABLED, null);
    }

    @Test
    @DisplayName("Ohne SettingsService: an")
    void ohneSettingsService() {
        ReflectionTestUtils.setField(service, "settingsService", null);
        assertTrue(service.isI18nEnabled());
    }

    @Test
    @DisplayName("Karte 3021: einmal je Anfrage und Mandant gelesen, die nächste Anfrage liest neu")
    void einmalJeAnfrage() {
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED, "guild42")).thenReturn(true, false);
        when(settings.getBoolean(SettingsKeys.I18N_ENABLED, "andere")).thenReturn(false);
        try {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
            for (int i = 0; i < 50; i++) {
                assertTrue(service.isI18nEnabled());
            }
            verify(settings, times(1)).getBoolean(SettingsKeys.I18N_ENABLED, "guild42");

            holder.when(PlaintextSecurityHolder::getMandat).thenReturn("andere");
            assertFalse(service.isI18nEnabled(), "anderer Mandant in derselben Anfrage");

            holder.when(PlaintextSecurityHolder::getMandat).thenReturn("guild42");
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
            assertFalse(service.isI18nEnabled(), "neue Anfrage sieht den geänderten Schalter");
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
