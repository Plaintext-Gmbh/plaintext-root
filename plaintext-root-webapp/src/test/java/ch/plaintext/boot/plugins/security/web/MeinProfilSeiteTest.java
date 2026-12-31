/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.apitoken.ApiToken;
import ch.plaintext.apitoken.ApiTokenService;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.security.AnmeldeWegeImpl;
import ch.plaintext.boot.plugins.security.PasskeyKonten;
import ch.plaintext.boot.plugins.security.PasskeyVerwaltung;
import ch.plaintext.boot.plugins.security.lockout.AccountLockoutService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.BenutzerBildRepository;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController;
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.boot.plugins.security.totp.TotpAuthenticationService;
import ch.plaintext.boot.plugins.security.totp.TotpService;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.settings.ISetupConfigService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Karte 3403: rules of {@code myuser.html}. Takes over what the tests of the former JSF bean held: password change
 * (Karten 306, 1495, 3059, 3156), two-factor setup (S-5), passkeys (3388). Every hidden section also refuses a hand-made request.
 */
class MeinProfilSeiteTest {

    private static final String ANNA = "anna.muster@example.ch";
    private static final String ALT = "altes-Passwort-1";
    private static final String NEU = "neues-Passwort-2";

    private final MyUserRepository konten = mock(MyUserRepository.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final ISetupConfigService setup = mock(ISetupConfigService.class);
    private final TotpService totp = mock(TotpService.class);
    private final TotpAuthenticationService zweiFaktor = mock(TotpAuthenticationService.class);
    private final AccountLockoutService sperre = mock(AccountLockoutService.class);
    private final AnmeldedatenWiderruf widerruf = mock(AnmeldedatenWiderruf.class);
    private final ApiTokenService tokens = mock(ApiTokenService.class);
    private final UserCredentialRepository passkeys = mock(UserCredentialRepository.class);
    private final PasskeyKonten passkeyKonten = mock(PasskeyKonten.class);
    private final PasskeyVerwaltung passkeyVerwaltung = mock(PasskeyVerwaltung.class);
    private final AnmeldeWegeImpl wege = mock(AnmeldeWegeImpl.class);
    private final UserPreferencesBackingBean einstellungen = mock(UserPreferencesBackingBean.class);
    private final BenutzerBildRepository bilder = mock(BenutzerBildRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final MockHttpSession sitzung = new MockHttpSession();
    private final MyUserEntity anna = new MyUserEntity();
    private MockMvc mvc;

    @BeforeEach
    void seite() {
        mvc = MockMvcBuilders.standaloneSetup(new MeinProfilSeite(konten, security, setup, totp, zweiFaktor, sperre,
                        widerruf, tokens, passkeys, passkeyKonten, passkeyVerwaltung, wege, encoder, einstellungen, bilder))
                .setViewResolvers((name, sprache) -> name.startsWith("redirect:") ? new RedirectView(name.substring(9))
                        : (m, anfrage, antwort) -> { }).build();
        anna.setId(5L);
        anna.setUsername(ANNA);
        anna.setPassword(encoder.encode(ALT));
        anna.setMustChangePassword(true);
        when(konten.findByUsername(ANNA)).thenReturn(anna);
        when(setup.isPasswordManagementEnabled("musterfirma")).thenReturn(true);
        when(totp.generateSecret()).thenReturn("GEHEIM");
        when(zweiFaktor.confirmAndEnable(any(), any(), any())).thenReturn(null); // wrong code; a mock would answer with an empty list
        when(zweiFaktor.isFeatureEnabled()).thenReturn(true);
        anmelden("ROLE_USER", "PROPERTY_MANDAT_musterfirma", "PROPERTY_MYUSERID_5", "PROPERTY_STARTPAGE_home.html");
    }

    @AfterEach
    void abmelden() {
        SecurityContextHolder.clearContext();
    }

    private static void anmelden(String... rechte) {
        var liste = AuthorityUtils.createAuthorityList(rechte);
        SecurityContextHolder.setContext(new SecurityContextImpl(
                new UsernamePasswordAuthenticationToken(new User(ANNA, "x", true, true, true, false, liste), null, liste)));
    }

    private MvcResult sende(String aktion, String... felder) throws Exception {
        var anfrage = post("/myuser.html").session(sitzung).param("aktion", aktion);
        for (int i = 0; i < felder.length; i += 2) {
            anfrage.param(felder[i], felder[i + 1]);
        }
        return mvc.perform(anfrage).andReturn();
    }

    private MvcResult passwort(String aktuell, String neu, String nochmals) throws Exception {
        return sende("passwort", "aktuell", aktuell, "neu", neu, "nochmals", nochmals);
    }

    private static Object model(MvcResult r, String name) {
        return r.getModelAndView().getModel().get(name);
    }

    private MvcResult zeige(String dialog) throws Exception {
        return mvc.perform(get("/myuser.html").session(sitzung).param("dialog", dialog)).andReturn();
    }

    private static ApiToken token(long id, String mandat) {
        ApiToken t = new ApiToken();
        t.setId(id);
        t.setMandat(mandat);
        return t;
    }

    @Test
    void zeigtAngabenDesKontos() throws Exception {
        MvcResult r = mvc.perform(get("/myuser.html")).andReturn();
        assertThat(model(r, "name")).isEqualTo(ANNA);
        assertThat(model(r, "kuerzel")).isEqualTo("AM");
        assertThat(model(r, "rollen")).isEqualTo(List.of("ROLE_USER"));
        assertThat(model(r, "eigenschaften")).asList().hasSize(3);
        assertThat(model(r, "mandat")).isEqualTo("musterfirma");
        assertThat(model(r, "userId")).isEqualTo("5");
        assertThat(model(r, "startseite")).isEqualTo("home.html");
        assertThat(model(r, "status")).asString().contains("Account aktiv=true").contains("Account nicht gesperrt=false");
        anna.setVorname("Anna");
        anna.setNachname("von Muster");
        assertThat(model(mvc.perform(get("/myuser.html")).andReturn(), "name")).isEqualTo("Anna von Muster");
    }

    @ParameterizedTest
    @CsvSource({"'', n, n, aktuelles Passwort ein", "' ', n, n, aktuelles Passwort ein", "a, '', n, neues Passwort ein",
            "a, n, '', bestätigen", "a, n, m, stimmen nicht überein", "falsch, n, n, nicht korrekt"})
    void passwortAbgelehnt(String aktuell, String neu, String nochmals, String grund) throws Exception {
        MvcResult r = passwort(aktuell, neu, nochmals);
        assertThat(model(r, "fehler")).asString().contains(grund);
        assertThat(model(r, "dialog")).isEqualTo("passwort");
        verify(konten, never()).save(any());
        verify(widerruf, never()).passwortGeaendert(any(), any());
    }

    @Test
    void passwortGeaendertBeendetAndereAnmeldungenUndFragtNachTokens() throws Exception {
        assertThat(passwort(ALT, NEU, NEU).getResponse().getRedirectedUrl()).isEqualTo("/myuser.html");
        assertThat(encoder.matches(NEU, anna.getPassword())).isTrue();
        assertThat(anna.isMustChangePassword()).isFalse();
        verify(konten).save(anna);
        verify(widerruf).passwortGeaendert(5L, ANNA);

        when(tokens.getAktiveTokensAllerMandate(5L)).thenReturn(List.of(token(1, "zweiter")));
        assertThat(passwort(NEU, ALT, ALT).getResponse().getRedirectedUrl()).isEqualTo("/myuser.html?dialog=tokens");
        verify(tokens, never()).invalidateToken(any(), any(), any());
        assertThat(model(zeige("tokens"), "dialog")).isEqualTo("tokens");
    }

    /** Karte 3156: the mailbox is proven, but only for this account and never while acting as somebody else. */
    @Test
    void ohneAktuellesPasswortNurNachAnmeldungPerEmail() throws Exception {
        sitzung.setAttribute(EmailAnmeldungController.PER_EMAIL, "beat@example.ch");
        assertThat(model(passwort("", NEU, NEU), "fehler")).isNotNull();
        sitzung.setAttribute(EmailAnmeldungController.PER_EMAIL, ANNA);
        when(security.isImpersonating()).thenReturn(true);
        assertThat(model(passwort("", NEU, NEU), "fehler")).isNotNull();
        verify(konten, never()).save(any());

        when(security.isImpersonating()).thenReturn(false);
        passwort("", NEU, NEU);
        assertThat(encoder.matches(NEU, anna.getPassword())).isTrue();
    }

    @Test
    void tokenNurAusDerEigenenListeUndInSeinemMandat() throws Exception {
        when(tokens.getAktiveTokensAllerMandate(5L)).thenReturn(List.of(token(1, "zweiter")));
        assertThat(sende("token-widerrufen", "id", "2").getResponse().getStatus()).isEqualTo(404);
        verify(tokens, never()).invalidateToken(any(), any(), any());
        sende("token-widerrufen", "id", "1");
        verify(tokens).invalidateToken(1L, 5L, "zweiter");
    }

    /** Acting as somebody else opens no more tokens than {@code api-token.html} does: those of the current tenant. */
    @Test
    void beimHandelnAlsAndereNurTokensDesAktuellenMandats() throws Exception {
        ApiToken hier = token(1, "musterfirma");
        when(tokens.getAktiveTokensAllerMandate(5L)).thenReturn(List.of(hier, token(2, "zweiter")));
        when(security.getMandat()).thenReturn("musterfirma");
        when(security.isImpersonating()).thenReturn(true);

        assertThat(model(zeige("tokens"), "aktiveTokens")).isEqualTo(List.of(hier));
        assertThat(sende("token-widerrufen", "id", "2").getResponse().getStatus()).isEqualTo(404);
        verify(tokens, never()).invalidateToken(any(), any(), any());
        sende("token-widerrufen", "id", "1");
        verify(tokens).invalidateToken(1L, 5L, "musterfirma");
    }

    @Test
    void ausgeblendeteBereicheLehnenAuchAb() throws Exception {
        when(setup.isPasswordManagementEnabled("musterfirma")).thenReturn(false);
        when(zweiFaktor.isFeatureEnabled()).thenReturn(false);
        for (String aktion : List.of("passwort", "passkey-loeschen", "zweifaktor-einrichten", "zweifaktor-aktivieren", "zweifaktor-deaktivieren")) {
            assertThat(sende(aktion, "id", "x", "aktuell", ALT, "neu", NEU, "nochmals", NEU).getResponse().getStatus()).as(aktion).isEqualTo(403);
        }
        for (String dialog : List.of("passwort", "passkeys", "zweifaktor", "tokens", "unsinn")) {
            assertThat(model(zeige(dialog), "dialog")).as(dialog).isNull();
        }
        verify(konten, never()).save(any());
    }

    @Test
    void zweiFaktorEinrichten_codesNurInDerAntwort() throws Exception {
        sende("zweifaktor-einrichten");
        MvcResult einrichten = zeige("zweifaktor");
        assertThat(model(einrichten, "schluessel")).isEqualTo("GEHEIM");
        assertThat(einrichten.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");

        assertThat(model(sende("zweifaktor-aktivieren", "code", "000000"), "fehler")).asString().contains("Code ist nicht korrekt");
        verify(widerruf, never()).widerrufe(any());

        when(zweiFaktor.confirmAndEnable(ANNA, "GEHEIM", "123456")).thenReturn(List.of("BSP0-CODE0", "BSP1-CODE1"));
        MvcResult r = sende("zweifaktor-aktivieren", "code", "123456");
        assertThat(model(r, "codes")).isEqualTo(List.of("BSP0-CODE0", "BSP1-CODE1"));
        assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        verify(widerruf).widerrufe(ANNA);
        assertThat(Collections.list(sitzung.getAttributeNames())).as("neither secret nor codes stay").isEmpty();
        assertThat(model(zeige("zweifaktor"), "codes")).isNull();
    }

    @Test
    void abgebrocheneOderFremdeEinrichtungZaehltNicht() throws Exception {
        sende("zweifaktor-einrichten");
        sende("zweifaktor-abbrechen");
        assertThat(model(zeige("zweifaktor"), "schluessel")).isNull();
        sitzung.setAttribute(MeinProfilSeite.EINRICHTUNG, new MeinProfilSeite.Einrichtung("beat@example.ch", "FREMD"));
        assertThat(model(sende("zweifaktor-aktivieren", "code", "123456"), "fehler")).asString().contains("keine Einrichtung");
        verify(zweiFaktor, never()).confirmAndEnable(any(), any(), any());
    }

    /** A foreign open session must not replace or switch off the second factor. */
    @Test
    void aktiverZweiterFaktorNurMitPasswortZuAendern() throws Exception {
        anna.setTotpEnabled(true);
        assertThat(sende("zweifaktor-einrichten").getResponse().getStatus()).isEqualTo(403);
        assertThat(sende("zweifaktor-aktivieren", "code", "123456").getResponse().getStatus()).isEqualTo(403);
        assertThat(model(sende("zweifaktor-deaktivieren", "aktuell", "falsch"), "fehler")).isEqualTo("Das Passwort ist nicht korrekt.");
        sende("zweifaktor-deaktivieren");
        verify(zweiFaktor, never()).disable(any());
        sende("zweifaktor-deaktivieren", "aktuell", ALT);
        verify(zweiFaktor).disable(ANNA);
    }

    /** Karte 3425: password way off: nothing to change, but an active second factor goes off with its code, tries limited. */
    @Test
    void passwortWegAus_zweiterFaktorMitCodeAbschaltbar() throws Exception {
        when(setup.isPasswordManagementEnabled("musterfirma")).thenReturn(false);
        when(zweiFaktor.isFeatureEnabled()).thenReturn(false);
        assertThat(sende("passwort", "aktuell", ALT, "neu", NEU, "nochmals", NEU).getResponse().getStatus()).isEqualTo(403);
        anna.setTotpEnabled(true);
        assertThat(model(zeige("zweifaktor"), "codeStattPasswort")).isEqualTo(true);
        assertThat(model(sende("zweifaktor-deaktivieren", "aktuell", ALT), "fehler")).asString().contains("Code ist nicht korrekt");
        verify(sperre).recordFailure("totp:" + ANNA);
        when(zweiFaktor.verifySecondFactor(ANNA, "123456")).thenReturn(true);
        when(sperre.isLocked("totp:" + ANNA)).thenReturn(true);
        assertThat(model(sende("zweifaktor-deaktivieren", "code", "123456"), "fehler")).asString().contains("Zu viele");
        verify(zweiFaktor, never()).disable(any());
        when(sperre.isLocked("totp:" + ANNA)).thenReturn(false);
        sende("zweifaktor-deaktivieren", "code", "123456");
        verify(zweiFaktor).disable(ANNA);
    }

    /** Karte 3425: only ROOT reads why there is no passkey section although the switch is on. */
    @Test
    void grundFuerFehlendePasskeysNurFuerRoot() throws Exception {
        when(wege.gespeichert(Weg.PASSKEY)).thenReturn(true);
        when(wege.fehlt(Weg.PASSKEY)).thenReturn(ch.plaintext.anmeldung.AnmeldeWege.Fehlt.ADRESSE);
        assertThat(model(zeige(""), "passkeyFehlt")).isEqualTo(false);
        anmelden("ROLE_ROOT", "PROPERTY_MANDAT_musterfirma", "PROPERTY_MYUSERID_5");
        assertThat(model(zeige(""), "passkeyFehlt")).isEqualTo(true);
        when(wege.gespeichert(Weg.PASSKEY)).thenReturn(false);
        assertThat(model(zeige(""), "passkeyFehlt")).isEqualTo(false);
    }

    @Test
    void passkeyLoeschenNurEigeneUndNurFrischAngemeldet() throws Exception {
        Bytes kennung = Bytes.random();
        Bytes id = Bytes.random();
        CredentialRecord eintrag = mock(CredentialRecord.class);
        when(eintrag.getCredentialId()).thenReturn(id);
        when(passkeyKonten.kennung(ANNA)).thenReturn(kennung);
        when(passkeys.findByUserId(kennung)).thenReturn(List.of(eintrag));
        when(wege.offen(Weg.PASSKEY)).thenReturn(true);

        when(passkeyVerwaltung.grund(any())).thenReturn("Bitte neu anmelden.");
        MvcResult r = sende("passkey-loeschen", "id", id.toBase64UrlString());
        assertThat(((Meldung) r.getFlashMap().get("meldung")).text()).isEqualTo("Bitte neu anmelden.");
        when(passkeyVerwaltung.grund(any())).thenReturn(null);
        assertThat(sende("passkey-loeschen", "id", Bytes.random().toBase64UrlString()).getResponse().getStatus()).isEqualTo(404);
        when(security.isImpersonating()).thenReturn(true);
        assertThat(sende("passkey-loeschen", "id", id.toBase64UrlString()).getResponse().getStatus()).isEqualTo(403);
        when(security.isImpersonating()).thenReturn(false);
        verify(passkeys, never()).delete(any());

        anna.setPasswordless(true); // Karte 3425: «OpenID only» accounts have their own passkeys
        sende("passkey-loeschen", "id", id.toBase64UrlString());
        verify(passkeys).delete(id);
    }

    @Test
    void touren() throws Exception {
        assertThat(sende("link").getResponse().getStatus()).as("Karte 3425: removed").isEqualTo(400);
        sende("touren", "an", "true");
        verify(einstellungen).setTourAn(true);
        sende("touren");
        verify(einstellungen).setTourAn(false);
    }

    // ---------- picture (Karte 3445) ----------

    private MvcResult bild(byte[] inhalt) throws Exception {
        return mvc.perform(multipart("/myuser.html").file(new MockMultipartFile("datei", "anna.png", "image/png", inhalt))
                .session(sitzung).param("aktion", "bild")).andReturn();
    }

    @Test
    void bildWirdNeuGezeichnetGespeichert() throws Exception {
        byte[] png = BildZuschnittTest.png(40, 30);
        assertThat(bild(png).getResponse().getRedirectedUrl()).isEqualTo("/myuser.html");
        verify(bilder).speichere(eq(5L), argThat(b -> b[0] == (byte) 0xFF && b[1] == (byte) 0xD8), anyLong());
    }

    @Test
    void falscheDateiNenntDenGrundUndSpeichertNichts() throws Exception {
        assertThat(model(bild("<svg onload='x'/>".getBytes()), "fehler")).isEqualTo(BildZuschnitt.UNBEKANNT);
        assertThat(model(bild(new byte[0]), "fehler")).isEqualTo("Bitte wählen Sie ein Bild.");
        assertThat(model(bild(new byte[MeinProfilSeite.BILD_MAX_MB * 1024 * 1024 + 1]), "fehler")).isEqualTo("Diese Datei ist zu gross.");
        verify(bilder, never()).speichere(anyLong(), any(), anyLong());
    }

    @Test
    void entfernenTrifftNurDasEigeneKonto() throws Exception {
        sende("bild-entfernen", "id", "6");
        verify(bilder).entferne(5L);
    }

    @Test
    void alsAnderePersonBleibtDasBildUnveraendert() throws Exception {
        when(security.isImpersonating()).thenReturn(true);
        assertThat(bild(BildZuschnittTest.png(40, 30)).getResponse().getStatus()).isEqualTo(403);
        assertThat(sende("bild-entfernen").getResponse().getStatus()).isEqualTo(403);
        assertThat(model(zeige("bild"), "dialog")).isNull();
        verify(bilder, never()).speichere(anyLong(), any(), anyLong());
        verify(bilder, never()).entferne(anyLong());
    }
}
