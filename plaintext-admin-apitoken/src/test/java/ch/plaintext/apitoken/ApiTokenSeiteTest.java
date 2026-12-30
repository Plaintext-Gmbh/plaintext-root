/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.mcpfreigabe.McpWerkzeugVerzeichnis;
import ch.plaintext.verbindung.Verbindungen;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Karte 3403: binding, role cap and one-time display of {@code api-token.html}. Takes over what the tests of the former JSF
 * bean held: one-time display (Karte 2991), the chosen scope arrives (Karte 504), role cap (Karten 1363, 1365, 2992),
 * foreign ids (Karte 3173), modules (Karte 3385).
 */
class ApiTokenSeiteTest {

    private static final String JWT = "eyJ.geheim-nur-einmal.sig";

    private final ApiTokenService service = mock(ApiTokenService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final McpWerkzeugVerzeichnis verzeichnis = mock(McpWerkzeugVerzeichnis.class);
    private final MockHttpSession sitzung = new MockHttpSession();
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("verzeichnis", verzeichnis));
        ApiTokenSeite seite = new ApiTokenSeite(service, new ApiTokenScopeDeckel(), security,
                beans.getBeanProvider(Verbindungen.class), beans.getBeanProvider(McpWerkzeugVerzeichnis.class));
        ReflectionTestUtils.setField(seite, "baseUrl", "https://app.example.ch");
        ReflectionTestUtils.setField(seite, "endpunkt", "/api");
        mvc = MockMvcBuilders.standaloneSetup(seite).setViewResolvers((name, sprache) -> name.startsWith("redirect:")
                ? new org.springframework.web.servlet.view.RedirectView(name.substring(9)) : (m, anfrage, antwort) -> { }).build();
        when(security.getId()).thenReturn(5L);
        when(security.getMandat()).thenReturn("default");
        when(security.getUser()).thenReturn("anna@example.ch");
        when(service.createToken(any(), any(), any(), any(), anyInt(), any(), any())).thenReturn(JWT);
        when(service.regenerateToken(any(), any(), any(), any())).thenReturn(JWT);
        rollen("ROLE_USER", "ROLE_ADMIN");
    }

    private void rollen(String... rollen) {
        when(security.getAuthentication()).thenReturn(new UsernamePasswordAuthenticationToken("anna@example.ch", null,
                Arrays.stream(rollen).map(SimpleGrantedAuthority::new).toList()));
    }

    private static ApiToken token(long id, String name, String scope, Integer tage) {
        ApiToken t = new ApiToken();
        t.setId(id);
        t.setTokenName(name);
        t.setScope(scope);
        t.setExpiresAt(tage == null ? null : LocalDateTime.now().plusDays(tage));
        return t;
    }

    private MvcResult erstellen(String... felder) throws Exception {
        var anfrage = post("/api-token.html").session(sitzung).param("aktion", "erstellen");
        for (int i = 0; i < felder.length; i += 2) {
            anfrage.param(felder[i], felder[i + 1]);
        }
        return mvc.perform(anfrage).andExpect(status().isOk()).andReturn();
    }

    private void nichtsAusgestellt() {
        verify(service, never()).createToken(any(), any(), any(), any(), anyInt(), any(), any());
        verify(service, never()).regenerateToken(any(), any(), any(), any());
    }

    @Test
    void neuesTokenStehtNurInDerAntwortNieInDerSitzung() throws Exception {
        MvcResult r = mvc.perform(post("/api-token.html").session(sitzung).param("aktion", "erstellen").param("name", "Backup-Skript"))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();

        var einmal = (ApiTokenSeite.Einmal) r.getModelAndView().getModel().get("einmal");
        assertThat(einmal.jwt()).isEqualTo(JWT);
        assertThat(einmal.curl()).isEqualTo("curl -H \"Authorization: Bearer " + JWT + "\" https://app.example.ch/api");
        assertThat(Collections.list(sitzung.getAttributeNames())).isEmpty();
        assertThat(r.getFlashMap().isEmpty()).isTrue();
        mvc.perform(get("/api-token.html").session(sitzung)).andExpect(model().attributeDoesNotExist("einmal"));
    }

    @Test
    void ohneAngabeGiltDerEngsteZugriff() throws Exception {
        erstellen("name", " Backup-Skript ");
        verify(service).createToken(5L, "default", "Backup-Skript", "anna@example.ch", 90, "READ", List.of());
    }

    @ParameterizedTest
    @CsvSource({"READ, 30, 90, 30", "WRITE, 365, 90, 365", "ADMIN, frei, 10, 10"})
    void gewaehltesKommtAn(String scope, String dauer, String tage, int erwartet) throws Exception {
        erstellen("name", "x", "scope", scope, "dauer", dauer, "tage", tage);
        verify(service).createToken(5L, "default", "x", "anna@example.ch", erwartet, scope, List.of());
    }

    @ParameterizedTest
    @CsvSource({"scope, SUPER", "dauer, 6", "dauer, 9999", "dauer, bald", "module, fremd"})
    void ungueltigeEingabeStelltNichtsAus(String feld, String wert) throws Exception {
        assertThat(erstellen("name", "x", feld, wert).getModelAndView().getModel()).containsEntry("dialog", true).doesNotContainKey("einmal");
        nichtsAusgestellt();
    }

    @Test
    void ohneNameNichts() throws Exception {
        assertThat(fehlerAmNamen(erstellen("name", "  "))).startsWith("Bitte einen Namen");
        nichtsAusgestellt();
    }

    @ParameterizedTest
    @ValueSource(strings = {"6", "366", "", "abc"})
    void freieDauerNurVonSiebenBis365(String tage) throws Exception {
        assertThat(erstellen("name", "x", "dauer", "frei", "tage", tage).getModelAndView().getModel()).containsEntry("dialog", true);
        nichtsAusgestellt();
    }

    @Test
    void nameZuLang() throws Exception {
        erstellen("name", "x".repeat(ApiTokenSeite.NAME_MAX + 1));
        nichtsAusgestellt();
        erstellen("name", "x".repeat(ApiTokenSeite.NAME_MAX));
        verify(service).createToken(any(), any(), any(), any(), anyInt(), any(), any());
    }

    @Test
    void ohneAdminRolleKeinAdminToken() throws Exception {
        rollen("ROLE_USER");
        mvc.perform(get("/api-token.html").param("aktion", "neu")).andExpect(model().attribute("scopes", List.of("READ")));
        erstellen("name", "x", "scope", "ADMIN");
        nichtsAusgestellt();
    }

    @Test
    void moduleNurWoSieDurchgesetztWerden() throws Exception {
        when(verzeichnis.werkzeugeJeGruppe()).thenReturn(Map.of("anwendung", List.of()));
        mvc.perform(get("/api-token.html").param("aktion", "neu")).andExpect(model().attribute("module", List.of()));
        erstellen("name", "x", "module", "anwendung");
        nichtsAusgestellt();

        when(service.istModulbegrenzungMoeglich()).thenReturn(true);
        erstellen("name", "x", "module", "anwendung");
        verify(service).createToken(5L, "default", "x", "anna@example.ch", 90, "READ", List.of("anwendung"));
    }

    @Test
    void ablehnungDesDienstesStehtAmNamen() throws Exception {
        when(service.createToken(any(), any(), any(), any(), anyInt(), any(), any())).thenThrow(new IllegalStateException("voll"));
        when(service.getAllTokens(5L, "default")).thenReturn(List.of(token(1, "alt", "READ", -3)));
        assertThat(fehlerAmNamen(erstellen("name", "alt"))).contains("Erneuern Sie jenes");
        assertThat(fehlerAmNamen(erstellen("name", "neu"))).doesNotContain("Erneuern Sie jenes");
    }

    private static String fehlerAmNamen(MvcResult r) {
        var fehler = (org.springframework.validation.BindingResult) r.getModelAndView().getModel().get("org.springframework.validation.BindingResult.neu");
        return fehler.getFieldError("name").getDefaultMessage();
    }

    @Test
    void erneuertesTokenErscheintEinmal() throws Exception {
        when(service.getAllTokens(5L, "default")).thenReturn(List.of(token(9, "alt", "ADMIN", 3)));
        MvcResult r = mvc.perform(post("/api-token.html").session(sitzung).param("aktion", "erneuern").param("id", "9"))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        verify(service).regenerateToken(9L, 5L, "default", "anna@example.ch");
        assertThat(((ApiTokenSeite.Einmal) r.getModelAndView().getModel().get("einmal")).jwt()).isEqualTo(JWT);
        assertThat(Collections.list(sitzung.getAttributeNames())).isEmpty();
    }

    /** Karte 2992: who lost ADMIN does not get an ADMIN token back by renewing. */
    @Test
    void erneuernHebtDieRollengrenzeNichtAuf() throws Exception {
        rollen("ROLE_USER");
        when(service.getAllTokens(5L, "default")).thenReturn(List.of(token(9, "alt", "ADMIN", 3)));
        MvcResult r = mvc.perform(post("/api-token.html").param("aktion", "erneuern").param("id", "9")).andReturn();
        nichtsAusgestellt();
        assertThat(((Meldung) r.getModelAndView().getModel().get("meldung")).fehler()).isTrue();
    }

    @Test
    void fremdeNummerGibtEsNicht() throws Exception {
        when(service.getAllTokens(5L, "default")).thenReturn(List.of(token(1, "eigenes", "READ", 3)));
        for (String aktion : List.of("erneuern", "widerrufen")) {
            mvc.perform(post("/api-token.html").param("aktion", aktion).param("id", "2")).andExpect(status().isNotFound());
        }
        nichtsAusgestellt();
        verify(service, never()).invalidateToken(any(), any(), any());

        mvc.perform(post("/api-token.html").param("aktion", "widerrufen").param("id", "1")).andExpect(redirectedUrl("/api-token.html"));
        verify(service).invalidateToken(1L, 5L, "default");
    }

    @Test
    void listeZeigtZuerstWasAblaeuft() throws Exception {
        when(service.getAllTokens(5L, "default")).thenReturn(List.of(token(1, "abgelaufen", "READ", -3), token(2, "spaeter", "EINTRAGEN", 60),
                token(3, "bald", null, 4), token(4, "ohne Ablauf", "ADMIN", null)));
        @SuppressWarnings("unchecked")
        var zeilen = (List<ApiTokenSeite.Zeile>) mvc.perform(get("/api-token.html")).andReturn().getModelAndView().getModel().get("tokens");
        assertThat(zeilen).extracting(ApiTokenSeite.Zeile::name).containsExactly("bald", "spaeter", "ohne Ablauf", "abgelaufen");
        // Karte 2992: an old row does not know its scope, the list must not claim READ for it.
        assertThat(zeilen).extracting(ApiTokenSeite.Zeile::darf)
                .containsExactly("Zugriff unbekannt", "Lesen und ändern", "Alles, auch löschen", "Nur lesen");
        assertThat(zeilen.getFirst().tage()).isEqualTo(4);
    }
}
