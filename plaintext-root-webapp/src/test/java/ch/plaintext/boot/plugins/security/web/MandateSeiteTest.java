/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.boot.plugins.security.web.MandateSeite.Abgelehnt;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3448: rules of the page of the tenants, taken over from the tests of the former JSF bean. All names are invented. */
class MandateSeiteTest {

    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final MyUserRepository konten = mock(MyUserRepository.class);
    private final UserMandateRepository zusatz = mock(UserMandateRepository.class);
    private final MandateMenuConfigRepository menue = mock(MandateMenuConfigRepository.class);
    private final MandateSeite seite = new MandateSeite(security, konten, zusatz, menue, mock(Tabellen.class));
    private final RedirectAttributesModelMap ziel = new RedirectAttributesModelMap();
    private final MyUserEntity anna = konto("Anna@example.com", "Dev");

    @BeforeEach
    void aufbau() {
        when(security.getAllMandate()).thenReturn(Set.of("default", "dev", "leer"));
        when(konten.findAll()).thenReturn(List.of(anna));
        when(konten.findById(5L)).thenReturn(Optional.of(anna));
        when(menue.findByMandateNameIgnoreCase("leer")).thenReturn(Optional.of(new MandateMenuConfig()));
    }

    private static MyUserEntity konto(String name, String mandat) {
        MyUserEntity k = new MyUserEntity();
        k.setUsername(name);
        k.setMandat(mandat);
        return k;
    }

    private static UserMandate zuordnung(String name) {
        UserMandate z = new UserMandate();
        z.setUsername(name);
        return z;
    }

    private String meldung() {
        return ((Meldung) ziel.getFlashAttributes().get("meldung")).text();
    }

    @Test
    void nurRoot() {
        when(security.ifGranted("ROLE_admin")).thenReturn(true);
        assertThatThrownBy(seite::nurRoot).isInstanceOf(ResponseStatusException.class);
        when(security.ifGranted("ROLE_root")).thenReturn(true);
        seite.nurRoot();
    }

    @Test
    void erstellen_kleingeschrieben_ohneDoppelteUndLeere() {
        seite.erstellen("  Neuland ", ziel);
        verify(menue).save(argThat(m -> "neuland".equals(m.getMandateName())));
        assertThat(meldung()).contains("neuland");
        assertThatThrownBy(() -> seite.erstellen("  ", ziel)).isInstanceOf(Abgelehnt.class).hasMessageContaining("nicht leer");
        assertThatThrownBy(() -> seite.erstellen("DEV", ziel)).isInstanceOf(Abgelehnt.class).hasMessageContaining("existiert bereits");
        when(menue.existsByMandateName("alt")).thenReturn(true);
        assertThatThrownBy(() -> seite.erstellen("alt", ziel)).hasMessageContaining("in der Datenbank");
        when(menue.save(any())).thenThrow(new IllegalStateException("weg"));
        assertThatThrownBy(() -> seite.erstellen("anders", ziel)).isInstanceOf(Abgelehnt.class).hasMessageContaining("Fehler beim Erstellen");
    }

    @Test
    void zuordnen_undKeinMandat() {
        seite.zuordnen(5L, "leer", "dev", ziel);
        assertThat(anna.getMandat()).isEqualTo("leer");
        seite.zuordnen(5L, "", "leer", ziel);
        assertThat(anna.getMandat()).isNull();
        seite.zuordnen(5L, "dev", "", ziel);
        assertThat(anna.getMandat()).isEqualTo("dev");
    }

    @ParameterizedTest
    @CsvSource({"5,leer,default,inzwischen geändert", "5,gibtsnicht,dev,Dieses Mandat gibt es nicht", "6,leer,dev,nicht mehr"})
    void zuordnen_abgelehnt(long id, String mandat, String bisher, String grund) {
        assertThatThrownBy(() -> seite.zuordnen(id, mandat, bisher, ziel)).isInstanceOf(Abgelehnt.class).hasMessageContaining(grund);
        assertThat(anna.getMandat()).isEqualTo("dev");
        verify(konten, never()).save(any());
    }

    @Test
    void zuordnen_fehlerBeimSpeichernWirdGemeldet() {
        when(konten.save(any())).thenThrow(new IllegalStateException("weg"));
        assertThatThrownBy(() -> seite.zuordnen(5L, "leer", "dev", ziel)).isInstanceOf(Abgelehnt.class).hasMessageContaining("Fehler beim Speichern");
    }

    @Test
    void entfernen_loeschtDieMenuekonfigurationUndSagtWasBleibt() {
        seite.entfernen("leer", ziel);
        verify(menue).delete(any());
        assertThat(meldung()).contains("Fachdaten der Anwendung bleiben");
    }

    @ParameterizedTest
    @CsvSource({"Default,Default-Mandat", "DEV,1 Benutzer", "gibtsnicht,gibt es nicht"})
    void entfernen_abgelehnt(String mandat, String grund) {
        assertThatThrownBy(() -> seite.entfernen(mandat, ziel)).isInstanceOf(Abgelehnt.class).hasMessageContaining(grund);
        verify(menue, never()).delete(any());
    }

    @Test
    void entfernen_zaehltAuchZusatzmandate_jedePersonEinmal() {
        when(zusatz.findByMandatIgnoreCase("leer")).thenReturn(List.of(zuordnung("ben@example.com")));
        assertThatThrownBy(() -> seite.entfernen("leer", ziel)).hasMessageContaining("1 Benutzer");
        when(zusatz.findByMandatIgnoreCase("dev")).thenReturn(List.of(zuordnung("anna@example.com"), zuordnung(null), zuordnung(" ")));
        assertThat(seite.zugeordneteBenutzer("dev")).isEqualTo(3);
        doThrow(new IllegalStateException("Datenbank weg")).when(zusatz).findByMandatIgnoreCase("leer");
        assertThatThrownBy(() -> seite.entfernen("leer", ziel)).isInstanceOf(IllegalStateException.class);
        verify(menue, never()).delete(any());
    }
}
