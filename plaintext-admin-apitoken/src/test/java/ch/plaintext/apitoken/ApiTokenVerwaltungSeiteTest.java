/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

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

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: roles, tenant and foreign ids (Karte 3173) of the two lists of API tokens. */
class ApiTokenVerwaltungSeiteTest {

    private static final String ADMIN = "/admin-api-token.html";
    private static final String ROOT = "/root-api-token.html";

    private final ApiTokenService service = mock(ApiTokenService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        var beans = new StaticListableBeanFactory();
        var tabellen = new Tabellen(beans.getBeanProvider(TableStateStore.class), beans.getBeanProvider(TableStateOwner.class), new MockHttpServletRequest());
        mvc = MockMvcBuilders.standaloneSetup(new ApiTokenVerwaltungSeite(service, security, tabellen)).setViewResolvers((name, sprache) ->
                name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, anfrage, antwort) -> { }).build();
        when(security.getMandat()).thenReturn("default");
        when(service.getAllTokensByMandat("default")).thenReturn(List.of(token(1, "default")));
        when(service.getAllTokensAllMandats()).thenReturn(List.of(token(1, "default"), token(2, "anderes")));
    }

    private void rolle(String rolle) {
        when(security.ifGranted(rolle)).thenReturn(true);
    }

    private static ApiToken token(long id, String mandat) {
        ApiToken t = new ApiToken();
        t.setId(id);
        t.setMandat(mandat);
        t.setExpiresAt(LocalDateTime.now().plusDays(3));
        return t;
    }

    private Tabellen.Sicht<?> tabelle(String adresse) throws Exception {
        return (Tabellen.Sicht<?>) mvc.perform(get(adresse)).andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("tabelle");
    }

    private Meldung invalidiere(String adresse, String id) throws Exception {
        return (Meldung) mvc.perform(post(adresse).param("aktion", "invalidieren").param("id", id)).andExpect(redirectedUrl(adresse))
                .andReturn().getFlashMap().get("meldung");
    }

    @Test
    void adminSiehtUndInvalidiertNurSeinMandat() throws Exception {
        rolle("ROLE_ADMIN");
        assertThat(tabelle(ADMIN).blatt().zeilen()).hasSize(1);
        assertThat(tabelle(ADMIN).spalten()).noneMatch(s -> s.schluessel().equals("mandat"));

        assertThat(invalidiere(ADMIN, "2").fehler()).isTrue();
        verify(service, never()).invalidateTokenByAdmin(any(), any());

        assertThat(invalidiere(ADMIN, "1").fehler()).isFalse();
        verify(service).invalidateTokenByAdmin(1L, "default");
    }

    @Test
    void dieSeiteAllerMandateIstNurFuerRoot() throws Exception {
        rolle("ROLE_ADMIN");
        mvc.perform(get(ROOT)).andExpect(status().isForbidden());
        mvc.perform(post(ROOT).param("aktion", "invalidieren").param("id", "1")).andExpect(status().isForbidden());
        mvc.perform(post(ROOT).param("aktion", "tabelle")).andExpect(status().isForbidden());
        verify(service, never()).invalidateTokenByRoot(any());

        rolle("ROLE_ROOT");
        assertThat(tabelle(ROOT).blatt().zeilen()).hasSize(2);
        assertThat(tabelle(ROOT).spalten()).anyMatch(s -> s.schluessel().equals("mandat"));
        assertThat(invalidiere(ROOT, "2").fehler()).isFalse();
        verify(service).invalidateTokenByRoot(2L);
    }

    @Test
    void ohneRolleGibtEsNichts() throws Exception {
        mvc.perform(get(ADMIN)).andExpect(status().isForbidden());
        mvc.perform(post(ADMIN).param("aktion", "invalidieren").param("id", "1")).andExpect(status().isForbidden());
        verify(service, never()).invalidateTokenByAdmin(any(), any());
    }

    @Test
    void ohneMandatIstDieListeLeer() throws Exception {
        rolle("ROLE_ADMIN");
        when(security.getMandat()).thenReturn(null);
        mvc.perform(get(ADMIN)).andExpect(status().isOk()).andExpect(model().attribute("leer", true));
        verify(service, never()).getAllTokensByMandat(any());
    }

    @Test
    void zweiterKlickMeldetDassDerEintragWegIst() throws Exception {
        rolle("ROLE_ADMIN");
        when(service.getAllTokensByMandat("default")).thenReturn(List.of(token(1, "default")), List.of());
        assertThat(invalidiere(ADMIN, "1").fehler()).isFalse();
        assertThat(invalidiere(ADMIN, "1").titel()).startsWith("Eintrag nicht gefunden");
        verify(service).invalidateTokenByAdmin(1L, "default");
    }
}
