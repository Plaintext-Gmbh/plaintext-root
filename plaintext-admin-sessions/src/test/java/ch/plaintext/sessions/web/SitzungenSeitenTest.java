/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.sessions.entity.UserSession;
import ch.plaintext.sessions.model.SessionAttribute;
import ch.plaintext.sessions.repository.UserSessionRepository;
import ch.plaintext.sessions.service.HttpSessionRegistry;
import ch.plaintext.sessions.service.SessionAuditServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.ModelMap;
import org.springframework.web.servlet.view.RedirectView;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: roles, tenant, foreign rows and the own session on {@code sessions.html} and {@code sessioninsights.html}. */
class SitzungenSeitenTest {

    private static final String LISTE = "/sessions.html";
    private static final String INHALT = "/sessioninsights.html";

    private final SessionAuditServiceImpl service = mock(SessionAuditServiceImpl.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final UserSessionRepository repository = mock(UserSessionRepository.class);
    private final HttpSessionRegistry registry = mock(HttpSessionRegistry.class);
    private final MockHttpSession eigene = new MockHttpSession();
    private MockMvc mvc;

    @BeforeEach
    void seiten() {
        var beans = new StaticListableBeanFactory();
        var tabellen = new Tabellen(beans.getBeanProvider(TableStateStore.class), beans.getBeanProvider(TableStateOwner.class), new MockHttpServletRequest());
        mvc = MockMvcBuilders.standaloneSetup(new SitzungenSeite(service, security, tabellen), new SitzungsInhaltSeite(repository, registry, security, tabellen))
                .setViewResolvers((name, sprache) -> name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, anfrage, antwort) -> { }).build();
        when(security.getMandat()).thenReturn("default");
        when(service.getActiveSessionsByMandat("default")).thenReturn(List.of(sitzung(1, "fremd"), sitzung(3, eigene.getId())));
        when(service.getAllActiveSessions()).thenReturn(List.of(sitzung(1, "fremd"), sitzung(2, "anderes-mandat"), sitzung(3, eigene.getId())));
        when(repository.findAllByActive(true)).thenReturn(List.of(sitzung(1, "fremd"), sitzung(3, eigene.getId())));
    }

    private void rolle(String rolle) {
        when(security.ifGranted(rolle)).thenReturn(true);
    }

    private static UserSession sitzung(long id, String sessionId) {
        UserSession s = new UserSession();
        s.setId(id);
        s.setUserId(id);
        s.setUsername("person" + id + "@example.ch");
        s.setSessionId(HttpSessionRegistry.hash(sessionId));
        s.setActive(true);
        return s;
    }

    private ResultActions abmelden(long id) throws Exception {
        return mvc.perform(post(LISTE).session(eigene).param("aktion", "abmelden").param("id", "" + id));
    }

    private static Meldung meldung(ResultActions r) {
        return (Meldung) r.andReturn().getFlashMap().get("meldung");
    }

    private ModelMap inhalt(String... id) throws Exception {
        var anfrage = get(INHALT).session(eigene);
        if (id.length > 0) {
            anfrage.param("id", id);
        }
        return mvc.perform(anfrage).andExpect(status().isOk()).andReturn().getModelAndView().getModelMap();
    }

    @Test
    void adminSiehtUndBeendetNurSitzungenSeinesMandats() throws Exception {
        rolle("ROLE_ADMIN");
        mvc.perform(get(LISTE).session(eigene).param("id", "2")).andExpect(model().attributeDoesNotExist("details"));
        mvc.perform(get(LISTE).session(eigene).param("id", "1")).andExpect(model().attributeExists("details"));
        assertThat(meldung(abmelden(2)).titel()).isEqualTo("Sitzung ist nicht mehr aktiv");
        verify(service, never()).forceLogout(any(), any());

        assertThat(meldung(abmelden(1).andExpect(redirectedUrl(LISTE))).titel()).isEqualTo("Benutzer wurde abgemeldet");
        verify(service).forceLogout(sitzung(1, "fremd"), eigene.getId());
    }

    @Test
    void rootBeendetAuchSitzungenAndererMandate() throws Exception {
        rolle("ROLE_ROOT");
        abmelden(2);
        verify(service).forceLogout(sitzung(2, "anderes-mandat"), eigene.getId());
    }

    @Test
    void dieEigeneSitzungFuehrtZurAnmeldungOhneMeldung() throws Exception {
        rolle("ROLE_ADMIN");
        assertThat(meldung(abmelden(3).andExpect(redirectedUrl("/login.html")))).isNull();
    }

    @Test
    void einFehlerWirdGemeldet() throws Exception {
        rolle("ROLE_ADMIN");
        doThrow(new IllegalStateException("x")).when(service).forceLogout(any(), any());
        assertThat(meldung(abmelden(3).andExpect(redirectedUrl(LISTE))).titel()).isEqualTo("Abmeldung fehlgeschlagen");
    }

    @Test
    void ohneRolleGibtEsNichts() throws Exception {
        mvc.perform(get(LISTE).session(eigene)).andExpect(status().isForbidden());
        abmelden(1).andExpect(status().isForbidden());
        verify(service, never()).forceLogout(any(), any());
        rolle("ROLE_ADMIN");
        mvc.perform(get(INHALT).session(eigene)).andExpect(status().isForbidden());
        mvc.perform(post(INHALT).session(eigene).param("aktion", "tabelle")).andExpect(status().isForbidden());
        verify(repository, never()).findAllByActive(any());
    }

    @Test
    void inhaltDerEigenenSitzungGroessteZuerst() throws Exception {
        rolle("ROLE_ROOT");
        eigene.setAttribute("klein", "a");
        eigene.setAttribute("gross", "a".repeat(3000));
        eigene.setAttribute("ohneSerialisierung", new Object());
        ModelMap m = inhalt();
        assertThat(m).containsEntry("gewaehlt", 3L).containsEntry("anzahl", 3).containsEntry("weg", false);
        assertThat((String) m.get("gesamt")).endsWith(" KB");
        assertThat(((Tabellen.Sicht<?>) m.get("tabelle")).blatt().zeilen()).extracting(a -> ((SessionAttribute) a).getName())
                .containsExactly("gross", "ohneSerialisierung", "klein");
    }

    @Test
    void dieWahlBleibtUndEineBeendeteSitzungWirdGemeldet() throws Exception {
        rolle("ROLE_ROOT");
        MockHttpSession fremd = new MockHttpSession();
        fremd.setAttribute("etwas", "x");
        when(repository.findById(1L)).thenReturn(Optional.of(sitzung(1, "fremd")));
        when(registry.getSession(HttpSessionRegistry.hash("fremd"))).thenReturn(Optional.of(fremd));
        assertThat(inhalt("1")).containsEntry("anzahl", 1);
        assertThat(inhalt()).containsEntry("anzahl", 1).containsEntry("gewaehlt", 1L);

        fremd.invalidate();
        assertThat(inhalt()).containsEntry("weg", true).containsEntry("anzahl", 0);
        assertThat(inhalt()).containsEntry("weg", false).containsEntry("gewaehlt", 3L);
        inhalt("1");
        assertThat(inhalt("0")).containsEntry("gewaehlt", 3L);
    }
}
