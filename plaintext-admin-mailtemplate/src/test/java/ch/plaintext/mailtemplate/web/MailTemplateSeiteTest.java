/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.mailtemplate.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.mailtemplate.entity.MailTemplate;
import ch.plaintext.mailtemplate.service.MailTemplateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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

/** Karten 3448, 3173: role, own tenant only, required fields and what happens to the input after an error. */
class MailTemplateSeiteTest {

    private static final String SEITE = "/mailtemplates.html";

    private final MailTemplateService service = mock(MailTemplateService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        var beans = new StaticListableBeanFactory();
        var tabellen = new Tabellen(beans.getBeanProvider(TableStateStore.class), beans.getBeanProvider(TableStateOwner.class), new MockHttpServletRequest());
        mvc = MockMvcBuilders.standaloneSetup(new MailTemplateSeite(service, security, tabellen)).setViewResolvers((name, sprache) ->
                name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, anfrage, antwort) -> { }).build();
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        when(security.getMandat()).thenReturn("eins");
        MailTemplate t = new MailTemplate();
        t.setId(7L);
        t.setTemplateKey("auth.registration");
        t.setBetreff("Willkommen");
        t.setBody("Hallo {name}");
        when(service.getOverrides("eins")).thenReturn(List.of(t));
    }

    private Meldung entferne(String id) throws Exception {
        return (Meldung) mvc.perform(post(SEITE).param("aktion", "entfernen").param("id", id)).andExpect(redirectedUrl(SEITE))
                .andReturn().getFlashMap().get("meldung");
    }

    @Test
    void ohneRolleGehtNichts() throws Exception {
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(false);
        mvc.perform(get(SEITE)).andExpect(status().isForbidden());
        mvc.perform(get(SEITE).param("aktion", "neu")).andExpect(status().isForbidden());
        mvc.perform(get(SEITE).param("aktion", "bearbeiten").param("id", "7")).andExpect(status().isForbidden());
        for (String aktion : List.of("tabelle", "speichern", "entfernen")) {
            mvc.perform(post(SEITE).param("aktion", aktion).param("id", "7").param("templateKey", "a").param("betreff", "b").param("body", "c"))
                    .andExpect(status().isForbidden());
        }
        verify(service, never()).save(any(), any(), any(), any(), anyBoolean());
        verify(service, never()).deleteOverride(any());
    }

    @Test
    void fremdeNummerWirdWederGezeigtNochEntfernt() throws Exception {
        mvc.perform(get(SEITE).param("aktion", "bearbeiten").param("id", "8")).andExpect(status().isOk())
                .andExpect(model().attributeDoesNotExist("formular")).andExpect(model().attributeExists("meldung"));
        assertTrue(entferne("8").fehler());
        verify(service, never()).deleteOverride(any());
    }

    @Test
    void bearbeitenBelegtDenDialogVor() throws Exception {
        mvc.perform(get(SEITE).param("aktion", "bearbeiten").param("id", "7")).andExpect(model().attribute("formular",
                new MailTemplateSeite.Formular(7L, "auth.registration", "Willkommen", "Hallo {name}", false)));
    }

    @Test
    void speichertImEigenenMandatUndKuerztDenKey() throws Exception {
        mvc.perform(post(SEITE).param("aktion", "speichern").param("mandat", "zwei").param("templateKey", " a.b ").param("betreff", "B")
                .param("body", "C").param("html", "true")).andExpect(redirectedUrl(SEITE));
        verify(service).save("eins", "a.b", "B", "C", true);
    }

    @Test
    void fehlendesUndMisslungenesBehaeltDieEingabe() throws Exception {
        mvc.perform(post(SEITE).param("aktion", "speichern").param("templateKey", " ").param("betreff", "B").param("body", "C"))
                .andExpect(model().attribute("fehler", Meldung.fehler("Template-Key erforderlich.", null)));
        mvc.perform(post(SEITE).param("aktion", "speichern").param("templateKey", "a").param("betreff", "B").param("body", " "))
                .andExpect(model().attribute("fehler", Meldung.fehler("Betreff und Body erforderlich.", null)));
        verify(service, never()).save(any(), any(), any(), any(), anyBoolean());

        when(service.save(any(), any(), any(), any(), anyBoolean())).thenThrow(new IllegalStateException("zu lang"));
        mvc.perform(post(SEITE).param("aktion", "speichern").param("templateKey", "a").param("betreff", "B").param("body", "C"))
                .andExpect(status().isOk()).andExpect(model().attributeExists("fehler"))
                .andExpect(model().attribute("formular", new MailTemplateSeite.Formular(null, "a", "B", "C", null)));
    }

    @Test
    void entferntUndMeldetEinenFehler() throws Exception {
        assertFalse(entferne("7").fehler());
        verify(service).deleteOverride(7L);
        doThrow(new IllegalStateException("gesperrt")).when(service).deleteOverride(7L);
        assertEquals("Fehler", entferne("7").titel());
    }
}
