/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import jakarta.faces.component.UICommand;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIForm;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIPanel;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.PartialViewContext;
import jakarta.faces.context.ResponseWriter;
import jakarta.faces.event.PhaseEvent;
import jakarta.faces.event.PhaseId;
import jakarta.faces.event.PreValidateEvent;
import jakarta.faces.lifecycle.Lifecycle;
import jakarta.faces.render.RenderKit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.primefaces.component.column.Column;
import org.primefaces.component.datatable.DataTable;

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
    private final MockedStatic<PlaintextSecurityHolder> mandat = mockStatic(PlaintextSecurityHolder.class);

    private final UIViewRoot seite = new UIViewRoot();
    private final FormularEintrag eintrag = new FormularEintrag();
    private final UIInput imDialog = new UIInput();
    private final UIInput ausserhalb = new UIInput();
    private final UICommand knopf = new UICommand();
    private final UICommand ausserhalbKnopf = new UICommand();

    FormularEintragPruefungTest() {
        statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
        mandat.when(PlaintextSecurityHolder::getMandat).thenReturn("a");
        when(faces.getExternalContext()).thenReturn(ext);
        when(faces.getAttributes()).thenReturn(new HashMap<>());
        when(faces.getPartialViewContext()).thenReturn(teil);
        when(ext.getRequestParameterMap()).thenReturn(anfrage);
        when(teil.isPartialRequest()).thenReturn(true);
        when(teil.getRenderIds()).thenReturn(neuZeichnen);
        when(faces.getRenderKit()).thenReturn(mock(RenderKit.class));
        when(faces.getViewRoot()).thenReturn(seite);
        eintrag.getAttributes().put("key", 7L);
        UIForm fm = mit("fm", new UIForm(), mit("dialog", new UIPanel(), mit("eintrag", eintrag), mit("feld", imDialog),
                        mit("knopf", knopf), tabelle("tblInnen")),
                mit("feldAussen", ausserhalb), mit("knopfAussen", ausserhalbKnopf), tabelle("tblAussen"));
        seite.getChildren().add(fm);
    }

    @AfterEach
    void schliessen() {
        statisch.close();
        mandat.close();
    }

    @Test
    @DisplayName("Der gezeigte Eintrag ist noch der gewählte: alles läuft normal")
    void gleicherEintrag() {
        anfrage.put(ID, "a|7");
        klickAuf(imDialog);
        assertTrue(abgeschickt(imDialog));
        nichtAbgewiesen();
    }

    @Test
    @DisplayName("Neuer Eintrag ohne Nummer: der leere Schlüssel gilt")
    void neuerEintrag() {
        eintrag.getAttributes().remove("key");
        anfrage.put(ID, "a|");
        klickAuf(imDialog);
        assertTrue(abgeschickt(imDialog));
        nichtAbgewiesen();
    }

    @Test
    @DisplayName("Neuer Eintrag, inzwischen in einem anderen Mandat: abgewiesen")
    void neuerEintragNachMandatswechsel() {
        eintrag.getAttributes().remove("key");
        anfrage.put(ID, "a|");
        mandat.when(PlaintextSecurityHolder::getMandat).thenReturn("b");
        klickAuf(imDialog);
        verify(faces).validationFailed();
        verify(faces).renderResponse();
    }

    @Test
    @DisplayName("Anderer Eintrag gewählt: der Klick im Dialog endet, bevor ein Wert gelesen wird")
    void klickImDialog() {
        anfrage.put(ID, "a|8");
        klickAuf(imDialog);
        verify(faces).validationFailed();
        verify(faces).renderResponse();
        assertTrue(neuZeichnen.isEmpty(), "der getippte Text und der alte Schlüssel bleiben im Browser");
    }

    @Test
    @DisplayName("Knopf ohne Ajax: er steht nur als Name in der Anfrage und wird trotzdem abgewiesen")
    void knopfOhneAjax() {
        when(teil.isPartialRequest()).thenReturn(false);
        anfrage.put(ID, "a|8");
        anfrage.put("fm:knopfAussen", "");
        anfrage.put("fm:feld", "ein mitgeschicktes Feld ist kein Klick");
        anfrage.put("fm:tblAussen:spalte:filter", "");
        pruefeAnfrage();
        nichtAbgewiesen();
        anfrage.put("fm:knopf", "");
        pruefeAnfrage();
        verify(faces).validationFailed();
        verify(faces).renderResponse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"kopf", "spalte:filter", "0:zeile"})
    @DisplayName("Tabellen: Knopf im Kopf, Filterfeld und Knopf in der Zeile, ohne Ausnahme und nur im Dialog abgewiesen")
    void klickInTabelle(String klick) {
        anfrage.put(ID, "a|8");
        anfrage.put("jakarta.faces.source", "fm:tblAussen:" + klick);
        pruefeAnfrage();
        nichtAbgewiesen();
        anfrage.put("jakarta.faces.source", "fm:tblInnen:" + klick);
        pruefeAnfrage();
        verify(faces).validationFailed();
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
    @DisplayName("Derselbe Tab öffnet nach einem Eingabefehler einen anderen Eintrag: der alte Text verfällt")
    void anderenEintragOeffnen() {
        when(faces.isPostback()).thenReturn(true);
        imDialog.setValue("getippt");
        ausserhalb.setValue("Filter");
        anfrage.put(ID, "a|7");
        vorDerAusgabe();
        assertTrue(imDialog.isLocalValueSet(), "gleicher Eintrag: der getippte Text bleibt für die Korrektur");
        anfrage.put(ID, "a|8");
        vorDerAusgabe();
        assertFalse(imDialog.isLocalValueSet());
        assertTrue(ausserhalb.isLocalValueSet());
        nichtAbgewiesen();
    }

    private void vorDerAusgabe() {
        new FormularEintragPruefung().beforePhase(new PhaseEvent(faces, PhaseId.RENDER_RESPONSE, mock(Lifecycle.class)));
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
        verify(seite).writeAttribute(eq("value"), eq("a|7"), any());
        assertEquals("ch.plaintext", eintrag.getFamily());
    }

    private void klickAuf(UIComponent quelle) {
        anfrage.put("jakarta.faces.source", quelle.getClientId(faces));
        pruefeAnfrage();
    }

    private void pruefeAnfrage() {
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

    private static DataTable tabelle(String id) {
        DataTable tabelle = mit(id, new DataTable(), mit("spalte", new Column(), mit("zeile", new UICommand())));
        tabelle.setValue(List.of("Zeile"));
        tabelle.getFacets().put("header", mit("kopfzeile", new UIPanel(), mit("kopf", new UICommand())));
        return tabelle;
    }

    private static <T extends UIComponent> T mit(String id, T eltern, UIComponent... kinder) {
        eltern.setId(id);
        eltern.getChildren().addAll(List.of(kinder));
        return eltern;
    }
}
