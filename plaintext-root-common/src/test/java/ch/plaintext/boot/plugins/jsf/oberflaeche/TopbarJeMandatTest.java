/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.settings.ISettingsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3282: the bar disappears only for whoever can do without it, and only the administration switches it. */
class TopbarJeMandatTest {

    private static final String KEY = "oberflaeche.topbar";

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final ISettingsService settings = mock(ISettingsService.class);
    private final Oberflaeche oberflaeche = new Oberflaeche();
    private final TopbarJeMandat topbar = mit(Map.of("settings", settings));

    private TopbarJeMandat mit(Map<String, Object> beans) {
        return new TopbarJeMandat(security, new StaticListableBeanFactory(beans).getBeanProvider(ISettingsService.class), oberflaeche);
    }

    @BeforeEach
    void ausgeschaltetInAlpha() {
        when(security.getMandat()).thenReturn("alpha");
        when(settings.getString(KEY, "alpha")).thenReturn("false");
    }

    @AfterEach
    void aufraeumen() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void nurDerEigeneMandantBlendetAus() {
        assertFalse(topbar.isSichtbar());
        when(security.getMandat()).thenReturn("beta");
        assertTrue(topbar.isSichtbar());
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "", "nein", "0"})
    void nurFalseBlendetAus(String wert) {
        when(settings.getString(KEY, "alpha")).thenReturn(wert);
        assertTrue(topbar.isSichtbar());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_ADMIN", "ROLE_ROOT", "KASSE"})
    void werDasMenueBrauchtBehaeltSie(String rolle) {
        oberflaeche.setTopbarRollen(List.of("KASSE"));
        when(security.ifGranted(rolle)).thenReturn(true);
        assertTrue(topbar.isSichtbar());
    }

    @Test
    void rolleOhneKonfigurationBehaeltSieNicht() {
        when(security.ifGranted("KASSE")).thenReturn(true);
        assertFalse(topbar.isSichtbar());
    }

    @Test
    void alsAnderePersonOderMitMehrerenMandantenBleibtSie() {
        when(security.isImpersonating()).thenReturn(true);
        assertTrue(topbar.isSichtbar());
        when(security.isImpersonating()).thenReturn(false);
        when(security.isCanSwitchMandat()).thenReturn(true);
        assertTrue(topbar.isSichtbar());
    }

    @Test
    void unlesbareEinstellungLaesstSieStehen() {
        when(settings.getString(KEY, "alpha")).thenThrow(new IllegalStateException("db"));
        assertTrue(topbar.isSichtbar());
        assertTrue(mit(Map.of()).isSichtbar());
    }

    @Test
    void eineEntscheidungJeAnfrage() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        topbar.isSichtbar();
        assertFalse(topbar.isSichtbar());
        verify(settings, times(1)).getString(KEY, "alpha");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        topbar.isSichtbar();
        verify(settings, times(2)).getString(KEY, "alpha");
    }

    @Test
    void adminSetztDenEigenenMandanten() {
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        topbar.setze(false);
        verify(settings).setSetting(eq(KEY), eq("alpha"), eq("false"), eq("BOOLEAN"), anyString());
    }

    @Test
    void ohneRechtWirdNichtsGesetzt() {
        oberflaeche.setTopbarRollen(List.of("KASSE"));
        when(security.ifGranted("KASSE")).thenReturn(true);
        assertThrows(AccessDeniedException.class, () -> topbar.setze(true));

        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        when(security.getMandat()).thenReturn("global");
        assertThrows(AccessDeniedException.class, () -> topbar.setze(false), "der Wert für alle gehört ROOT");
        verify(settings, never()).setSetting(any(), any(), any(), any(), any());

        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        topbar.setze(false);
        verify(settings).setSetting(eq(KEY), eq("global"), eq("false"), eq("BOOLEAN"), anyString());
        assertEquals(false, mit(Map.of()).isSetzbar());
    }
}
