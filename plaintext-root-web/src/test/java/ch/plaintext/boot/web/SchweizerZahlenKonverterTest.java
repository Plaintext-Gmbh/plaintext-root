/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.component.UIOutput;
import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.FacesContext;
import jakarta.faces.convert.ConverterException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karten 3205 und 3208: numbers in Swiss notation, displayed and typed. */
class SchweizerZahlenKonverterTest {

    private static final BigDecimal BETRAG = new BigDecimal("1250");

    private final FacesContext context = mock(FacesContext.class);
    private final UIViewRoot seite = mock(UIViewRoot.class);
    private final UIComponent anzeige = mock(UIOutput.class);
    private final SchweizerZahlenKonverter konverter = new SchweizerZahlenKonverter();

    /** setCurrentInstance is protected. */
    private abstract static class Kontext extends FacesContext {
        static void setze(FacesContext c) {
            setCurrentInstance(c);
        }
    }

    private static UIComponent eingabe() {
        return mock(UIInput.class);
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

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            // old notation, also from a page that was open during the rollout
            "1250|1250", "1.250,00|1250", "1250,50|1250.5", "-1.250,00|-1250", "1.250.000|1250000", "7,7|7.7",
            // new notation; the standard read these as 1, 1, 125050, 81, 5
            "1'250.00|1250", "1’250|1250", "1250.50|1250.5", "8.1|8.1", "0.05|0.05", "0.125|0.125", "136.99|136.99",
            "1 250.00|1250", "1,250.00|1250", "1'250.125|1250.125", ".5|0.5"})
    void eingabefeldLiestAlteUndNeueSchreibweise(String eingabe, BigDecimal erwartet) {
        Number n = (Number) konverter.getAsObject(context, eingabe(), eingabe);
        assertThat(new BigDecimal(n.toString())).isEqualByComparingTo(erwartet);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.250", "1,250", "-1.250"})
    void zweideutigeEingabeWirdAbgelehnt(String eingabe) {
        UIComponent feld = eingabe();
        assertThatThrownBy(() -> konverter.getAsObject(context, feld, eingabe)).isInstanceOf(ConverterException.class)
                .extracting(e -> ((ConverterException) e).getFacesMessage().getSummary()).asString()
                .contains("1250 oder").contains("1.25 eingeben");
    }

    /** Both suggested values must be readable and mean the two possible numbers. */
    @ParameterizedTest
    @ValueSource(strings = {"1.125", "1,125", "-1.125", "12.005", "999.999", "1.250", "1.200", "1.000", "100.000", "10.010"})
    void vorschlaegeDerMeldungWerdenAngenommen(String eingabe) {
        UIComponent feld = eingabe();
        String meldung = catchThrowableOfType(ConverterException.class,
                () -> konverter.getAsObject(context, feld, eingabe)).getFacesMessage().getSummary();
        var vorschlag = Pattern.compile("Bitte (\\S+) oder (\\S+) eingeben").matcher(meldung);
        assertThat(vorschlag.find()).isTrue();
        BigDecimal dezimal = new BigDecimal(eingabe.replace(',', '.'));
        assertThat(gelesen(vorschlag.group(1))).isEqualByComparingTo(dezimal.movePointRight(3));
        assertThat(gelesen(vorschlag.group(2))).isEqualByComparingTo(dezimal);
    }

    private BigDecimal gelesen(String text) {
        return new BigDecimal(konverter.getAsObject(context, eingabe(), text).toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"12abc", "1,2,3", "1.25.000", "-", ".", "1.250,00,5", "CHF 5"})
    void unlesbaresWirdAbgelehnt(String eingabe) {
        UIComponent feld = eingabe();
        assertThatThrownBy(() -> konverter.getAsObject(context, feld, eingabe)).isInstanceOf(ConverterException.class);
    }

    @Test
    void leeresFeldBleibtLeer() {
        assertThat(konverter.getAsObject(context, eingabe(), "")).isNull();
        assertThat(konverter.getAsObject(context, eingabe(), null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.05", "1.25", "8.1", "999.99", "1000", "1250.5", "-1250", "1234567.89"})
    void angezeigterWertWirdGleichWiederGelesen(String wert) {
        String text = konverter.getAsString(context, eingabe(), new BigDecimal(wert));
        Number n = (Number) konverter.getAsObject(context, eingabe(), text);
        assertThat(new BigDecimal(n.toString())).isEqualByComparingTo(wert);
    }

    @Test
    void eingabefeldZeigtDieNeueSchreibweise() {
        assertThat(konverter.getAsString(context, eingabe(), BETRAG)).isEqualTo("1'250.00");
    }

    @Test
    void eingabeMitEigenerSpracheBleibt() {
        konverter.setLocale(Locale.GERMANY);
        assertThat(((Number) konverter.getAsObject(context, eingabe(), "1.250")).intValue()).isEqualTo(1250);
    }

    @Test
    void eigeneSpracheDerStelleGilt() {
        konverter.setLocale(Locale.US);
        assertThat(konverter.getAsString(context, anzeige, BETRAG)).isEqualTo("1,250.00");
        assertThat(konverter.getLocale()).isEqualTo(Locale.US);
    }

    @ParameterizedTest
    @ValueSource(strings = {"de-CH", "de-DE"})
    void deutscheSeiteMitLand(String sprache) {
        when(seite.getLocale()).thenReturn(Locale.forLanguageTag(sprache));
        assertThat(konverter.getAsString(context, eingabe(), BETRAG)).isEqualTo("1'250.00");
        assertThat(gelesen("8.1")).isEqualByComparingTo("8.1");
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
