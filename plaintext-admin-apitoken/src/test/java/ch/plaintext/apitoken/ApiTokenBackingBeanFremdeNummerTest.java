/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://www.mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.apitoken.ApiTokenBackingBean.TokenDisplay;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Karte 3173, Sicherheitsbedingung (Entscheid Daniel): Der Zeilenschluessel kommt aus dem Browser
 * und ist faelschbar — die BySchluessel-Methoden duerfen einen fremden Schluessel nicht durch
 * reichen, sondern nichts tun und eine Meldung zeigen. (Der Service prueft zwar Eigentum und
 * Mandat, getroffen wuerde trotzdem der falsche eigene Token.)
 */
class ApiTokenBackingBeanFremdeNummerTest {

    private MockedStatic<FacesContext> facesStatic;
    private FacesContext facesContext;
    private ApiTokenBackingBean bean;
    private ApiTokenService apiTokenService;

    @BeforeEach
    void setUp() {
        facesContext = mock(FacesContext.class);
        facesStatic = mockStatic(FacesContext.class);
        facesStatic.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
        bean = new ApiTokenBackingBean();
        apiTokenService = mock(ApiTokenService.class);
        ReflectionTestUtils.setField(bean, "apiTokenService", apiTokenService);
    }

    @AfterEach
    void tearDown() {
        facesStatic.close();
    }

    private void mitSchluessel(String wert) {
        ExternalContext ext = mock(ExternalContext.class);
        when(facesContext.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(Map.of(ZeilenSchluessel.PARAM, wert));
    }

    private static TokenDisplay display(long id) {
        TokenDisplay t = new TokenDisplay();
        t.setId(id);
        return t;
    }

    @Test
    @DisplayName("fremde Token-Id erneuert/invalidiert nichts und meldet")
    void fremdeIdTutNichts() {
        ReflectionTestUtils.setField(bean, "tokens", List.of(display(1L)));
        mitSchluessel("999999");

        bean.regenerateTokenBySchluessel();
        bean.invalidateTokenBySchluessel();

        verify(apiTokenService, never()).regenerateToken(anyLong(), anyLong(), anyString(), anyString());
        verify(apiTokenService, never()).invalidateToken(anyLong(), anyLong(), anyString());
        ArgumentCaptorRef.warn(facesContext);
    }

    private static final class ArgumentCaptorRef {
        static void warn(FacesContext facesContext) {
            org.mockito.ArgumentCaptor<FacesMessage> captor =
                    org.mockito.ArgumentCaptor.forClass(FacesMessage.class);
            org.mockito.Mockito.verify(facesContext, org.mockito.Mockito.atLeast(1))
                    .addMessage(org.mockito.ArgumentMatchers.isNull(), captor.capture());
            org.junit.jupiter.api.Assertions.assertEquals(FacesMessage.SEVERITY_WARN,
                    captor.getAllValues().get(captor.getAllValues().size() - 1).getSeverity());
        }
    }
}
