/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIParameter;
import jakarta.faces.event.SystemEvent;
import jakarta.faces.event.SystemEventListener;

/**
 * Hinter {@code pt:zeilenFeld} (Karte 3173): ein Feld in einer Tabellenzeile, das sofort speichert, gilt nur fuer den
 * Eintrag, den der Browser gezeigt hat. JSF schreibt den Wert schon vor dem Listener in den Eintrag an dieser
 * Zeilennummer, eine Suche im Listener kaeme zu spaet. Steht dort inzwischen ein anderer Eintrag oder fehlt der
 * Schluessel, wird nichts geschrieben, der Listener laeuft nicht und der Benutzer sieht die Meldung.
 *
 * <p>Haengt am {@code PreValidateEvent} und nicht an einem Validator: den ruft JSF bei leerem Wert («Kein Mandat») nur
 * auf, wenn die App Bean Validation mitbringt.</p>
 */
public class ZeilenFeldPruefung implements SystemEventListener {

    @Override
    public boolean isListenerForSource(Object source) {
        return source instanceof UIInput;
    }

    @Override
    public void processEvent(SystemEvent event) {
        UIInput feld = (UIInput) event.getSource();
        if (feld.getSubmittedValue() == null || feld.getChildCount() == 0) {
            return;
        }
        UIParameter schluessel = feld.getChildren().stream()
                .filter(UIParameter.class::isInstance).map(UIParameter.class::cast)
                .filter(p -> ZeilenSchluessel.PARAM.equals(p.getName())).findFirst().orElse(null);
        if (schluessel == null || ZeilenSchluessel.ist(schluessel.getValue())) {
            return;
        }
        feld.resetValue(); // sonst zeigt die neu gezeichnete Zeile den abgelehnten Wert
        feld.setValid(false);
        ZeilenSchluessel.fehltMeldung();
    }
}
