/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://www.mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Karte 3173: {@link ZeilenSchluessel} liest den render-zeitfest mitgeschickten Zeilenschluessel
 * (f:param ptZeilenSchluessel). Null-sicher ausserhalb einer JSF-Anfrage.
 */
class ZeilenSchluesselTest {

    private MockedStatic<FacesContext> facesStatic;

    @AfterEach
    void tearDown() {
        if (facesStatic != null) {
            facesStatic.close();
        }
    }

    private FacesContext mitParam(String wert) {
        FacesContext facesContext = mock(FacesContext.class);
        ExternalContext ext = mock(ExternalContext.class);
        when(facesContext.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap())
                .thenReturn(wert == null ? Map.of() : Map.of(ZeilenSchluessel.PARAM, wert));
        facesStatic = mockStatic(FacesContext.class);
        facesStatic.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
        return facesContext;
    }

    @Test
    void ohneFacesContextIstAllesNull() {
        facesStatic = mockStatic(FacesContext.class);
        facesStatic.when(FacesContext::getCurrentInstance).thenReturn(null);

        assertNull(ZeilenSchluessel.text());
        assertNull(ZeilenSchluessel.id());
    }

    @Test
    void fehlenderParamIstNull() {
        mitParam(null);

        assertNull(ZeilenSchluessel.text());
        assertNull(ZeilenSchluessel.id());
    }

    @Test
    void numerischerSchluesselWirdAlsLongGeliefert() {
        mitParam(" 42 ");

        assertEquals("42", ZeilenSchluessel.text());
        assertEquals(42L, ZeilenSchluessel.id());
    }

    @Test
    void nichtNumerischerSchluesselIstKeineId() {
        mitParam("brief.pdf");

        assertEquals("brief.pdf", ZeilenSchluessel.text());
        assertNull(ZeilenSchluessel.id());
    }

    @Test
    void istVergleichtMitEintragsschluessel() {
        mitParam("7");

        assertTrue(ZeilenSchluessel.ist(7L));
        assertFalse(ZeilenSchluessel.ist(8L));
        assertFalse(ZeilenSchluessel.ist(null));
    }

    @Test
    void fehltMeldungZeigtWarnungUndSetztValidationFailed() {
        FacesContext facesContext = mitParam("999");

        ZeilenSchluessel.fehltMeldung();

        org.mockito.ArgumentCaptor<FacesMessage> captor =
                org.mockito.ArgumentCaptor.forClass(FacesMessage.class);
        verify(facesContext).addMessage(org.mockito.ArgumentMatchers.isNull(), captor.capture());
        assertEquals(FacesMessage.SEVERITY_WARN, captor.getValue().getSeverity());
        assertEquals("Eintrag nicht gefunden, die Liste hat sich geändert. Bitte neu laden.",
                captor.getValue().getSummary());
        // Karte 3173: Seiten mit oncomplete-Weiterleitung/-Dialog pruefen args.validationFailed;
        // fehltMeldung muss das Flag setzen, sonst oeffnet der alte Eintrag trotzdem.
        verify(facesContext).validationFailed();
    }
}
