/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.ModuleRoleService;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: overview and detail page of the menu control. */
class MandateMenuSeiteTest {

    private static final String DETAIL = "/mandatemenudetail.html";

    private final MandateMenuVisibilityService service = mock(MandateMenuVisibilityService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final ModuleRoleService rollen = mock(ModuleRoleService.class);
    private final MockHttpSession sitzung = new MockHttpSession();
    private final MandateMenuConfig garten = config("garten", false, "modul:WIKI", "Pflanzen, Samen", "Alter Name");
    private MockMvc mvc;

    private static MandateMenuConfig config(String mandat, boolean whitelist, String... eintraege) {
        MandateMenuConfig c = new MandateMenuConfig();
        c.setMandateName(mandat);
        c.setWhitelistMode(whitelist);
        c.setHiddenMenus(new HashSet<>(Set.of(eintraege)));
        return c;
    }

    @BeforeEach
    void seite() {
        MockHttpServletRequest anfrage = new MockHttpServletRequest();
        anfrage.setSession(sitzung);
        StaticListableBeanFactory leer = new StaticListableBeanFactory(Map.of());
        Tabellen tabellen = new Tabellen(leer.getBeanProvider(TableStateStore.class), leer.getBeanProvider(TableStateOwner.class), anfrage);
        MenueAuswahlen auswahlen = new MenueAuswahlen(service, security,
                new StaticListableBeanFactory(Map.of("rollen", rollen)).getBeanProvider(ModuleRoleService.class));
        mvc = MockMvcBuilders.standaloneSetup(new MandateMenuSeite(auswahlen, tabellen), new MandateMenuDetailSeite(auswahlen, service), new MenuAnleitungSeite())
                .setViewResolvers((name, sprache) -> name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, a, b) -> { }).build();
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(security.getAllMandate()).thenReturn(Set.of("garten", "teich"));
        when(service.getAllConfigs()).thenReturn(List.of(garten));
        when(service.getOrCreateConfig("garten")).thenReturn(garten);
        when(service.getAllMenuTitles()).thenReturn(List.of("Beete", "Pflanzen, Samen"));
        when(rollen.getKnownModuleKeys()).thenReturn(new java.util.TreeSet<>(Set.of("wiki", "wetter")));
    }

    private ResultActions zeige(String adresse) throws Exception {
        return mvc.perform(get(adresse).session(sitzung));
    }

    /** Sends the form as the page shows it, with these entries ticked. */
    private ResultActions sende(String aktion, String mandat, boolean neu, String stand, boolean whitelist, String... eintraege) throws Exception {
        MockHttpServletRequestBuilder p = post(DETAIL).session(sitzung).param("aktion", aktion).param("mandat", mandat).param("neu", String.valueOf(neu))
                .param("whitelist", String.valueOf(whitelist)).param("stand", stand);
        return mvc.perform(eintraege.length == 0 ? p : p.param("eintrag", eintraege));
    }

    private String stand() throws Exception {
        return (String) wert(zeige(DETAIL + "?mandat=garten"), "stand");
    }

    private static Object wert(ResultActions antwort, String name) {
        return antwort.andReturn().getModelAndView().getModel().get(name);
    }

    private static Set<String> gewaehlt(ResultActions antwort) {
        return ((MenueAuswahl) wert(antwort, "auswahl")).eintraege();
    }

    private static String meldung(ResultActions antwort) {
        Object flash = antwort.andReturn().getFlashMap().get("meldung");
        return ((Meldung) (flash == null ? wert(antwort, "meldung") : flash)).text();
    }

    @Test
    void uebersichtZeigtAlleMandateUndLegtNichtsAn() throws Exception {
        @SuppressWarnings("unchecked")
        List<MenueAuswahl> zeilen = ((Tabellen.Sicht<MenueAuswahl>) wert(zeige("/mandatemenu.html"), "tabelle")).blatt().zeilen();
        assertThat(zeilen).extracting(MenueAuswahl::mandat).containsExactlyInAnyOrder("default", "garten", "teich");
        assertThat(zeilen).filteredOn(z -> z.mandat().equals("garten")).singleElement()
                .satisfies(z -> assertThat(z.eintraege()).containsExactly("Alter Name", "Pflanzen, Samen", "modul:wiki"))
                .satisfies(z -> assertThat(z.anzahl()).isEqualTo(3));
        verify(service, never()).getOrCreateConfig(any());
    }

