/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import ch.plaintext.boot.plugins.security.PlaintextSecurityImpl;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3448: a session belongs to the address it was opened under, also when its first requests come at the same time. */
class AdressFilterTest {

    private final AdressenService adressen = mock(AdressenService.class);
    private final AdressFilter filter = new AdressFilter(adressen, mock(PlaintextSecurityImpl.class), mock(MyUserRepository.class));

    @BeforeEach
    void an() {
        when(adressen.isAn()).thenReturn(true);
    }

    private void anfrage(String mandat, MockHttpSession sitzung) throws Exception {
        when(adressen.ort(any(HttpServletRequest.class))).thenReturn(new AdressenService.Ort(mandat, true));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(sitzung);
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
    }

    /** A page loads its files in parallel: another request binds the session right after this one has seen it unbound. */
    @Test
    void gleichzeitigeErsteAnfragenBeendenDieSitzungNicht() throws Exception {
        MockHttpSession sitzung = new MockHttpSession() {
            private boolean andereAnfrage;

            @Override
            public Object getAttribute(String name) {
                Object wert = super.getAttribute(name);
                if (!andereAnfrage) {
                    andereAnfrage = true;
                    setAttribute(name, "");
                }
                return wert;
            }
        };
        anfrage(null, sitzung);
        assertFalse(sitzung.isInvalid());
    }

    @Test
    void andereAdresseBeendetDieSitzung() throws Exception {
        MockHttpSession sitzung = new MockHttpSession();
        anfrage("alpha", sitzung);
        anfrage("alpha", sitzung);
        assertFalse(sitzung.isInvalid());
        anfrage("beta", sitzung);
        assertTrue(sitzung.isInvalid());
    }
}
