/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.secrets.SecretWriter;
import ch.plaintext.settings.entity.Setting;
import ch.plaintext.security.Geheim;
import ch.plaintext.settings.service.ModulVorgaben;
import ch.plaintext.settings.service.SettingsServiceImpl;
import ch.plaintext.settings.web.Schluessel.Eingabe;
import ch.plaintext.settings.web.Schluessel.Zeile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.ui.ExtendedModelMap;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Karten 1063, 3448: all keys; a secret never reaches the page, and only what changed is written. */
class SchluesselTest {

    private static final LocalDateTime STAND = LocalDateTime.of(2026, 12, 31, 10, 0);
    private static final String WERT = "streng-geheim-4711";

    private final SettingsServiceImpl service = mock(SettingsServiceImpl.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final SecretWriter schreiber = mock(SecretWriter.class);
    private final Tabellen tabellen = mock(Tabellen.class);
    private Schluessel schluessel;

    @BeforeEach
    void aufbau() {
        var ablage = AnmeldeSchalterTest.anbieter(schreiber);
        schluessel = new Schluessel(service, security, mock(ModulVorgaben.class), ablage, tabellen, new MockHttpServletRequest());
        when(security.getMandat()).thenReturn("alpha");
        when(security.getAllMandate()).thenReturn(Set.of("beta", "alpha", "global"));
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        List<Setting> eigene = List.of(eintrag("alpha", "a.text", "STRING", "eins"), eintrag("alpha", "a.tag", "DATE", "kein Datum"),
                eintrag("alpha", "x.API-Token", "STRING", WERT));
        List<Setting> globale = List.of(eintrag("global", "a.text", "STRING", "für alle"));
        when(service.getAllSettings("alpha")).thenReturn(eigene);
        when(service.getAllSettings("global")).thenReturn(globale);
    }

    private static Setting eintrag(String mandat, String key, String typ, String wert) {
        Setting s = new Setting();
        s.setMandat(mandat);
        s.setKey(key);
        s.setValueType(typ);
        s.setValue(wert);
        s.setDescription("Text");
        s.setLastModifiedDate(STAND);
        return s;
    }

    private static Eingabe eingabe(String id, String typ, String wert, boolean leeren) {
        return new Eingabe(id, STAND.toString(), id.substring(id.indexOf('|') + 1), id.substring(0, id.indexOf('|')), typ, wert, "", false, "", "Text", leeren);
    }

    private static Eingabe neu(String key, String mandat, String typ, String wert, String datum) {
        return new Eingabe("", "", key, mandat, typ, wert, "", false, datum, "", false);
    }

    @SuppressWarnings("unchecked")
    private List<Zeile> zeilen(ExtendedModelMap model, String id) {
        schluessel.zeige(id, false, model);
        ArgumentCaptor<List<Zeile>> liste = ArgumentCaptor.forClass(List.class);
        verify(tabellen, atLeastOnce()).sicht(any(Tabelle.class), liste.capture());
        return liste.getValue();
    }

    @ParameterizedTest
    @CsvSource({"mail.password, x, true", "mail.PASSWORT, x, true", "a.app-passwort, x, true", "b.Token, x, true", "c.secret, x, true",
            "speicher.files.passwort-secret, speicher.files.passwort, false", "speicher.files.passwort-secret, klartext, true",
            "a.api-key, x, true", "a.api.key, x, true", "a.api_key, x, true", "a.apikey, x, true", "a.API_KEY, x, true",
            "a.private-key, x, true", "a.private.key, x, true", "a.private_key, x, true", "a.privatekey, x, true",
            "a.webhook-key, x, true", "a.autologin-key, x, true", "a.session-id, x, true", "a.ticket-code, x, true", "a.hash, x, true",
            "a.kennwort, x, true", "a.credential, x, true", "a.credentials, x, true", "a.app_token, x, true",
            "token.dauer, x, false", "mail.host, x, false", "a.key, x, false", "a.public-key, x, false", "a.api-key-dauer, x, false"})
    void geheimIstDerNameDesSchluessels(String key, String wert, boolean geheim) {
        assertEquals(geheim, Geheim.ist(key, wert));
    }

    @Test
    void geheimerWertErreichtDieSeiteNie() {
        ExtendedModelMap model = new ExtendedModelMap();
        List<Zeile> zeilen = zeilen(model, "alpha|x.API-Token");
        Zeile z = zeilen.stream().filter(x -> x.key().equals("x.API-Token")).findFirst().orElseThrow();
        assertTrue(z.geheim() && z.gesetzt());
        assertFalse((zeilen + " " + model.get("eingabe")).contains(WERT));
        assertEquals(true, model.get("verborgen"));

        schluessel.suche("geheim-4711");
        assertTrue(zeilen(new ExtendedModelMap(), null).isEmpty(), "die Suche verrät ihn auch nicht");
        assertFalse(eingabe("alpha|x.API-Token", "STRING", WERT, false).ohneGeheimnis().toString().contains(WERT));
    }

    @Test
    void eigeneUndGlobaleEintraege_globalZuerstInDerAuswahl() {
        ExtendedModelMap model = new ExtendedModelMap();
        assertEquals(4, zeilen(model, null).size());
        assertEquals(List.of("global", "alpha", "beta"), model.get("mandate"));
        when(security.getMandat()).thenReturn("global");
        assertEquals(1, zeilen(new ExtendedModelMap(), null).size(), "nicht doppelt");
    }

    @Test
    void unveraendertSchreibtNichts() {
        schluessel.speichere(eingabe("alpha|a.text", "STRING", "eins", false));
        schluessel.speichere(eingabe("alpha|a.tag", "DATE", "", false)); // the field cannot show this value, it stays
        schluessel.speichere(eingabe("alpha|x.API-Token", "STRING", "", false)); // empty = the secret stays
        verify(service, never()).setSetting(any(), any(), any(), any(), any());
    }

    @Test
    void geaendertSchreibtNurDiesenEintrag() {
        schluessel.speichere(eingabe("alpha|a.text", "STRING", "zwei", false));
        verify(service).setSetting("a.text", "alpha", "zwei", "STRING", "Text");
        schluessel.speichere(eingabe("alpha|x.API-Token", "STRING", "neu", false));
        verify(service).setSetting("x.API-Token", "alpha", "neu", "STRING", "Text");
        schluessel.speichere(eingabe("alpha|x.API-Token", "STRING", "", true));
        verify(service).setSetting("x.API-Token", "alpha", "", "STRING", "Text");
        verify(service, times(3)).setSetting(any(), any(), any(), any(), any());
    }

    @Test
    void ablehnungen() {
        when(service.exists("a.text", "alpha")).thenReturn(true);
        Eingabe alt = new Eingabe("alpha|a.text", "früher", "a.text", "alpha", "STRING", "x", "", false, "", "", false);
        for (Eingabe e : List.of(alt, eingabe("beta|b.text", "STRING", "x", false), neu("a.text", "alpha", "STRING", "x", ""), neu("", "alpha", "STRING", "x", ""),
                neu("n", " ", "STRING", "x", ""), neu("n", "alpha", "XML", "x", ""), neu("n", "alpha", "DATE", "", "31.02.2026 10:00"))) {
            assertThrows(IllegalStateException.class, () -> schluessel.speichere(e), e.toString());
        }
        verify(service, never()).setSetting(any(), any(), any(), any(), any());
        schluessel.speichere(neu("n", "alpha", "DATE", "", "28.02.2026 10:00"));
        verify(service).setSetting("n", "alpha", "2026-02-28T10:00:00", "DATE", "");
    }

    @Test
    void loeschtNurAngezeigteEintraege() {
        assertThrows(IllegalStateException.class, () -> schluessel.loesche("b.text", "beta"));
        verify(service, never()).deleteSetting(any(), any());
        schluessel.loesche("a.text", "global");
        verify(service).deleteSetting("a.text", "global");
    }

    /** Karte 2425. */
    @Test
    void speicherGeheimnisNurImEigenenNamensraum() {
        for (String[] falsch : new String[][]{{"../x", "passwort", WERT}, {"files", "A b", WERT}, {"files", "passwort", ""}}) {
            assertThrows(IllegalStateException.class, () -> schluessel.setzeGeheimnis(falsch[0], falsch[1], falsch[2]));
        }
        verifyNoInteractions(schreiber);
        assertEquals("speicher.files.passwort", schluessel.setzeGeheimnis(" files ", "passwort", WERT));
        verify(schreiber).store(eq("speicher.files.passwort"), eq(WERT), anyString());
        verify(service).setSetting(eq("speicher.files.passwort-secret"), eq("global"), eq("speicher.files.passwort"), eq("STRING"), anyString());

        doThrow(new IllegalArgumentException("mit " + WERT)).when(schreiber).store(any(), any(), any());
        String text = assertThrows(IllegalStateException.class, () -> schluessel.setzeGeheimnis("files", "passwort", WERT)).getMessage();
        assertFalse(text.contains(WERT));
    }

    @Test
    void ohneRootGehtNichts() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        for (Runnable r : List.<Runnable>of(() -> schluessel.speichere(neu("n", "alpha", "STRING", "x", "")), () -> schluessel.loesche("a.text", "alpha"),
                () -> schluessel.setzeGeheimnis("files", "passwort", WERT))) {
            assertThrows(AccessDeniedException.class, r::run);
        }
        verify(service, never()).setSetting(any(), any(), any(), any(), any());
        verify(service, never()).deleteSetting(any(), any());
        verifyNoInteractions(schreiber);
    }
}
