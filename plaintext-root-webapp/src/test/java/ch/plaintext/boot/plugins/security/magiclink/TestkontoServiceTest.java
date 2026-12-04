/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.magiclink;

import ch.plaintext.boot.menu.ModuleRoleProperties;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 2622: Grenzen des Testkontos ohne Spring-Kontext (das Ganze belegt {@code EinmalLinkTestkontoIT}). */
class TestkontoServiceTest {

    private static final String BENUTZER = "testkonto@example.invalid";
    private static final String SCHLUESSEL = "schluessel";

    private final MyUserRepository users = mock(MyUserRepository.class);
    private final UserMandateRepository zusatz = mock(UserMandateRepository.class);
    private final MagicLinkTokenRepository tokens = mock(MagicLinkTokenRepository.class);
    private final HashedOneTimeTokenService ott = mock(HashedOneTimeTokenService.class);
    private final TestkontoProperties props = new TestkontoProperties();
    private final ModuleRoleProperties modulRollen = new ModuleRoleProperties();
    private TestkontoService service;
    private MyUserEntity konto;

    @BeforeEach
    void setUp() {
        props.setBenutzer(BENUTZER);
        props.setMandat("testkonto");
        props.setSchluesselSha256(HashedOneTimeTokenService.hashToken(SCHLUESSEL));
        service = new TestkontoService(props, users, zusatz, mock(MandateMenuConfigRepository.class), tokens, ott,
                mock(PasswordEncoder.class), modulRollen);
        modulRollen.setModuleRoles(Map.of("bookmarks", "bookmarks", "terminal", "terminal", "wiki", "wiki", "boese", "admin"));
        modulRollen.setStrengeModuleRoles(List.of("terminal", "wiki"));
        konto = new MyUserEntity();
        konto.setUsername(BENUTZER);
        konto.addRole("user");
        konto.setMandat("testkonto");
        when(users.findByUsername(BENUTZER)).thenReturn(konto);
        when(users.findAll()).thenReturn(List.of(konto));
        when(zusatz.findByUsernameAndActiveTrue(BENUTZER)).thenReturn(List.of());
        when(zusatz.findByMandatAndActiveTrue("testkonto")).thenReturn(List.of());
    }

    @Test
    void ausAlsStandard() {
        assertThat(new TestkontoProperties().isAktiv()).isFalse();
    }

    @Test
    void ausstellenNurMitRichtigemSchluessel() {
        assertThat(service.ausstellen(null)).isEmpty();
        assertThat(service.ausstellen("falsch")).isEmpty();
        assertThat(service.ausstellen(SCHLUESSEL)).isPresent();
    }

    @Test
    void privilegierteRolleSperrt() {
        konto.addRole("admin");
        assertThat(service.ausstellen(SCHLUESSEL)).isEmpty();
    }

    @Test
    void zusatzMandatSperrt() {
        UserMandate fremd = new UserMandate();
        fremd.setUsername(BENUTZER);
        fremd.setMandat("default");
        when(zusatz.findByUsernameAndActiveTrue(BENUTZER)).thenReturn(List.of(fremd));
        assertThat(service.ausstellen(SCHLUESSEL)).isEmpty();
    }

    @Test
    void fremderBenutzerImMandantSperrt() {
        MyUserEntity anderer = new MyUserEntity();
        anderer.setUsername("anderer@example.invalid");
        anderer.setMandat("testkonto");
        when(users.findAll()).thenReturn(List.of(konto, anderer));
        assertThat(service.ausstellen(SCHLUESSEL)).isEmpty();
    }

    @Test
    void tokenEinesAnderenKontosWirdNichtVerbraucht() {
        MagicLinkToken fremd = new MagicLinkToken();
        fremd.setUsername("anderer@example.invalid");
        when(tokens.findByTokenHash(any())).thenReturn(Optional.of(fremd));
        assertThat(service.einloesen("roh")).isEmpty();
        verify(ott, never()).consume(any());
    }

    @Test
    void abgelaufenesTokenGibtLeerStattNpe() {
        // Karte 2675 (Sonar S2259): OneTimeTokenService.consume() liefert null fuer ein abgelaufenes Token
        MagicLinkToken eigen = new MagicLinkToken();
        eigen.setUsername(BENUTZER);
        when(tokens.findByTokenHash(any())).thenReturn(Optional.of(eigen));
        when(ott.consume(any())).thenReturn(null);
        assertThat(service.einloesen("roh")).isEmpty();
    }

    // Karte 2651: Modulrollen fuer das Testkonto

    @Test
    void erlaubteModulrolleWirdBeimStartGesetztUndErlaubtDenLink() {
        props.setModulrollen(List.of(" Bookmarks "));
        service.einrichten();
        assertThat(konto.getRoles()).contains("bookmarks");
        verify(users).save(konto);
        assertThat(service.ausstellen(SCHLUESSEL)).isPresent();
    }

    @Test
    void abgelehnteRollenWerdenNieGesetzt() {
        // keine Modulrolle, gesperrt, Rolle eines strengen Moduls, privilegiert als Modulrolle eingetragen
        props.setModulrollen(List.of("finanzen", "terminal", "wiki", "admin", "root"));
        assertThat(service.erlaubteModulrollen()).isEmpty();
        service.einrichten();
        assertThat(konto.getRoles()).containsExactlyInAnyOrder("user", "PROPERTY_MANDAT_TESTKONTO");
        verify(users, never()).save(any());
    }

    @Test
    void modulrolleOhneKonfigurationSperrtDenLinkBisZumAbgleich() {
        konto.addRole("bookmarks");
        assertThat(service.ausstellen(SCHLUESSEL)).isEmpty();   // Pruefung beim Ausstellen
        service.einrichten();                                    // Abgleich beim Start nimmt sie weg
        assertThat(konto.getRoles()).doesNotContain("bookmarks");
        assertThat(service.ausstellen(SCHLUESSEL)).isPresent();
    }

    @Test
    void strengGewordeneRolleSperrtDenLink() {
        props.setModulrollen(List.of("bookmarks"));
        service.einrichten();
        modulRollen.setStrengeModuleRoles(List.of("bookmarks"));
        assertThat(service.ausstellen(SCHLUESSEL)).isEmpty();
    }

    @Test
    void kontoMitAdminWirdBeimStartNichtVeraendert() {
        props.setModulrollen(List.of("bookmarks"));
        konto.addRole("admin");
        service.einrichten();
        assertThat(konto.getRoles()).doesNotContain("bookmarks").contains("admin");
        verify(users, never()).save(any());
    }
}
