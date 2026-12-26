/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.security.service.KontosperreService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Karte 3243: who counts while impersonating. The normal case runs in {@code KontosperreIT}. */
class KontosperreFilterTest {

    private static final long ROOT = 1L;
    private static final long PERSON = 2L;

    private final KontosperreService kontosperre = mock(KontosperreService.class);
    private final MockHttpSession session = new MockHttpSession();

    @AfterEach
    void aufraeumen() {
        SecurityContextHolder.clearContext();
    }

    /** @return whether the session survived */
    private boolean rootAlsPerson(long gesperrt) throws Exception {
        when(kontosperre.istGesperrt(gesperrt)).thenReturn(true);
        session.setAttribute(PlaintextSecurityImpl.SESSION_ORIGINAL_USER_ID, ROOT);
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("person", "", PlaintextSecurityImpl.USER_ID_PREFIX + PERSON));
        anfrage();
        assertEquals(session.isInvalid(), SecurityContextHolder.getContext().getAuthentication() == null);
        return !session.isInvalid();
    }

    private void anfrage() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        MockFilterChain chain = new MockFilterChain();
        new KontosperreFilter(kontosperre).doFilter(request, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest(), "the request always goes on");
    }

    @Test
    void rootDarfAlsGesperrtePersonArbeiten() throws Exception {
        assertEquals(true, rootAlsPerson(PERSON));
    }

    @Test
    void gesperrterRootFliegtAuchAlsAnderePersonRaus() throws Exception {
        assertEquals(false, rootAlsPerson(ROOT));
    }

    @Test
    void ohneAnmeldungKeineAbfrage() throws Exception {
        anfrage();
        verifyNoInteractions(kontosperre);
    }
}
