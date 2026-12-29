/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.boot.plugins.security.AnmeldeWegeImpl;
import ch.plaintext.boot.plugins.security.PasskeyAdresse;
import ch.plaintext.boot.plugins.security.PasskeyAnmeldung;
import jakarta.servlet.http.Cookie;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** Card 2042: auto-redirect to the single active identity provider; Karte 3388: the buttons and the views of the login page. */
@ExtendWith(MockitoExtension.class)
class LoginSetupBeanTest {

    @Mock
    private SetupConfigService setupConfigService;

    @Mock
    private OidcConfigService oidcConfigService;

    @Mock
    private AnmeldeWegeImpl wege;
    @Mock
    private PasskeyAdresse passkeyAdresse;

    @InjectMocks
    private LoginSetupBean bean;

    @BeforeEach
    void ohneGewaehltenIdp() {
        lenient().when(setupConfigService.findFirstWithOidcAutoRedirect()).thenReturn(Optional.empty());
        lenient().when(wege.nutzbar()).thenReturn(EnumSet.of(Weg.PASSWORT, Weg.OIDC));
        ReflectionTestUtils.setField(bean, "autoRedirectEinzigerIdp", false);
    }

    @AfterEach
    void ohneAnfrage() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static OidcConfig idp(long id, String registrationId) {
        OidcConfig c = new OidcConfig();
        c.setId(id);
        c.setName(registrationId); // registrationId = name, kleingeschrieben
        c.setEnabled(true);
        return c;
    }

    private void nutzbar(Weg... w) {
        when(wege.nutzbar()).thenReturn(w.length == 0 ? EnumSet.noneOf(Weg.class) : EnumSet.of(w[0], w));
    }

