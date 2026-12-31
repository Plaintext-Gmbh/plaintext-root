/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.diagnose;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuRegistryImpl;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/** Karte 3448: header figures, the switch and the view of the impersonated person; the four filters: {@link MenuDiagnoseServiceTest}. */
class MenuDiagnoseSeiteTest {

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final MenuRegistryImpl registry = mock(MenuRegistryImpl.class);
    private final MockHttpSession sitzung = new MockHttpSession();
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        MockHttpServletRequest anfrage = new MockHttpServletRequest();
        anfrage.setSession(sitzung);
        StaticListableBeanFactory leer = new StaticListableBeanFactory(Map.of());
        Tabellen tabellen = new Tabellen(leer.getBeanProvider(TableStateStore.class), leer.getBeanProvider(TableStateOwner.class), anfrage);
        mvc = MockMvcBuilders.standaloneSetup(new MenuDiagnoseSeite(registry, mock(MandateMenuVisibilityService.class), security, tabellen))
                .setViewResolvers((name, sprache) -> name.startsWith("redirect:")
                        ? new org.springframework.web.servlet.view.RedirectView(name.substring(9)) : (m, a, b) -> { }).build();
        MenuItemImpl offen = punkt("Offen");
        MenuItemImpl zu = punkt("Zu");
        zu.setRoles(List.of("WIKI"));
        zu.setSecurityProvider(rolle -> false);
        when(registry.getAllMenuItemsImpl()).thenReturn(List.of(zu, offen));
        when(security.getUser()).thenReturn("anna.muster@example.ch");
        when(security.getMandat()).thenReturn("garten");
    }

    private static MenuItemImpl punkt(String titel) {
        MenuItemImpl p = new MenuItemImpl();
        p.setTitle(titel);
        p.setParent("");
        p.setCommand(titel + ".html");
        return p;
    }

    private List<String> titel() throws Exception {
        var sicht = (Tabellen.Sicht<?>) mvc.perform(get("/menudiagnose.html").session(sitzung)).andReturn().getModelAndView().getModel().get("tabelle");
        return sicht.blatt().zeilen().stream().map(z -> ((MenuDiagnoseZeile) z).titel()).toList();
    }

    @Test
    void zeigtBenutzerMandantUndZahlen() throws Exception {
        when(security.isImpersonating()).thenReturn(true);
        mvc.perform(get("/menudiagnose.html").session(sitzung)).andExpect(model().attribute("benutzer", "anna.muster@example.ch"))
                .andExpect(model().attribute("mandant", "garten")).andExpect(model().attribute("impersonate", true))
                .andExpect(model().attribute("anzahlSichtbar", 1L)).andExpect(model().attribute("gesamt", 2));
    }

    @Test
    void ohneAngabenStehtEinStrich() throws Exception {
        when(security.getMandat()).thenReturn(" ");
        when(security.getUser()).thenReturn(null);
        mvc.perform(get("/menudiagnose.html").session(sitzung)).andExpect(model().attribute("benutzer", "—"))
                .andExpect(model().attribute("mandant", "—"));
    }

    @Test
    void schalterZeigtNurAusgeblendeteUndBleibtInDerSitzung() throws Exception {
        assertThat(titel()).containsExactly("Offen", "Zu");
        for (int i = 0; i < 2; i++) { // a second click of the same form changes nothing
            mvc.perform(post("/menudiagnose.html").session(sitzung).param("aktion", "nur-ausgeblendete").param("an", "true"))
                    .andExpect(redirectedUrl("/menudiagnose.html"));
            assertThat(titel()).containsExactly("Zu");
        }
        mvc.perform(get("/menudiagnose.html").session(sitzung)).andExpect(model().attribute("gesamt", 2));
        mvc.perform(post("/menudiagnose.html").session(sitzung).param("aktion", "nur-ausgeblendete"));
        assertThat(titel()).containsExactly("Offen", "Zu");
    }
}
