/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import jakarta.faces.event.PhaseEvent;
import jakarta.faces.event.PhaseId;
import jakarta.faces.event.PhaseListener;
import org.springframework.security.web.csrf.CsrfToken;

/**
 * Karte 3419: Spring Security creates the CSRF token, and with it the session, only when a view reads it. In a long page
 * the form comes after the first part has been sent, a session is then no longer possible and the page breaks off.
 */
public class CsrfVorRendern implements PhaseListener {

    @Override
    public PhaseId getPhaseId() {
        return PhaseId.RENDER_RESPONSE;
    }

    @Override
    public void beforePhase(PhaseEvent event) {
        if (event.getFacesContext().getExternalContext().getRequestMap().get(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken();
        }
    }
}