    private void link(String... kv) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", "/login.html");
        for (int i = 0; i < kv.length; i += 2) {
            r.addParameter(kv[i], kv[i + 1]);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(r));
    }

    @Test
    @DisplayName("Default: form hidden in the setup and one provider - no redirect, as before")
    void defaultBleibtWieBisher() {
        nutzbar(Weg.OIDC);
        lenient().when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "mock")));

        assertFalse(bean.isPasswordManagementActive());
        assertFalse(bean.isOidcAutoRedirectActive());
        assertNull(bean.getOidcAutoRedirectRegistrationId());
    }

    @Test
    @DisplayName("Property on, password off, exactly one provider - redirect to it")
    void einzigerIdpMitAusgeblendetemFormular() {
        nutzbar(Weg.OIDC);
        ReflectionTestUtils.setField(bean, "autoRedirectEinzigerIdp", true);
        when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "mock")));

        assertFalse(bean.isPasswordManagementActive());
        assertTrue(bean.isOidcAutoRedirectActive());
        assertEquals("mock", bean.getOidcAutoRedirectRegistrationId());
    }

    @Test
    @DisplayName("Property on, password off, two providers - no redirect")
    void zweiIdpsKeinRedirect() {
        nutzbar(Weg.OIDC);
        ReflectionTestUtils.setField(bean, "autoRedirectEinzigerIdp", true);
        when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "mock"), idp(2, "google")));

        assertFalse(bean.isOidcAutoRedirectActive());
    }

    @Test
    @DisplayName("Property on, password on, one provider - no redirect (the user can still choose the form)")
    void formularSichtbarKeinRedirect() {
        ReflectionTestUtils.setField(bean, "autoRedirectEinzigerIdp", true);
        lenient().when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "mock")));

        assertTrue(bean.isPasswordManagementActive());
        assertFalse(bean.isOidcAutoRedirectActive());
    }

    @Test
    @DisplayName("Provider chosen in the setup wins, independent of the new properties; Karte 3388: not while OpenID is off")
    void gewaehlterIdpGewinnt() {
        SetupConfig setup = new SetupConfig();
        setup.setOidcAutoRedirectConfigId(2L);
        when(setupConfigService.findFirstWithOidcAutoRedirect()).thenReturn(Optional.of(setup));
        when(oidcConfigService.findAll()).thenReturn(List.of(idp(1, "mock"), idp(2, "google")));

        assertEquals("google", bean.getOidcAutoRedirectRegistrationId());
        assertTrue(bean.isOidcAutoRedirectActive());

        nutzbar(Weg.PASSWORT);
        assertNull(bean.getOidcAutoRedirectRegistrationId());
    }

    @Test
    void demoHinweisVorgabeLeerUndUnsichtbar() {
        assertEquals("", bean.getDemoHinweis());
        assertFalse(bean.isDemoHinweisActive());
    }

    @Test
    void demoHinweisGesetztWirdAngezeigt() {
        ReflectionTestUtils.setField(bean, "demoHinweis", "  Demo-Zugang: demo/demo · Root: root/root  ");
        assertEquals("Demo-Zugang: demo/demo · Root: root/root", bean.getDemoHinweis());
        assertTrue(bean.isDemoHinweisActive());
    }

    // ===== Karte 3388: Knöpfe und Ansichten =====

    @Test
    @DisplayName("Karte 3388: die Knöpfe in der Reihenfolge E-Mail, Passwort, OpenID; nur nutzbare Wege")
    void wegeAlsKnoepfe() {
        nutzbar(Weg.EMAIL, Weg.PASSWORT, Weg.OIDC);
        assertEquals(List.of("email", "passwort", "oidc"), bean.getWege());
        assertEquals("wahl", bean.getAnsicht());
        nutzbar(Weg.PASSWORT, Weg.OIDC);
        assertEquals(List.of("passwort", "oidc"), bean.getWege());
        nutzbar();
        assertEquals(List.of(), bean.getWege());
        assertEquals("wahl", bean.getAnsicht(), "die Seite sagt, dass keine Anmeldung moeglich ist");
    }

    @Test
    @DisplayName("Karte 3388: ein einziger Weg oeffnet sich sofort; bestehende Instanzen mit nur Passwort sehen das Formular")
    void einzigerWegOeffnetSichSofort() {
        nutzbar(Weg.PASSWORT);
        assertEquals("passwort", bean.getAnsicht());
        nutzbar(Weg.OIDC);
        when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "a"), idp(2, "b")));
        assertEquals("oidc", bean.getAnsicht(), "mehrere Anbieter: die Auswahl");
        when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "a")));
        assertEquals("wahl", bean.getAnsicht(), "ein Anbieter: der Knopf traegt seine Beschriftung");
        assertEquals("a", bean.getEinzigerAnbieter().getRegistrationId());
    }

    @Test
    @DisplayName("Karte 3388: ?weg=passwort und ?error=true zeigen das Formular, ?weg=oidc die Anbieter")
    void ansichtAusDemLink() {
        lenient().when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "a"), idp(2, "b")));
        link("weg", "passwort");
        assertEquals("passwort", bean.getAnsicht());
        link("error", "true");
        assertEquals("passwort", bean.getAnsicht(), "nach einem falschen Passwort bleibt das Formular mit der Meldung");
        link("error", "oidc");
        assertEquals("wahl", bean.getAnsicht());
        link("weg", "oidc");
        assertEquals("oidc", bean.getAnsicht());
        link("weg", "quatsch");
        assertEquals("wahl", bean.getAnsicht());
        link("modus", "oidc", "weg", "passwort");
        assertEquals("oidc", bean.getAnsicht(), "modus=oidc blendet das Passwort aus, auch mit ?weg=passwort");
    }

    @Test
    @DisplayName("Karte 3388: die Links der Seite tragen modus, lang und theme eines Login-Links weiter")
    void linkParameter() {
        assertEquals("/anmelden", bean.link("/anmelden"));
        link("modus", "beide", "lang", "fr", "theme", "dunkel", "idp", "x");
        assertEquals("/anmelden?modus=beide&lang=fr&theme=dark", bean.link("/anmelden"));
        assertEquals("/login.html?weg=passwort&modus=beide&lang=fr&theme=dark", bean.link("/login.html?weg=passwort"));
        link("lang", "xx");
        assertEquals("/anmelden", bean.link("/anmelden"), "nur gueltige Werte");
    }

    // ===== Karte 2608: Login-Links =====

    @Test
    @DisplayName("Karte 2608: ohne Link beide Wege (Standard), mit modus nur der gewählte")
    void modusAusLink() {
        assertEquals("beide", bean.getModus());
        assertTrue(bean.isLokalSichtbar() && bean.isOidcSichtbar());
        link("modus", "lokal");
        assertTrue(bean.isLokalSichtbar());
        assertFalse(bean.isOidcSichtbar());
        link("modus", "oidc");
        assertFalse(bean.isLokalSichtbar());
        link("idp", "google");
        assertEquals("oidc", bean.getModus());
        link("modus", "quatsch");
        assertEquals("beide", bean.getModus());
    }

    @Test
    @DisplayName("Karte 2608: modus=oidc mit genau einem Anbieter leitet weiter und gibt idp/theme/lang mit")
    void oidcLinkLeitetWeiter() {
        lenient().when(oidcConfigService.getActiveConfigs()).thenReturn(List.of(idp(1, "plaintext-login")));
        link("modus", "oidc", "idp", "github", "theme", "hell", "lang", "it");
        assertEquals("plaintext-login", bean.getOidcAutoRedirectRegistrationId());
        assertEquals("?idp=github&theme=light&lang=it", bean.getOidcWeiter());
    }

    @Test
    @DisplayName("Karte 2608: modus=lokal unterdrückt die im Setup gewählte Weiterleitung (app)")
    void lokalLinkOhneWeiterleitung() {
        SetupConfig setup = new SetupConfig();
        setup.setOidcAutoRedirectConfigId(1L);
        lenient().when(setupConfigService.findFirstWithOidcAutoRedirect()).thenReturn(Optional.of(setup));
        lenient().when(oidcConfigService.findAll()).thenReturn(List.of(idp(1, "keycloak")));
        assertEquals("keycloak", bean.getOidcAutoRedirectRegistrationId());
        link("modus", "lokal");
        assertNull(bean.getOidcAutoRedirectRegistrationId());
        link("modus", "beide");
        assertFalse(bean.isOidcAutoRedirectActive());
    }

    @Test
    @DisplayName("Karte 2608: Standard der Instanz plaintext.login.modus")
    void standardDerInstanz() {
        ReflectionTestUtils.setField(bean, "standardModus", "lokal");
        assertFalse(bean.isOidcSichtbar());
        link("modus", "beide");
        assertTrue(bean.isOidcSichtbar());
    }

    // Karte 3388 (Teil 2)
    private void passkeyAn() {
        nutzbar(Weg.PASSWORT, Weg.OIDC);
        when(wege.offen(Weg.PASSKEY)).thenReturn(true);
        when(passkeyAdresse.hier(org.mockito.ArgumentMatchers.any())).thenReturn(true);
    }

    @Test
    @DisplayName("Passkey steht zuoberst, aber nur unter der Passkey-Adresse")
    void passkeyKnopfZuoberstNurUnterDerAdresse() {
        passkeyAn();
        link();
        assertEquals("passkey", bean.getWege().get(0));
        assertEquals("wahl", bean.getAnsicht());
        when(passkeyAdresse.hier(org.mockito.ArgumentMatchers.any())).thenReturn(false);
        assertFalse(bean.getWege().contains("passkey"), "Mandatsadresse: kein Knopf");
    }

    @Test
    @DisplayName("Gemerkter Weg: Ansicht passkey nur mit Cookie, nie nach Fehler, Abmelden oder ?weg=")
    void gemerkterWegNurMitCookie() {
        passkeyAn();
        link();
        MockHttpServletRequest r = (MockHttpServletRequest) ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
        assertEquals("wahl", bean.getAnsicht(), "ohne Cookie");
        r.setCookies(new Cookie(PasskeyAnmeldung.COOKIE, PasskeyAnmeldung.COOKIE_WERT));
        assertEquals("passkey", bean.getAnsicht());
        r.addParameter("error", "passkey");
        assertEquals("wahl", bean.getAnsicht(), "nach einem Fehler nie automatisch");
        link("logout", "");
        r = (MockHttpServletRequest) ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
        r.setCookies(new Cookie(PasskeyAnmeldung.COOKIE, PasskeyAnmeldung.COOKIE_WERT));
        assertEquals("wahl", bean.getAnsicht(), "nach dem Abmelden nie automatisch");
        link("weg", "wahl");
        r = (MockHttpServletRequest) ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
        r.setCookies(new Cookie(PasskeyAnmeldung.COOKIE, PasskeyAnmeldung.COOKIE_WERT));
        assertEquals("wahl", bean.getAnsicht(), "Andere Anmeldung zeigt die Wahl");
    }
}
