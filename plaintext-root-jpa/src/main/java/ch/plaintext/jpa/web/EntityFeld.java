/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.jpa.model.FieldMetadata;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.regex.Pattern;

/**
 * One field of the edit dialog: its value as the text of an HTML field, and back.
 *
 * @param eingabe kind of the HTML field: {@code auswahl} (tenant), {@code text}, {@code gross}, {@code zahl}, {@code ganzzahl}, {@code haken},
 *                {@code date}, {@code datetime-local}, {@code time}, or {@code keine} for a type the dialog cannot edit
 * @param fehler  why the value was refused, otherwise {@code null}
 */
public record EntityFeld(String name, String titel, String eingabe, boolean pflicht, String wert, String fehler) {

    private static final int EINZEILIG = 100;

    /** Plain digits only, as {@link #text} writes them: written out, a number with an exponent can be of any length. */
    private static final Pattern KOMMAZAHL = Pattern.compile("[+-]?(?=\\.?\\d)\\d{0,100}(?:\\.\\d{0,100})?");

    static EntityFeld von(FieldMetadata feld, Object wert) {
        String text = text(wert);
        return new EntityFeld(feld.getFieldName(), feld.getDisplayName(), eingabe(feld, text),
                (feld.isRequired() || feld.getFieldType().isPrimitive()) && !feld.isBooleanType(), text, null);
    }

    public boolean aenderbar() {
        return !"keine".equals(eingabe);
    }

    EntityFeld mit(String neuerWert, String neuerFehler) {
        return new EntityFeld(name, titel, eingabe, pflicht, neuerWert, neuerFehler);
    }

    private static String eingabe(FieldMetadata feld, String text) {
        Class<?> typ = feld.getFieldType();
        if (feld.isMandat()) {
            return "auswahl";
        }
        if (feld.isText()) {
            return feld.isLob() || text.length() > EINZEILIG || text.contains("\n") ? "gross" : "text";
        }
        if (feld.isNumeric()) {
            return typ == Long.class || typ == long.class || typ == Integer.class || typ == int.class ? "ganzzahl" : "zahl";
        }
        if (feld.isBooleanType()) {
            return "haken";
        }
        if (!feld.isDateTime()) {
            return "keine";
        }
        if (typ == LocalTime.class) {
            return "time";
        }
        return typ == LocalDate.class || typ == java.sql.Date.class ? "date" : "datetime-local";
    }

    /** Seconds are the finest an HTML field takes; {@link #gleich} keeps the finer value as long as nobody changes it. */
    static String text(Object wert) {
        return switch (wert) {
            case null -> "";
            case BigDecimal zahl -> zahl.toPlainString();
            case java.sql.Date tag -> tag.toLocalDate().toString();
            case Date zeit -> LocalDateTime.ofInstant(Instant.ofEpochMilli(zeit.getTime()), ZoneId.systemDefault()).truncatedTo(ChronoUnit.SECONDS).toString();
            case LocalDateTime zeit -> zeit.truncatedTo(ChronoUnit.SECONDS).toString();
            case LocalTime zeit -> zeit.truncatedTo(ChronoUnit.SECONDS).toString();
            default -> wert.toString();
        };
    }

    /** Whether the form brings back what it was given. Then the field is not written: nothing gets rounded, and {@code null} stays {@code null}. */
    static boolean gleich(Class<?> typ, String gezeigt, String gesendet) {
        return lies(typ, zeilen(gezeigt)).equals(lies(typ, zeilen(gesendet)));
    }

    private static String zeilen(String text) {
        return text.replace("\r\n", "\n"); // a browser sends line breaks as CRLF
    }

    /**
     * @return the value for the field, an empty text for «no value»
     * @throws RuntimeException if the text is no value of this type
     */
    static Object lies(Class<?> typ, String gesendet) {
        if (typ == String.class) {
            return zeilen(gesendet);
        }
        if (typ == Boolean.class || typ == boolean.class) {
            return Boolean.valueOf(gesendet);
        }
        String text = gesendet.trim();
        if (text.isEmpty()) {
            return "";
        }
        if (typ == Long.class || typ == long.class) {
            return Long.valueOf(text);
        }
        if (typ == Integer.class || typ == int.class) {
            return Integer.valueOf(text);
        }
        if (typ == Double.class || typ == double.class) {
            return Double.valueOf(text);
        }
        if (typ == Float.class || typ == float.class) {
            return Float.valueOf(text);
        }
        if (typ == BigDecimal.class) {
            if (!KOMMAZAHL.matcher(text).matches()) {
                throw new NumberFormatException("not a plain number");
            }
            return new BigDecimal(text);
        }
        if (typ == LocalDate.class) {
            return LocalDate.parse(text);
        }
        if (typ == java.sql.Date.class) {
            return java.sql.Date.valueOf(LocalDate.parse(text));
        }
        if (typ == LocalTime.class) {
            return LocalTime.parse(text);
        }
        LocalDateTime zeit = LocalDateTime.parse(text);
        if (typ == Timestamp.class) {
            return Timestamp.valueOf(zeit);
        }
        return typ == Date.class ? Date.from(zeit.atZone(ZoneId.systemDefault()).toInstant()) : zeit;
    }
}
