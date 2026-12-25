/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIParameter;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.event.PhaseEvent;
import jakarta.faces.event.PhaseId;
import jakarta.faces.event.PreValidateEvent;
import jakarta.faces.lifecycle.Lifecycle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3173: ein sofort speicherndes Feld nimmt nur den Klick an, der seinem Eintrag galt. */
class ZeilenFeldPruefungTest {

    private final FacesContext faces = mock(FacesContext.class);
    private final MockedStatic<FacesContext> statisch = mockStatic(FacesContext.class);

    ZeilenFeldPruefungTest() {
        statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
    }

    @AfterEach
    void schliessen() {
        statisch.close();
    }

    @Test
    @DisplayName("Der gezeigte Eintrag steht noch in der Zeile: das Feld wird angenommen")
    void gleicherEintrag() {
        UIInput feld = pruefe("7", Map.of(ZeilenSchluessel.PARAM, "7"), "neu");
        assertTrue(feld.isValid());
        assertEquals("neu", feld.getSubmittedValue());
        verify(faces, never()).validationFailed();
    }

    @Test
    @DisplayName("Anderer Eintrag in der Zeile oder kein Schlüssel: nichts wird übernommen, mit Meldung")
    void andererEintragOderKeinSchluessel() {
        for (Map<String, String> anfrage : List.of(Map.of(ZeilenSchluessel.PARAM, "8"), Map.<String, String>of())) {
            for (String wert : List.of("neu", "")) { // leer ist «Kein Mandat»
                UIInput feld = pruefe("7", anfrage, wert);
                assertFalse(feld.isValid());
                assertNull(feld.getSubmittedValue());
            }
        }
        verify(faces, times(4)).validationFailed();
    }

    @Test
    @DisplayName("Nicht abgeschickte Felder und Felder ohne pt:zeilenFeld bleiben unberührt")
    void andereFelder() {
        assertTrue(pruefe("7", Map.of(), null).isValid());
        UIInput ohneTag = new UIInput();
        ohneTag.setSubmittedValue("neu");
        new ZeilenFeldPruefung().processEvent(new PreValidateEvent(faces, ohneTag));
        assertEquals("neu", ohneTag.getSubmittedValue());
        verify(faces, never()).validationFailed();
    }

    @Test
    @DisplayName("Zeile weg: hat niemand den Schlüssel gelesen, kommt die Meldung, sonst nicht")
    void zeileWeg() {
        assertEquals(1, meldungen(Map.of(ZeilenSchluessel.PARAM, "7"), Map.of()));
        assertEquals(0, meldungen(Map.of(ZeilenSchluessel.PARAM, "7"), Map.of(ZeilenSchluessel.PARAM, true)));
        assertEquals(0, meldungen(Map.of(), Map.of()));
    }

    private int meldungen(Map<String, String> anfrage, Map<Object, Object> attribute) {
        FacesContext faces = mock(FacesContext.class);
        ExternalContext ext = mock(ExternalContext.class);
        when(faces.getExternalContext()).thenReturn(ext);
        when(faces.getAttributes()).thenReturn(attribute);
        when(ext.getRequestParameterMap()).thenReturn(anfrage);
        statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
        new ZeileWegListener().beforePhase(new PhaseEvent(faces, PhaseId.RENDER_RESPONSE, mock(Lifecycle.class)));
        return (int) mockingDetails(faces).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("validationFailed")).count();
    }

    private UIInput pruefe(String zeile, Map<String, String> anfrage, String wert) {
        ExternalContext ext = mock(ExternalContext.class);
        when(faces.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(anfrage);
        UIParameter schluessel = new UIParameter();
        schluessel.setName(ZeilenSchluessel.PARAM);
        schluessel.setValue(zeile);
        UIInput feld = new UIInput() { // getChildren().add() verlangt CDI-Klassen, die dieses Modul nicht hat
            @Override
            public List<UIComponent> getChildren() {
                return List.of(schluessel);
            }

            @Override
            public int getChildCount() {
                return 1;
            }
        };
        feld.setSubmittedValue(wert);
        new ZeilenFeldPruefung().processEvent(new PreValidateEvent(faces, feld));
        return feld;
    }
}
