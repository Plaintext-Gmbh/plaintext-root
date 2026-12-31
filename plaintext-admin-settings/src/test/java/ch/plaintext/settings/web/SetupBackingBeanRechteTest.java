/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.SystemMailAccount;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.PasswortWegAusEvent;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.repository.SetupConfigRepository;
import ch.plaintext.settings.service.BrandingService;
import ch.plaintext.settings.service.SetupConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Karte 3340: the sections of ROOT are locked in the bean, and what counts for the whole app is read and written as such. */
class SetupBackingBeanRechteTest {

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final BrandingService branding = mock(BrandingService.class);
    private final SetupConfigRepository repository = mock(SetupConfigRepository.class);
    private final AnmeldeWege wege = mock(AnmeldeWege.class);
    private final SetupBackingBean bean = new SetupBackingBean();
    private final SetupConfig alpha = zeile("alpha");
    private final SetupConfig standard = zeile("default");

    private static SetupConfig zeile(String mandat) {
        SetupConfig config = new SetupConfig();
        config.setMandat(mandat);
        return config;
    }

    private final ISettingsService einstellungen = mock(ISettingsService.class);

    @BeforeEach
    void aufbau() {
        ReflectionTestUtils.setField(bean, "security", security);
        ReflectionTestUtils.setField(bean, "brandingService", branding);
        ReflectionTestUtils.setField(bean, "setupConfigService", new SetupConfigService(repository));
        ReflectionTestUtils.setField(bean, "applicationContext", mock(ApplicationContext.class));
        ReflectionTestUtils.setField(bean, "anmeldeWege", wege);
        ReflectionTestUtils.setField(bean, "settingsService", einstellungen);
        when(security.getMandat()).thenReturn("alpha");
        when(repository.findByMandat("alpha")).thenReturn(Optional.of(alpha));
        when(repository.findByMandat("default")).thenReturn(Optional.of(standard));
        when(repository.findAll()).thenReturn(List.of(alpha, standard));
        when(repository.save(any())).thenAnswer(a -> a.getArgument(0));
    }

