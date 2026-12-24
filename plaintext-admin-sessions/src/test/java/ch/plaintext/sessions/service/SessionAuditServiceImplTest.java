/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.sessions.service;

import ch.plaintext.McpUserRoles;
import ch.plaintext.sessions.entity.UserSession;
import ch.plaintext.sessions.repository.UserSessionRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static ch.plaintext.sessions.service.HttpSessionRegistry.hash;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SessionAuditServiceImplTest {

    @Mock
    private UserSessionRepository repository;

    @Mock
    private EntityManager entityManager;

    @Mock
    private AnmeldungsWiderruf widerruf;

    private final HttpSessionRegistry registry = new HttpSessionRegistry();
    private final Map<Long, Set<String>> rollen = new HashMap<>();

    private SessionAuditServiceImpl service;

    @Mock
    private Authentication authentication;

    @BeforeEach
    void setUp() {
        McpUserRoles userRoles = id -> rollen.getOrDefault(id, Set.of());
        service = new SessionAuditServiceImpl(repository, registry, provider(widerruf), provider(userRoles));
    }

    private static <T> ObjectProvider<T> provider(T bean) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                return bean;
            }

            @Override
            public T getIfAvailable() {
                return bean;
            }
        };
    }

    private static UserSession zeile(long userId, String username, String sessionId) {
        UserSession session = new UserSession();
        session.setUserId(userId);
        session.setUsername(username);
        session.setSessionId(hash(sessionId));
        session.setActive(true);
        return session;
    }

    @Test
    void updateOrCreateWithNullUserIdDoesNothing() {
        service.updateOrCreate(null, "sess-1", authentication, "ua");
        verifyNoInteractions(repository);
    }

    @Test
    void updateOrCreateWithNullSessionIdDoesNothing() {
        service.updateOrCreate(1L, null, authentication, "ua");
        verifyNoInteractions(repository);
    }

    @Test
    void updateOrCreateCallsUpsertForExistingSession() {
        when(authentication.getName()).thenReturn("testuser");
        Collection<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("PROPERTY_MANDAT_testMandat")
        );
        doReturn(authorities).when(authentication).getAuthorities();

        service.updateOrCreate(42L, "sess-1", authentication, "ua");

        verify(repository).upsertSession(eq(42L), eq("testuser"), eq(hash("sess-1")),
                eq("testMandat"), eq("ua"), any(LocalDateTime.class));
    }

    @Test
    void updateOrCreateCallsUpsertWithCorrectArguments() {
        when(authentication.getName()).thenReturn("testuser");

        Collection<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("PROPERTY_MANDAT_testMandat")
        );
        doReturn(authorities).when(authentication).getAuthorities();

        service.updateOrCreate(42L, "sess-new", authentication, "TestAgent/1.0");

        verify(repository).upsertSession(eq(42L), eq("testuser"), eq(hash("sess-new")),
                eq("testMandat"), eq("TestAgent/1.0"), any(LocalDateTime.class));
        verify(repository, never()).save(any(UserSession.class));
        verify(repository, never()).delete(any(UserSession.class));
    }

    @Test
    void updateOrCreateSetsUnknownMandatWhenNoMatchingAuthority() {
        when(authentication.getName()).thenReturn("testuser");

        Collection<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_ADMIN")
        );
        doReturn(authorities).when(authentication).getAuthorities();

        service.updateOrCreate(42L, "sess-new", authentication, "ua");

        verify(repository).upsertSession(eq(42L), eq("testuser"), eq(hash("sess-new")),
                eq("unknown"), eq("ua"), any(LocalDateTime.class));
    }

    @Test
    void updateOrCreateSetsUnknownUsernameWhenAuthenticationIsNull() {
        service.updateOrCreate(42L, "sess-new", null, "ua");

        verify(repository).upsertSession(eq(42L), eq("unknown"), eq(hash("sess-new")),
                eq("unknown"), eq("ua"), any(LocalDateTime.class));
    }

    @Test
    void updateOrCreateUsesEmptyStringForNullUserAgent() {
        when(authentication.getName()).thenReturn("testuser");
        Collection<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("PROPERTY_MANDAT_testMandat")
        );
        doReturn(authorities).when(authentication).getAuthorities();

        service.updateOrCreate(42L, "sess-1", authentication, null);

        verify(repository).upsertSession(eq(42L), eq("testuser"), eq(hash("sess-1")),
                eq("testMandat"), eq(""), any(LocalDateTime.class));
    }

    @Test
    void commitWithNullUserIdDoesNothing() {
        service.commit(null);
        verifyNoInteractions(repository);
    }

    @Test
    void commitDeactivatesAllActiveSessionsForUser() {
        UserSession s1 = new UserSession();
        s1.setId(1L);
        s1.setActive(true);

        UserSession s2 = new UserSession();
        s2.setId(2L);
        s2.setActive(true);

        when(repository.findByUserIdAndActive(42L, true)).thenReturn(List.of(s1, s2));
        when(repository.save(any(UserSession.class))).thenAnswer(inv -> inv.getArgument(0));

        service.commit(42L);

        assertThat(s1.getActive()).isFalse();
        assertThat(s2.getActive()).isFalse();
        verify(repository, times(2)).save(any(UserSession.class));
    }

    @Test
    void getAllActiveSessionsReturnsActiveSessions() {
        UserSession s1 = new UserSession();
        s1.setActive(true);
        when(repository.findAllByActive(true)).thenReturn(List.of(s1));

        List<UserSession> result = service.getAllActiveSessions();
        assertThat(result).hasSize(1);
    }

    @Test
    void getAllActiveSessionsReturnsEmptyListOnException() {
        when(repository.findAllByActive(true)).thenThrow(new RuntimeException("DB error"));

        List<UserSession> result = service.getAllActiveSessions();
        assertThat(result).isEmpty();
    }

    @Test
    void getActiveSessionsByMandatReturnsSessionsForMandat() {
        UserSession s1 = new UserSession();
        when(repository.findByMandatIgnoreCaseAndActive("testMandat", true)).thenReturn(List.of(s1));

        List<UserSession> result = service.getActiveSessionsByMandat("testMandat");
        assertThat(result).hasSize(1);
    }

    @Test
    void getActiveSessionsByMandatReturnsEmptyForNullMandat() {
        List<UserSession> result = service.getActiveSessionsByMandat(null);
        assertThat(result).isEmpty();
    }

    @Test
    void getActiveSessionsByMandatReturnsEmptyForEmptyMandat() {
        List<UserSession> result = service.getActiveSessionsByMandat("  ");
        assertThat(result).isEmpty();
    }

    @Test
    void getActiveSessionsByMandatHidesRootAccounts() {
        rollen.put(1L, Set.of("Root", "admin"));
        rollen.put(2L, Set.of("admin"));
        UserSession kollege = zeile(2L, "kollege", "sess-2");
        when(repository.findByMandatIgnoreCaseAndActive("m", true)).thenReturn(List.of(zeile(1L, "chef", "sess-1"), kollege));

        assertThat(service.getActiveSessionsByMandat("m")).containsExactly(kollege);
    }

    @Test
    void getActiveSessionsByMandatStaysEmptyWithoutRoles() {
        service = new SessionAuditServiceImpl(repository, registry, provider(widerruf), provider(null));

        assertThat(service.getActiveSessionsByMandat("m")).isEmpty();
    }

    @Test
    void forceLogoutEndsHttpSessionAndLogins() {
        MockHttpSession http = new MockHttpSession();
        registry.registerSession("sess-1", http);
        UserSession gewaehlt = zeile(1L, "kollege", "sess-1");
        UserSession zweite = zeile(1L, "kollege", "sess-2");
        when(repository.findByUserIdAndActive(1L, true)).thenReturn(List.of(gewaehlt, zweite));

        service.forceLogout(gewaehlt, "sess-admin");

        assertThat(http.isInvalid()).isTrue();
        assertThat(registry.getSession(hash("sess-1"))).isEmpty();
        verify(widerruf).widerrufe("kollege");
        assertThat(gewaehlt.getActive()).isFalse();
        assertThat(zweite.getActive()).isFalse();
    }

    @Test
    void forceLogoutOfAnotherOwnSessionKeepsTheCallersSession() {
        MockHttpSession eigene = new MockHttpSession();
        registry.registerSession("sess-eigen", eigene);
        UserSession anderes = zeile(1L, "admin", "sess-handy");
        UserSession hier = zeile(1L, "admin", "sess-eigen");
        when(repository.findByUserIdAndActive(1L, true)).thenReturn(List.of(anderes, hier));

        service.forceLogout(anderes, "sess-eigen");

        assertThat(eigene.isInvalid()).isFalse();
        assertThat(hier.getActive()).isTrue();
        assertThat(anderes.getActive()).isFalse();
    }

    @Test
    void forceLogoutOfAnExpiredSessionDoesNotThrow() {
        MockHttpSession http = new MockHttpSession();
        http.invalidate();
        registry.registerSession("sess-1", http);
        UserSession gewaehlt = zeile(1L, "kollege", "sess-1");
        when(repository.findByUserIdAndActive(1L, true)).thenReturn(List.of(gewaehlt));

        service.forceLogout(gewaehlt, null);

        assertThat(gewaehlt.getActive()).isFalse();
    }

    @Test
    void userSessionToStringOmitsTheSessionId() {
        assertThat(zeile(1L, "kollege", "sess-geheim").toString()).doesNotContain("sess-geheim");
    }
}
