/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.userprofile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 1548: drei Farbvarianten, die gestrichenen sieben fallen auf die naechstliegende zurueck.
 */
class ThemeColorProviderVarianteTest {

    private final ThemeColorProvider provider = new ThemeColorProvider();

    @Test
    void dreiVariantenInDerReihenfolgeDesFarbwaehlers() {
        assertEquals(List.of("green", "blue", "orange"), ThemeColorProvider.VARIANTEN);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "turquoise, blue", "purple, blue",
            "avocado, green", "lime, green",
            "red, orange", "crimson, orange", "yellow, orange",
            "green, green", "blue, blue", "orange, orange", "custom, custom"})
    void gestricheneFallenAufDieNaechstliegende(String alt, String neu) {
        assertEquals(neu, ThemeColorProvider.variante(alt));
        if (!"custom".equals(neu)) {
            // Dieselbe Palette, nicht nur derselbe Name: eine alte Sitzung bekommt die Ersatzfarbe.
            assertSame(provider.getPalette(neu), provider.getPalette(alt));
        }
    }

    /** Karte 3060: the translucent tones belong to the main colour, light and dark. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "blue, '33,150,243', '105,183,255'", "green, '46,125,50', '129,199,132'", "orange, '255,152,0', '255,183,77'",
            "#0a7BFF, '10,123,255', '71,156,255'"})
    void durchscheinendeToeneFolgenDerHauptfarbe(String farbe, String hell, String dunkel) {
        ThemeColorProvider.ColorPalette p = farbe.startsWith("#")
                ? provider.generatePaletteFromHex(farbe) : provider.getPalette(farbe);
        assertEquals(List.of("rgba(" + hell + ",.16)", "rgba(" + hell + ",.04)", "rgba(" + hell + ",.5)"),
                List.of(p.getPrimaryBg16(), p.getPrimaryBg04(), p.getFocusRing()));
        assertEquals(List.of("rgba(" + dunkel + ",.16)", "rgba(" + dunkel + ",.04)", "rgba(" + dunkel + ",.5)"),
                List.of(p.getPrimaryBg16Dark(), p.getPrimaryBg04Dark(), p.getFocusRingDark()));
    }

    @Test
    void jedeGestricheneHatEinZielUnterDenDreien() {
        ThemeColorProvider.RUECKFALL.forEach((alt, neu) ->
                assertTrue(ThemeColorProvider.VARIANTEN.contains(neu), alt + " faellt auf " + neu + " — keine der drei"));
        assertEquals(7, ThemeColorProvider.RUECKFALL.size(), "zehn vorher, drei bleiben");
    }

    @Test
    void unbekanntUndNullBleibenWieSie() {
        assertNull(ThemeColorProvider.variante(null));
        assertEquals("gibtsnicht", ThemeColorProvider.variante("gibtsnicht"));
        assertSame(provider.getPalette("blue"), provider.getPalette("gibtsnicht"),
                "Unbekanntes faellt wie bisher auf Blau zurueck");
    }

    @ParameterizedTest
    @CsvSource({
            "green, light, , #2E7D32, #ffffff", "green, dark, , #81C784, #000000",
            "blue, light, , #2196F3, #000000", "orange, light, , #FF9800, #000000",
            // Eine eingestellte eigene Farbe bleibt, nur die Schrift richtet sich nach ihr.
            "custom, light, #4CAF50, #4CAF50, #000000", "custom, light, #FFEB3B, #FFEB3B, #000000",
            "custom, light, #1A237E, #1A237E, #ffffff"})
    void schriftPasstZurFarbe(String name, String modus, String eigene, String farbe, String schrift) {
        ThemeColorProvider p = new ThemeColorProvider();
        assertEquals(farbe, p.getPrimaryColor(name, modus, eigene));
        assertEquals(schrift, p.getPrimaryColorText(name, modus, eigene));
    }
}
