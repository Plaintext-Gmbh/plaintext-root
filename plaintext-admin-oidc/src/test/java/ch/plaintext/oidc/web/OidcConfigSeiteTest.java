/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.framework.EigeneAdresse;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: ROOT only, required fields, the last provider, and above all where the client secret goes. */
class OidcConfigSeiteTest {

    private static final String SEITE = "/oidcconfig.html";
    private static final String ALT = "altes-geheimnis";
    private static final String NEU = "neues-geheimnis";

    private final OidcConfigService service = mock(OidcConfigService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final AnmeldeWege wege = mock(AnmeldeWege.class);
    private final MockHttpSession sitzung = new MockHttpSession();
    private final OidcConfig gespeichert = new OidcConfig();
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        var beans = new StaticListableBeanFactory();
        beans.addBean("anmeldeWege", wege);
        var tabellen = new Tabellen(beans.getBeanProvider(TableStateStore.class), beans.getBeanProvider(TableStateOwner.class), new MockHttpServletRequest());
        mvc = MockMvcBuilders.standaloneSetup(new OidcConfigSeite(service, security, tabellen, beans.getBeanProvider(AnmeldeWege.class),
                beans.getBeanProvider(EigeneAdresse.class))).setViewResolvers((name, sprache) ->
                name.startsWith("redirect:") ? new RedirectView(name.substring(9)) : (m, anfrage, antwort) -> { }).build();
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        gespeichert.setId(3L);
        gespeichert.setName("Beispiel");
        gespeichert.setEnabled(true);
        gespeichert.setIssuerUrl("https://idp.example.com");
        gespeichert.setClientId("app");
        gespeichert.setClientSecret(ALT);
        when(service.findAll()).thenReturn(List.of(gespeichert));
        when(service.getActiveConfigs()).thenReturn(List.of(gespeichert));
    }

    private static MockHttpServletRequestBuilder felder(String aktion, String id) {
        var anfrage = post(SEITE).param("aktion", aktion).param("name", "Beispiel").param("issuerUrl", "https://idp.example.com")
                .param("clientId", "app").param("scopes", "openid, email profile").param("enabled", "true").param("usernameAttribute", "sub");
        return id == null ? anfrage : anfrage.param("id", id);
    }

    /** Sends the request and checks on the way that no secret reaches the model. */
    private MvcResult sende(AbstractMockHttpServletRequestBuilder<?> anfrage) throws Exception {
        MvcResult r = mvc.perform(anfrage.session(sitzung)).andReturn();
        String modell = r.getModelAndView() == null ? "" : r.getModelAndView().getModel() + "" + r.getFlashMap();
        assertFalse(modell.contains(ALT) || modell.contains(NEU), "secret in the model: " + modell);
        return r;
    }

    private static OidcConfigSeite.Formular formular(MvcResult r) {
        return (OidcConfigSeite.Formular) r.getModelAndView().getModel().get("formular");
    }

    private static Meldung hinweis(MvcResult r) {
        return (Meldung) r.getModelAndView().getModel().get("hinweis");
    }

    private static boolean secretGesetzt(MvcResult r) {
        return (boolean) r.getModelAndView().getModel().get("secretGesetzt");
    }

    private OidcConfig gesichert() {
        var c = ArgumentCaptor.forClass(OidcConfig.class);
        verify(service).save(c.capture());
        return c.getValue();
    }

    private MvcResult importiere(String json) throws Exception {
        var datei = new MockMultipartFile("datei", "oidc.json", "application/json", json.getBytes(StandardCharsets.UTF_8));
        return sende(multipart(SEITE).file(datei).param("aktion", "import").param("id", "3").param("name", "Vorher"));
    }

