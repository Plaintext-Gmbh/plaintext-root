/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.settings.service.SetupConfigService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.ott.OneTimeTokenAuthentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3388: which way is on, which is usable, and what the settings may switch off. */
class AnmeldeWegeImplTest {

    private final SetupConfigService setup = mock(SetupConfigService.class);
    private final OidcConfigService oidc = mock(OidcConfigService.class);
    private final SystemMailSender mail = mock(SystemMailSender.class);
    private final MyUserRepository konten = mock(MyUserRepository.class);
    private final PasskeyAdresse passkeyAdresse = mock(PasskeyAdresse.class);
    private AnmeldeWegeImpl wege;

    @BeforeEach
    void aufbau() {
        wege = new AnmeldeWegeImpl(setup, anbieter(oidc), anbieter(mail), konten, passkeyAdresse);
        when(setup.getSystemMailAccountId()).thenReturn(1L);
        when(oidc.getActiveConfigs()).thenReturn(List.of(new OidcConfig()));
    }

    @AfterEach
    void ohneAnfrage() {
        RequestContextHolder.resetRequestAttributes();
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> anbieter(T bean) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(bean);
        return p;
    }

    private void angemeldetUeber(Weg weg) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.getSession(true).setAttribute(AnmeldeWege.SESSION_WEG, weg.name());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(r));
    }

    @Test
    @DisplayName("Vorgabe einer bestehenden Instanz: Passwort und OpenID an, E-Mail aus")
    void vorgabe() {
        assertTrue(wege.offen(Weg.PASSWORT));
        assertTrue(wege.offen(Weg.OIDC));
        assertFalse(wege.offen(Weg.EMAIL));
        assertEquals(EnumSet.of(Weg.PASSWORT, Weg.OIDC), wege.nutzbar());
    }

    @Test
    @DisplayName("Nutzbar heisst: E-Mail braucht ein Mailkonto, OpenID einen aktiven Anbieter")
    void nutzbarBrauchtMailkontoUndAnbieter() {
        when(setup.isEmailLoginEnabledAnywhere()).thenReturn(true);
        when(setup.isOidcLoginDisabledAnywhere()).thenReturn(true);
        assertTrue(wege.offen(Weg.EMAIL));
        assertFalse(wege.offen(Weg.OIDC));
        assertEquals(EnumSet.of(Weg.PASSWORT, Weg.EMAIL), wege.nutzbar());

        when(setup.getSystemMailAccountId()).thenReturn(null);
        when(setup.isOidcLoginDisabledAnywhere()).thenReturn(false);
        when(oidc.getActiveConfigs()).thenReturn(List.of());
        assertEquals(EnumSet.of(Weg.PASSWORT), wege.nutzbar());
    }

    @Test
    @DisplayName("Eine Instanz mit email-code hat den E-Mail-Weg immer an; plaintext.login.form=false das Passwort immer aus")
    void eigenschaftenDerInstanz() {
        ReflectionTestUtils.setField(wege, "emailCode", true);
        ReflectionTestUtils.setField(wege, "formular", false);
        assertTrue(wege.offen(Weg.EMAIL));
        assertFalse(wege.offen(Weg.PASSWORT));
    }

    @Test
    @DisplayName("Karte 3425: gespeichert und wirksam sind zweierlei, jeder Weg nennt, was ihm fehlt")
    void fehlendesJeWeg() {
        when(setup.isEmailLoginEnabledAnywhere()).thenReturn(true);
        when(setup.isPasskeyLoginEnabledAnywhere()).thenReturn(true);
        when(setup.getSystemMailAccountId()).thenReturn(null);
        when(oidc.getActiveConfigs()).thenReturn(List.of());
        ReflectionTestUtils.setField(wege, "formular", false);
        assertEquals(AnmeldeWege.Fehlt.MAILKONTO, wege.fehlt(Weg.EMAIL));
        assertEquals(AnmeldeWege.Fehlt.ANBIETER, wege.fehlt(Weg.OIDC));
        assertEquals(AnmeldeWege.Fehlt.ADRESSE, wege.fehlt(Weg.PASSKEY));
        assertEquals(AnmeldeWege.Fehlt.FORMULAR, wege.fehlt(Weg.PASSWORT));
        for (Weg weg : Weg.values()) {
            assertTrue(wege.gespeichert(weg), weg.name());
            assertFalse(wege.wirkt(weg), weg.name());
        }

        when(setup.getSystemMailAccountId()).thenReturn(1L);
        when(oidc.getActiveConfigs()).thenReturn(List.of(new OidcConfig()));
        when(passkeyAdresse.konfiguriert()).thenReturn(true);
        ReflectionTestUtils.setField(wege, "formular", true);
        for (Weg weg : Weg.values()) {
            assertTrue(wege.wirkt(weg), weg.name());
        }
        assertEquals(AnmeldeWege.Fehlt.MAILMODUL,
                new AnmeldeWegeImpl(setup, anbieter(oidc), anbieter(null), konten, passkeyAdresse).fehlt(Weg.EMAIL));
    }

    @Test
    @DisplayName("Karte 3425: die eingegebene Passkey-Adresse wird geprueft, fremder Host und betroffene Passkeys gemeldet")
    void passkeyAdressePruefen() {
        for (String falsch : new String[] {null, "", "app.example.com", "http://app.example.com", "https://192.0.2.7", "https://app.example.com/pfad"}) {
            assertThrows(IllegalStateException.class, () -> wege.pruefePasskeyAdresse(falsch), falsch);
        }
        when(konten.anzahlPasskeys()).thenReturn(3L);
        when(passkeyAdresse.rpId()).thenReturn("app.example.com");
        assertEquals(new AnmeldeWege.PasskeyPruefung("https://app.example.com", false, 0), wege.pruefePasskeyAdresse(" https://App.example.com/ "));
        assertEquals(3, wege.pruefePasskeyAdresse("https://neu.example.com").betroffen());

        angemeldetUeber(Weg.PASSWORT);
        assertTrue(wege.pruefePasskeyAdresse("https://neu.example.com").andereSeite());
        when(passkeyAdresse.offenUnter(any(), any())).thenReturn(true);
        assertFalse(wege.pruefePasskeyAdresse("https://neu.example.com").andereSeite());
    }

    @Test
    @DisplayName("Alles aus wird abgelehnt, ebenso der eigene Weg; ein anderer Weg darf weg")
    void schalterPruefen() {
        assertThrows(IllegalStateException.class, () -> wege.pruefeSchalter(false, false, false, 1L));
        assertThrows(IllegalStateException.class, () -> wege.pruefeSchalter(false, true, true, null),
                "E-Mail ohne Mailkonto zaehlt nicht, OpenID ohne Anbieter auch nicht");
        assertThrows(IllegalStateException.class, () -> wege.pruefeSchalter(false, false, true, 1L),
                "ohne Sitzungsmerker ist der eigene Weg unbekannt: nichts ausschalten");

        angemeldetUeber(Weg.PASSWORT);
        assertThrows(IllegalStateException.class, () -> wege.pruefeSchalter(false, false, true, 1L), "eigener Weg");
        assertDoesNotThrow(() -> wege.pruefeSchalter(true, false, false, 1L), "OpenID weg, Passwort bleibt");

        angemeldetUeber(Weg.OIDC);
        assertDoesNotThrow(() -> wege.pruefeSchalter(false, false, true, 1L));
        assertDoesNotThrow(() -> wege.pruefeSchalter(true, true, true, 1L), "einschalten geht immer");
    }

    @Test
    @DisplayName("Karte 3443: ohne Formular zaehlt ein eingeschaltetes Passwort nicht als nutzbarer Weg")
    void ohneFormularZaehltPasswortNicht() {
        ReflectionTestUtils.setField(wege, "formular", false);
        angemeldetUeber(Weg.EMAIL);
        assertEquals(EnumSet.of(Weg.OIDC), wege.nutzbar());
        assertThrows(IllegalStateException.class, () -> wege.pruefeSchalter(true, false, false, null), "OpenID ist der letzte Weg");

        when(oidc.getActiveConfigs()).thenReturn(List.of());
        assertEquals(EnumSet.noneOf(Weg.class), wege.nutzbar());
        assertDoesNotThrow(() -> wege.pruefeSchalter(true, true, true, null), "war schon keiner nutzbar, bleibt das Speichern moeglich");
    }

    @Test
    @DisplayName("Der letzte Anbieter bleibt, solange OpenID der einzige nutzbare oder der eigene Weg ist")
    void anbieterPruefen() {
        assertDoesNotThrow(() -> wege.pruefeAnbieter(1));
        assertThrows(IllegalStateException.class, () -> wege.pruefeAnbieter(0), "ohne Sitzungsmerker");
        angemeldetUeber(Weg.OIDC);
        assertThrows(IllegalStateException.class, () -> wege.pruefeAnbieter(0));
        angemeldetUeber(Weg.PASSWORT);
        assertDoesNotThrow(() -> wege.pruefeAnbieter(0), "Passwort bleibt nutzbar");

        when(setup.isPasswordManagementDisabledAnywhere()).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> wege.pruefeAnbieter(0), "OpenID waere der einzige Weg");
        when(setup.isOidcLoginDisabledAnywhere()).thenReturn(true);
        assertDoesNotThrow(() -> wege.pruefeAnbieter(0), "OpenID ist schon aus: der Anbieter darf weg");
    }

    @Test
    @DisplayName("Notzugang: nur mit der Eigenschaft und nur fuer ein ROOT-Konto")
    void notzugang() {
        MyUserEntity root = new MyUserEntity();
        root.addRole("ROOT");
        MyUserEntity user = new MyUserEntity();
        user.addRole("USER");
        when(konten.findByUsername("root")).thenReturn(root);
        when(konten.findByUsername("user")).thenReturn(user);

        assertFalse(wege.notzugang());
        assertFalse(wege.notzugangFuer("root"), "ohne Eigenschaft nie");
        ReflectionTestUtils.setField(wege, "notzugang", true);
        assertTrue(wege.notzugang());
        assertTrue(wege.notzugangFuer("root"));
        assertFalse(wege.notzugangFuer("user"));
        assertFalse(wege.notzugangFuer("niemand"));
        assertFalse(wege.notzugangFuer(null));
    }

    @Test
    @DisplayName("Der Erfolgshandler merkt sich den Weg: OIDC am Token, E-Mail am Attribut des Controllers, sonst Passwort")
    void wegDerAnmeldung() {
        MockHttpServletRequest r = new MockHttpServletRequest();
        assertEquals(Weg.PASSWORT, PlaintextAuthenticationSuccessHandler.weg(r, new TestingAuthenticationToken("a", "b")));
        assertEquals(Weg.OIDC, PlaintextAuthenticationSuccessHandler.weg(r, mock(OAuth2AuthenticationToken.class)));
        assertEquals(Weg.EMAIL, PlaintextAuthenticationSuccessHandler.weg(r, mock(OneTimeTokenAuthentication.class)));
        r.setAttribute(AnmeldeWege.SESSION_WEG, Weg.EMAIL);
        assertEquals(Weg.EMAIL, PlaintextAuthenticationSuccessHandler.weg(r, new TestingAuthenticationToken("a", "b")));
        r.setAttribute(AnmeldeWege.SESSION_WEG, Weg.PASSKEY);
        assertEquals(Weg.PASSKEY, PlaintextAuthenticationSuccessHandler.weg(r, new TestingAuthenticationToken("a", "b")));
        Set<Weg> alle = EnumSet.allOf(Weg.class);
        assertEquals(4, alle.size());
    }

    @Test
    @DisplayName("Teil 2: Passkey ist offen mit Schalter und Adresse, zaehlt aber nie als nutzbarer Weg")
    void passkeyOffenAberNieNutzbar() {
        assertFalse(wege.offen(Weg.PASSKEY), "nach dem Update aus");
        when(setup.isPasskeyLoginEnabledAnywhere()).thenReturn(true);
        assertFalse(wege.offen(Weg.PASSKEY), "ohne Adresse bleibt der Weg aus");
        when(passkeyAdresse.konfiguriert()).thenReturn(true);
        when(passkeyAdresse.rpId()).thenReturn("app.example");
        assertTrue(wege.offen(Weg.PASSKEY));
        assertEquals("app.example", wege.passkeyAdresse());
        assertFalse(wege.nutzbar().contains(Weg.PASSKEY));

        angemeldetUeber(Weg.PASSWORT);
        assertThrows(IllegalStateException.class, () -> wege.pruefeSchalter(false, false, false, 1L),
                "Passkey allein haelt niemanden drin: alle anderen aus wird abgelehnt");
        assertDoesNotThrow(() -> wege.pruefeSchalter(true, false, false, 1L), "der Passkey-Schalter darf immer aus");
    }

    /** Karte 3425: the page names exactly the accounts the sign-in refuses; the passkey stays open for them. */
    @Test
    void ausgenommenNachDerRegelDerAnmeldung() {
        MyUserEntity k = new MyUserEntity();
        k.setId(5L);
        k.setUsername("nur@example.com");
        k.setMandat("alpha");
        k.setPasswordless(true);
        when(konten.findByPasswordlessTrueAndGesperrtFalseOrderByUsername()).thenReturn(List.of(k));
        assertEquals(List.of(new AnmeldeWege.Konto(5, "nur@example.com", "alpha")), wege.ausgenommen(Weg.EMAIL));
        assertEquals(List.of(), wege.ausgenommen(Weg.PASSKEY));
    }
}
