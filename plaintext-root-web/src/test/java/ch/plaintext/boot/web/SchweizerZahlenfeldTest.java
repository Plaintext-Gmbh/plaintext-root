/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.primefaces.component.inputnumber.InputNumber;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3208: separators of p:inputNumber. */
class SchweizerZahlenfeldTest {

    private final UIViewRoot seite = mock(UIViewRoot.class);
    private final SchweizerZahlenfeld feld = new SchweizerZahlenfeld();

    /** setCurrentInstance is protected. */
    private abstract static class Kontext extends FacesContext {
        static void setze(FacesContext c) {
            setCurrentInstance(c);
        }
    }

    @BeforeEach
    void deutscheSeite() {
        FacesContext context = mock(FacesContext.class);
        when(context.getViewRoot()).thenReturn(seite);
        when(context.getAttributes()).thenReturn(new HashMap<>());
        when(seite.getLocale()).thenReturn(Locale.GERMAN);
        Kontext.setze(context);
    }

    @AfterEach
    void aufraeumen() {
        Kontext.setze(null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "de-CH", "de-DE"})
    void betragIstSchweizerisch(String sprache) {
        when(seite.getLocale()).thenReturn(Locale.forLanguageTag(sprache));
        feld.setDecimalPlaces("2");
        assertThat(feld.getThousandSeparator()).isEqualTo("'");
        assertThat(feld.getDecimalSeparator()).isEqualTo(".");
        assertThat(feld.getDecimalSeparatorAlternative()).isEqualTo(",");
    }

    /** Year, port, percent, quantity: 2026 must not become 2'026. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "1", "3"})
    void mengeProzentUndJahrOhneTausendertrenner(String stellen) {
        feld.setDecimalPlaces(stellen);
        assertThat(feld.getThousandSeparator()).isEmpty();
        assertThat(feld.getDecimalSeparator()).isEqualTo(".");
        assertThat(feld.getDecimalPlaces()).isEqualTo(stellen);
    }

    @Test
    void eigeneTrennzeichenDesFeldesGelten() {
        feld.setDecimalPlaces("2");
        feld.setThousandSeparator("");
        feld.setDecimalSeparator(",");
        assertThat(feld.getThousandSeparator()).isEmpty();
        assertThat(feld.getDecimalSeparator()).isEqualTo(",");
        assertThat(feld.getDecimalSeparatorAlternative()).isNull();
    }

    @Test
    void seiteInAndererSpracheBleibtWiePrimeFaces() {
        when(seite.getLocale()).thenReturn(Locale.ENGLISH);
        feld.setDecimalPlaces("2");
        assertThat(feld.getThousandSeparator()).isEqualTo(",");
        assertThat(feld.getDecimalSeparator()).isEqualTo(".");
        assertThat(feld.getDecimalSeparatorAlternative()).isNull();
    }

    @Test
    void facesConfigErsetztDieKomponente() throws Exception {
        try (var in = getClass().getResourceAsStream("/META-INF/faces-config.xml")) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s", "")).contains(
                    "<component-type>" + InputNumber.COMPONENT_TYPE + "</component-type><component-class>"
                            + SchweizerZahlenfeld.class.getName() + "</component-class>");
        }
    }
}
