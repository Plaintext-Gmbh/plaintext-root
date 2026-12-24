/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * Focus: session-expired hardening — interactions without {@code selected}
 * (the session had expired or is new) must produce a clear FacesMessage instead
 * of silently doing nothing or crashing with an NPE.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OidcConfigBackingBean Session-abgelaufen-Guard")
class OidcConfigBackingBeanTest {

    @Mock
    private OidcConfigService oidcConfigService;

    @Mock
    private PlaintextSecurity plaintextSecurity;

    @Mock
    private FacesContext facesContext;

    private MockedStatic<FacesContext> facesContextStatic;

    private OidcConfigBackingBean bean;

    @BeforeEach
    void setUp() {
        facesContextStatic = mockStatic(FacesContext.class);
        facesContextStatic.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

        bean = new OidcConfigBackingBean();
        ReflectionTestUtils.setField(bean, "oidcConfigService", oidcConfigService);
        ReflectionTestUtils.setField(bean, "plaintextSecurity", plaintextSecurity);
    }

    @AfterEach
    void tearDown() {
        facesContextStatic.close();
    }

    @Test
    void saveWithoutSelectedShowsSessionExpiredMessageInsteadOfNpe() {
        bean.setSelected(null);

        bean.save();

        ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
        verify(facesContext).addMessage(isNull(), captor.capture());
        assertThat(captor.getValue().getSeverity()).isEqualTo(FacesMessage.SEVERITY_WARN);
        assertThat(captor.getValue().getSummary()).contains("Sitzung abgelaufen");
        assertThat(captor.getValue().getDetail()).contains("bitte Eintrag erneut auswählen");
        verify(facesContext).validationFailed();
        verify(oidcConfigService, never()).save(any());
    }

    @Test
    void deleteWithoutSelectedShowsSessionExpiredMessage() {
        bean.setSelected(null);

        bean.delete();

        ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
        verify(facesContext).addMessage(isNull(), captor.capture());
        assertThat(captor.getValue().getSummary()).contains("Sitzung abgelaufen");
        verify(oidcConfigService, never()).delete(any());
    }

    @Test
    void saveWithSelectedStillWorks() {
        OidcConfig config = new OidcConfig();
        config.setIssuerUrl("https://issuer.example.org");
        config.setClientId("client-1");
        bean.setSelected(config);
        when(oidcConfigService.save(config)).thenReturn(config);
        when(oidcConfigService.findAll()).thenReturn(List.of(config));

        bean.save();

        verify(oidcConfigService).save(config);
        ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
        verify(facesContext).addMessage(isNull(), captor.capture());
        assertThat(captor.getValue().getSeverity()).isEqualTo(FacesMessage.SEVERITY_INFO);
        verify(facesContext, never()).validationFailed();
    }

    @Test
    void saveWithSelectedButMissingIssuerShowsValidationError() {
        OidcConfig config = new OidcConfig();
        config.setClientId("client-1");
        bean.setSelected(config);

        bean.save();

        verify(oidcConfigService, never()).save(any());
        verify(facesContext).validationFailed();
    }

    // ---------- Karte 3173: Sicherheitsbedingung «fremde Nummer» ----------

    private void mitSchluessel(String wert) {
        ExternalContext ext = mock(ExternalContext.class);
        when(facesContext.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(Map.of(ZeilenSchluessel.PARAM, wert));
    }

    @Test
    @DisplayName("selectBySchluessel mit fremder Id tut nichts und meldet")
    void selectBySchluesselMitFremderIdTutNichts() {
        OidcConfig cfg = new OidcConfig();
        cfg.setId(1L);
        bean.setConfigs(List.of(cfg));
        mitSchluessel("999999");

        bean.selectBySchluessel();

        assertThat(bean.getSelected()).isNull();
        ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
        verify(facesContext).addMessage(isNull(), captor.capture());
        assertThat(captor.getValue().getSeverity()).isEqualTo(FacesMessage.SEVERITY_WARN);
    }

    @Test
    @DisplayName("selectBySchluessel mit eigener Id waehlt den Eintrag")
    void selectBySchluesselMitEigenerIdWaehlt() {
        OidcConfig cfg = new OidcConfig();
        cfg.setId(1L);
        bean.setConfigs(List.of(cfg));
        mitSchluessel("1");

        bean.selectBySchluessel();

        assertThat(bean.getSelected()).isSameAs(cfg);
    }
}
