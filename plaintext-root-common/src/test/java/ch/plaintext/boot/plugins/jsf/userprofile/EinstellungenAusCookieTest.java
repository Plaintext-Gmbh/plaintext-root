/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.userprofile;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3450: the choices made before the login count on the first page after it, with JSF and without. */
class EinstellungenAusCookieTest {

    private static final String WER = "test@example.com";

    private final UserPrefsSimpleStorage storage = mock(UserPrefsSimpleStorage.class);
    private final UserPreferencesBackingBean bean = new UserPreferencesBackingBean();
    private final MockHttpServletRequest anfrage = new MockHttpServletRequest();
    private final MockHttpServletResponse antwort = new MockHttpServletResponse();
    private final Logger logger = (Logger) LoggerFactory.getLogger(UserPreferencesBackingBean.class);
    private final ListAppender<ILoggingEvent> protokoll = new ListAppender<>();
    private MockedStatic<FacesContext> faces;

    @BeforeEach
    void vorbereiten() {
        ReflectionTestUtils.setField(bean, "storage", storage);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(WER, "x", List.of()));
        protokoll.start();
        logger.addAppender(protokoll);
        logger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void aufraeumen() {
        if (faces != null) {
            faces.close();
        }
        logger.detachAppender(protokoll);
        logger.setLevel(null);
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
        assertTrue(protokoll.list.stream().noneMatch(e -> e.getLevel().isGreaterOrEqual(Level.WARN)), protokoll.list::toString);
    }

    private void laden(boolean jsf, Cookie... cookies) {
        if (cookies.length > 0) {
            anfrage.setCookies(cookies);
        }
        if (jsf) {
            FacesContext kontext = mock(FacesContext.class);
            ExternalContext aussen = mock(ExternalContext.class);
            when(kontext.getExternalContext()).thenReturn(aussen);
            when(aussen.getRequest()).thenReturn(anfrage);
            when(aussen.getResponse()).thenReturn(antwort);
            faces = mockStatic(FacesContext.class);
            faces.when(FacesContext::getCurrentInstance).thenReturn(kontext);
        } else {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(anfrage, antwort));
        }
        bean.init();
    }

    private UserPreference konto() {
        UserPreference p = new UserPreference();
        p.setUniqueId(WER);
        p.setDarkMode("light");
        p.setTopbarTheme("light");
        p.setMenuTheme("light");
        p.setMenuStatic(true);
        p.setLanguage("de");
        when(storage.findByUniqueId(WER)).thenReturn(p);
        return p;
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void dunkelVorDerAnmeldungGiltDanach(boolean jsf) {
        konto();
        laden(jsf, new Cookie("plaintext-theme", "dark"));
        assertEquals("dark", bean.getDarkMode());
        assertEquals("dark", bean.getTopbarTheme());
    }

    @ParameterizedTest
    @CsvSource({"true,true,dark", "false,true,dark", "true,false,light", "false,false,light"})
    void einNeuesKontoUebernimmtDenModusNurMitUmschalter(boolean jsf, boolean umschalter, String erwartet) {
        ReflectionTestUtils.setField(bean, "modusUmschalter", umschalter);
        laden(jsf, new Cookie("plaintext-theme", "dark"));
        assertEquals(erwartet, bean.getDarkMode());
    }

    @ParameterizedTest
    @CsvSource({"true,fr,fr", "false,fr,fr", "true,xx,de", "false,xx,de"})
    void einNeuesKontoSprichtDieGewaehlteSprache(boolean jsf, String cookie, String erwartet) {
        laden(jsf, new Cookie("plaintext-lang", cookie));
        assertEquals(erwartet, bean.getLanguage());
        verify(storage, atLeastOnce()).save(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void dieSpracheEinesBestehendenKontosBleibt(boolean jsf) {
        konto();
        laden(jsf, new Cookie("plaintext-lang", "fr"));
        assertEquals("de", bean.getLanguage());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void dieGespeicherteFarbeGiltUndDasCookieZiehtNach(boolean jsf) {
        UserPreference p = konto();
        p.setComponentTheme("custom");
        p.setCustomColor("#123456");
        p.setFarbwahl(UserPreference.FARBE_GEWAEHLT);

        laden(jsf, new Cookie("plaintext-color", "blue"));

        assertEquals("custom", bean.getComponentTheme());
        verify(storage, never()).save(any());
        for (String[] soll : new String[][]{{"plaintext-color", "custom"}, {"plaintext-custom-color", "#123456"}}) {
            Cookie c = antwort.getCookie(soll[0]);
            assertEquals(soll[1], c.getValue());
            assertTrue(c.getSecure());
            assertFalse(c.isHttpOnly());
            assertEquals("Lax", c.getAttribute("SameSite"));
            assertEquals("/", c.getPath());
        }
    }

    @ParameterizedTest
    @CsvSource({"true,green,true", "false,green,true", "true,blue,false", "false,blue,false"})
    void dasCookieBestaetigtNurDieVorgabeEinesAltenKontos(boolean jsf, String cookie, boolean gewaehlt) {
        konto();
        laden(jsf, new Cookie("plaintext-color", cookie));
        assertEquals("green", bean.getComponentTheme());
        assertEquals(gewaehlt, bean.isFarbeGewaehlt());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unbekannteWerteWirkenWieOhneCookieUndStehenNieImLog(boolean jsf) {
        konto();
        laden(jsf, new Cookie("plaintext-theme", "geheimnis1"), new Cookie("plaintext-color", "geheimnis2"), new Cookie("plaintext-lang", "geheimnis3"));
        assertEquals("light", bean.getDarkMode());
        verify(storage, never()).save(any());
        assertTrue(protokoll.list.stream().noneMatch(e -> e.getFormattedMessage().contains("geheimnis")), protokoll.list::toString);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void ohneCookiesAendertSichNichtsGespeichertes(boolean jsf) {
        konto();
        laden(jsf);
        assertEquals("light", bean.getDarkMode());
        verify(storage, never()).save(any());
    }

    @Test
    void eineSchonAbgeschickteAntwortBleibtWieSieIst() {
        UserPreference p = konto();
        p.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        antwort.setCommitted(true);
        laden(false);
        assertEquals(0, antwort.getCookies().length);
    }

    @Test
    void ausserhalbEinerAnfrageGeschiehtNichts() {
        konto().setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        bean.init();
        assertEquals("light", bean.getDarkMode());
        verify(storage, never()).save(any());
    }

    @Test
    void eineVergangeneAnfrageIstKeinFehler() {
        konto();
        MockHttpServletRequest vorbei = mock(MockHttpServletRequest.class);
        when(vorbei.getCookies()).thenThrow(new IllegalStateException("recycled"));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(vorbei));
        bean.init();
        assertEquals("light", bean.getDarkMode());
    }
}
