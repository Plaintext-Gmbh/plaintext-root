/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import jakarta.faces.context.FacesContext;
import jakarta.faces.event.PhaseEvent;
import jakarta.faces.event.PhaseId;
import jakarta.faces.event.PhaseListener;

/**
 * Karte 3173: ist die Liste kuerzer geworden, gibt es die angeklickte Zeilennummer nicht mehr. JSF ruft die Aktion dann
 * gar nicht auf, und ohne diese Meldung oeffnete {@code nachErfolg} den Dialog mit dem alten Eintrag.
 */
public class ZeileWegListener implements PhaseListener {

    @Override
    public PhaseId getPhaseId() {
        return PhaseId.RENDER_RESPONSE;
    }

    @Override
    public void beforePhase(PhaseEvent event) {
        FacesContext faces = event.getFacesContext();
        if (faces.getExternalContext().getRequestParameterMap().containsKey(ZeilenSchluessel.PARAM)
                && !ZeilenSchluessel.gelesen(faces) && !faces.isValidationFailed()) {
            ZeilenSchluessel.fehltMeldung();
        }
    }
}
