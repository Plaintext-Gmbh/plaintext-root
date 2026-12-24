/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.web;

import ch.plaintext.sessions.entity.UserSession;
import ch.plaintext.sessions.model.SessionAttribute;
import ch.plaintext.sessions.repository.UserSessionRepository;
import ch.plaintext.sessions.service.HttpSessionRegistry;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;

import static ch.plaintext.sessions.service.HttpSessionRegistry.hash;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SessionInspectorBackingBeanTest {

    @Mock
    private UserSessionRepository userSessionRepository;

    @Mock
    private HttpSessionRegistry sessionRegistry;

    @Mock
    private HttpSession httpSession;

    @Mock
    private FacesContext facesContext;

    @Mock
    private ExternalContext externalContext;

    private SessionInspectorBackingBean bean;

    private MockedStatic<FacesContext> facesContextMock;

    @BeforeEach
    void setUp() {
        bean = new SessionInspectorBackingBean(userSessionRepository, sessionRegistry);
        facesContextMock = mockStatic(FacesContext.class);
        facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
    }

    private void waehle(String sessionId) {
        UserSession zeile = new UserSession();
        zeile.setId(7L);
        zeile.setSessionId(hash(sessionId));
        when(userSessionRepository.findById(7L)).thenReturn(Optional.of(zeile));
        bean.setSelectedId(7L);
    }

    @AfterEach
    void tearDown() {
        facesContextMock.close();
    }

    @Test
    void constructorSetsFields() {
        assertThat(bean.getSessionAttributes()).isEmpty();
        assertThat(bean.getTotalSize()).isZero();
    }

    @Test
    void loadSessionAttributesWithSelectedSessionIdFromRegistry() {
        waehle("sess-123");

        Enumeration<String> attrNames = Collections.enumeration(List.of("key1", "key2"));
        when(sessionRegistry.getSession(hash("sess-123"))).thenReturn(Optional.of(httpSession));
        when(httpSession.getAttributeNames()).thenReturn(attrNames);
        when(httpSession.getAttribute("key1")).thenReturn("value1");
        when(httpSession.getAttribute("key2")).thenReturn(42);

        bean.loadSessionAttributes();

        assertThat(bean.getSessionAttributes()).hasSize(2);
        assertThat(bean.getFormattedTotalSize()).isNotNull();
    }

    @Test
    void loadSessionAttributesWithSessionNotInRegistry() {
        waehle("nonexistent");
        when(sessionRegistry.getSession(hash("nonexistent"))).thenReturn(Optional.empty());

        bean.loadSessionAttributes();

        assertThat(bean.getSessionAttributes()).hasSize(1);
        assertThat(bean.getSessionAttributes().get(0).getName()).isEqualTo("WARNUNG");
        assertThat(bean.getFormattedTotalSize()).isEqualTo("0 B");
    }

    @Test
    void loadSessionAttributesWithNullSelectedSessionIdUsesCurrentSession() {
        bean.setSelectedId(null);

        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getSession(false)).thenReturn(httpSession);

        Enumeration<String> attrNames = Collections.enumeration(List.of("testKey"));
        when(httpSession.getAttributeNames()).thenReturn(attrNames);
        when(httpSession.getAttribute("testKey")).thenReturn("testVal");

        bean.loadSessionAttributes();

        assertThat(bean.getSessionAttributes()).hasSize(1);
        assertThat(bean.getSessionAttributes().get(0).getName()).isEqualTo("testKey");
    }

    @Test
    void loadSessionAttributesWithNullSelectedSessionIdAndNoSession() {
        bean.setSelectedId(null);

        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getSession(false)).thenReturn(null);

        bean.loadSessionAttributes();

        assertThat(bean.getSessionAttributes()).hasSize(1);
        assertThat(bean.getSessionAttributes().get(0).getName()).isEqualTo("FEHLER");
        assertThat(bean.getFormattedTotalSize()).isEqualTo("0 B");
    }

    @Test
    void loadSessionAttributesSortsLargestFirst() {
        waehle("sess-123");

        Enumeration<String> attrNames = Collections.enumeration(List.of("small", "large"));
        when(sessionRegistry.getSession(hash("sess-123"))).thenReturn(Optional.of(httpSession));
        when(httpSession.getAttributeNames()).thenReturn(attrNames);
        when(httpSession.getAttribute("small")).thenReturn("a");
        when(httpSession.getAttribute("large")).thenReturn("a very long string value that should be larger in serialized form");

        bean.loadSessionAttributes();

        List<SessionAttribute> attrs = bean.getSessionAttributes();
        assertThat(attrs).hasSize(2);
        assertThat(attrs.get(0).getSizeInBytes()).isGreaterThanOrEqualTo(attrs.get(1).getSizeInBytes());
    }

    @Test
    void loadSessionAttributesHandlesNonSerializableObjects() {
        waehle("sess-123");

        Object nonSerializable = new Object();
        Enumeration<String> attrNames = Collections.enumeration(List.of("obj"));
        when(sessionRegistry.getSession(hash("sess-123"))).thenReturn(Optional.of(httpSession));
        when(httpSession.getAttributeNames()).thenReturn(attrNames);
        when(httpSession.getAttribute("obj")).thenReturn(nonSerializable);

        bean.loadSessionAttributes();

        assertThat(bean.getSessionAttributes()).hasSize(1);
        assertThat(bean.getSessionAttributes().get(0).getSizeInBytes()).isGreaterThan(0);
    }

    @Test
    void loadSessionAttributesHandlesNullAttributeValue() {
        waehle("sess-123");

        Enumeration<String> attrNames = Collections.enumeration(List.of("nullKey"));
        when(sessionRegistry.getSession(hash("sess-123"))).thenReturn(Optional.of(httpSession));
        when(httpSession.getAttributeNames()).thenReturn(attrNames);
        when(httpSession.getAttribute("nullKey")).thenReturn(null);

        bean.loadSessionAttributes();

        assertThat(bean.getSessionAttributes()).hasSize(1);
        assertThat(bean.getSessionAttributes().get(0).getSizeInBytes()).isZero();
    }

    @Test
    void onUserChangeCallsLoadSessionAttributes() {
        waehle("nonexistent");
        when(sessionRegistry.getSession(hash("nonexistent"))).thenReturn(Optional.empty());

        bean.onUserChange();

        assertThat(bean.getSessionAttributes()).hasSize(1);
        assertThat(bean.getSessionAttributes().get(0).getName()).isEqualTo("WARNUNG");
    }

    @Test
    void refreshCallsLoadSessionAttributes() {
        waehle("nonexistent");
        when(sessionRegistry.getSession(hash("nonexistent"))).thenReturn(Optional.empty());

        bean.refresh();

        assertThat(bean.getSessionAttributes()).hasSize(1);
    }

    @Test
    void userSessionInfoShowsNameAndLoginTime() {
        SessionInspectorBackingBean.UserSessionInfo info = new SessionInspectorBackingBean.UserSessionInfo(
                42L, "admin", LocalDateTime.of(2026, 12, 23, 1, 2, 3));

        assertThat(info.getId()).isEqualTo(42L);
        assertThat(info.getUsername()).isEqualTo("admin");
        assertThat(info.getDisplayName()).isEqualTo("admin (23.12.2026 01:02:03)");
    }

    @Test
    void loadSessionAttributesFormattedSizeKilobytes() {
        waehle("sess-123");

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("padding data to exceed 1024 bytes ");
        }
        String largeValue = sb.toString();

        Enumeration<String> attrNames = Collections.enumeration(List.of("large"));
        when(sessionRegistry.getSession(hash("sess-123"))).thenReturn(Optional.of(httpSession));
        when(httpSession.getAttributeNames()).thenReturn(attrNames);
        when(httpSession.getAttribute("large")).thenReturn(largeValue);

        bean.loadSessionAttributes();

        assertThat(bean.getFormattedTotalSize()).contains("KB");
    }

    @Test
    void loadActiveSessionsMapsRepositoryResults() {
        UserSession us1 = new UserSession();
        us1.setId(1L);
        us1.setSessionId(hash("sess-aaa"));
        us1.setUsername("alice");

        UserSession us2 = new UserSession();
        us2.setId(2L);
        us2.setSessionId(hash("sess-bbb"));
        us2.setUsername("bob");

        when(userSessionRepository.findAllByActive(true)).thenReturn(List.of(us1, us2));

        // FacesContext is mocked, getExternalContext returns mock for loadActiveSessions
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getSession(false)).thenReturn(httpSession);
        when(httpSession.getId()).thenReturn("sess-aaa");
        // loadSessionAttributes will be called, the own session (row 1) is preselected
        when(userSessionRepository.findById(1L)).thenReturn(Optional.of(us1));
        when(sessionRegistry.getSession(hash("sess-aaa"))).thenReturn(Optional.of(httpSession));
        Enumeration<String> attrNames = Collections.enumeration(List.of());
        when(httpSession.getAttributeNames()).thenReturn(attrNames);

        bean.init();

        assertThat(bean.getActiveSessions()).hasSize(2);
        assertThat(bean.getActiveSessions().get(0).getUsername()).isEqualTo("alice");
        assertThat(bean.getActiveSessions().get(1).getUsername()).isEqualTo("bob");
        assertThat(bean.getSelectedId()).isEqualTo(1L);
        assertThat(bean.getActiveSessions().toString()).doesNotContain("sess-");
    }

    @Test
    void loadActiveSessionsHandlesException() {
        when(userSessionRepository.findAllByActive(true)).thenThrow(new RuntimeException("DB error"));

        // loadSessionAttributes with null selectedId will use FacesContext
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getSession(false)).thenReturn(null);

        bean.init();

        assertThat(bean.getActiveSessions()).isEmpty();
    }

    @Test
    void loadSessionAttributesHandlesExceptionFromGetAttributeNames() {
        waehle("sess-err");
        when(sessionRegistry.getSession(hash("sess-err"))).thenReturn(Optional.of(httpSession));
        when(httpSession.getAttributeNames()).thenThrow(new RuntimeException("Session invalidated"));

        bean.loadSessionAttributes();

        assertThat(bean.getSessionAttributes()).isEmpty();
    }

    @Test
    void loadSessionAttributesClearsExistingAttributesOnReload() {
        waehle("sess-123");

        Enumeration<String> attrNames1 = Collections.enumeration(List.of("key1"));
        when(sessionRegistry.getSession(hash("sess-123"))).thenReturn(Optional.of(httpSession));
        when(httpSession.getAttributeNames()).thenReturn(attrNames1);
        when(httpSession.getAttribute("key1")).thenReturn("val1");

        bean.loadSessionAttributes();
        assertThat(bean.getSessionAttributes()).hasSize(1);

        // Second call should clear and reload
        Enumeration<String> attrNames2 = Collections.enumeration(List.of("key2", "key3"));
        when(httpSession.getAttributeNames()).thenReturn(attrNames2);
        when(httpSession.getAttribute("key2")).thenReturn("val2");
        when(httpSession.getAttribute("key3")).thenReturn("val3");

        bean.loadSessionAttributes();
        assertThat(bean.getSessionAttributes()).hasSize(2);
    }

    @Test
    void loadActiveSessionsWithEmptyList() {
        when(userSessionRepository.findAllByActive(true)).thenReturn(List.of());
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getSession(false)).thenReturn(null);

        bean.init();

        assertThat(bean.getActiveSessions()).isEmpty();
    }
}
