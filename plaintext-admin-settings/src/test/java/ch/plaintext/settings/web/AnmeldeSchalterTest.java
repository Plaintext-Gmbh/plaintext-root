/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.SystemMailAccount;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.anmeldung.AnmeldeWege.Fehlt;
import ch.plaintext.anmeldung.AnmeldeWege.PasskeyPruefung;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.PasswortWegAusEvent;
import ch.plaintext.settings.RootUserToggleEvent;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.repository.SetupConfigRepository;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.settings.web.AnmeldeSchalter.Schalter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Karten 3388, 3425, 3448: the switches of the ways, for the whole application, only for ROOT, and only what changed. */
class AnmeldeSchalterTest {

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final SetupConfigRepository repository = mock(SetupConfigRepository.class);
    private final AnmeldeWege wege = mock(AnmeldeWege.class);
    private final SystemMailSender sender = mock(SystemMailSender.class);
    private final ISettingsService settings = mock(ISettingsService.class);
    private final ApplicationEventPublisher ereignisse = mock(ApplicationEventPublisher.class);
    private final SetupConfig alpha = zeile("alpha");
    private final SetupConfig standard = zeile("default");
    private AnmeldeSchalter schalter;

    private static SetupConfig zeile(String mandat) {
        SetupConfig config = new SetupConfig();
        config.setMandat(mandat);
        return config;
    }

