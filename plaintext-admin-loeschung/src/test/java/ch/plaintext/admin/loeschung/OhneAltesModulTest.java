/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.PlaintextSecurity;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Karte 2588: die Hülle bringt den Lebenszyklus nur, solange das alte Modul nicht geladen ist. Im Test liegt eine
 * Platzhalterklasse {@code ch.plaintext.loeschung.LoeschungDienst} am Klassenpfad; der FilteredClassLoader blendet sie
 * für den Fall «ohne Modul» aus.
 */
class OhneAltesModulTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LoeschungKonfiguration.class))
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(PlaintextSecurity.class, () -> mock(PlaintextSecurity.class));

    @Test
    void ohneAltesModulLaeuftDerLebenszyklusInDerHuelle() {
        runner.withClassLoader(new FilteredClassLoader(OhneAltesModul.ALTES_MODUL)).run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c).hasSingleBean(LoeschungDienst.class).hasSingleBean(LoeschungController.class)
                    .hasSingleBean(LoeschungProperties.class).hasSingleBean(AnmeldungMerker.class);
        });
    }

    @Test
    void mitAltemModulTrittDieHuelleZurueck() {
        runner.run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c).doesNotHaveBean(LoeschungDienst.class).doesNotHaveBean(LoeschungController.class)
                    .doesNotHaveBean(LoeschungProperties.class);
        });
    }
}
