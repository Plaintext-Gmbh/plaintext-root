/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import ch.plaintext.boot.plugins.jsf.oberflaeche.TourKonfiguration.Schritt;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 2924: Touren per Konfiguration. */
class TourKonfigurationTest {

    @Test
    void liestSortiertFuegtDateienJeSeiteZusammenUndUeberspringtUnvollstaendiges() {
        Map<String, List<Schritt>> jeSeite = TourKonfiguration.lade("classpath*:tour-test/*.properties");

        assertEquals(1, jeSeite.size(), "kaputt.properties ohne seite= faellt weg");
        assertEquals(List.of(
                new Schritt(2, "", "Zwei mittig"),
                new Schritt(5, "[id=\"fm:liste\"]", "Fünf aus zweiter Datei"),
                new Schritt(10, "#zehn", "Zehn – mit Umlaut ä")), jeSeite.get("/a.xhtml"),
                "nach Nummer sortiert, UTF-8, Schritt 3 ohne Text faellt weg");
    }

    @Test
    void ohneKonfigurationKeineSchritte() {
        assertTrue(new TourKonfiguration().schritte("/gibt-es-nicht.xhtml").isEmpty());
    }
}
