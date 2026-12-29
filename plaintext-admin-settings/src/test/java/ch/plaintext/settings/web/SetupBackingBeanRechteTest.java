/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.anmeldung.AnmeldeWege;
import jakarta.faces.application.FacesMessage;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.repository.SetupConfigRepository;
import ch.plaintext.settings.service.BrandingService;
import ch.plaintext.settings.service.SetupConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Karte 3340: the sections of ROOT are locked in the bean, and what counts for the whole app is read and written as such. */
class SetupBackingBeanRechteTest {

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final BrandingService branding = mock(BrandingService.class);
    private final SetupConfigRepository repository = mock(SetupConfigRepository.class);
    private final SetupBackingBean bean = new SetupBackingBean();
    private final SetupConfig alpha = zeile("alpha");
    private final SetupConfig standard = zeile("default");

    private static SetupConfig zeile(String mandat) {
        SetupConfig config = new SetupConfig();
        config.setMandat(mandat);
        return config;
    }

    @BeforeEach
    void aufbau() {
        ReflectionTestUtils.setField(bean, "security", security);
        ReflectionTestUtils.setField(bean, "brandingService", branding);
        ReflectionTestUtils.setField(bean, "setupConfigService", new SetupConfigService(repository));
        ReflectionTestUtils.setField(bean, "applicationContext", mock(ApplicationContext.class));
        when(security.getMandat()).thenReturn("alpha");
        when(repository.findByMandat("alpha")).thenReturn(Optional.of(alpha));
        when(repository.findByMandat("default")).thenReturn(Optional.of(standard));
        when(repository.findAll()).thenReturn(List.of(alpha, standard));
        when(repository.save(any())).thenAnswer(a -> a.getArgument(0));
    }

    @Test
    void adminAendertNichtsVonRoot() {
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            List.<Runnable>of(bean::saveLoginSettings, bean::saveAccessSettings, bean::saveSessionSettings, bean::saveI18nSettings,
                    bean::saveFooterSettings, bean::saveLightLogoDimensions, bean::saveDarkLogoDimensions, bean::deleteLightLogo,
                    bean::deleteDarkLogo, () -> bean.handleLightLogoUpload(null), () -> bean.handleDarkLogoUpload(null)).forEach(Runnable::run);
        }
        verifyNoInteractions(branding);
        verify(repository, never()).save(any());
    }

    @Test
    void rootSpeichertFuerDieGanzeAppInJederZeileUndDenZugangNurImMandat() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        standard.setPasswordManagementEnabled(true);
        bean.setPasswordManagementEnabled(false);
        bean.setTotpEnabled(true);
        bean.setSelfRegistrationEnabled(true);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.saveLoginSettings();
            assertTrue(alpha.isTotpEnabled() && standard.isTotpEnabled());
            assertFalse(alpha.isPasswordManagementEnabled() || standard.isPasswordManagementEnabled());
            assertFalse(alpha.isSelfRegistrationEnabled(), "eigener Knopf");
            bean.saveAccessSettings();
        }
        assertTrue(alpha.isSelfRegistrationEnabled());
        assertFalse(standard.isSelfRegistrationEnabled());
    }

    @Test
    void ausgeschalteterRedirectBehaeltDenGewaehltenAnbieter() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        standard.setOidcAutoRedirectConfigId(7L);
        bean.loadData();
        assertFalse(bean.isOidcAutoRedirectEnabled());
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.saveLoginSettings();
        }
        assertEquals(7L, standard.getOidcAutoRedirectConfigId());
        assertEquals(7L, alpha.getOidcAutoRedirectConfigId());
        verify(repository, atLeastOnce()).save(any());
    }

    @Test
    void abgelehnterSchalterWirdNichtGespeichert() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        AnmeldeWege wege = mock(AnmeldeWege.class);
        doThrow(new IllegalStateException("Mindestens ein Anmeldeweg muss nutzbar bleiben."))
                .when(wege).pruefeSchalter(false, false, false, null);
        ReflectionTestUtils.setField(bean, "anmeldeWege", wege);
        bean.setPasswordManagementEnabled(false);
        bean.setOidcLoginEnabled(false);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            meldungen.when(() -> FacesMessages.grund(any())).thenCallRealMethod();
            bean.saveLoginSettings();
            meldungen.verify(() -> FacesMessages.meldung(eq(FacesMessage.SEVERITY_ERROR), any(),
                    eq("Mindestens ein Anmeldeweg muss nutzbar bleiben.")));
        }
        verify(repository, never()).save(any());
        assertTrue(bean.isPasswordManagementEnabled(), "die Schalter zeigen wieder das Gespeicherte");
        assertTrue(bean.isOidcLoginEnabled());
        assertFalse(bean.isEmailLoginEnabled());

        when(repository.findFirstByOidcLoginEnabledFalse()).thenReturn(Optional.of(standard));
        when(repository.emailLoginEnabledAnywhere()).thenReturn(true);
        bean.loadData();
        assertFalse(bean.isOidcLoginEnabled(), "eine Zeile aus = aus");
        assertTrue(bean.isEmailLoginEnabled(), "eine Zeile an = an");
        assertNull(bean.getOidcAutoRedirect(), "ein Menue fuer Weiterleitung aus/Anbieter");
        bean.setOidcAutoRedirect(7L);
        assertTrue(bean.isOidcAutoRedirectEnabled());
        assertEquals(7L, bean.getOidcAutoRedirectConfigId());
    }

    @Test
    void alteWerteEinesAnderenMandatsWerdenGezeigt() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        standard.setTotpEnabled(true);
        standard.setRootUserEnabled(true);
        when(repository.findFirstByTotpEnabledTrue()).thenReturn(Optional.of(standard));
        SetupConfig app = new SetupConfigService(repository).appweit();
        assertTrue(app.isTotpEnabled() && app.isRootUserEnabled() && app.isPasswordManagementEnabled());
        assertNull(app.getSystemMailAccountId());
    }
}
