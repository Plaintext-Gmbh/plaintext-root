/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://www.mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf;

import com.sun.faces.facelets.component.UIRepeat;
import com.sun.faces.facelets.tag.ui.ComponentRef;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.component.UICommand;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIData;
import jakarta.faces.component.UIPanel;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.PartialViewContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
        // Karte 3173: Seiten mit Weiterleitung oder Dialog nach dem Klick pruefen dieses Flag.
        // Ohne das Flag oeffnet der alte Eintrag trotzdem.
        verify(facesContext).validationFailed();
    }

    /** Karte 3173: Der Dialog darf nach der Abweisung nicht den Eintrag des anderen Tabs zeigen, sonst trifft ihn der zweite Klick. */
    @Test
    void abgewiesenerKlickZeichnetNurDieListeNeu() {
        FacesContext faces = mitParam("999");
        when(faces.getAttributes()).thenReturn(new HashMap<>());
        PartialViewContext teil = mock(PartialViewContext.class);
        when(teil.isPartialRequest()).thenReturn(true);
        when(faces.getPartialViewContext()).thenReturn(teil);

        UICommand imDialog = new UICommand();
        UIPanel dialog = new UIPanel();
        dialog.getChildren().add(imDialog);
        new ComponentRef().getChildren().add(dialog); // ui:fragment, gleiche Familie wie ui:repeat
        assertEquals(List.of(), nachAbweisung(faces, teil, imDialog), "Dialog bleibt stehen");

        UICommand inDerZeile = new UICommand();
        new UIData().getChildren().add(inDerZeile);
        assertEquals(List.of("fm:tbl"), nachAbweisung(faces, teil, inDerZeile), "Liste laedt neu");

        UICommand inDerWiederholung = new UICommand();
        new UIRepeat().getChildren().add(inDerWiederholung);
        assertEquals(List.of("fm:tbl"), nachAbweisung(faces, teil, inDerWiederholung), "ui:repeat ist auch eine Liste");

        assertEquals(List.of("fm:tbl"), nachAbweisung(faces, teil, null), "verschwundene Zeile: Liste laedt neu");
    }

    private static List<String> nachAbweisung(FacesContext faces, PartialViewContext teil, UIComponent knopf) {
        List<String> neuGezeichnet = new ArrayList<>(List.of("fm:tbl"));
        when(teil.getRenderIds()).thenReturn(neuGezeichnet);
        if (knopf != null) {
            knopf.pushComponentToEL(faces, knopf);
        }
        ZeilenSchluessel.fehltMeldung();
        if (knopf != null) {
            knopf.popComponentFromEL(faces);
        }
        return neuGezeichnet;
    }
}
