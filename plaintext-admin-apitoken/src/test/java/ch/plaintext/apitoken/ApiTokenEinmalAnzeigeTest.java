/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.apitoken;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * Karte 2991: the plaintext of a new token is shown exactly once. Before, the session bean kept it
 * in a field, so every reload (F5) rendered the "Token erstellt" dialog with the token again.
 *
 * <p>Each JSF request gets its own request map here, as in the servlet container. Positive check:
 * the request that creates the token renders it. Counter-check: the next GET does not, and the
 * serialized session bean never contains it.</p>
 */
class ApiTokenEinmalAnzeigeTest {

    private static final String JWT = "eyJ.geheim-nur-einmal.sig";

    private final ApiTokenService service = mock(ApiTokenService.class);
    private final ApiTokenScopeDeckel deckel = mock(ApiTokenScopeDeckel.class);
    private final ApiTokenBackingBean bean = new ApiTokenBackingBean();
    private MockedStatic<FacesContext> fc;
    private FacesContext facesContext;
    private ExternalContext externalContext;

    @BeforeEach
    void setUp() {
        PlaintextSecurity security = mock(PlaintextSecurity.class);
        when(security.getId()).thenReturn(7L);
        when(security.getMandat()).thenReturn("m1");
        when(security.getUser()).thenReturn("u@example.ch");
        new PlaintextSecurityHolder().setDelegate(security);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "u", "x", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        ReflectionTestUtils.setField(bean, "apiTokenService", service);
        ReflectionTestUtils.setField(bean, "scopeDeckel", deckel);
        when(deckel.waehlbareScopes(any())).thenReturn(List.of("READ", "WRITE"));
        when(service.createToken(anyLong(), anyString(), anyString(), anyString(), anyInt(), anyString()))
                .thenReturn(JWT);
        when(service.regenerateToken(anyLong(), anyLong(), anyString(), anyString())).thenReturn(JWT);

        facesContext = mock(FacesContext.class);
        externalContext = mock(ExternalContext.class);
        fc = mockStatic(FacesContext.class);
        fc.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
        when(facesContext.getExternalContext()).thenReturn(externalContext);
    }

    @AfterEach
    void tearDown() {
        fc.close();
        SecurityContextHolder.clearContext();
    }

    /** Starts a new HTTP request: a fresh request map, like the container does. */
    private void neuerRequest(boolean postback) {
        when(externalContext.getRequestMap()).thenReturn(new HashMap<>());
        when(facesContext.isPostback()).thenReturn(postback);
    }

    @Test
    void neuesTokenErscheintEinmalUndNachNeuladenNichtMehr() throws Exception {
        neuerRequest(true);
        bean.setNewTokenName("ci");
        bean.createToken();

        // positive check: the Ajax response of the create request renders the token
        assertThat(bean.hasNewlyCreatedToken()).isTrue();
        assertThat(bean.getNewlyCreatedToken()).isEqualTo(JWT);
        assertThat(bean.getNewTokenCurlExample()).contains(JWT);

        // counter-check: F5 = new GET on the same session bean
        neuerRequest(false);
        bean.onLoad();
        assertThat(bean.hasNewlyCreatedToken()).isFalse();
        assertThat(bean.getNewlyCreatedToken()).isNull();
        assertThat(bean.getNewlyCreatedTokenName()).isNull();
        assertThat(bean.getNewTokenCurlExample()).isEmpty();
    }

    @Test
    void erneuertesTokenErscheintEbenfallsNurEinmal() {
        neuerRequest(true);
        bean.regenerateToken(1L);
        assertThat(bean.getNewlyCreatedToken()).isEqualTo(JWT);

        neuerRequest(false);
        assertThat(bean.hasNewlyCreatedToken()).isFalse();
    }

    @Test
    void klartextStehtNieInDerSerialisiertenSession() throws Exception {
        neuerRequest(true);
        bean.setNewTokenName("ci");
        bean.createToken();
        assertThat(bean.getNewlyCreatedToken()).isEqualTo(JWT); // within the same request

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(bean);
        }
        assertThat(bytes.toString(StandardCharsets.ISO_8859_1)).doesNotContain(JWT);
    }
}
