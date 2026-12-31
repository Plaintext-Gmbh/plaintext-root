/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.flyway;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: role and foreign number (Karte 3173) of {@code flyway.html}. */
class FlywaySeiteTest {

    private static final String SEITE = "/flyway.html";

    private final FlywayService service = mock(FlywayService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        var beans = new StaticListableBeanFactory();
        var tabellen = new Tabellen(beans.getBeanProvider(TableStateStore.class), beans.getBeanProvider(TableStateOwner.class), new MockHttpServletRequest());
        mvc = MockMvcBuilders.standaloneSetup(new FlywaySeite(service, security, tabellen)).setViewResolvers((name, sprache) ->
                name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, anfrage, antwort) -> { }).build();
        when(service.infoFromDatabase()).thenReturn(List.of(eintrag(5)));
    }

    private static FlywaySchemaHistory eintrag(int rang) {
        FlywaySchemaHistory e = new FlywaySchemaHistory();
        e.setInstalledRank(rang);
        return e;
    }

    private Meldung loesche(String rang) throws Exception {
        return (Meldung) mvc.perform(post(SEITE).param("aktion", "loeschen").param("rang", rang)).andExpect(redirectedUrl(SEITE))
                .andReturn().getFlashMap().get("meldung");
    }

    @Test
    void nurRootSiehtUndLoescht() throws Exception {
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        mvc.perform(get(SEITE)).andExpect(status().isForbidden());
        mvc.perform(post(SEITE).param("aktion", "loeschen").param("rang", "5")).andExpect(status().isForbidden());
        mvc.perform(post(SEITE).param("aktion", "tabelle")).andExpect(status().isForbidden());
        verify(service, never()).deleteHistoryEntry(any());
    }

    @Test
    void loeschtNurWasInDerListeSteht() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        assertTrue(loesche("999").fehler());
        verify(service, never()).deleteHistoryEntry(any());

        when(service.infoFromDatabase()).thenReturn(List.of(eintrag(5)), List.of());
        assertEquals("Migrationseintrag gelöscht", loesche("5").titel());
        verify(service).deleteHistoryEntry(5);
        assertTrue(loesche("5").fehler(), "zweiter Klick");
    }

    @Test
    void einMisslungenesLoeschenWirdGemeldet() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        assertEquals("Der Migrationseintrag wurde nicht gelöscht.", loesche("5").titel());
    }
}
