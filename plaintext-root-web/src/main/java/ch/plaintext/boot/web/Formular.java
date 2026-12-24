/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.format.Formatter;
import org.springframework.web.bind.WebDataBinder;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;

/** Karte 3159: form binding for pages without JSF, called from the {@code @InitBinder} method of the controller. */
public final class Formular {

    private static final DateTimeFormatter LESEN = DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter ZEIGEN = DateTimeFormatter.ofPattern("dd.MM.uuuu");

    private Formular() {
    }

    /**
     * Only the named fields are taken from the request (never an id, tenant or computed value), blank text becomes
     * {@code null}, dates read and show TT.MM.JJJJ whatever the browser is set to.
     */
    public static void binde(WebDataBinder binder, String... felder) {
        if (felder.length == 0) {
            throw new IllegalArgumentException("Ohne Feldliste nähme Spring jedes Feld aus der Anfrage an");
        }
        binder.setAllowedFields(felder);
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
        binder.addCustomFormatter(new Formatter<LocalDate>() {
            @Override
            public LocalDate parse(String text, Locale locale) {
                return LocalDate.parse(text.trim(), LESEN);
            }

            @Override
            public String print(LocalDate datum, Locale locale) {
                return ZEIGEN.format(datum);
            }
        }, LocalDate.class);
    }
}
