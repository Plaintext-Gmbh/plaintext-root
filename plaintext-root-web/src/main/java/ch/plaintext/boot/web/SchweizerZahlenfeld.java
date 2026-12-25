/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import jakarta.faces.context.FacesContext;
import org.primefaces.component.inputnumber.InputNumber;

import java.util.Locale;

/**
 * Karte 3208: {@code p:inputNumber} on German pages, 1'250.00 instead of 1.250,00; a typed comma counts as the point.
 * Replaces the PrimeFaces component through faces-config.xml. Separators set on the field itself win.
 */
public class SchweizerZahlenfeld extends InputNumber {

    @Override
    public String getThousandSeparator() {
        // shortcut: two decimals = amount, everything else (year, port, percent, kg) gets no separator;
        // a quantity with two decimals sets thousandSeparator="" itself.
        String vorgabe = "2".equals(getDecimalPlaces()) ? "'" : "";
        return ohneEigene(PropertyKeys.thousandSeparator) ? vorgabe : super.getThousandSeparator();
    }

    @Override
    public String getDecimalSeparator() {
        return ohneEigene(PropertyKeys.decimalSeparator) ? "." : super.getDecimalSeparator();
    }

    @Override
    public String getDecimalSeparatorAlternative() {
        String eigene = super.getDecimalSeparatorAlternative();
        return eigene == null && ohneEigene(PropertyKeys.decimalSeparator) ? "," : eigene;
    }

    private boolean ohneEigene(PropertyKeys trennzeichen) {
        FacesContext context = getFacesContext();
        return Locale.GERMAN.equals(context.getViewRoot().getLocale()) && getStateHelper().eval(trennzeichen) == null;
    }
}
