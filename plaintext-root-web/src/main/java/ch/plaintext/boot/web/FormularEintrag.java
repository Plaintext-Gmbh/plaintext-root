/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import jakarta.faces.component.UIComponentBase;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.ResponseWriter;

import java.io.IOException;
import java.util.Objects;

/**
 * {@code pt:formularEintrag} (Karte 3173): merkt sich im Browser, zu welchem Eintrag ein Dialog oder Detailformular
 * gehoert. Der Eintrag selbst steht je Sitzung nur einmal in der Bean, ein zweiter Tab kann ihn wechseln.
 * Geprueft wird in {@link FormularEintragPruefung}.
 */
public class FormularEintrag extends UIComponentBase {

    @Override
    public String getFamily() {
        return "ch.plaintext";
    }

    @Override
    public void encodeBegin(FacesContext faces) throws IOException {
        if (!isRendered()) {
            return;
        }
        String id = getClientId(faces);
        ResponseWriter seite = faces.getResponseWriter();
        seite.startElement("input", this);
        seite.writeAttribute("type", "hidden", null);
        seite.writeAttribute("id", id, null);
        seite.writeAttribute("name", id, null);
        seite.writeAttribute("autocomplete", "off", null); // Firefox stellt sonst beim Neuladen den alten Wert wieder her
        seite.writeAttribute("value", schluessel(), null);
        seite.endElement("input");
    }

    /** Zeigt der Browser noch den Eintrag, der jetzt in der Bean steht? Ein fehlender Schluessel zaehlt als nein. */
    boolean passt(FacesContext faces) {
        return schluessel().equals(faces.getExternalContext().getRequestParameterMap().get(getClientId(faces)));
    }

    /**
     * Mit Mandat: Ein neuer Eintrag hat noch keine Nummer, sein Schluessel waere sonst in jedem Mandat derselbe.
     */
    private String schluessel() {
        return PlaintextSecurityHolder.getMandat() + "|" + Objects.toString(getAttributes().get("key"), "");
    }
}
