/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import java.time.Instant;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Karte 2571: wann ein Kundenmandant angefragt wird. Reine Rechnung ohne Datenbank, damit sie vollständig getestet ist.
 *
 * <ul>
 *   <li><b>Kündigung</b>: Frist nach dem Kündigungsdatum; gilt auch während eines bezahlten Abos.</li>
 *   <li><b>Inaktivität</b>: Frist nach der letzten Anmeldung (oder Erfassung, Verlängerung, Ende des Abos: was später ist).</li>
 *   <li><b>Gratis ohne Bezahlung</b>: Frist nach dem letzten bezahlten Tag, der Erfassung oder Verlängerung.</li>
 * </ul>
 * Solange ein Abo bezahlt ist, gelten Inaktivität und Gratis nicht: ein zahlender Kunde wird nie angefragt.
 */
public final class Fristen {

    public enum Ausloeser { KUENDIGUNG, INAKTIVITAET, GRATIS }

    public record Faellig(Ausloeser ausloeser, Instant am) { }

    /** Was über einen Mandanten bekannt ist; {@code null} = unbekannt. */
    public record Stand(Instant erfasst, Instant letzteAnmeldung, Instant gekuendigt, Instant verlaengert,
                        Instant bezahltBis) { }

    private Fristen() {
    }

    /** Der früheste Auslöser, der greift, mit seinem Datum (auch in der Zukunft); leer = keiner. */
    public static Optional<Faellig> naechster(Stand s, LoeschungProperties p, Instant jetzt) {
        Period f = p.getFrist();
        ZoneId z = ZoneId.of("Europe/Zurich");
        List<Faellig> kandidaten = new ArrayList<>();
        if (p.isKuendigung() && s.gekuendigt() != null) {
            kandidaten.add(new Faellig(Ausloeser.KUENDIGUNG, plus(s.gekuendigt(), f, z)));
        }
        boolean bezahlt = s.bezahltBis() != null && s.bezahltBis().isAfter(jetzt);
        if (!bezahlt) {
            if (p.isInaktivitaet()) {
                kandidaten.add(new Faellig(Ausloeser.INAKTIVITAET,
                        plus(spaetestes(s.erfasst(), s.letzteAnmeldung(), s.verlaengert(), s.bezahltBis()), f, z)));
            }
            if (p.isGratisOhneBezahlung()) {
                kandidaten.add(new Faellig(Ausloeser.GRATIS,
                        plus(spaetestes(s.erfasst(), s.bezahltBis(), s.verlaengert()), f, z)));
            }
        }
        return kandidaten.stream().min(Comparator.comparing(Faellig::am));
    }

    /** Fällig, wenn der früheste Auslöser erreicht ist. */
    public static Optional<Faellig> faellig(Stand s, LoeschungProperties p, Instant jetzt) {
        return naechster(s, p, jetzt).filter(f -> !f.am().isAfter(jetzt));
    }

    private static Instant spaetestes(Instant... werte) {
        Instant r = null;
        for (Instant w : werte) {
            if (w != null && (r == null || w.isAfter(r))) {
                r = w;
            }
        }
        return r == null ? Instant.EPOCH : r;
    }

    private static final String[] ZAHL = {"", "einem", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun",
            "zehn", "elf", "zwölf"};

    /**
     * Karte 2587: Frist in Worten für die Mails, {@code dativ} «seit drei Monaten / einem Monat», sonst «drei Monate /
     * einen Monat». Ganze Monate bis 12 ausgeschrieben, sonst Tage.
     */
    static String dauer(Period f, boolean dativ) {
        int m = (int) f.toTotalMonths();
        if (f.getDays() == 0 && m >= 1 && m <= 12) {
            if (m == 1) {
                return dativ ? "einem Monat" : "einen Monat";
            }
            return ZAHL[m] + (dativ ? " Monaten" : " Monate");
        }
        long t = m * 30L + f.getDays();
        return t + (t == 1 ? " Tag" : dativ ? " Tagen" : " Tage");
    }

    /** «weitere drei Monate» bzw. «einen weiteren Monat». */
    static String weitere(Period f) {
        String d = dauer(f, false);
        return d.equals("einen Monat") ? "einen weiteren Monat" : "weitere " + d;
    }

    private static Instant plus(Instant i, Period f, ZoneId z) {
        return i.atZone(z).plus(f).toInstant();
    }
}