    /** Karte 3426: the address chooses, only «Speichern» stores; an id outside the selection changes nothing. */
    @Test
    void adresseWaehltDasMailkontoNurVor() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        standard.setSystemMailAccountId(7L);
        when(repository.findFirstBySystemMailAccountIdNotNull()).thenReturn(Optional.of(standard));
        SystemMailSender sender = mock(SystemMailSender.class);
        ReflectionTestUtils.setField(bean, "systemMailSender", sender);
        when(sender.listGlobalAccounts()).thenReturn(List.of(new SystemMailAccount(7L, "Alt", "alt@example.com"),
                new SystemMailAccount(8L, "Neu", "neu@example.com")));
        for (String ohneWirkung : new String[]{null, "", "9", "x", "-1", "99999999999999999999"}) {
            oeffne(ohneWirkung);
            assertEquals(7L, bean.getSystemMailAccountId(), ohneWirkung);
            assertFalse(bean.isMailkontoVorgewaehlt(), ohneWirkung);
        }
        oeffne("8");
        assertEquals(8L, bean.getSystemMailAccountId());
        assertEquals(8L, bean.getMailkontoWahl());
        assertTrue(bean.isMailkontoVorgewaehlt());
        verify(repository, never()).save(any());

        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.saveLoginSettings();
        }
        assertEquals(8L, standard.getSystemMailAccountId());
        assertFalse(bean.isMailkontoVorgewaehlt(), "gespeichert, der Hinweis ist weg");
    }

    private void oeffne(String mailkonto) {
        FacesContext faces = mock(FacesContext.class);
        ExternalContext ext = mock(ExternalContext.class);
        when(faces.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(mailkonto == null ? Map.of() : Map.of("mailkonto", mailkonto));
        try (MockedStatic<FacesContext> statisch = mockStatic(FacesContext.class)) {
            statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
            bean.onLoad();
        }
    }

    @Test
    void adminAendertNichtsVonRoot() {
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            List.<Runnable>of(bean::saveLoginSettings, bean::saveSessionSettings, bean::saveI18nSettings,
                    bean::saveFooterSettings, bean::saveLightLogoDimensions, bean::saveDarkLogoDimensions, bean::deleteLightLogo,
                    bean::deleteDarkLogo, () -> bean.handleLightLogoUpload(null), () -> bean.handleDarkLogoUpload(null)).forEach(Runnable::run);
        }
        verifyNoInteractions(branding);
        verify(repository, never()).save(any());
    }

    /** Karte 3435: the order of the menu holds for the whole application, only ROOT stores it. */
    @Test
    void nurRootSortiertDasMenue() {
        bean.setMenueAlphabetisch(true);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
            bean.saveMenuSettings();
            verify(einstellungen, never()).setSetting(any(), any(), any(), any(), any());
            when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
            bean.saveMenuSettings();
        }
        verify(einstellungen).setSetting(eq("menue.alphabetisch"), eq("global"), eq("true"), eq("BOOLEAN"), any());
    }

    /** Karte 3388: session recording is written into every row like the other switches. */
    @Test
    void rootSpeichertFuerDieGanzeAppInJederZeile() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        bean.setTotpEnabled(true);
        bean.setSessionTrackingEnabled(false);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.saveLoginSettings();
            assertTrue(alpha.isTotpEnabled() && standard.isTotpEnabled());
            assertTrue(alpha.isSessionTrackingEnabled() && standard.isSessionTrackingEnabled(), "eigener Knopf");
            bean.saveSessionSettings();
        }
        assertFalse(alpha.isSessionTrackingEnabled() || standard.isSessionTrackingEnabled());
    }

    /** Karte 3388: the page shows what counts for the whole application, not the row of the own tenant. */
    @Test
    void zugangWirdAppweitGelesen() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        standard.setSelfRegistrationEnabled(true);
        standard.setSessionTrackingEnabled(false);
        when(repository.findFirstBySelfRegistrationEnabledTrue()).thenReturn(Optional.of(standard));
        when(repository.findFirstBySessionTrackingEnabledFalse()).thenReturn(Optional.of(standard));
        bean.loadData();
        assertTrue(bean.isSelfRegistrationEnabled(), "eine Zeile an = an");
        assertFalse(bean.isPasswordResetLinkEnabled());
        assertFalse(bean.isSessionTrackingEnabled(), "eine Zeile aus = aus");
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
        doThrow(new IllegalStateException("Mindestens ein Anmeldeweg muss nutzbar bleiben."))
                .when(wege).pruefeSchalter(false, false, true, null);
        alsRootMitAllenWegen();
        bean.setPasswordManagementEnabled(false);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            meldungen.when(() -> FacesMessages.grund(any())).thenCallRealMethod();
            bean.schalte("PASSWORT");
            meldungen.verify(() -> FacesMessages.meldung(eq(FacesMessage.SEVERITY_ERROR), any(),
                    eq("Mindestens ein Anmeldeweg muss nutzbar bleiben.")));
        }
        verify(repository, never()).save(any());
        assertTrue(bean.isPasswordManagementEnabled(), "der Schalter zeigt wieder, was gilt");
    }

    /** Karte 3425: a switch counts at once, in every row, and touches nothing else on the page. */
    @Test
    void schalterWirktSofort() {
        alsRootMitAllenWegen();
        bean.setTotpEnabled(true);
        bean.setPasswordManagementEnabled(false);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.schalte("PASSWORT");
        }
        assertFalse(alpha.isPasswordManagementEnabled() || standard.isPasswordManagementEnabled());
        assertFalse(alpha.isTotpEnabled(), "wartet auf «Speichern»");
        assertTrue(bean.isTotpEnabled(), "die offene Eingabe bleibt stehen");
    }

    /** Karte 3393: «angemeldet bleiben» ends with the password way, before the switch is stored; a refused or another switch ends nothing. */
    @Test
    void passwortAusBeendetGemerkteAnmeldungen() {
        ApplicationContext kontext = mock(ApplicationContext.class);
        ReflectionTestUtils.setField(bean, "applicationContext", kontext);
        alsRootMitAllenWegen();
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.setOidcLoginEnabled(false);
            bean.schalte("OIDC");
            bean.setPasswordManagementEnabled(true);
            bean.schalte("PASSWORT");
            doThrow(new IllegalStateException("abgelehnt")).when(wege).pruefeSchalter(eq(false), anyBoolean(), anyBoolean(), any());
            bean.setPasswordManagementEnabled(false);
            bean.schalte("PASSWORT");
            verify(kontext, never()).publishEvent(any(Object.class));

            doNothing().when(wege).pruefeSchalter(eq(false), anyBoolean(), anyBoolean(), any());
            clearInvocations(repository);
            bean.setPasswordManagementEnabled(false);
            bean.schalte("PASSWORT");
        }
        InOrder reihenfolge = inOrder(kontext, repository);
        reihenfolge.verify(kontext).publishEvent(new PasswortWegAusEvent());
        reihenfolge.verify(repository, atLeastOnce()).save(any());
        assertFalse(standard.isPasswordManagementEnabled());
    }

    /** Karte 3425: registration and password link count at once too, and ask for the mail account like the e-mail way. */
    @Test
    void unterpunkteWirkenSofortUndFragenNachDemMailkonto() {
        alsRootMitAllenWegen();
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.setPasswordResetLinkEnabled(true);
            bean.schalte("RESET");
            assertTrue(alpha.isPasswordResetLinkEnabled() && standard.isPasswordResetLinkEnabled());
            assertFalse(alpha.isSelfRegistrationEnabled());

            when(wege.fehlt(Weg.EMAIL)).thenReturn(AnmeldeWege.Fehlt.MAILKONTO);
            bean.setSelfRegistrationEnabled(true);
            bean.schalte("REGISTRIERUNG");
            assertFalse(bean.isSelfRegistrationEnabled() || alpha.isSelfRegistrationEnabled());
            assertEquals("MAILKONTO", bean.hinweis("REGISTRIERUNG"));
            bean.setMailkontoWahl(7L);
            bean.mitMailkonto("REGISTRIERUNG");
        }
        assertTrue(alpha.isSelfRegistrationEnabled() && standard.isSelfRegistrationEnabled());
        assertEquals(7L, standard.getSystemMailAccountId());
    }

    /** Karte 3425: without an account the way stays off, the page asks for it at the switch, choosing it switches on. */
    @Test
    void emailOhneMailkontoFragtAmSchalter() {
        alsRootMitAllenWegen();
        when(wege.fehlt(Weg.EMAIL)).thenReturn(AnmeldeWege.Fehlt.MAILKONTO);
        when(wege.wirkt(Weg.EMAIL)).thenReturn(false);
        assertNull(bean.hinweis("EMAIL"), "vor dem Versuch kein Hinweis");
        bean.setEmailLoginEnabled(true);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.schalte("EMAIL");
            assertFalse(bean.isEmailLoginEnabled(), "nie «Ein», wenn der Weg nicht geht");
            assertEquals("MAILKONTO", bean.hinweis("EMAIL"));
            bean.mitMailkonto("EMAIL");
            verify(repository, never()).save(any());
            assertEquals("MAILKONTO", bean.hinweis("EMAIL"), "Pflichtfeld");

            bean.setMailkontoWahl(7L);
            bean.mitMailkonto("EMAIL");
        }
        verify(wege).pruefeSchalter(true, true, true, 7L);
        assertEquals(Boolean.TRUE, standard.getEmailLoginEnabled());
        assertEquals(7L, alpha.getSystemMailAccountId());
        assertNull(bean.hinweis("EMAIL"));
    }

    /** Karte 3425: stored as on, but the provider is gone: shows «Aus» with the reason, stays stored until ROOT says otherwise. */
    @Test
    void gespeichertAberOhneWirkung() {
        alsRootMitAllenWegen();
        when(wege.fehlt(Weg.OIDC)).thenReturn(AnmeldeWege.Fehlt.ANBIETER);
        when(wege.wirkt(Weg.OIDC)).thenReturn(false);
        bean.loadData();
        assertFalse(bean.isOidcLoginEnabled());
        assertEquals("ANBIETER", bean.hinweis("OIDC"));
        assertTrue(bean.wartet("OIDC"));
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.saveLoginSettings();
            assertTrue(standard.isOidcLoginEnabled(), "«Speichern» ruehrt die Wege nicht an");
            bean.vergiss("OIDC");
        }
        assertFalse(standard.isOidcLoginEnabled() || alpha.isOidcLoginEnabled());
    }

    /** Karte 3425: the address is asked for at the switch; another host or existing passkeys need a second click on the same address. */
    @Test
    void passkeyAdresseAmSchalter() {
        ISettingsService settings = mock(ISettingsService.class);
        ReflectionTestUtils.setField(bean, "settingsService", settings);
        alsRootMitAllenWegen();
        when(wege.fehlt(Weg.PASSKEY)).thenReturn(AnmeldeWege.Fehlt.ADRESSE);
        when(wege.wirkt(Weg.PASSKEY)).thenReturn(false);
        when(wege.passkeyVorschlag()).thenReturn("https://app.example.com");
        when(wege.pruefePasskeyAdresse("falsch")).thenThrow(new IllegalStateException("Bitte eine öffentliche Adresse"));
        when(wege.pruefePasskeyAdresse("https://a.example.com")).thenReturn(new AnmeldeWege.PasskeyPruefung("https://a.example.com", true, 2));
        when(wege.pruefePasskeyAdresse("https://b.example.com")).thenReturn(new AnmeldeWege.PasskeyPruefung("https://b.example.com", true, 2));
        bean.setPasskeyLoginEnabled(true);
        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.schalte("PASSKEY");
            assertFalse(bean.isPasskeyLoginEnabled());
            assertEquals("ADRESSE", bean.hinweis("PASSKEY"));
            assertEquals("https://app.example.com", bean.getPasskeyEingabe());

            bean.setPasskeyEingabe("falsch");
            bean.passkeyMitAdresse(false);
            assertEquals("falsch", bean.getPasskeyEingabe(), "die Eingabe bleibt stehen");
            bean.setPasskeyEingabe("https://a.example.com");
            bean.passkeyMitAdresse(false);
            assertEquals(2, bean.getPasskeyRueckfrage().betroffen());
            bean.setPasskeyEingabe("https://b.example.com");
            bean.passkeyMitAdresse(true);
            assertEquals("https://b.example.com", bean.getPasskeyRueckfrage().origin(), "andere Adresse, neue Rueckfrage");
            verifyNoInteractions(settings);
            verify(repository, never()).save(any());

            bean.passkeyMitAdresse(true);
            verify(settings).setSetting(eq("login.passkey.adresse"), eq("global"), eq("https://b.example.com"), eq("STRING"), any());
            assertTrue(standard.isPasskeyLoginEnabled() && alpha.isPasskeyLoginEnabled());
            assertNull(bean.getPasskeyRueckfrage());

            when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
            clearInvocations(settings, repository);
            bean.passkeyMitAdresse(true);
            bean.mitMailkonto("EMAIL");
            bean.schalte("PASSWORT");
            bean.vergiss("OIDC");
            verifyNoInteractions(settings);
            verify(repository, never()).save(any());
        }
    }

    @Test
    void weiterleitungIstEinMenue() {
        assertNull(bean.getOidcAutoRedirect(), "ein Menue fuer Weiterleitung aus/Anbieter");
        bean.setOidcAutoRedirect(7L);
        assertTrue(bean.isOidcAutoRedirectEnabled());
        assertEquals(7L, bean.getOidcAutoRedirectConfigId());
    }

    /** Karte 3425: names of accounts only for ROOT, and only while the way is on. */
    @Test
    void ausgenommeneKontenNurFuerRootUndNurWennAn() {
        when(wege.ausgenommen(Weg.EMAIL)).thenReturn(List.of(new AnmeldeWege.Konto(5, "nur@example.com", "alpha")));
        when(wege.wirkt(Weg.EMAIL)).thenReturn(true);
        bean.loadData();
        assertTrue(bean.getOhneEmail().isEmpty(), "ADMIN");
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        bean.loadData();
        assertEquals(1, bean.getOhneEmail().size());
        when(wege.wirkt(Weg.EMAIL)).thenReturn(false);
        bean.loadData();
        assertTrue(bean.getOhneEmail().isEmpty(), "way off");
    }

    private void alsRootMitAllenWegen() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(wege.wirkt(any())).thenReturn(true);
        when(wege.gespeichert(Weg.PASSWORT)).thenReturn(true);
        when(wege.gespeichert(Weg.OIDC)).thenReturn(true);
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