    @SuppressWarnings("unchecked")
    static <T> ObjectProvider<T> anbieter(T wert) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(wert);
        return p;
    }

    @BeforeEach
    void aufbau() {
        ObjectProvider<AnmeldeWege> w = anbieter(wege);
        ObjectProvider<SystemMailSender> s = anbieter(sender);
        schalter = new AnmeldeSchalter(security, new SetupConfigService(repository), settings, ereignisse, w, s, false);
        when(security.getMandat()).thenReturn("alpha");
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(repository.findByMandat("alpha")).thenReturn(Optional.of(alpha));
        when(repository.findByMandat("default")).thenReturn(Optional.of(standard));
        when(repository.findAll()).thenReturn(List.of(alpha, standard));
        when(repository.save(any())).thenAnswer(a -> a.getArgument(0));
        when(sender.listGlobalAccounts()).thenReturn(List.of(new SystemMailAccount(7L, "Versand", "post@example.com")));
        when(wege.wirkt(any())).thenReturn(true);
        when(wege.gespeichert(Weg.PASSWORT)).thenReturn(true);
        when(wege.gespeichert(Weg.OIDC)).thenReturn(true);
    }

    /** What the page showed, and what the person changed. */
    private static Eingaben eingaben(String... geaendert) {
        Map<String, String> m = new HashMap<>(Map.of("war_oidcAutoRedirect", "", "oidcAutoRedirect", "", "war_totpEnabled", "false",
                "war_systemMailAccountId", "", "systemMailAccountId", "", "war_rootUserEnabled", "false"));
        for (int i = 0; i < geaendert.length; i += 2) {
            m.put(geaendert[i], geaendert[i + 1]);
        }
        return new Eingaben(m);
    }

    @Test
    void ohneRootWirdJedeAktionAbgelehnt() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        for (Runnable r : List.<Runnable>of(() -> schalter.schalte(Schalter.PASSWORT, false), () -> schalter.vergiss(Schalter.OIDC),
                () -> schalter.mitMailkonto(Schalter.EMAIL, 7L), () -> schalter.passkeyMitAdresse("https://a.example.com", null),
                () -> schalter.weitere(eingaben("totpEnabled", "true")))) {
            assertThrows(AccessDeniedException.class, r::run);
        }
        verify(repository, never()).save(any());
        verifyNoInteractions(settings, ereignisse);
    }

    @Test
    void unveraendertSchreibtNichts() {
        schalter.weitere(eingaben());
        verify(repository, never()).save(any());
        verifyNoInteractions(ereignisse);
    }

    @Test
    void geaendertSchreibtNurDiesesFeldInJederZeile() {
        standard.setOidcAutoRedirectConfigId(9L); // somebody else's change after the page was drawn
        schalter.weitere(eingaben("totpEnabled", "true"));
        assertTrue(alpha.isTotpEnabled() && standard.isTotpEnabled());
        assertEquals(9L, standard.getOidcAutoRedirectConfigId());
        assertNull(standard.getSystemMailAccountId());
        verifyNoInteractions(ereignisse);
    }

    @Test
    void auswahlenWerdenGeprueft() {
        schalter.weitere(eingaben("systemMailAccountId", "7", "oidcAutoRedirect", "3"));
        assertEquals(7L, standard.getSystemMailAccountId());
        assertTrue(standard.isOidcAutoRedirectEnabled());
        assertEquals(3L, alpha.getOidcAutoRedirectConfigId());
        assertThrows(IllegalStateException.class, () -> schalter.weitere(eingaben("systemMailAccountId", "8")));
        assertThrows(IllegalStateException.class, () -> schalter.weitere(eingaben("oidcAutoRedirect", "x")));
    }

    /** Karte 3243. */
    @Test
    void abgelehnteLoeschungDesRootBenutzersSpeichertNichts() {
        standard.setRootUserEnabled(true);
        doThrow(new IllegalStateException("abgelehnt")).when(ereignisse).publishEvent(any(RootUserToggleEvent.class));
        assertThrows(IllegalStateException.class, () -> schalter.weitere(eingaben("war_rootUserEnabled", "true", "totpEnabled", "true")));
        assertTrue(standard.isRootUserEnabled());
        verify(repository, never()).save(any());
    }

    @Test
    void schalterWirktSofortInJederZeile() {
        assertTrue(schalter.schalte(Schalter.RESET, true));
        assertTrue(alpha.isPasswordResetLinkEnabled() && standard.isPasswordResetLinkEnabled());
        assertFalse(alpha.isSelfRegistrationEnabled());
    }

    @Test
    void letzterWegBleibt() {
        doThrow(new IllegalStateException("Mindestens ein Anmeldeweg muss nutzbar bleiben.")).when(wege).pruefeSchalter(false, false, true, null);
        assertThrows(IllegalStateException.class, () -> schalter.schalte(Schalter.PASSWORT, false));
        verify(repository, never()).save(any());
        verifyNoInteractions(ereignisse);
    }

    /** Karte 3393: «angemeldet bleiben» ends before the switch is stored; another switch ends nothing. */
    @Test
    void passwortAusBeendetGemerkteAnmeldungen() {
        schalter.schalte(Schalter.OIDC, false);
        schalter.schalte(Schalter.PASSWORT, true);
        verifyNoInteractions(ereignisse);
        clearInvocations(repository);
        schalter.schalte(Schalter.PASSWORT, false);
        InOrder reihenfolge = inOrder(ereignisse, repository);
        reihenfolge.verify(ereignisse).publishEvent(any(PasswortWegAusEvent.class));
        reihenfolge.verify(repository, atLeastOnce()).save(any());
        assertFalse(standard.isPasswordManagementEnabled());
    }

    @Test
    void emailOhneMailkontoFragtAmSchalter() {
        when(wege.fehlt(Weg.EMAIL)).thenReturn(Fehlt.MAILKONTO);
        assertNull(schalter.hinweis(Schalter.EMAIL, null), "vor dem Versuch kein Hinweis");
        assertFalse(schalter.schalte(Schalter.EMAIL, true));
        assertEquals("MAILKONTO", schalter.hinweis(Schalter.EMAIL, "EMAIL"));
        assertThrows(IllegalStateException.class, () -> schalter.mitMailkonto(Schalter.EMAIL, null), "Pflichtfeld");
        assertThrows(IllegalStateException.class, () -> schalter.mitMailkonto(Schalter.EMAIL, 8L), "nicht in der Auswahl");
        verify(repository, never()).save(any());
        schalter.mitMailkonto(Schalter.EMAIL, 7L);
        verify(wege).pruefeSchalter(true, true, true, 7L);
        assertEquals(Boolean.TRUE, standard.getEmailLoginEnabled());
        assertEquals(7L, alpha.getSystemMailAccountId());
    }

    @Test
    void gespeichertAberOhneWirkung() {
        when(wege.fehlt(Weg.OIDC)).thenReturn(Fehlt.ANBIETER);
        when(wege.wirkt(Weg.OIDC)).thenReturn(false);
        assertFalse(schalter.wirkt(Schalter.OIDC));
        assertEquals("ANBIETER", schalter.hinweis(Schalter.OIDC, null));
        assertTrue(schalter.wartet(Schalter.OIDC));
        schalter.vergiss(Schalter.OIDC);
        assertFalse(standard.isOidcLoginEnabled() || alpha.isOidcLoginEnabled());
    }

    /** Another host or existing passkeys need a second click on exactly this result. */
    @Test
    void passkeyAdresseWirdBestaetigt() {
        PasskeyPruefung a = new PasskeyPruefung("https://a.example.com", true, 2);
        when(wege.pruefePasskeyAdresse("https://a.example.com")).thenReturn(a);
        when(wege.pruefePasskeyAdresse("https://b.example.com")).thenReturn(new PasskeyPruefung("https://b.example.com", true, 2));
        assertEquals(2, schalter.passkeyMitAdresse("https://a.example.com", null).betroffen());
        assertEquals("https://b.example.com", schalter.passkeyMitAdresse("https://b.example.com", a.toString()).origin(), "andere Adresse, neue Rückfrage");
        verifyNoInteractions(settings);
        verify(repository, never()).save(any());
        assertNull(schalter.passkeyMitAdresse("https://a.example.com", a.toString()));
        verify(settings).setSetting(eq("login.passkey.adresse"), eq("global"), eq("https://a.example.com"), eq("STRING"), any());
        assertTrue(standard.isPasskeyLoginEnabled() && alpha.isPasskeyLoginEnabled());
    }

    /** Karte 3426. */
    @Test
    void adresseWaehltNurEinVorhandenesMailkonto() {
        for (String ohneWirkung : new String[]{null, "", "9", "x", "-1", "99999999999999999999"}) {
            assertNull(schalter.vorwahl(ohneWirkung), ohneWirkung);
        }
        assertEquals(7L, schalter.vorwahl("7"));
    }

    /** Karte 3425: names of accounts only for ROOT, and only while the way is on. */
    @Test
    void ausgenommeneKontenNurFuerRootUndNurWennAn() {
        when(wege.ausgenommen(Weg.EMAIL)).thenReturn(List.of(new AnmeldeWege.Konto(5, "nur@example.com", "alpha")));
        assertEquals(1, schalter.ausgenommen(Schalter.EMAIL).size());
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        assertTrue(schalter.ausgenommen(Schalter.EMAIL).isEmpty());
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(wege.wirkt(Weg.EMAIL)).thenReturn(false);
        assertTrue(schalter.ausgenommen(Schalter.EMAIL).isEmpty());
    }

    /** Karte 3388: the page shows what counts for the whole application, not the row of the own tenant. */
    @Test
    void appweitGelesen() {
        standard.setTotpEnabled(true);
        standard.setSessionTrackingEnabled(false);
        when(repository.findFirstByTotpEnabledTrue()).thenReturn(Optional.of(standard));
        when(repository.findFirstBySessionTrackingEnabledFalse()).thenReturn(Optional.of(standard));
        SetupConfig app = new SetupConfigService(repository).appweit();
        assertTrue(app.isTotpEnabled() && app.isPasswordManagementEnabled());
        assertFalse(app.isSessionTrackingEnabled(), "eine Zeile aus = aus");
    }
}
