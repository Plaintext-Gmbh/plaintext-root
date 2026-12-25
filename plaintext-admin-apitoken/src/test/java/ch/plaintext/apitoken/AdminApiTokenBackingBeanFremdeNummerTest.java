/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://www.mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.apitoken.AdminApiTokenBackingBean.AdminTokenDisplay;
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
 * und ist faelschbar — invalidateTokenBySchluessel darf eine fremde Id nicht durch reichen,
 * sondern nichts tun und eine Meldung zeigen.
 */
class AdminApiTokenBackingBeanFremdeNummerTest {

    private MockedStatic<FacesContext> facesStatic;
    private FacesContext facesContext;
    private AdminApiTokenBackingBean bean;
    private ApiTokenService apiTokenService;

    @BeforeEach
    void setUp() {
        facesContext = mock(FacesContext.class);
        facesStatic = mockStatic(FacesContext.class);
        facesStatic.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
        bean = new AdminApiTokenBackingBean();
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

    @Test
    @DisplayName("fremde Token-Id invalidiert nichts und meldet")
    void fremdeIdTutNichts() {
        AdminTokenDisplay t = new AdminTokenDisplay();
        t.setId(1L);
        ReflectionTestUtils.setField(bean, "tokens", List.of(t));
        mitSchluessel("999999");

        bean.invalidateTokenBySchluessel();

        verify(apiTokenService, never()).invalidateTokenByAdmin(anyLong(), anyString());
        org.mockito.ArgumentCaptor<FacesMessage> captor =
                org.mockito.ArgumentCaptor.forClass(FacesMessage.class);
        org.mockito.Mockito.verify(facesContext).addMessage(org.mockito.ArgumentMatchers.isNull(),
                captor.capture());
        assertEquals(FacesMessage.SEVERITY_WARN, captor.getValue().getSeverity());
    }
}
