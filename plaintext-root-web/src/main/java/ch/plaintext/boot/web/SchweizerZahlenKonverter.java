/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.component.EditableValueHolder;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.convert.ConverterException;
import jakarta.faces.convert.NumberConverter;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Karten 3205 und 3208: {@code f:convertNumber} on German pages, 1'250.00 instead of 1.250,00. Replaces the standard
 * converter through faces-config.xml. A place with its own locale keeps it. Input fields accept both notations; the
 * standard read 8.1 as 81 and 1'250.00 as 1.
 */
public class SchweizerZahlenKonverter extends NumberConverter {

    private static final Locale SCHWEIZ = Locale.forLanguageTag("de-CH");
    /** Thousands in groups of three with the same separator, then perhaps the other one before the decimals. */
    private static final Pattern GRUPPIERT =
            Pattern.compile("-?\\d{1,3}([.,])\\d{3}(?:\\1\\d{3})*(?:(?!\\1)[.,]\\d*)?");
    private static final Pattern EINFACH = Pattern.compile("-?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+)");
    /** shortcut: a pattern with three decimals would show 1.250 and refuse it on saving; none exists (24.12.2026). */
    private static final Pattern ZWEIDEUTIG = Pattern.compile("-?[1-9]\\d{0,2}[.,]\\d{3}");

    @Override
    public Object getAsObject(FacesContext context, UIComponent component, String value) {
        if (value == null || value.isBlank() || !giltFuer(context, component)) {
            return super.getAsObject(context, component, value);
        }
        String zahl = lies(value);
        return schweizerisch(() -> super.getAsObject(context, component, zahl));
    }

    @Override
    public String getAsString(FacesContext context, UIComponent component, Object value) {
        if (!giltFuer(context, component)) {
            return super.getAsString(context, component, value);
        }
        // Java separates thousands with ’, our PDFs with '. Currency adds a no-break space, also next to an empty
        // symbol or to "CHF ", which already ends in a space.
        return schweizerisch(() -> super.getAsString(context, component, value))
                .replace('’', '\'')
                .replaceAll("^\u00a0", "")
                .replace(" \u00a0", "\u00a0");
    }

    /** Digits with a point before the decimals; refuses what can mean two numbers. */
    static String lies(String eingabe) {
        String s = eingabe.replaceAll("['’\\s\u00a0\u202f]", "");
        if (ZWEIDEUTIG.matcher(s).matches()) {
            // A fourth decimal makes 1.125 unambiguous; the suggestion itself must be accepted.
            String dezimal = s.endsWith("0")
                    ? new BigDecimal(s.replace(',', '.')).stripTrailingZeros().toPlainString()
                    : s.replace(',', '.') + "0";
            throw fehler("«" + eingabe.strip() + "» ist zweideutig. Bitte " + s.replaceAll("[.,]", "") + " oder " + dezimal
                    + " eingeben.");
        }
        var gruppiert = GRUPPIERT.matcher(s);
        if (gruppiert.matches() && !s.matches("-?0[.,]\\d{3}")) {
            return s.replace(gruppiert.group(1), "").replace(',', '.');
        }
        if (EINFACH.matcher(s).matches()) {
            return s.replace(',', '.');
        }
        throw fehler("«" + eingabe.strip() + "» ist keine Zahl.");
    }

    private boolean giltFuer(FacesContext context, UIComponent component) {
        // An input with a currency or percent sign would need the sign for reading; none exists, it stays as it was.
        boolean mitZeichen = getPattern() == null && !"number".equals(getType());
        Locale seite = context.getViewRoot().getLocale();
        return "de".equals(seite.getLanguage()) && seite.equals(getLocale())
                && !(mitZeichen && component instanceof EditableValueHolder);
    }

    private <T> T schweizerisch(Supplier<T> aufruf) {
        boolean markiert = initialStateMarked();
        setLocale(SCHWEIZ);
        try {
            return aufruf.get();
        } finally {
            setLocale(null); // back to the locale of the page
            if (markiert) {
                markInitialState(); // setLocale cleared it, the view state would grow
            }
        }
    }

    private static ConverterException fehler(String text) {
        // Detail "": with null the growl shows the text twice.
        return new ConverterException(FacesMessages.uebersetzteMeldung(FacesMessage.SEVERITY_ERROR, text, ""));
    }
}
