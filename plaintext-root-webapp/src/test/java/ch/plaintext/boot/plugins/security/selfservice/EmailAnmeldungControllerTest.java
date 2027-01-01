/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.boot.plugins.security.service.MyUserDetailsService;
import ch.plaintext.anmeldung.AnmeldeRahmen;
import ch.plaintext.boot.plugins.jsf.oberflaeche.Oberflaeche;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.boot.plugins.security.AnmeldeWegeImpl;
import ch.plaintext.boot.plugins.security.SessionLoginFinalizer;
import ch.plaintext.boot.plugins.security.oidc.KontoBestaetigen;
import ch.plaintext.boot.plugins.security.oidc.PlaintextOidcUserService;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Geprueft;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Gestartet;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Pruefung;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Start;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.web.WebAttributes;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;

/** Karte 3156: what the pages answer to each outcome of the service. The whole way with mails: EmailAnmeldungIT. */
class EmailAnmeldungControllerTest {

    private static final String EMAIL = "kundin@example.org";

    private final EmailAnmeldungService service = mock(EmailAnmeldungService.class);
    private final SelfServiceController texte = mock(SelfServiceController.class);
    private final MyUserDetailsService konten = mock(MyUserDetailsService.class);
    private final SessionLoginFinalizer abschluss = mock(SessionLoginFinalizer.class);
    private final AnmeldeRahmen rahmen = mock(AnmeldeRahmen.class);
    private final Oberflaeche oberflaeche = mock(Oberflaeche.class);
    private final OidcConfigService oidc = mock(OidcConfigService.class);
    private final PlaintextOidcUserService oidcBenutzer = mock(PlaintextOidcUserService.class);
    private final AnmeldeWegeImpl wege = mock(AnmeldeWegeImpl.class);
    private final EmailAnmeldungProperties props = new EmailAnmeldungProperties();
    private final MockHttpSession sitzung = new MockHttpSession();
    private MockMvc mvc;
    private EmailAnmeldungController controller;

