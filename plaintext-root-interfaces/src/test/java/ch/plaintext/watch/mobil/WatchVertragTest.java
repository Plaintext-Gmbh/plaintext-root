/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.watch.mobil;

import ch.plaintext.watch.page.WatchPage;
import ch.plaintext.watch.page.WatchWidget;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 2628: Der Watch-Vertrag liegt seit dem Auslagern von plaintext-root-watch in -interfaces, mit gleichem FQN.
 * Fachmodule (alkohol, kalenderhost, kalorien, zeiterfassung, challenge) sind dagegen gebaut; dieser Test haelt
 * das Verhalten der Typen fest, die sie aufrufen (Builder, Pruefungen, Standardmethoden).
 */
class WatchVertragTest {

    @Test
    void builderSammeltAlleBausteineInReihenfolgeUndUnveraenderlich() {
        MobilSeite.Knopf knopf = new MobilSeite.Knopf("start", "1", "Start");
        List<MobilSeite.Knopf> knoepfe = new ArrayList<>(List.of(knopf));
        MobilSeite seite = MobilSeite.neu()
                .wert("Heute", "3", "Gläser")
                .knoepfe("Wahl", knoepfe)
                .liste("Liste", "leer", List.of(new MobilSeite.Eintrag("k", "Text", "r", "loeschen")))
                .hinweis("Achtung")
                .kacheln(List.of(new MobilSeite.Kachel("A", "1")), "keine")
                .aktion(new MobilSeite.Aktion(knopf, "oben", "gross", null, null, null))
                .schalter("Schalter", List.of(new MobilSeite.SchalterZeile("T", "a", "w", true)), "h")
                .baustein(new MobilSeite.Hinweis("zuletzt"))
                .bauen();
        knoepfe.clear();

        assertEquals(8, seite.bausteine().size());
        assertInstanceOf(MobilSeite.Wert.class, seite.bausteine().get(0));
        assertEquals(1, ((MobilSeite.Knoepfe) seite.bausteine().get(1)).knoepfe().size(), "Kopie, nicht die Liste des Aufrufers");
        MobilSeite.Aktion aktion = (MobilSeite.Aktion) seite.bausteine().get(5);
        assertEquals(MobilSeite.Farbe.NEUTRAL, aktion.farbe());
        assertTrue(aktion.neben().isEmpty());
        assertFalse(knopf.gewaehlt());
        assertThrows(UnsupportedOperationException.class, () -> seite.bausteine().add(new MobilSeite.Hinweis("x")));
    }

    @Test
    void pruefungenWeisenUngueltigeEingabenAb() {
        assertThrows(IllegalArgumentException.class, () -> new MobilSeite.Aktion(null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new MobilSeite.Feld("Gross", MobilSeite.FeldArt.TEXT, "", ""));
        assertThrows(IllegalArgumentException.class, () -> new MobilSeite.Feld("ok", null, "", ""));
        MobilSeite.Feld feld = new MobilSeite.Feld("zeit", MobilSeite.FeldArt.ZEIT, "08:00", "Zeit");
        assertEquals("time", feld.art().typ());
        assertEquals("date", MobilSeite.FeldArt.DATUM.typ());
        MobilSeite.Eintrag eintrag = new MobilSeite.Eintrag("k", "t", null, null, "v", "u",
                new MobilSeite.Aenderung("aendern", List.of(feld)));
        assertEquals(1, eintrag.aenderung().felder().size());
    }

    @Test
    void dauerZeigtStundenUndMinutenUndKapptNegatives() {
        assertEquals("1:01", MobilSeite.dauer(3660));
        assertEquals("0:00", MobilSeite.dauer(-5));
    }

    @Test
    void standardmethodenVonSeiteUndWidget() {
        MobilWatchPage seite = new MobilWatchPage() {
            @Override
            public String id() {
                return "probe";
            }

            @Override
            public String title() {
                return "Probe";
            }

            @Override
            public MobilSeite beschreibe() {
                return MobilSeite.neu().bauen();
            }

            @Override
            public MobilAntwort handle(String aktion, String wert) {
                return "gut".equals(aktion) ? MobilAntwort.ok("ja") : MobilAntwort.fehler("nein");
            }
        };
        assertEquals(MobilWatchPage.PFAD + "probe", seite.view());
        assertEquals("/watch/probe.xhtml", seite.frueheresView());
        assertTrue(seite.handle("gut", null, Map.of("x", "1")).ok());
        assertFalse(seite.handle("schlecht", null).ok());
        WatchPage alsSeite = seite;
        assertTrue(alsSeite.available());
        alsSeite.order();
        alsSeite.imUmlauf();

        WatchWidget widget = new WatchWidget() {
            @Override
            public String id() {
                return "w";
            }

            @Override
            public String label() {
                return "W";
            }

            @Override
            public String value() {
                return "1";
            }
        };
        widget.order();
        assertTrue(widget.available());
    }
}
