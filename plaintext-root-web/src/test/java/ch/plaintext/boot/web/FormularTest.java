/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import lombok.Data;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.concurrent.atomic.AtomicLong;

class FormularTest {

    @Data
    static class Daten {
        private Long id;
        private String name = "alt";
        private LocalDate beginn;
    }

    private final Daten daten = new Daten();

    private BindingResult binde(Map<String, String> anfrage) {
        WebDataBinder binder = new WebDataBinder(daten, "daten");
        binder.setConversionService(new DefaultFormattingConversionService());
        Formular.binde(binder, "name", "beginn");
        binder.bind(new MutablePropertyValues(anfrage));
        return binder.getBindingResult();
    }

    @Test
    void nurGenannteFelderUndDatumSchweizerisch() {
        BindingResult r = binde(Map.of("id", "7", "name", "  ", "beginn", "3.2.2026"));

        assertNull(daten.getId());
        assertNull(daten.getName());
        assertEquals(LocalDate.of(2026, 2, 3), daten.getBeginn());
        assertEquals("03.02.2026", r.getFieldValue("beginn"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"31.02.2026", "2026-02-03", "02/03/2026", "morgen"})
    void ungueltigesDatumBleibtStehenUndMeldetTypeMismatch(String eingabe) {
        BindingResult r = binde(Map.of("beginn", eingabe));

        assertEquals("typeMismatch", r.getFieldError("beginn").getCode());
        assertEquals(eingabe, r.getFieldValue("beginn"));
    }

    @Test
    void leeresDatumIstErlaubtLeereFeldlisteNicht() {
        assertTrue(!binde(Map.of("beginn", "")).hasErrors());
        WebDataBinder binder = new WebDataBinder(daten);
        assertThrows(IllegalArgumentException.class, () -> Formular.binde(binder));
    }
}
