/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import jakarta.faces.component.ActionSource;
import jakarta.faces.component.EditableValueHolder;
import jakarta.faces.component.NamingContainer;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UINamingContainer;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.PartialViewContext;
import jakarta.faces.event.PhaseEvent;
import jakarta.faces.event.PhaseId;
import jakarta.faces.event.PhaseListener;
import jakarta.faces.event.SystemEvent;
import jakarta.faces.event.SystemEventListener;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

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
        return PhaseId.ANY_PHASE;
    }

    @Override
    public void beforePhase(PhaseEvent event) {
        FacesContext faces = event.getFacesContext();
        UIViewRoot seite = faces.getViewRoot();
        if (seite == null) {
            return;
        }
        if (event.getPhaseId() == PhaseId.RENDER_RESPONSE && faces.isPostback()) {
            verwirfReste(faces, seite);
        }
        if (event.getPhaseId() != PhaseId.APPLY_REQUEST_VALUES) {
            return;
        }
        Map<String, String> anfrage = faces.getExternalContext().getRequestParameterMap();
        String quelle = anfrage.get(QUELLE);
        // Ohne Ajax nennt der Browser keine Quelle, der geklickte Knopf steht als Name unter den Parametern.
        if (klickInFremdemBereich(faces, seite, quelle != null ? Set.of(quelle) : anfrage.keySet(), quelle != null)) {
            abweisen(faces);
        }
    }

    /**
     * Nach einer fehlgeschlagenen Validierung behaelt JSF die getippten Werte. Oeffnet derselbe Tab danach einen anderen
     * Eintrag, stuenden sie dort, und Speichern schriebe sie in ihn. Darum verfallen sie, sobald der Eintrag wechselt.
     */
    private static void verwirfReste(FacesContext faces, UIComponent c) {
        if (c instanceof FormularEintrag eintrag && !eintrag.passt(faces)) {
            zuruecksetzen(c.getParent());
        }
        c.getFacetsAndChildren().forEachRemaining(kind -> verwirfReste(faces, kind));
    }

    // ponytail: in einer Tabelle nur die aktuelle Zeile, bei Eingabefeldern je Zeile im Dialog auf visitTree wechseln
    private static void zuruecksetzen(UIComponent c) {
        if (c instanceof EditableValueHolder feld) {
            feld.resetValue();
        }
        c.getFacetsAndChildren().forEachRemaining(FormularEintragPruefung::zuruecksetzen);
    }

    /** Sucht zuerst das Tag, damit Seiten ohne fremden Eintrag nur einen Durchgang kosten. */
    private static boolean klickInFremdemBereich(FacesContext faces, UIComponent c, Set<String> namen, boolean ajax) {
        if (c instanceof FormularEintrag eintrag && eintrag.isRendered() && !eintrag.passt(faces)
                && enthaelt(faces, c.getParent(), namen, ajax)) {
            return true;
        }
        for (Iterator<UIComponent> kinder = c.getFacetsAndChildren(); kinder.hasNext(); ) {
            if (klickInFremdemBereich(faces, kinder.next(), namen, ajax)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Vergleicht nur Namen. {@code invokeOnComponent} wirft eine Ausnahme, wenn ein Name zu einer Tabelle passt, aber zu
     * keiner Zeile (Knopf im Tabellenkopf, Filterfeld). Was in einer Tabelle steht, zeigt der Anfang des Namens.
     */
    private static boolean enthaelt(FacesContext faces, UIComponent bereich, Set<String> namen, boolean ajax) {
        for (Iterator<UIComponent> kinder = bereich.getFacetsAndChildren(); kinder.hasNext(); ) {
            UIComponent c = kinder.next();
            String id = c.getClientId(faces);
            if ((ajax || c instanceof ActionSource) && namen.contains(id)) {
                return true;
            }
            String anfang = id + UINamingContainer.getSeparatorChar(faces);
            if (c instanceof NamingContainer && namen.stream().anyMatch(name -> name.startsWith(anfang))) {
                return true;
            }
            if (enthaelt(faces, c, namen, ajax)) {
                return true;
            }
        }
        return false;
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
