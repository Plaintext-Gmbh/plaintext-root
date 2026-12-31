/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.oberflaeche.FarbeJeMandat;
import ch.plaintext.boot.plugins.jsf.oberflaeche.TopbarJeMandat;
import ch.plaintext.boot.plugins.jsf.userprofile.ThemeColorProvider;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.entity.BrandingLogo;
import ch.plaintext.settings.repository.BrandingLogoRepository;
import ch.plaintext.settings.service.BrandingService;
import ch.plaintext.settings.service.SetupConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Karte 3448: both pages «Einstellungen» write only what changed, and only for those who may. */
class EinstellungsSeitenTest {

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final ISettingsService settings = mock(ISettingsService.class);
    private final BrandingLogoRepository logos = mock(BrandingLogoRepository.class);
    private final TopbarJeMandat topbar = mock(TopbarJeMandat.class);
    private final FarbeJeMandat farbe = mock(FarbeJeMandat.class);
    private final SetupConfigService setup = mock(SetupConfigService.class);
    private final Schluessel schluessel = mock(Schluessel.class);
    private final RedirectAttributes ziel = new RedirectAttributesModelMap();
    private final AdminEinstellungenSeite admin = new AdminEinstellungenSeite(topbar, farbe, mock(ThemeColorProvider.class),
            mock(UserPreferencesBackingBean.class), new BrandingService(logos, settings), mock(BrandingBean.class), security);
    private final SetupSeite root = new SetupSeite(security, mock(AnmeldeSchalter.class), setup, settings, schluessel);

    @BeforeEach
    void aufbau() {
        when(security.getMandat()).thenReturn("alpha");
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(topbar.isSetzbar()).thenReturn(true);
    }

    private Meldung hinweis() {
        return (Meldung) ziel.getFlashAttributes().get(SetupSeite.HINWEIS);
    }

    @Test
    void ohneRechtGesperrt() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        assertThrows(ResponseStatusException.class, root::nurRoot);
        for (Runnable r : List.<Runnable>of(() -> admin.fusszeile(Map.of("footerText", "x"), ziel), () -> admin.sprache(Map.of(), ziel),
                () -> admin.logoEntfernen("light", ziel), () -> admin.logoSpeichern("light", 100, 40, null, ziel))) {
            assertThrows(ResponseStatusException.class, r::run);
        }
        verifyNoInteractions(settings, logos);
        when(topbar.isSetzbar()).thenReturn(false);
        assertThrows(ResponseStatusException.class, admin::nurVerwalter);
    }

    /** What «global» sets keeps counting for the tenant. */
    @Test
    void unveraendertSchreibtNichts() {
        admin.speichern(Map.of("war_farbe", "blue", "farbe", "blue", "hex", "#123456", "war_topbar", "true", "topbar", "true", "war_eigeneErlaubt", "false"), ziel);
        verify(farbe, never()).setzeFarbe(any());
        verify(farbe, never()).setzeEigeneErlaubt(anyBoolean());
        verify(topbar, never()).setze(anyBoolean());
        admin.fusszeile(Map.of("war_footerText", "Fuss", "footerText", "Fuss", "war_showVersion", "true", "showVersion", "true",
                "war_showRootVersion", "false", "war_showBuildTimestamp", "false"), ziel);
        admin.sprache(Map.of("war_i18nEnabled", "false", "war_i18nIcon", "pi pi-fremd", "i18nIcon", "pi pi-fremd"), ziel);
        root.menue(Map.of("war_menueAlphabetisch", "false"), ziel);
        root.sitzungen(Map.of("war_sessionTrackingEnabled", "true", "sessionTrackingEnabled", "true"), ziel);
        verifyNoInteractions(settings, setup);
    }

    @Test
    void geaendertSchreibtNurDiesesFeld() {
        admin.speichern(Map.of("war_farbe", "blue", "farbe", "eigene", "hex", "#123456", "war_topbar", "false", "war_eigeneErlaubt", "false"), ziel);
        verify(farbe).setzeFarbe("#123456");
        verify(farbe, never()).setzeEigeneErlaubt(anyBoolean());
        verify(topbar, never()).setze(anyBoolean());

        admin.fusszeile(Map.of("war_footerText", "Fuss", "footerText", "", "war_showVersion", "true", "showVersion", "true",
                "war_showRootVersion", "false", "war_showBuildTimestamp", "false"), ziel);
        verify(settings).setSetting(eq("branding.footer.text"), eq("alpha"), eq(""), eq("STRING"), any());
        root.menue(Map.of("war_menueAlphabetisch", "false", "menueAlphabetisch", "true"), ziel);
        verify(settings).setSetting(eq("menue.alphabetisch"), eq("global"), eq("true"), eq("BOOLEAN"), any());
        verifyNoMoreInteractions(settings);
        root.sitzungen(Map.of("war_sessionTrackingEnabled", "true"), ziel);
        verify(setup).speichereAppweit(eq("alpha"), any());
    }

    @Test
    void logoMasseUndDateiZusammen() {
        admin.logoSpeichern("light", 501, 40, null, ziel);
        assertTrue(hinweis().fehler());
        when(logos.findByMandatAndTheme("alpha", "light")).thenReturn(Optional.empty());
        admin.logoSpeichern("light", 100, 40, null, ziel);
        assertTrue(hinweis().fehler(), "ohne Logo keine Masse");
        verify(logos, never()).save(any());
        admin.logoSpeichern("light", 100, 40, new MockMultipartFile("datei", "l.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D', 'R'}), ziel);
        verify(logos).save(argThat((BrandingLogo l) -> l.getLogoWidth() == 100 && l.getLogoHeight() == 40 && "alpha".equals(l.getMandat())));
        assertThrows(ResponseStatusException.class, () -> admin.logoEntfernen("../x", ziel));
    }

    /** Neither the message nor the redisplayed dialog carries the value, whatever failed. */
    @Test
    void geheimnisNieInDerMeldung() {
        var eingabe = new Schluessel.Eingabe("", "", "mail.passwort", "alpha", "STRING", "geheim-4711", "", false, "", "", false);
        doThrow(new IllegalArgumentException("Detail: geheim-4711")).when(schluessel).speichere(any());
        when(schluessel.setzeGeheimnis(any(), any(), any())).thenThrow(new IllegalStateException("Kein Wert angegeben"));
        root.eintragSpeichern(eingabe, ziel);
        assertEquals("Speichern fehlgeschlagen", hinweis().text());
        assertFalse(ziel.getFlashAttributes().toString().contains("geheim-4711"));
        root.geheimnis("files", "passwort", "geheim-4711", ziel);
        assertFalse(ziel.getFlashAttributes().toString().contains("geheim-4711"));
        assertEquals("files", ziel.getFlashAttributes().get("speicher"));
    }
}
