/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.security.lockout.AccountLockoutEventListener;
import ch.plaintext.boot.plugins.security.lockout.AccountLockoutProperties;
import ch.plaintext.boot.plugins.security.lockout.AccountLockoutService;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 2965: the line format is the contract with Wazuh — keep it stable. */
class SicherheitsEreignisTest {

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger("plaintext.sicherheit");

    @BeforeEach
    void anhaengen() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void abhaengen() {
        logger.detachAppender(appender);
        RequestContextHolder.resetRequestAttributes();
    }

    private List<String> zeilen() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void nimmtDieAufgeloesteIpUndEntschaerftWerte() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/login");
        request.setRemoteAddr("172.18.0.5");
        request.setAttribute(SicherheitsEreignis.IP_ATTRIBUT, "203.0.113.7");

        SicherheitsEreignis.melde(request, "rate_limit", "bucket", "login\nSICHERHEIT ereignis=gefaelscht x");

        assertEquals(List.of("SICHERHEIT ereignis=rate_limit ip=203.0.113.7 pfad=/login "
                + "bucket=login_SICHERHEIT_ereignis_gefaelscht_x"), zeilen());
    }

    @Test
    void ohneAttributDiePeerAdresseOhneRequestStriche() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
        request.setRemoteAddr("198.51.100.1");
        assertEquals("SICHERHEIT ereignis=a ip=198.51.100.1 pfad=/x", SicherheitsEreignis.zeile(request, "a"));
        assertEquals("SICHERHEIT ereignis=a ip=- pfad=- k=-", SicherheitsEreignis.zeile(null, "a", "k", null));
    }

    /** Karte 3264: the regex is the one of the Wazuh decoder. */
    @Test
    void schluesselImPfadGekuerztUndWeiterLesbar() {
        MockHttpServletRequest request = new MockHttpServletRequest("PROPFIND", "/carddav/Ab3dEf6hIj9kLmNoPqRsTuVwXyZ0123456789_-abcd/principals/");
        request.setRemoteAddr("198.51.100.1");
        String zeile = SicherheitsEreignis.zeile(request, "csrf_abgewiesen", "angemeldet", "false");
        assertEquals("SICHERHEIT ereignis=csrf_abgewiesen ip=198.51.100.1 pfad=/carddav/Ab3d***/principals/ angemeldet=false", zeile);
        Matcher wazuh = Pattern.compile("SICHERHEIT ereignis=(\\w+) ip=([^\\s\\\\\"]+) pfad=([^\\s\\\\\"]*)").matcher(zeile);
        assertTrue(wazuh.find());
        assertEquals("/carddav/Ab3d***/principals/", wazuh.group(3));
    }

    @Test
    void fehlversucheUndGenauEineSperrmeldung() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/login");
        request.setAttribute(SicherheitsEreignis.IP_ATTRIBUT, "203.0.113.7");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        AccountLockoutProperties properties = new AccountLockoutProperties();
        properties.setMaxAttempts(2);
        AccountLockoutEventListener listener = new AccountLockoutEventListener(new AccountLockoutService(properties));

        for (int i = 0; i < 3; i++) {
            AuthenticationFailureBadCredentialsEvent event = new AuthenticationFailureBadCredentialsEvent(
                    new UsernamePasswordAuthenticationToken("dani@example.ch", "falsch"), new BadCredentialsException("nein"));
            listener.onAuthenticationFailure(event);
            listener.onBadCredentials(event);
        }

        String fehler = "SICHERHEIT ereignis=login_fehlgeschlagen ip=203.0.113.7 pfad=/login "
                + "grund=BadCredentialsException benutzer=d***@example.ch";
        assertEquals(List.of(fehler, fehler,
                "SICHERHEIT ereignis=konto_gesperrt ip=203.0.113.7 pfad=/login benutzer=d***@example.ch",
                fehler), zeilen());
    }
}
