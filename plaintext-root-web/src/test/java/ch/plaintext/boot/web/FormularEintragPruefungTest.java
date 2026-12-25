/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import jakarta.faces.component.ContextCallback;
import jakarta.faces.component.UICommand;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.PartialViewContext;
import jakarta.faces.context.ResponseWriter;
import jakarta.faces.event.PhaseEvent;
import jakarta.faces.event.PhaseId;
import jakarta.faces.event.PreValidateEvent;
import jakarta.faces.lifecycle.Lifecycle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3173: ein Dialog schreibt nur in den Eintrag, den der Browser gezeigt hat. */
class FormularEintragPruefungTest {

    private static final String ID = "fm:eintrag";

    private final FacesContext faces = mock(FacesContext.class);
    private final ExternalContext ext = mock(ExternalContext.class);
    private final PartialViewContext teil = mock(PartialViewContext.class);
    private final Map<String, String> anfrage = new HashMap<>();
    private final List<String> neuZeichnen = new ArrayList<>(List.of("fm:tbl"));
    private final MockedStatic<FacesContext> statisch = mockStatic(FacesContext.class);

    private final FormularEintrag eintrag = new FormularEintrag() {
        @Override
        public String getClientId(FacesContext context) {
            return ID;
        }
    };
    private final UIInput imDialog = new UIInput();
    private final UIInput ausserhalb = new UIInput();
    private final UICommand knopf = new UICommand();
    private final UICommand ausserhalbKnopf = new UICommand();

    FormularEintragPruefungTest() {
        statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
        when(faces.getExternalContext()).thenReturn(ext);
        when(faces.getAttributes()).thenReturn(new HashMap<>());
        when(faces.getPartialViewContext()).thenReturn(teil);
        when(ext.getRequestParameterMap()).thenReturn(anfrage);
        when(teil.isPartialRequest()).thenReturn(true);
        when(teil.getRenderIds()).thenReturn(neuZeichnen);
        eintrag.getAttributes().put("key", 7L);
        UIInput dialog = mit(eintrag, imDialog, knopf);
        mit(dialog, ausserhalb, ausserhalbKnopf);
    }

    @AfterEach
    void schliessen() {
        statisch.close();
    }

    @Test
    @DisplayName("Der gezeigte Eintrag ist noch der gewählte: alles läuft normal")
    void gleicherEintrag() {
        anfrage.put(ID, "7");
        klickAuf(imDialog);
        assertTrue(abgeschickt(imDialog));
        nichtAbgewiesen();
    }

    @Test
    @DisplayName("Neuer Eintrag ohne Nummer: der leere Schlüssel gilt")
    void neuerEintrag() {
        eintrag.getAttributes().remove("key");
        anfrage.put(ID, "");
        klickAuf(imDialog);
        assertTrue(abgeschickt(imDialog));
        nichtAbgewiesen();
    }

    @Test
    @DisplayName("Anderer Eintrag gewählt: der Klick im Dialog endet, bevor ein Wert gelesen wird")
    void klickImDialog() {
        anfrage.put(ID, "8");
        klickAuf(imDialog);
        verify(faces).validationFailed();
        verify(faces).renderResponse();
        assertTrue(neuZeichnen.isEmpty(), "der getippte Text und der alte Schlüssel bleiben im Browser");
    }

    @Test
    @DisplayName("Knopf ohne Ajax: er steht nur als Name in der Anfrage und wird trotzdem abgewiesen")
    void knopfOhneAjax() {
        anfrage.put(ID, "8");
        anfrage.put("quelle", "");
        pruefeAnfrage(ausserhalbKnopf);
        nichtAbgewiesen();
        pruefeAnfrage(imDialog); // ein mitgeschicktes Feld ist kein Klick
        nichtAbgewiesen();
        when(teil.isPartialRequest()).thenReturn(false);
        pruefeAnfrage(knopf);
        verify(faces).validationFailed();
        verify(faces).renderResponse();
    }

    @Test
    @DisplayName("Klick ausserhalb: selbst erlaubt, die Felder des Dialogs werden trotzdem nicht geschrieben")
    void klickAusserhalb() {
        // ohne Schlüssel in der Anfrage: zählt wie ein fremder
        klickAuf(ausserhalb);
        assertTrue(abgeschickt(ausserhalb));
        nichtAbgewiesen();
        assertFalse(abgeschickt(imDialog));
        assertNull(imDialog.getSubmittedValue());
        assertFalse(abgeschickt(imDialog));
        verify(faces).validationFailed(); // eine Meldung, nicht je Feld
        verify(faces).addMessage(any(), any());
    }

    @Test
    @DisplayName("Seite ohne das Tag bleibt unberührt")
    void ohneTag() {
        eintrag.setRendered(false);
        klickAuf(imDialog);
        assertTrue(abgeschickt(imDialog));
        nichtAbgewiesen();
    }

    @Test
    @DisplayName("Im Browser steht der Schlüssel in einem versteckten Feld")
    void ausgabe() throws IOException {
        ResponseWriter seite = mock(ResponseWriter.class);
        when(faces.getResponseWriter()).thenReturn(seite);
        eintrag.encodeBegin(faces);
        verify(seite).writeAttribute(eq("name"), eq(ID), any());
        verify(seite).writeAttribute(eq("value"), eq("7"), any());
        assertEquals("ch.plaintext", eintrag.getFamily());
    }

    private void klickAuf(UIComponent quelle) {
        anfrage.put("jakarta.faces.source", "quelle");
        pruefeAnfrage(quelle);
    }

    private void pruefeAnfrage(UIComponent quelle) {
        UIViewRoot wurzel = mock(UIViewRoot.class);
        when(faces.getViewRoot()).thenReturn(wurzel);
        when(wurzel.invokeOnComponent(eq(faces), eq("quelle"), any())).thenAnswer(i -> {
            i.getArgument(2, ContextCallback.class).invokeContextCallback(faces, quelle);
            return true;
        });
        new FormularEintragPruefung().beforePhase(new PhaseEvent(faces, PhaseId.APPLY_REQUEST_VALUES, mock(Lifecycle.class)));
    }

    private boolean abgeschickt(UIInput feld) {
        feld.setSubmittedValue("neu");
        new FormularEintragPruefung().processEvent(new PreValidateEvent(faces, feld));
        return feld.isValid();
    }

    private void nichtAbgewiesen() {
        verify(faces, never()).validationFailed();
        verify(faces, never()).renderResponse();
        assertEquals(List.of("fm:tbl"), neuZeichnen);
    }

    /** getChildren().add() verlangt CDI-Klassen, die dieses Modul nicht hat. */
    private static UIInput mit(UIComponent... kinder) {
        UIInput eltern = new UIInput() {
            @Override
            public List<UIComponent> getChildren() {
                return List.of(kinder);
            }
        };
        for (UIComponent kind : kinder) {
            kind.setParent(eltern);
        }
        return eltern;
    }
}
