/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIOutput;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3205: amounts in Swiss notation, but only where they are displayed. */
class SchweizerZahlenKonverterTest {

    private static final BigDecimal BETRAG = new BigDecimal("1250");

    private final FacesContext context = mock(FacesContext.class);
    private final UIViewRoot seite = mock(UIViewRoot.class);
    private final UIComponent anzeige = mock(UIOutput.class);
    private final UIComponent eingabe = mock(UIInput.class);
    private final SchweizerZahlenKonverter konverter = new SchweizerZahlenKonverter();

    /** setCurrentInstance is protected. */
    private abstract static class Kontext extends FacesContext {
        static void setze(FacesContext c) {
            setCurrentInstance(c);
        }
    }

    @BeforeEach
    void deutscheSeite() {
        when(context.getViewRoot()).thenReturn(seite);
        when(context.getAttributes()).thenReturn(new HashMap<>());
        when(seite.getLocale()).thenReturn(Locale.GERMAN);
        Kontext.setze(context);
        konverter.setPattern("#,##0.00");
    }

    @AfterEach
    void aufraeumen() {
        Kontext.setze(null);
    }

    @Test
    void anzeigeAufDeutscherSeiteIstSchweizerisch() {
        assertThat(konverter.getAsString(context, anzeige, BETRAG)).isEqualTo("1'250.00");
        assertThat(konverter.getAsString(context, anzeige, BETRAG.negate())).isEqualTo("-1'250.00");
    }

    @Test
    void leererWertBleibtLeer() {
        assertThat(konverter.getAsString(context, anzeige, null)).isEmpty();
    }

    @Test
    void eingabefeldBleibtBeimAltenFormat_auchNachEinerAnzeige() {
        konverter.getAsString(context, anzeige, BETRAG);
        assertThat(konverter.getAsString(context, eingabe, BETRAG)).isEqualTo("1.250,00");
        assertThat(((Number) konverter.getAsObject(context, eingabe, "1.250,00")).doubleValue()).isEqualTo(1250.0);
    }

    @Test
    void eigeneSpracheDerStelleGilt() {
        konverter.setLocale(Locale.US);
        assertThat(konverter.getAsString(context, anzeige, BETRAG)).isEqualTo("1,250.00");
        assertThat(konverter.getLocale()).isEqualTo(Locale.US);
    }

    @Test
    void seiteInAndererSpracheBleibt() {
        when(seite.getLocale()).thenReturn(Locale.ENGLISH);
        assertThat(konverter.getAsString(context, anzeige, BETRAG)).isEqualTo("1,250.00");
    }

    @Test
    void waehrungStehtVorneOhneDoppeltenAbstand() {
        konverter.setPattern(null);
        konverter.setType("currency");
        konverter.setCurrencySymbol("CHF ");
        assertThat(konverter.getAsString(context, anzeige, BETRAG)).isEqualTo("CHF\u00a01'250.00");
        konverter.setCurrencySymbol("");
        assertThat(konverter.getAsString(context, anzeige, BETRAG)).isEqualTo("1'250.00");
    }

    @Test
    void zustandDerAnsichtWaechstNicht() {
        konverter.markInitialState();
        konverter.getAsString(context, anzeige, BETRAG);
        assertThat(konverter.initialStateMarked()).isTrue();
        assertThat(konverter.saveState(context)).isNull();
    }

    @Test
    void facesConfigErsetztDenStandard() throws Exception {
        try (var in = getClass().getResourceAsStream("/META-INF/faces-config.xml")) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s", "")).contains(
                    "<converter-id>jakarta.faces.Number</converter-id><converter-class>"
                            + SchweizerZahlenKonverter.class.getName() + "</converter-class>");
        }
    }
}
