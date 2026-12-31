/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.web.Meldung;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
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

/** Karten 3448, 3173: ROOT only, only an open row of the list, deletion only with the typed tenant. */
class LoeschungSeiteTest {

    private static final String SEITE = "/loeschung.html";

    private final LoeschungDienst dienst = mock(LoeschungDienst.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        mvc = MockMvcBuilders.standaloneSetup(new LoeschungSeite(dienst, new LoeschungProperties(), security)).setViewResolvers((name, sprache) ->
                name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, anfrage, antwort) -> { }).build();
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(dienst.uebersicht(any())).thenReturn(List.of(zeile("a", false, null), zeile("b", false, null),
                zeile("geschuetzt", true, null), zeile("weg", false, Instant.EPOCH)));
    }

    private static LoeschungDienst.Uebersicht zeile(String kunde, boolean ausgenommen, Instant geloescht) {
        return new LoeschungDienst.Uebersicht(new LoeschungSpeicher.Zeile(kunde, Instant.EPOCH, null, null, null,
                "b".equals(kunde) ? Instant.EPOCH : null, ausgenommen, geloescht, ""), 1, null, Optional.empty());
    }

    private Meldung klick(String aktion, String kunde, String... mehr) throws Exception {
        var anfrage = post(SEITE).param("aktion", aktion).param("kunde", kunde);
        for (int i = 0; i < mehr.length; i += 2) {
            anfrage.param(mehr[i], mehr[i + 1]);
        }
        return (Meldung) mvc.perform(anfrage).andExpect(redirectedUrl(SEITE)).andReturn().getFlashMap().get("meldung");
    }

    private void nichtsGetan() {
        verify(dienst, never()).frageAn(any(), any());
        verify(dienst, never()).kuendigung(any(), any());
        verify(dienst, never()).ausnehmen(any(), anyBoolean());
        verify(dienst, never()).offboarding(any(), any());
    }

    @Test
    void nurRoot() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        mvc.perform(get(SEITE)).andExpect(status().isForbidden());
        for (String aktion : List.of("lauf", "anfragen", "kuendigen", "kuendigung-zurueck", "ausnehmen", "offboarding")) {
            mvc.perform(post(SEITE).param("aktion", aktion).param("kunde", "a").param("ja", "true").param("bestaetigung", "a"))
                    .andExpect(status().isForbidden());
        }
        verify(dienst, never()).lauf(any());
        nichtsGetan();
    }

    @Test
    void fremderUndGeloeschterMandantBleibenUnberuehrt() throws Exception {
        for (String kunde : List.of("fremd", "weg")) {
            for (String aktion : List.of("anfragen", "kuendigen", "kuendigung-zurueck", "ausnehmen", "offboarding")) {
                assertThat(klick(aktion, kunde, "ja", "true", "bestaetigung", kunde).fehler()).isTrue();
            }
        }
        nichtsGetan();
    }

    @Test
    void loeschtNurMitDemEingetipptenMandanten() throws Exception {
        assertThat(klick("offboarding", "a", "bestaetigung", "b").titel()).startsWith("Nicht gelöscht");
        nichtsGetan();
        assertThat(klick("offboarding", "a", "bestaetigung", " a ").fehler()).isFalse();
        verify(dienst).offboarding(eq("a"), any());
    }

    @Test
    void jedeAktionTrifftDenMandantenDerZeile() throws Exception {
        klick("anfragen", "b");
        verify(dienst).frageAn(eq("b"), any());
        klick("kuendigen", "b");
        verify(dienst).kuendigung(eq("b"), any(Instant.class));
        klick("kuendigung-zurueck", "b");
        verify(dienst).kuendigung("b", null);
        klick("ausnehmen", "geschuetzt", "ja", "true"); // from a stale tab: stays exempt
        verify(dienst).ausnehmen("geschuetzt", true);
        klick("ausnehmen", "geschuetzt", "ja", "false");
        verify(dienst).ausnehmen("geschuetzt", false);
        mvc.perform(post(SEITE).param("aktion", "ausnehmen").param("kunde", "b")).andExpect(status().isBadRequest());
    }

    @Test
    void einFehlerWirdGemeldetUndDerZustandGezeigt() throws Exception {
        doThrow(new IllegalStateException("Export zu gross")).when(dienst).offboarding(any(), any());
        assertThat(klick("offboarding", "a", "bestaetigung", "a").text()).contains("Export zu gross");
        mvc.perform(get(SEITE)).andExpect(model().attribute("aktiv", false));
        @SuppressWarnings("unchecked")
        var zeilen = (List<LoeschungSeite.Zeile>) mvc.perform(get(SEITE)).andReturn().getModelAndView().getModel().get("zeilen");
        assertThat(zeilen).extracting(LoeschungSeite.Zeile::zustand).containsExactly("aktiv", "angefragt", "ausgenommen", "gelöscht");
        assertThat(zeilen).extracting(LoeschungSeite.Zeile::offen).containsExactly(true, true, true, false);
    }
}