    @Test
    void nurRoot() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        mvc.perform(get(SEITE)).andExpect(status().isForbidden());
        for (String aktion : List.of("neu", "bearbeiten")) {
            mvc.perform(get(SEITE).param("aktion", aktion).param("id", "3")).andExpect(status().isForbidden());
        }
        for (String aktion : List.of("tabelle", "speichern", "testen", "import", "loeschen", "download")) {
            mvc.perform(felder(aktion, "3")).andExpect(status().isForbidden());
            if (!List.of("loeschen", "download").contains(aktion)) {
                mvc.perform(felder(aktion, null)).andExpect(status().isForbidden());
            }
        }
        verify(service, never()).save(any());
        verify(service, never()).delete(any());
        verify(service, never()).testConnection(any());
    }

    @Test
    void leeresSecretBehaeltDasAlte() throws Exception {
        assertTrue(secretGesetzt(sende(get(SEITE).param("aktion", "bearbeiten").param("id", "3"))));
        sende(felder("speichern", "3").param("neuesSecret", " "));
        OidcConfig c = gesichert();
        assertEquals(ALT, c.getClientSecret());
        assertEquals("openid,email,profile", c.getScopes());
        assertEquals("sub", c.getUsernameAttribute());
        assertTrue(c.isEnabled());
        assertFalse(c.isAutoCreateUsers());
    }

    @Test
    void neuesSecretErsetztDasAlte() throws Exception {
        sende(felder("speichern", "3").param("neuesSecret", NEU));
        assertEquals(NEU, gesichert().getClientSecret());
        assertNull(sitzung.getAttribute(OidcConfigSeite.VORGEMERKT));
    }

    @Test
    void neuerAnbieterHatDieBisherigenVorgaben() throws Exception {
        MvcResult r = sende(get(SEITE).param("aktion", "neu"));
        assertFalse(formular(r).isEnabled());
        assertFalse(formular(r).isAutoCreateUsers());
        assertFalse(secretGesetzt(r));
        sende(felder("speichern", null));
        assertNull(gesichert().getId());
    }

    @Test
    void nachDemTestGiltDasGetippteSecretBeimSpeichern() throws Exception {
        when(service.testConnection(any())).thenReturn("OK");
        MvcResult r = sende(felder("testen", "3").param("neuesSecret", NEU));
        assertEquals("Verbindung erfolgreich", hinweis(r).titel());
        assertTrue(secretGesetzt(r));
        assertFalse(String.valueOf(sitzung.getAttribute(OidcConfigSeite.VORGEMERKT)).contains(NEU));
        String kennung = formular(r).getVorgemerkt();
        assertNotNull(kennung);
        sende(felder("speichern", "3").param("vorgemerkt", kennung));
        assertEquals(NEU, gesichert().getClientSecret());
    }

    @Test
    void einVerlorenesSecretWirdNichtStillVergessen() throws Exception {
        MvcResult r = sende(felder("speichern", "3").param("vorgemerkt", "gibt-es-nicht"));
        assertTrue(hinweis(r).titel().startsWith("Das neue Secret ist nicht mehr da"));
        verify(service, never()).save(any());
        assertNull(formular(r).getVorgemerkt());
    }

    @Test
    void misslungenerTestUndMisslungenesSpeichernBehaltenDieEingabe() throws Exception {
        when(service.testConnection(any())).thenReturn("HTTP 404 - Unerwartete Antwort");
        MvcResult r = sende(felder("testen", null));
        assertTrue(hinweis(r).fehler());
        assertEquals("HTTP 404 - Unerwartete Antwort", hinweis(r).text());
        assertEquals("app", formular(r).getClientId());

        when(service.save(any())).thenThrow(new IllegalStateException("row contains " + NEU));
        r = sende(felder("speichern", null).param("neuesSecret", NEU));
        assertTrue(hinweis(r).titel().startsWith("Nicht gespeichert"));
    }

    @Test
    void pflichtfelder() throws Exception {
        for (String feld : List.of("name", "issuerUrl", "clientId")) {
            for (String aktion : List.of("speichern", "testen")) {
                var anfrage = post(SEITE).param("aktion", aktion);
                for (String f : List.of("name", "issuerUrl", "clientId")) {
                    anfrage.param(f, f.equals(feld) ? " " : "x");
                }
                assertTrue(hinweis(sende(anfrage)).titel().endsWith("ist erforderlich"), feld);
            }
        }
        verify(service, never()).save(any());
        verify(service, never()).testConnection(any());
    }

    @Test
    void derLetzteAktiveAnbieterBleibt() throws Exception {
        doThrow(new IllegalStateException("einziger Weg")).when(wege).pruefeAnbieter(0);
        MvcResult r = sende(post(SEITE).param("aktion", "speichern").param("id", "3").param("name", "x").param("issuerUrl", "x").param("clientId", "x"));
        assertTrue(hinweis(r).text().contains("einziger Weg"));
        assertTrue(gespeichert.isEnabled(), "the entity stays untouched");
        assertTrue(((Meldung) sende(post(SEITE).param("aktion", "loeschen").param("id", "3")).getFlashMap().get("meldung")).fehler());
        verify(service, never()).save(any());
        verify(service, never()).delete(any());
        sende(felder("speichern", "3"));
        verify(service).save(any());
        verify(wege).pruefeAnbieter(1);
    }

    @Test
    void fremdeNummerTutNichts() throws Exception {
        for (String aktion : List.of("speichern", "loeschen")) {
            assertTrue(((Meldung) sende(felder(aktion, "9")).getFlashMap().get("meldung")).fehler());
        }
        mvc.perform(get(SEITE).param("aktion", "bearbeiten").param("id", "9")).andExpect(redirectedUrl(SEITE));
        mvc.perform(post(SEITE).param("aktion", "download").param("id", "9")).andExpect(status().isNotFound());
        verify(service, never()).save(any());
        verify(service, never()).delete(any());
        verify(wege, never()).pruefeAnbieter(anyInt());
    }

    @Test
    void loeschen() throws Exception {
        sende(post(SEITE).param("aktion", "loeschen").param("id", "3"));
        verify(service).delete(gespeichert);
    }

    @Test
    void importFuelltDasFormularUndSpeichertErstDanach() throws Exception {
        MvcResult r = importiere("{\"name\":\"Datei\",\"enabled\":true,\"issuerUrl\":\"https://neu.example.com\",\"clientId\":\"neu\",\"clientSecret\":\""
                + NEU + "\",\"usernameAttribute\":\"upn\",\"autoCreateUsers\":true}");
        verify(service, never()).save(any());
        assertEquals("JSON importiert - bitte prüfen und speichern.", hinweis(r).titel());
        assertEquals("Datei", formular(r).getName());
        assertTrue(formular(r).isAutoCreateUsers());
        assertTrue(r.getModelAndView().getModel().get("attribute").toString().contains("upn"));
        sende(felder("speichern", "3").param("vorgemerkt", formular(r).getVorgemerkt()));
        assertEquals(NEU, gesichert().getClientSecret());
    }

    @Test
    void importOhneSecretBehaeltDasAlteUndMitLeeremEntferntEs() throws Exception {
        MvcResult r = importiere("{\"name\":\"Datei\"}");
        assertNull(formular(r).getVorgemerkt());
        assertTrue(secretGesetzt(r));
        r = importiere("{\"clientSecret\":\"\"}");
        assertFalse(secretGesetzt(r));
        sende(felder("speichern", "3").param("vorgemerkt", formular(r).getVorgemerkt()));
        assertEquals("", gesichert().getClientSecret());
    }

    @Test
    void kaputteDateiNenntIhrenInhaltNicht() throws Exception {
        assertEquals("Import fehlgeschlagen: Die Datei passt nicht.", hinweis(importiere("{\"clientSecret\": " + NEU + "}")).titel());
        assertEquals("Keine Datei ausgewählt.", hinweis(importiere("")).titel());
        var gross = new MockMultipartFile("datei", "oidc.json", "application/json", new byte[100_001]);
        assertEquals("Nur JSON-Dateien bis 100 KB.", hinweis(sende(multipart(SEITE).file(gross).param("aktion", "import"))).titel());
        var falsch = new MockMultipartFile("datei", "oidc.txt", "text/plain", "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals("Nur JSON-Dateien bis 100 KB.", hinweis(sende(multipart(SEITE).file(falsch).param("aktion", "import"))).titel());
    }

    @Test
    void downloadSchreibtDieKonfigurationAlsAnhang() throws Exception {
        gespeichert.setName("Bei spiel/1");
        var antwort = mvc.perform(post(SEITE).param("aktion", "download").param("id", "3")).andExpect(status().isOk()).andReturn().getResponse();
        assertEquals("attachment; filename=\"oidc-Bei_spiel_1.json\"", antwort.getHeader("Content-Disposition"));
        assertTrue(antwort.getContentAsString().contains("\"issuerUrl\" : \"https://idp.example.com\""));
    }

    @Test
    void loginLinkNimmtNurErlaubteWerte() throws Exception {
        MvcResult r = sende(get(SEITE).param("modus", "oidc").param("idp", " Google ").param("theme", "dunkel").param("sprache", "xx"));
        assertEquals("/login.html?modus=oidc&idp=google&theme=dunkel", r.getModelAndView().getModel().get("loginLink"));
    }
}
