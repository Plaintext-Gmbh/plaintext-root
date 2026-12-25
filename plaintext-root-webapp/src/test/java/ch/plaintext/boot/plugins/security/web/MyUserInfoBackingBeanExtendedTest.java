/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.security.magiclink.MagicLinkService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.settings.ISetupConfigService;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Extended tests for MyUserInfoBackingBean covering changePassword and sendMagicLinkToSelf.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MyUserInfoBackingBeanExtendedTest {

    @Mock
    private MyUserRepository userRepository;

    @Mock
    private PlaintextSecurity plaintextSecurity;

    @Mock
    private ISetupConfigService setupConfigService;

    @Mock
    private FacesContext facesContext;

    @Mock
    private ExternalContext externalContext;

    @Mock
    private HttpServletRequest httpRequest;

    @Mock
    private MagicLinkService magicLinkService;

    /**
     * SECURITY (card 314, item 7): the PasswordEncoder is now injected (central bean with
     * cost factor 12) instead of being instantiated locally. As a @Spy, so that the tests can still
     * check against real BCrypt.
     */
    @org.mockito.Spy
    private BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** Card 1495 (S-5): ends remember-me logins and the other sessions. */
    @Mock
    private ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf anmeldedatenWiderruf;

    @Mock
    private ch.plaintext.boot.plugins.security.totp.TotpAuthenticationService totpAuthenticationService;

    @Mock
    private ch.plaintext.apitoken.ApiTokenService apiTokenService;

    @InjectMocks
    private MyUserInfoBackingBean bean;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    private final java.util.Map<String, Object> sitzung = new java.util.HashMap<>();

    @org.junit.jupiter.api.BeforeEach
    void sitzung() {
        org.mockito.Mockito.lenient().when(facesContext.getExternalContext()).thenReturn(externalContext);
        org.mockito.Mockito.lenient().when(externalContext.getSessionMap()).thenReturn(sitzung);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void setupAuthentication(List<SimpleGrantedAuthority> authorities) {
        User user = new User("test@example.com", "password", authorities);
        Authentication auth = new UsernamePasswordAuthenticationToken(user, "password", authorities);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
    }

    // ==================== changePassword Tests ====================

    @Test
    void changePassword_shouldShowError_whenCurrentPasswordEmpty() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setCurrentPassword(null);
            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
            verify(userRepository, never()).save(any());
        }
    }

    @Test
    void changePassword_shouldShowError_whenCurrentPasswordBlank() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setCurrentPassword("  ");
            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void changePassword_shouldShowError_whenNewPasswordEmpty() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setCurrentPassword("currentPass");
            bean.setNewPassword(null);
            bean.setConfirmPassword("newPass");

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void changePassword_shouldShowError_whenConfirmPasswordEmpty() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setCurrentPassword("currentPass");
            bean.setNewPassword("newPass");
            bean.setConfirmPassword(null);

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void changePassword_shouldShowError_whenPasswordsMismatch() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setCurrentPassword("currentPass");
            bean.setNewPassword("newPass1");
            bean.setConfirmPassword("newPass2");

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void changePassword_shouldShowError_whenUserNotFound() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
            when(userRepository.findByUsername("test@example.com")).thenReturn(null);

            bean.setCurrentPassword("currentPass");
            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void changePassword_shouldShowError_whenCurrentPasswordIncorrect() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));

            MyUserEntity user = new MyUserEntity();
            user.setPassword(encoder.encode("correctPassword"));
            when(userRepository.findByUsername("test@example.com")).thenReturn(user);

            bean.setCurrentPassword("wrongPassword");
            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
            verify(userRepository, never()).save(any());
        }
    }

    @Test
    void changePassword_shouldSucceed_whenValid() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));

            MyUserEntity user = new MyUserEntity();
            user.setId(7L);
            user.setPassword(encoder.encode("currentPass"));
            when(userRepository.findByUsername("test@example.com")).thenReturn(user);

            bean.setCurrentPassword("currentPass");
            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");

            bean.changePassword();

            verify(userRepository).save(user);
            // Card 1495 (S-5): whoever knew the old password is logged out everywhere else.
            verify(anmeldedatenWiderruf).passwortGeaendert(7L, "test@example.com");
            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_INFO));
            // Fields should be cleared
            assertNull(bean.getCurrentPassword());
            assertNull(bean.getNewPassword());
            assertNull(bean.getConfirmPassword());
        }
    }

    /** Karte 3156: the account of a customer who came with an e-mail code has no password anybody knows. */
    @Test
    void changePassword_ohneAltesPasswort_nurNachAnmeldungPerEmail() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
            MyUserEntity user = new MyUserEntity();
            user.setId(7L);
            user.setPassword(encoder.encode("zufall"));
            when(userRepository.findByUsername("test@example.com")).thenReturn(user);
            sitzung.put(ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController.PER_EMAIL, "test@example.com");

            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");
            bean.changePassword();

            verify(userRepository).save(user);
            assertTrue(encoder.matches("newPass", user.getPassword()));
        }
    }

    /** Otherwise an admin who came by e-mail could set the password of every account they impersonate. */
    @Test
    void changePassword_ohneAltesPasswort_nieFuerEinAnderesKontoUndNieBeiImpersonation() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");
            String schluessel = ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController.PER_EMAIL;

            sitzung.put(schluessel, "admin@example.com");
            bean.changePassword();

            sitzung.put(schluessel, "test@example.com");
            when(plaintextSecurity.isImpersonating()).thenReturn(true);
            bean.changePassword();

            verify(userRepository, never()).save(any());
            verify(facesContext, times(2)).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void changePassword_shouldShowError_whenUsernameNA() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            // Set up auth without User principal to get "N/A"
            SecurityContextHolder.clearContext();
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            SecurityContextHolder.setContext(context);

            bean.setCurrentPassword("currentPass");
            bean.setNewPassword("newPass");
            bean.setConfirmPassword("newPass");

            bean.changePassword();

            verify(facesContext).addMessage(eq("passwordMessages"), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    // ==================== sendMagicLinkToSelf Tests ====================

    @Test
    void sendMagicLinkToSelf_shouldShowInfo_whenSent() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            when(facesContext.getExternalContext()).thenReturn(externalContext);
            when(externalContext.getRequest()).thenReturn(httpRequest);

            setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
            when(magicLinkService.generateAndSend(eq("test@example.com"), any())).thenReturn(true);

            bean.sendMagicLinkToSelf();

            verify(magicLinkService).generateAndSend(eq("test@example.com"), any());
            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_INFO));
        }
    }

    @Test
    void sendMagicLinkToSelf_shouldShowWarn_whenNotSent() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            when(facesContext.getExternalContext()).thenReturn(externalContext);
            when(externalContext.getRequest()).thenReturn(httpRequest);

            setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
            when(magicLinkService.generateAndSend(eq("test@example.com"), any())).thenReturn(false);

            bean.sendMagicLinkToSelf();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_WARN));
        }
    }

    // ==================== Properties getter/setter Tests ====================

    @Test
    void getProperties_shouldReturnEmpty_whenNoAuth() {
        SecurityContextHolder.clearContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        SecurityContextHolder.setContext(context);

        List<String> props = bean.getProperties();
        assertTrue(props.isEmpty());
    }

    @Test
    void isAccountNonLocked_shouldReturnFalse_whenNoAuth() {
        SecurityContextHolder.clearContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        SecurityContextHolder.setContext(context);

        assertFalse(bean.isAccountNonLocked());
    }

    @Test
    void isCredentialsNonExpired_shouldReturnFalse_whenNoAuth() {
        SecurityContextHolder.clearContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        SecurityContextHolder.setContext(context);

        assertFalse(bean.isCredentialsNonExpired());
    }

    @Test
    void getUsername_shouldReturnName_whenPrincipalIsNotUser() {
        Authentication auth = new UsernamePasswordAuthenticationToken("simpleUsername", "password",
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);

        assertEquals("simpleUsername", bean.getUsername());
    }

    // ==================== Card 1495 (S-5): switching on 2FA ends the password-only logins ====================

    private void totpVerfuegbar() {
        setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
        ch.plaintext.boot.plugins.security.PlaintextSecurityProperties props =
                new ch.plaintext.boot.plugins.security.PlaintextSecurityProperties();
        props.getTotp().setEnabled(true);
        org.springframework.test.util.ReflectionTestUtils.setField(bean, "securityProperties", props);
        when(userRepository.findByUsername("test@example.com")).thenReturn(new MyUserEntity());
        bean.setTotpSetupSecret("JBSWY3DPEHPK3PXP");
        bean.setTotpConfirmationCode("123456");
    }

    @Test
    void confirmTotpSetup_beendetRememberMeUndUebrigeSitzungen() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            totpVerfuegbar();
            when(totpAuthenticationService.confirmAndEnable("test@example.com", "JBSWY3DPEHPK3PXP", "123456"))
                    .thenReturn(List.of("code-1"));

            bean.confirmTotpSetup();

            verify(anmeldedatenWiderruf).widerrufe("test@example.com");
        }
    }

    @Test
    void confirmTotpSetup_falscherCode_laesstAnmeldungenStehen() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            totpVerfuegbar();
            when(totpAuthenticationService.confirmAndEnable(any(), any(), any())).thenReturn(null);

            bean.confirmTotpSetup();

            verify(anmeldedatenWiderruf, never()).widerrufe(any());
        }
    }

    // ==================== API-Tokens nach dem Passwortwechsel (Karte 3059) ====================

    private static ch.plaintext.apitoken.ApiToken token(long id, String mandat) {
        ch.plaintext.apitoken.ApiToken t = new ch.plaintext.apitoken.ApiToken();
        t.setId(id);
        t.setTokenName("token-" + id);
        t.setMandat(mandat);
        return t;
    }

    private void aenderePasswort() {
        setupAuthentication(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
        MyUserEntity user = new MyUserEntity();
        user.setId(7L);
        user.setPassword(encoder.encode("currentPass"));
        when(userRepository.findByUsername("test@example.com")).thenReturn(user);
        when(apiTokenService.getAktiveTokensAllerMandate(7L)).thenReturn(List.of(token(11, "a"), token(12, "b")));
        bean.setCurrentPassword("currentPass");
        bean.setNewPassword("newPass");
        bean.setConfirmPassword("newPass");
        bean.changePassword();
    }

    @Test
    void changePassword_zeigtAktiveTokensUndWiderruftKeines() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            aenderePasswort();

            assertEquals(List.of(11L, 12L),
                    bean.getTokensZurPruefung().stream().map(MyUserInfoBackingBean.TokenZeile::id).toList());
            verify(apiTokenService, never()).invalidateToken(any(), any(), any());
        }
    }

    @Test
    void widerrufeToken_nurEinesAusDerListeUndInSeinemMandat() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            aenderePasswort();

            bean.widerrufeToken(99L);
            when(apiTokenService.getAktiveTokensAllerMandate(7L)).thenReturn(List.of(token(11, "a")));
            bean.widerrufeToken(12L);

            verify(apiTokenService).invalidateToken(12L, 7L, "b");
            verify(apiTokenService, never()).invalidateToken(eq(99L), any(), any());
            assertEquals(1, bean.getTokensZurPruefung().size());
        }
    }

    @Test
    void widerrufeTokenBySchluessel_nurEinesAusDerListe() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            aenderePasswort();
            jakarta.faces.context.ExternalContext ext = mock(jakarta.faces.context.ExternalContext.class);
            when(facesContext.getExternalContext()).thenReturn(ext);

            when(ext.getRequestParameterMap()).thenReturn(java.util.Map.of(ZeilenSchluessel.PARAM, "99"));
            bean.widerrufeTokenBySchluessel();
            verify(apiTokenService, never()).invalidateToken(any(), any(), any());
            verify(facesContext).validationFailed();

            when(ext.getRequestParameterMap()).thenReturn(java.util.Map.of(ZeilenSchluessel.PARAM, "12"));
            bean.widerrufeTokenBySchluessel();
            verify(apiTokenService).invalidateToken(12L, 7L, "b");
        }
    }

    @Test
    void behalteTokens_schliesstDieFrageOhneWiderruf() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            aenderePasswort();

            bean.behalteTokens();

            assertTrue(bean.getTokensZurPruefung().isEmpty());
            verify(apiTokenService, never()).invalidateToken(any(), any(), any());
        }
    }
}