    @BeforeEach
    void aufbauen() {
        when(texte.uebersetzt(anyString(), anyString())).thenAnswer(a -> a.<String>getArgument(0).replace("{{", "").replace("}}", ""));
        when(rahmen.anbieter()).thenReturn(new AnmeldeRahmen.Anbieter("Studio Muster", null, "000 000 00 00"));
        when(rahmen.vorhaben()).thenReturn(Optional.empty());
        when(konten.loadUser(EMAIL, Weg.EMAIL)).thenReturn(konto(false));
        // Karte 3388: the tests of Karte 3156 run as the instance with email-code; the card look has its own test below
        when(wege.emailCode()).thenReturn(true);
        when(wege.offen(Weg.PASSWORT)).thenReturn(true);
        controller = new EmailAnmeldungController(service, texte, konten, abschluss, anbieter(rahmen), oberflaeche,
                "App", props, anbieter(oidc), oidcBenutzer, wege);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("Karte 3388: als Seite der Login-Karte: Titel, Knopf und der Weg zurueck; /anmelden/passwort fuehrt zur Login-Seite")
    void alsLoginKarte() throws Exception {
        when(wege.emailCode()).thenReturn(false);
        String seite = mvc.perform(get("/anmelden")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(seite).contains("class=\"pt-hell karte\"").contains("<h1>Per E-Mail anmelden</h1>").contains(">Code senden<")
                .contains("href=\"/login.html\"").contains("js/login-farbe.js").contains("Andere Anmeldung").doesNotContain("Mit Passwort anmelden");
        mvc.perform(get("/anmelden/passwort")).andExpect(status().isSeeOther()).andExpect(header().string("Location", "/login.html?weg=passwort"));

        when(wege.offen(Weg.PASSWORT)).thenReturn(false);
        when(wege.emailCode()).thenReturn(true);
        assertThat(mvc.perform(get("/anmelden")).andReturn().getResponse().getContentAsString()).doesNotContain("Mit Passwort anmelden").doesNotContain("login-farbe.js");
        mvc.perform(get("/anmelden/passwort")).andExpect(status().isSeeOther()).andExpect(header().string("Location", "/anmelden"));
    }

    @Test
    @DisplayName("Karte 3453: der Link Admin nur mit der Einstellung und nur auf den eigenen Seiten; der Passwortweg bleibt offen")
    void adminLink() throws Exception {
        String link = "<footer><a class=\"admin\" href=\"/login.html?admin=1&amp;lang=de\">Admin</a></footer>";
        assertThat(mvc.perform(get("/anmelden")).andReturn().getResponse().getContentAsString()).doesNotContain("admin=1").contains("Mit Passwort anmelden");
        props.setAdminLink(true);
        assertThat(mvc.perform(get("/anmelden")).andReturn().getResponse().getContentAsString()).contains(link).doesNotContain("Mit Passwort anmelden");
        assertThat(mvc.perform(get("/anmelden/passwort")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .contains(link).contains("name=\"password\"");
        when(wege.emailCode()).thenReturn(false);
        assertThat(mvc.perform(get("/anmelden")).andReturn().getResponse().getContentAsString()).doesNotContain("admin=1");
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> anbieter(T bean) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(bean);
        return p;
    }

    private static UserDetails konto(boolean gesperrt) {
        return User.withUsername(EMAIL).password("").accountLocked(gesperrt).authorities("ROLE_USER").build();
    }

    private EmailAnmeldung vorgang(Pruefung stand) {
        EmailAnmeldung a = new EmailAnmeldung();
        a.setEmail(EMAIL);
        a.setTitel("Schneiden & Föhnen");
        a.setZeilen("Freitag\n14.30 Uhr");
        a.setZiel("/myuser.html?wahl=7");
        a.setExpiresAt(Instant.now().plusSeconds(600));
        sitzung.setAttribute(EmailAnmeldungController.VORGANG, "v");
        when(service.vorgang("v")).thenReturn(Optional.of(a));
        when(service.link("t")).thenReturn(Optional.of(a));
        when(service.stand(a)).thenReturn(stand);
        return a;
    }

    private MockHttpServletRequestBuilder mit(MockHttpServletRequestBuilder b) {
        return b.session(sitzung);
    }

    /** Karte 3393: the buttons of useradmin and myuser send the mail of this page; a closed way sends nothing. */
    @Test
    void linkSenden_wieDieSeite_nurBeiOffenemWeg() {
        when(wege.offen(Weg.EMAIL)).thenReturn(true);
        when(texte.basisUrl()).thenReturn("https://app.example.org");
        startErgibt(Start.GESENDET);
        assertThat(controller.linkSenden(EMAIL)).as("Karte 3425: an account that may not use the way gets no «sent»").isFalse();
        when(service.darfAnmelden(EMAIL)).thenReturn(true);
        assertThat(controller.offen()).isTrue();
        assertThat(controller.linkSenden(EMAIL)).isTrue();
        verify(service).starten(eq(EMAIL), isNull(), any(), isNull(), eq("https://app.example.org"), any());

        startErgibt(Start.ZU_VIELE);
        assertThat(controller.linkSenden(EMAIL)).isFalse();

        when(wege.offen(Weg.EMAIL)).thenReturn(false);
        assertThat(controller.offen()).isFalse();
        assertThat(controller.linkSenden(EMAIL)).isFalse();
        verify(service, times(2)).starten(anyString(), any(), any(), any(), any(), any());
    }

    private void startErgibt(Start start) {
        when(service.starten(anyString(), any(), any(), any(), any(), any())).thenReturn(new Gestartet(start, "neu"));
    }

    @ParameterizedTest
    @CsvSource({"GESENDET,303,''", "ZU_VIELE,429,Bitte warten Sie 15 Minuten", "TAGESGRENZE,429,Heute senden wir keine weiteren Codes",
            "VERSAND_GESTOERT,503,Wir können gerade keine E-Mail senden"})
    void adresseAbgeschickt(Start start, int status, String text) throws Exception {
        startErgibt(start);
        mvc.perform(mit(post("/anmelden")).param("email", " Kundin@Example.org ")).andExpect(status().is(status)).andExpect(content().string(containsString(text)));
        verify(service).starten(eq(EMAIL), any(), any(), any(), any(), any());
    }

    @Test
    void unvollstaendigeAdresse_gehtNichtAnDenService() throws Exception {
        mvc.perform(mit(post("/anmelden")).param("email", "halb@<b>")).andExpect(status().is(422))
                .andExpect(content().string(allOf(containsString("nicht vollständig"), containsString("halb@&lt;b&gt;"))));
        verify(service, never()).starten(any(), any(), any(), any(), any(), any());
    }

    @Test
    void ausgefuellteAdresse_lasstSichVergessen() throws Exception {
        String wert = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(EMAIL.getBytes());
        mvc.perform(get("/anmelden").cookie(new Cookie(EmailAnmeldungController.ADRESSE, wert), new Cookie("plaintext-theme", "dark")))
                .andExpect(content().string(allOf(containsString("value=\"" + EMAIL + "\""), containsString("Andere E-Mail verwenden"), containsString("pt-dunkel"))));
        mvc.perform(get("/anmelden").cookie(new Cookie(EmailAnmeldungController.ADRESSE, "%%")))
                .andExpect(content().string(not(containsString("Andere E-Mail verwenden"))));
        sitzung.setAttribute(EmailAnmeldungController.VORGANG, "v");
        mvc.perform(mit(post("/anmelden/andere"))).andExpect(redirectedUrl("/anmelden"))
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")))
                .andExpect(request().sessionAttributeDoesNotExist(EmailAnmeldungController.VORGANG));
    }

    @Test
    void knoepfeNurMitNamenUndAktiverKonfiguration() throws Exception {
        OidcConfig c = new OidcConfig();
        c.setName("coiffeur");
        when(oidc.getActiveConfig()).thenReturn(Optional.of(c));
        mvc.perform(get("/anmelden")).andExpect(content().string(not(containsString("Weiter mit"))));
        props.setAnbieter(List.of("google", "nicht erlaubt"));
        mvc.perform(get("/anmelden")).andExpect(content().string(allOf(containsString("Weiter mit Google"), not(containsString("erlaubt")))));
        when(oidc.getActiveConfig()).thenReturn(Optional.empty());
        mvc.perform(get("/anmelden")).andExpect(content().string(not(containsString("Weiter mit"))));
    }

    @Test
    void rueckkehrVomAnbieterUndNachDemAbmelden() throws Exception {
        mvc.perform(get("/anmelden?abgemeldet=1")).andExpect(content().string(containsString("Sie sind abgemeldet.")));
        mvc.perform(get("/anmelden?anbieter=fehler")).andExpect(content().string(containsString("hat nicht geklappt")));
        sitzung.setAttribute(WebAttributes.AUTHENTICATION_EXCEPTION,
                new OAuth2AuthenticationException(new OAuth2Error(PlaintextOidcUserService.EMAIL_NICHT_BESTAETIGT)));
        mvc.perform(mit(get("/anmelden?anbieter=fehler"))).andExpect(content().string(containsString("nicht bestätigt")));
        wartendesKonto(true);
        mvc.perform(mit(get("/anmelden?anbieter=fehler")))
                .andExpect(content().string(allOf(containsString("einmal mit einem Code"), containsString("value=\"" + EMAIL + "\""))));
    }

    private KontoBestaetigen wartendesKonto(boolean gilt) {
        KontoBestaetigen k = mock(KontoBestaetigen.class);
        when(k.getBenutzername()).thenReturn(EMAIL);
        when(k.gilt()).thenReturn(gilt);
        sitzung.setAttribute(WebAttributes.AUTHENTICATION_EXCEPTION, k);
        return k;
    }

    @Test
    void codeSeite() throws Exception {
        mvc.perform(get("/anmelden/code")).andExpect(redirectedUrl("/anmelden?pt-abgelaufen=1"));
        mvc.perform(post("/anmelden/code").param("code", "1")).andExpect(redirectedUrl("/anmelden?pt-abgelaufen=1"));
        vorgang(Pruefung.OK);
        mvc.perform(mit(get("/anmelden/code?neu=1")))
                .andExpect(content().string(allOf(containsString(EMAIL), containsString("Neue E-Mail unterwegs"), containsString("tel:0000000000"))));
        when(service.mitCode("v", "111111")).thenReturn(new Geprueft(Pruefung.FALSCH, null, null, 3));
        mvc.perform(mit(post("/anmelden/code")).param("code", "111111")).andExpect(status().is(422))
                .andExpect(content().string(containsString("Verbleibende Versuche: 3")));
    }

    @ParameterizedTest
    @CsvSource({"GESPERRT,Neuer Code nötig", "BENUTZT,Dieser Code wurde schon benutzt", "ABGELAUFEN,Der Code ist abgelaufen"})
    void verbraucht_immerMitWegZuEinemNeuenCode(Pruefung stand, String titel) throws Exception {
        vorgang(stand);
        when(service.mitCode("v", "1")).thenReturn(Geprueft.nur(stand));
        when(service.mitLink("t")).thenReturn(Geprueft.nur(stand));
        for (MockHttpServletRequestBuilder b : List.of(get("/anmelden/code"), post("/anmelden/code").param("code", "1"),
                get("/anmelden/link?token=t"), post("/anmelden/link").param("token", "t"))) {
            mvc.perform(mit(b)).andExpect(status().isGone())
                    .andExpect(content().string(allOf(containsString(titel), containsString("Neuen Code senden"), containsString("Schneiden &amp; F"))));
        }
        mvc.perform(get("/anmelden/link?token=unbekannt")).andExpect(status().isGone()).andExpect(content().string(containsString("Neuen Code anfordern")));
    }

    @Test
    void nochmals_nimmtDieGespeicherteAdresse() throws Exception {
        mvc.perform(post("/anmelden/nochmals")).andExpect(redirectedUrl("/anmelden?pt-abgelaufen=1"));
        vorgang(Pruefung.ABGELAUFEN);
        startErgibt(Start.GESENDET);
        mvc.perform(mit(post("/anmelden/nochmals")).param("email", "fremd@example.org")).andExpect(redirectedUrl("/anmelden/code?neu=1"));
        verify(service).starten(eq(EMAIL), eq("v"), any(), eq(new AnmeldeRahmen.Vorhaben("Schneiden & Föhnen", List.of("Freitag", "14.30 Uhr"),
                "/myuser.html?wahl=7")), any(), any());
    }

    @Test
    void link_zeigtNurAn_erstDerKlickMeldetAn() throws Exception {
        vorgang(Pruefung.OK);
        mvc.perform(get("/anmelden/link?token=t")).andExpect(status().isOk()).andExpect(content().string(containsString("Willkommen")));
        verify(service, never()).mitLink(any());
        when(service.mitLink("t")).thenReturn(new Geprueft(Pruefung.OK, EMAIL, "/ziel", 0));
        mvc.perform(mit(post("/anmelden/link")).param("token", "t"))
                .andExpect(header().string("Set-Cookie", allOf(containsString("HttpOnly"), containsString("Path=/anmelden"))))
                .andExpect(request().attribute(EmailAnmeldungController.ZIEL, "/ziel"))
                .andExpect(request().sessionAttribute(EmailAnmeldungController.PER_EMAIL, EMAIL));
        verify(abschluss).finalizeLogin(any(), any(), any(), any(), any());
        verify(oidcBenutzer, never()).verknuepfeBestaetigt(any());
    }

    private void anmeldenMitCode() throws Exception {
        vorgang(Pruefung.OK);
        when(service.mitCode("v", "123456")).thenReturn(new Geprueft(Pruefung.OK, EMAIL, null, 0));
        mvc.perform(mit(post("/anmelden/code")).param("code", "123456"));
    }

    @Test
    void wartendesAnbieterkonto_wirdMitDemCodeVerknuepft() throws Exception {
        KontoBestaetigen k = wartendesKonto(true);
        anmeldenMitCode();
        verify(oidcBenutzer).verknuepfeBestaetigt(k);
    }

    @Test
    void wartendesAnbieterkonto_abgelaufenOderGesperrt_wirdNichtVerknuepft() throws Exception {
        wartendesKonto(false);
        anmeldenMitCode();
        wartendesKonto(true);
        when(konten.loadUser(EMAIL, Weg.EMAIL)).thenReturn(konto(true));
        anmeldenMitCode();
        verify(oidcBenutzer, never()).verknuepfeBestaetigt(any());
    }

    @Test
    void anmeldungScheitert_freundlicheSeiteOhneGrund() throws Exception {
        vorgang(Pruefung.OK);
        when(service.mitCode("v", "123456")).thenReturn(new Geprueft(Pruefung.OK, EMAIL, null, 0));
        doThrow(new IllegalStateException("intern")).when(abschluss).finalizeLogin(any(), any(), any(), any(), any());
        mvc.perform(mit(post("/anmelden/code")).param("code", "123456")).andExpect(status().isForbidden())
                .andExpect(content().string(allOf(containsString("gerade nicht möglich"), not(containsString("intern")))))
                .andExpect(request().sessionAttributeDoesNotExist(EmailAnmeldungController.PER_EMAIL));
    }

    @Test
    void passwortSeite() throws Exception {
        mvc.perform(get("/anmelden/passwort")).andExpect(content().string(not(containsString("role=\"alert\""))));
        mvc.perform(get("/anmelden/passwort?fehler=1")).andExpect(content().string(containsString("E-Mail oder Passwort stimmt nicht.")));
    }
}
