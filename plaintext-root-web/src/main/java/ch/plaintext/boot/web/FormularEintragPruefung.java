/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import jakarta.faces.component.ActionSource;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.PartialViewContext;
import jakarta.faces.event.PhaseEvent;
import jakarta.faces.event.PhaseId;
import jakarta.faces.event.PhaseListener;
import jakarta.faces.event.SystemEvent;
import jakarta.faces.event.SystemEventListener;

import java.util.Map;

/**
 * Hinter {@code pt:formularEintrag} (Karte 3173): schreibt nichts, wenn die Bean inzwischen einen anderen Eintrag haelt
 * als den, den der Browser zeigt. JSF schreibt die Werte vor der Aktion in den Eintrag, eine Pruefung in der Aktion
 * kaeme zu spaet. Darum zwei Stellen, beide davor:
 *
 * <ul>
 *   <li>Kommt der Klick aus dem geschuetzten Bereich, wird die Anfrage abgewiesen, bevor JSF einen Wert liest. Das gilt
 *       auch fuer Knoepfe mit {@code process="@this"} und Felder, die einzeln speichern,
 *       und ohne Ajax.</li>
 *   <li>Kommt er von ausserhalb und schickt den Bereich mit ab ({@code process="@form"}, {@code ajax="false"}), wird
 *       jedes Feld des Bereichs abgelehnt, und die Aktion laeuft nicht.</li>
 * </ul>
 */
public class FormularEintragPruefung implements PhaseListener, SystemEventListener {

    private static final String QUELLE = "jakarta.faces.source";

    @Override
    public PhaseId getPhaseId() {
        return PhaseId.APPLY_REQUEST_VALUES;
    }

    @Override
    public void beforePhase(PhaseEvent event) {
        FacesContext faces = event.getFacesContext();
        UIViewRoot seite = faces.getViewRoot();
        if (seite == null) {
            return;
        }
        Map<String, String> anfrage = faces.getExternalContext().getRequestParameterMap();
        String quelle = anfrage.get(QUELLE);
        if (quelle != null) {
            seite.invokeOnComponent(faces, quelle, FormularEintragPruefung::pruefe);
            return;
        }
        // Ohne Ajax nennt der Browser keine Quelle, der geklickte Knopf steht als Name unter den Parametern.
        for (String name : anfrage.keySet()) {
            seite.invokeOnComponent(faces, name, (f, c) -> {
                if (c instanceof ActionSource) {
                    pruefe(f, c);
                }
            });
        }
    }

    private static void pruefe(FacesContext faces, UIComponent komponente) {
        if (fremd(faces, komponente)) {
            abweisen(faces);
        }
    }

    @Override
    public boolean isListenerForSource(Object source) {
        return source instanceof UIInput;
    }

    @Override
    public void processEvent(SystemEvent event) {
        UIInput feld = (UIInput) event.getSource();
        FacesContext faces = event.getFacesContext();
        if (feld.getSubmittedValue() != null && fremd(faces, feld)) {
            feld.resetValue(); // sonst stuende der abgelehnte Wert spaeter im Formular des anderen Eintrags
            feld.setValid(false);
            abweisen(faces);
        }
    }

    /** Der Bereich ist alles, was im selben Elternelement steht wie das Tag. */
    private static boolean fremd(FacesContext faces, UIComponent komponente) {
        for (UIComponent c = komponente.getParent(); c != null; c = c.getParent()) {
            for (UIComponent kind : c.getChildren()) {
                if (kind instanceof FormularEintrag eintrag && eintrag.isRendered() && !eintrag.passt(faces)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void abweisen(FacesContext faces) {
        if (faces.getAttributes().put(FormularEintragPruefung.class, Boolean.TRUE) != null) {
            return; // eine Meldung je Anfrage, nicht je Feld
        }
        FacesMessages.warn("Nichts geändert: In einem anderen Tab ist inzwischen ein anderer Eintrag offen. Bitte diesen Eintrag neu öffnen.");
        faces.validationFailed();
        faces.renderResponse();
        PartialViewContext teil = faces.getPartialViewContext();
        if (teil.isPartialRequest() && !teil.isRenderAll()) {
            // Nur die Meldung kommt neu. So bleibt der getippte Text stehen, und mit ihm der alte Schluessel.
            teil.getRenderIds().clear();
        }
    }
}
