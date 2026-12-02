/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.magiclink;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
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
    private TestkontoService service;
    private MyUserEntity konto;

    @BeforeEach
    void setUp() {
        props.setBenutzer(BENUTZER);
        props.setMandat("testkonto");
        props.setSchluesselSha256(HashedOneTimeTokenService.hashToken(SCHLUESSEL));
        service = new TestkontoService(props, users, zusatz, mock(MandateMenuConfigRepository.class), tokens, ott,
                mock(PasswordEncoder.class));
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
}
