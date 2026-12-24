/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.sessions.entity.UserSession;
import ch.plaintext.sessions.service.SessionAuditServiceImpl;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static ch.plaintext.sessions.service.HttpSessionRegistry.hash;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SessionsBackingBeanTest {

    @Mock
    private SessionAuditServiceImpl sessionService;

    @Mock
    private PlaintextSecurity security;

    @Mock
    private FacesContext facesContext;

    @Mock
    private ExternalContext externalContext;

    private SessionsBackingBean bean;

    private MockedStatic<FacesContext> facesContextMock;

    @BeforeEach
    void setUp() {
        bean = new SessionsBackingBean();
        bean.setSessionService(sessionService);
        bean.setSecurity(security);
        facesContextMock = mockStatic(FacesContext.class);
        facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
    }

    @AfterEach
    void tearDown() {
        facesContextMock.close();
    }

    @Test
    void onLoadAsRootLoadsAllActiveSessions() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        UserSession s1 = new UserSession();
        when(sessionService.getAllActiveSessions()).thenReturn(List.of(s1));

        bean.onLoad();

        assertThat(bean.isRoot()).isTrue();
        assertThat(bean.getSessions()).hasSize(1);
        verify(sessionService).getAllActiveSessions();
    }

    @Test
    void onLoadAsAdminLoadsSessionsByMandat() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        when(security.getMandat()).thenReturn("testMandat");
        UserSession s1 = new UserSession();
        when(sessionService.getActiveSessionsByMandat("testMandat")).thenReturn(List.of(s1));

        bean.onLoad();

        assertThat(bean.isRoot()).isFalse();
        assertThat(bean.getSessions()).hasSize(1);
        verify(sessionService).getActiveSessionsByMandat("testMandat");
    }

    @Test
    void onLoadHandlesException() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(sessionService.getAllActiveSessions()).thenThrow(new RuntimeException("DB error"));

        bean.onLoad();

        verify(facesContext).addMessage(isNull(), any(FacesMessage.class));
    }

    @Test
    void selectDoesNothing() {
        // Karte 1113 (Sonar java:S2699): select() ist im Backing Bean ein bewusstes No-Op
        // (Auswahl laeuft ueber JSF-Value-Binding); die Zusicherung macht das jetzt explizit,
        // statt sich auf den impliziten Nicht-Absturz zu verlassen.
        assertDoesNotThrow(() -> bean.select());
    }

    @Test
    void clearSelectionSetsSelectedToNull() {
        UserSession session = new UserSession();
        bean.setSelected(session);

        bean.clearSelection();

        assertThat(bean.getSelected()).isNull();
    }

    @Test
    void refreshReloadsDataAndClearsSelection() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        UserSession s1 = new UserSession();
        when(sessionService.getAllActiveSessions()).thenReturn(List.of(s1));
        bean.onLoad();

        bean.setSelected(s1);
        bean.refresh();

        assertThat(bean.getSelected()).isNull();
        verify(facesContext, atLeastOnce()).addMessage(isNull(), any(FacesMessage.class));
    }

    @Test
    void forceLogoutWithNoSelectionShowsWarning() {
        bean.setSelected(null);

        bean.forceLogout();

        verify(facesContext).addMessage(isNull(), argThat(msg ->
                msg.getSeverity() == FacesMessage.SEVERITY_WARN));
        verifyNoInteractions(sessionService);
    }

    private UserSession zeile(long id, String sessionId) {
        UserSession session = new UserSession();
        session.setId(id);
        session.setSessionId(hash(sessionId));
        return session;
    }

    @Test
    void forceLogoutWithSelectionCallsService() throws Exception {
        UserSession session = zeile(1L, "sess-123");
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(sessionService.getAllActiveSessions()).thenReturn(List.of(session));
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getSessionId(false)).thenReturn("sess-eigen");
        bean.setSelected(session);

        bean.forceLogout();

        verify(sessionService).forceLogout(session, "sess-eigen");
        verify(externalContext, never()).redirect(any());
        assertThat(bean.getSelected()).isNull();
    }

    @Test
    void forceLogoutOfOwnSessionLeadsToLogin() throws Exception {
        UserSession session = zeile(1L, "sess-eigen");
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(sessionService.getAllActiveSessions()).thenReturn(List.of(session));
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getSessionId(false)).thenReturn("sess-eigen");
        bean.setSelected(session);

        bean.forceLogout();

        verify(externalContext).redirect("/login.html");
    }

    @Test
    void forceLogoutChecksAgainWhatTheAdminMayEnd() {
        // selected while the caller was still ROOT; as ADMIN the row is no longer in the list
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        when(security.getMandat()).thenReturn("m1");
        when(sessionService.getActiveSessionsByMandat("m1")).thenReturn(List.of(zeile(2L, "sess-2")));
        bean.setSelected(zeile(1L, "sess-root"));

        bean.forceLogout();

        verify(sessionService, never()).forceLogout(any(), any());
        verify(facesContext).addMessage(isNull(), argThat(msg ->
                msg.getSeverity() == FacesMessage.SEVERITY_WARN));
        assertThat(bean.getSelected()).isNull();
    }

    @Test
    void forceLogoutHandlesServiceException() {
        UserSession session = zeile(1L, "sess-err");
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(sessionService.getAllActiveSessions()).thenReturn(List.of(session));
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        bean.setSelected(session);
        doThrow(new RuntimeException("Force logout error")).when(sessionService).forceLogout(any(), any());

        bean.forceLogout();

        verify(facesContext, atLeastOnce()).addMessage(isNull(), argThat(msg ->
                msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
    }

    @Test
    void onLoadRedirectsWhenNoAdminOrRoot() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(false);
        when(facesContext.getExternalContext()).thenReturn(externalContext);

        bean.onLoad();

        verify(externalContext).redirect("/index.xhtml");
        verify(sessionService, never()).getAllActiveSessions();
        verify(sessionService, never()).getActiveSessionsByMandat(any());
    }

    @Test
    void onLoadDoesNotRedirectForAdmin() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        when(security.getMandat()).thenReturn("m1");
        when(sessionService.getActiveSessionsByMandat("m1")).thenReturn(List.of());

        bean.onLoad();

        verify(externalContext, never()).redirect(any());
    }

    @Test
    void onLoadDoesNotRedirectForRoot() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(sessionService.getAllActiveSessions()).thenReturn(List.of());

        bean.onLoad();

        verify(externalContext, never()).redirect(any());
    }

    @Test
    void onLoadHandlesRedirectException() throws Exception {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(false);
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        doThrow(new java.io.IOException("Redirect failed")).when(externalContext).redirect("/index.xhtml");

        // Sonar java:S2699 (card 891): the promise was only stated as a comment ("Should not throw"),
        // it was never checked — the test would have stayed green even if onLoad() had let the
        // IOException through, because JUnit does not judge the call itself. Both belong on
        // record: that nothing escapes AND that the attempt took place.
        assertDoesNotThrow(bean::onLoad, "eine fehlgeschlagene Weiterleitung darf die Seite nicht kippen");
        verify(externalContext).redirect("/index.xhtml");
    }
}
