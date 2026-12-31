/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import jakarta.faces.context.FacesContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * «Zurück zu mir» in {@code includes/topbar.xhtml}, also in the copies of the applications, hence the name. The user administration
 * itself is {@link BenutzerSeite} (Karte 3446).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MyUserBackingBean {

    private final PlaintextSecurity security;

    public void stopImpersonation() {
        try {
            security.stopImpersonation();
            log.info("Stopped impersonation");
            FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Impersonation beendet - Sie sind wieder als Ihr ursprünglicher Benutzer angemeldet.");
            FacesContext.getCurrentInstance().getExternalContext().redirect("index.xhtml"); // the header shows the other person
        } catch (Exception e) {
            log.error("Error stopping impersonation", e);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Impersonation konnte nicht beendet werden: " + FacesMessages.grund(e));
        }
    }
}
