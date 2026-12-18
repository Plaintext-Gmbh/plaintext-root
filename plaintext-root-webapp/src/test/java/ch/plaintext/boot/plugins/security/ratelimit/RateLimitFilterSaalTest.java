/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.ratelimit;

import ch.plaintext.NosecTokenSchluessel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Karte 2933: a valid module token counts per token, an invented one stays in the IP bucket (60/min, here 3). */
class RateLimitFilterSaalTest {

    /** Knows exactly one token, like the presentation module knows the audience token of a running presentation. */
    private static final NosecTokenSchluessel MODUL = (pfad, parameter) ->
            pfad.startsWith("/nosec/praesentation/") && "gueltig".equals(parameter.apply("p")) ? "praesentation:42" : null;

    private static RateLimitFilter filter(NosecTokenSchluessel... quellen) {
        RateLimitFilter f = new RateLimitFilter(5, 60, 3, 60, 4, 60, 2, 60, 3, 60);
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        for (int i = 0; i < quellen.length; i++) {
            bf.registerSingleton("q" + i, quellen[i]);
        }
        f.setTokenSchluessel(bf.getBeanProvider(NosecTokenSchluessel.class), 10, 60, 1000);
        return f;
    }

    private static int status(RateLimitFilter f, String pfad, String p) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", pfad);
        req.setRemoteAddr("10.0.0.7");
        if (p != null) {
            req.setParameter("p", p);
        }
        MockHttpServletResponse res = new MockHttpServletResponse();
        f.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    @DisplayName("Valid token: a room behind one IP gets the token bucket (10), not the IP bucket (3)")
    void gueltigesTokenZaehltJeToken() throws Exception {
        RateLimitFilter f = filter(MODUL);
        for (int i = 0; i < 10; i++) {
            assertEquals(200, status(f, "/nosec/praesentation/publikum/reaktion", "gueltig"), "Anfrage " + i);
        }
        assertEquals(429, status(f, "/nosec/praesentation/publikum/reaktion", "gueltig"));
        // the IP bucket is untouched by the token requests
        assertEquals(200, status(f, "/nosec/wiki/x", null));
    }

    @Test
    @DisplayName("Invented token, no token or a failing module: the IP limit of today stays")
    void erfundenesTokenBleibtImIpTopf() throws Exception {
        RateLimitFilter f = filter(MODUL, (pfad, parameter) -> {
            throw new IllegalStateException("kaputt");
        });
        for (int i = 0; i < 3; i++) {
            assertEquals(200, status(f, "/nosec/praesentation/publikum/reaktion", "geraten" + i));
        }
        assertEquals(429, status(f, "/nosec/praesentation/publikum/reaktion", "geraten9"));
        assertEquals(429, status(f, "/nosec/praesentation/publikum/reaktion", null));
    }

    @Test
    @DisplayName("Without any module the filter behaves as before")
    void ohneModul() throws Exception {
        RateLimitFilter f = new RateLimitFilter(5, 60, 3, 60, 4, 60, 2, 60, 3, 60);
        for (int i = 0; i < 3; i++) {
            assertEquals(200, status(f, "/nosec/praesentation/aktuell", "gueltig"));
        }
        assertEquals(429, status(f, "/nosec/praesentation/aktuell", "gueltig"));
    }
}
