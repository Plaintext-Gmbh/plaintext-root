/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIParameter;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.Validator;

/**
 * Hinter {@code pt:zeilenFeld} (Karte 3173): ein Feld in einer Tabellenzeile, das sofort speichert, gilt nur fuer den
 * Eintrag, den der Browser gezeigt hat. JSF schreibt den Wert schon vor dem Listener in den Eintrag an dieser
 * Zeilennummer, eine Suche im Listener kaeme zu spaet. Steht dort inzwischen ein anderer Eintrag oder fehlt der
 * Schluessel, wird nichts geschrieben, der Listener laeuft nicht und der Benutzer sieht die Meldung.
 */
public class ZeilenFeldPruefung implements Validator<Object> {

    @Override
    public void validate(FacesContext context, UIComponent component, Object value) {
        boolean richtigeZeile = component.getChildren().stream()
                .filter(UIParameter.class::isInstance).map(UIParameter.class::cast)
                .anyMatch(p -> ZeilenSchluessel.PARAM.equals(p.getName()) && ZeilenSchluessel.ist(p.getValue()));
        if (richtigeZeile) {
            return;
        }
        UIInput feld = (UIInput) component;
        feld.resetValue(); // sonst zeigt die neu gezeichnete Zeile den abgelehnten Wert
        feld.setValid(false);
        ZeilenSchluessel.fehltMeldung();
    }
}
