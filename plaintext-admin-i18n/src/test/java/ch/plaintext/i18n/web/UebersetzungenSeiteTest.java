/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.web;

import ch.plaintext.MenuRegistry;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.i18n.service.I18nService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: translations without JSF. */
class UebersetzungenSeiteTest {

    private static final String ADRESSE = "/i18n-translations.html";

    private final I18nService service = mock(I18nService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final MenuRegistry menue = mock(MenuRegistry.class);
    private final MockHttpSession sitzung = new MockHttpSession();
    private final I18nTranslation garten = new I18nTranslation(2L, "Garten", "en", "Garden", null);
    private final I18nTranslation offen = new I18nTranslation(3L, "Teich", "fr", "X_Teich", null);
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        MockHttpServletRequest anfrage = new MockHttpServletRequest();
        anfrage.setSession(sitzung);
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("menue", menue));
        Tabellen tabellen = new Tabellen(beans.getBeanProvider(TableStateStore.class), beans.getBeanProvider(TableStateOwner.class), anfrage);
        mvc = MockMvcBuilders.standaloneSetup(new UebersetzungenSeite(service, new I18nExportController(service), security, beans.getBeanProvider(MenuRegistry.class), tabellen))
                .setViewResolvers((name, sprache) -> name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, a, b) -> { }).build();
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(service.getAllTranslations()).thenReturn(List.of(garten, offen));
        when(service.getTranslationsByLanguage("fr")).thenReturn(List.of(offen));
        when(service.getAvailableLanguages()).thenReturn(List.of("de", "en", "fr"));
        when(menue.getAllMenuTitles()).thenReturn(List.of("Teich", "Garten", "Teich"));
    }

    private ResultActions zeige(String abfrage) throws Exception {
        return mvc.perform(get(ADRESSE + abfrage).session(sitzung));
    }

    private ResultActions sende(String aktion, String... paare) throws Exception {
        MockHttpServletRequestBuilder p = post(ADRESSE).session(sitzung).param("aktion", aktion);
        for (int i = 0; i < paare.length; i += 2) {
            p.param(paare[i], paare[i + 1]);
        }
        return mvc.perform(p);
    }

    private static String meldung(ResultActions antwort) {
        return ((Meldung) antwort.andReturn().getFlashMap().get("meldung")).text();
    }

    private static List<?> zeilen(ResultActions antwort) {
        return ((Tabellen.Sicht<?>) antwort.andReturn().getModelAndView().getModel().get("tabelle")).blatt().zeilen();
    }

    @Test
    void nurFuerRootBeiAnzeigeUndAktion() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        assertThatThrownBy(() -> zeige("")).hasRootCauseInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> sende("loeschen", "id", "2")).hasRootCauseInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> sende("cache")).hasRootCauseInstanceOf(AccessDeniedException.class);
        verify(service, never()).deleteTranslation(any());
        verify(service, never()).clearCache();
    }

    @Test
    void dieSpracheBleibtInDerSitzung() throws Exception {
        assertThat(zeilen(zeige(""))).hasSize(2);
        assertThat(zeilen(zeige("?sprache=fr"))).singleElement().isEqualTo(offen);
        assertThat(zeilen(zeige(""))).hasSize(1);
        assertThat(zeilen(zeige("?sprache="))).hasSize(2);
    }

    @Test
    void neuerEintrag() throws Exception {
        zeige("?dialog=neu").andExpect(model().attribute("vorschlaege", List.of("Garten", "Teich")));
        assertThat(meldung(sende("neu", "label", " Hecke ", "sprache", "en", "uebersetzung", " Hedge ").andExpect(redirectedUrl(ADRESSE))))
                .isEqualTo("Übersetzung gespeichert");
        verify(service).saveTranslation("Hecke", "en", "Hedge");
    }

    @ParameterizedTest
    @CsvSource({"' ', en, a, Default Label ist erforderlich", "Hecke, '', a, Sprache ist erforderlich", "Hecke, xx, a, Sprache ist erforderlich",
            "Hecke, en, ' ', Übersetzung ist erforderlich"})
    void unvollstaendigBleibtDerDialogStehen(String label, String sprache, String text, String fehler) throws Exception {
        sende("neu", "label", label, "sprache", sprache, "uebersetzung", text).andExpect(status().isOk()).andExpect(model().attribute("fehler", fehler))
                .andExpect(model().attribute("label", label)).andExpect(model().attribute("dialog", "neu"));
        verify(service, never()).saveTranslation(any(), any(), any());
    }

    @Test
    void aendertNurDenAngezeigtenStand() throws Exception {
        String stand = (String) zeige("?bearbeiten=2").andReturn().getModelAndView().getModel().get("stand");
        assertThat(meldung(sende("aendern", "id", "2", "stand", stand, "uebersetzung", "Yard"))).isEqualTo("Übersetzung aktualisiert");
        verify(service).saveTranslation("Garten", "en", "Yard");

        garten.setTranslatedText("changed by somebody else");
        sende("aendern", "id", "2", "stand", stand, "uebersetzung", "Park").andExpect(model().attribute("uebersetzung", "Park"))
                .andExpect(model().attribute("fehler", "Der Eintrag wurde inzwischen geändert. Bitte öffnen Sie ihn neu."));
        verify(service, never()).saveTranslation("Garten", "en", "Park");
        zeige("?bearbeiten=99").andExpect(status().isNotFound());
    }

    @Test
    void scheitertDasSpeichernBleibtDerTextStehen() throws Exception {
        when(service.saveTranslation(any(), any(), any())).thenThrow(new IllegalStateException("db"));
        sende("neu", "label", "Hecke", "sprache", "en", "uebersetzung", "Hedge").andExpect(model().attribute("fehler", "Speichern fehlgeschlagen"))
                .andExpect(model().attribute("uebersetzung", "Hedge"));
    }

    @Test
    void loeschen() throws Exception {
        assertThat(meldung(sende("loeschen", "id", "2"))).isEqualTo("Übersetzung gelöscht");
        verify(service).deleteTranslation(2L);
        when(service.getAllTranslations()).thenReturn(List.of(offen));
        sende("loeschen", "id", "2").andExpect(status().isNotFound()); // second click
        doThrow(new IllegalStateException("db")).when(service).deleteTranslation(3L);
        assertThat(meldung(sende("loeschen", "id", "3"))).isEqualTo("Löschen fehlgeschlagen");
    }

    @Test
    void cacheLeeren() throws Exception {
        assertThat(meldung(sende("cache"))).isEqualTo("Cache geleert und neu geladen");
        verify(service).clearCache();
    }

    private String importiere(String name, String csv) throws Exception {
        return meldung(mvc.perform(multipart(ADRESSE).file(new MockMultipartFile("datei", name, "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                .param("aktion", "import").session(sitzung)));
    }

    /** Which lines are saved, which count as skipped (Karte 3060). */
    @Test
    void importZaehltGespeicherteUndUebersprungeneZeilen() throws Exception {
        when(service.saveTranslation("Broken", "fr", "Kaputt")).thenThrow(new IllegalStateException("db"));
        assertThat(importiere("texte.CSV", """
                defaultLabel;languageCode;translatedText
                # comment

                Save;de;Speichern
                 "Say ""hi\""" ; en ; "a;b"
                only;two
                ;de;no label
                Broken;fr;Kaputt
                """)).isEqualTo("2 importiert, 3 übersprungen");
        verify(service).saveTranslation("Save", "de", "Speichern");
        verify(service).saveTranslation("Say \"hi\"", "en", "a;b");
    }

    @Test
    void importNurMitPassenderDatei() throws Exception {
        assertThat(importiere("texte.csv", "")).isEqualTo("Datei ist leer");
        assertThat(importiere("texte.pdf", "a;en;b")).startsWith("Bitte eine Datei");
        verify(service, never()).saveTranslation(any(), any(), any());
    }
}
