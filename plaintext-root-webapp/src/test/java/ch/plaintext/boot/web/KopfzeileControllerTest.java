/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.I18nProvider;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.oberflaeche.TopbarJeMandat;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KopfzeileControllerTest {

    /** Same methods as the bean of the notifications module. */
    public static class Glocke {
        final List<Object> gelesen = new ArrayList<>();

        public void markiereGelesen(Long id) {
            gelesen.add(id);
        }

        public void markiereAlleGelesen() {
            gelesen.add("alle");
        }
    }

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final UserPreferencesBackingBean einstellungen = mock(UserPreferencesBackingBean.class);
    private final I18nProvider i18n = mock(I18nProvider.class);
    private final SeitenHuelle huelle = mock(SeitenHuelle.class);
    private final TopbarJeMandat topbar = mock(TopbarJeMandat.class);
    private final KopfzeileController controller = new KopfzeileController(security, einstellungen,
            new StaticListableBeanFactory(java.util.Map.of("i18n", i18n)).getBeanProvider(I18nProvider.class), huelle, topbar);

    @Test
    void spracheNurAusDerListe() {
        when(i18n.getAvailableLanguages()).thenReturn(List.of("de", "fr"));
        MockHttpServletResponse antwort = new MockHttpServletResponse();

        controller.sprache("fr", antwort);
        assertThrows(ResponseStatusException.class, () -> controller.sprache("xx", antwort));

        verify(einstellungen).setLanguage("fr");
        verify(einstellungen, never()).setLanguage("xx");
        assertEquals("true", antwort.getHeader("HX-Refresh"));
    }

    @Test
    void mandantUndImpersonationGehenAnDenDienst() {
        controller.mandat("beta");
        controller.impersonationBeenden(new MockHttpServletResponse());

        verify(security).switchActiveMandat("beta");
        verify(security).stopImpersonation();
        verify(einstellungen, never()).setLanguage(any());
    }

    @Test
    void obereLeisteNurMitRecht() {
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> controller.topbar(false)).getStatusCode().value());
        verify(topbar, never()).setze(false);

        when(topbar.isSetzbar()).thenReturn(true);
        controller.topbar(false);
        verify(topbar).setze(false);
    }

    @Test
    void glockeEinzelnUndAlle() {
        assertThrows(ResponseStatusException.class, () -> controller.gelesen(null));
        Glocke glocke = new Glocke();
        when(huelle.glocke()).thenReturn(glocke);

        controller.gelesen(7L);
        controller.gelesen(null);

        assertEquals(List.of(7L, "alle"), glocke.gelesen);
    }
}
