/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import jakarta.faces.component.EditableValueHolder;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.convert.NumberConverter;

import java.util.Locale;

/**
 * Karte 3205: {@code f:convertNumber} shows numbers on German pages the Swiss way (1'250.00 instead of 1.250,00).
 * Replaces the standard converter through faces-config.xml. Only the display changes: input fields keep their format,
 * because "1.250" would otherwise be read as a different number. A place with its own locale keeps it.
 */
public class SchweizerZahlenKonverter extends NumberConverter {

    private static final Locale SCHWEIZ = Locale.forLanguageTag("de-CH");

    @Override
    public String getAsString(FacesContext context, UIComponent component, Object value) {
        if (component instanceof EditableValueHolder || !Locale.GERMAN.equals(context.getViewRoot().getLocale())
                || !Locale.GERMAN.equals(getLocale())) {
            return super.getAsString(context, component, value);
        }
        boolean markiert = initialStateMarked();
        setLocale(SCHWEIZ);
        try {
            // Java separates thousands with ’, our PDFs with '. Currency adds a no-break space, also next to an empty
            // symbol or to "CHF ", which already ends in a space.
            return super.getAsString(context, component, value)
                    .replace('’', '\'')
                    .replaceAll("^\u00a0| (?=\u00a0)", "");
        } finally {
            setLocale(null); // back to the locale of the page
            if (markiert) {
                markInitialState(); // setLocale cleared it, the view state would grow
            }
        }
    }
}