    @Test
    void nurRoot() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        for (String adresse : List.of("/mandatemenu.html", DETAIL, DETAIL + "?mandat=garten")) {
            assertThatThrownBy(() -> zeige(adresse)).hasRootCauseInstanceOf(AccessDeniedException.class);
        }
        assertThatThrownBy(() -> sende("speichern", "garten", false, "", false)).hasRootCauseInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> sende("loeschen", "garten", false, "", false)).hasRootCauseInstanceOf(AccessDeniedException.class);
        verify(service, never()).saveConfig(any(), any(), anyBoolean());
        verify(service, never()).deleteConfig(any());
    }

    @Test
    void detailTrenntModuleTitelUndEintraegeOhneEntsprechung() throws Exception {
        zeige(DETAIL + "?mandat=garten").andExpect(model().attribute("module", List.of("modul:wetter", "modul:wiki")))
                .andExpect(model().attribute("menuepunkte", List.of("Beete", "Pflanzen, Samen"))).andExpect(model().attribute("tote", Set.of("Alter Name")));
        zeige(DETAIL + "?mandat=unbekannt").andExpect(status().isNotFound());
        assertThat(gewaehlt(zeige(DETAIL))).isEmpty();
        zeige("/menuesteuerung-anleitung.html").andExpect(status().isOk());
    }

    @Test
    void knoepfeAendernNurDasFormular() throws Exception {
        String[] jetzt = {"modul:wiki", "Pflanzen, Samen", "Alter Name"};
        assertThat(gewaehlt(sende("alle", "garten", false, "s", false, jetzt)))
                .containsExactly("Alter Name", "Beete", "Pflanzen, Samen", "modul:wetter", "modul:wiki");
        ResultActions keine = sende("keine", "garten", false, "s", false, jetzt).andExpect(model().attribute("tote", Set.of("Alter Name")));
        assertThat(gewaehlt(keine)).isEmpty();
        assertThat(gewaehlt(sende("umkehren", "garten", false, "s", false, jetzt))).containsExactly("Alter Name", "Beete", "modul:wetter");
        ResultActions modus = sende("modus", "garten", false, "s", false, jetzt).andExpect(model().attribute("stand", "s"));
        assertThat(gewaehlt(modus)).containsExactly("Alter Name", "Beete", "modul:wetter");
        assertThat(((MenueAuswahl) wert(modus, "auswahl")).whitelist()).isTrue();
        verify(service, never()).saveConfig(any(), any(), anyBoolean());
    }

    @Test
    void speichertDieAuswahlAuchEinenEinzigenTitelMitKomma() throws Exception {
        sende("speichern", "garten", false, stand(), true, "Pflanzen, Samen").andExpect(redirectedUrl("/mandatemenu.html"));
        verify(service).saveConfig("garten", Set.of("Pflanzen, Samen"), true);
    }

    @Test
    void eintraegeOhneEntsprechungBleibenUndErfundeneNicht() throws Exception {
        sende("speichern", "garten", false, stand(), false, "Alter Name", "Erfunden");
        verify(service).saveConfig("garten", Set.of("Alter Name"), false);
    }

    @Test
    void inzwischenGeaenderteListeWirdNichtUeberschrieben() throws Exception {
        String stand = stand();
        garten.getHiddenMenus().add("Beete");
        assertThat(meldung(sende("speichern", "garten", false, stand, false))).contains("inzwischen geändert");
        stand = stand();
        garten.setWhitelistMode(true);
        assertThat(meldung(sende("speichern", "garten", false, stand, false))).contains("inzwischen geändert");
        verify(service, never()).saveConfig(any(), any(), anyBoolean());
    }

    @Test
    void neuesMandatInKleinbuchstabenUndNieUeberEinBestehendes() throws Exception {
        String leer = (String) wert(zeige(DETAIL), "stand");
        assertThat(meldung(sende("speichern", " ", true, leer, false))).isEqualTo("Mandatsname darf nicht leer sein.");
        assertThat(meldung(sende("speichern", "Garten", true, leer, false))).startsWith("Dieses Mandat hat schon");
        verify(service, never()).saveConfig(any(), any(), anyBoolean());
        sende("speichern", " Terrasse ", true, leer, false, "Beete").andExpect(redirectedUrl("/mandatemenu.html"));
        verify(service).saveConfig("terrasse", Set.of("Beete"), false);
    }

    @Test
    void fehlerBeimSpeichernBehaeltDieAuswahl() throws Exception {
        when(service.saveConfig(any(), any(), anyBoolean())).thenThrow(new IllegalStateException("gesperrt"));
        ResultActions antwort = sende("speichern", "garten", false, stand(), false, "Beete");
        assertThat(meldung(antwort)).startsWith("Fehler beim Speichern");
        assertThat(gewaehlt(antwort)).containsExactly("Beete");
    }

    @Test
    void loeschtNurGespeicherte() throws Exception {
        sende("loeschen", "teich", false, "", false).andExpect(status().isNotFound());
        verify(service, never()).deleteConfig(any());
        assertThat(meldung(sende("loeschen", "garten", false, "", false))).isEqualTo("Menükonfiguration gelöscht.");
        verify(service).deleteConfig(garten);
    }
}
