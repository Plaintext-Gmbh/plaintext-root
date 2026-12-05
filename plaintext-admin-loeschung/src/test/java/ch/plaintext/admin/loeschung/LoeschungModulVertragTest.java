/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.boot.menu.MenuAnnotation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Lader-Regeln, Root-Menü, Seite mit Formular fm + _csrf (Karte 2571). */
class LoeschungModulVertragTest {

    private static final Path RESSOURCEN = Path.of("src/main/resources");

    @Test
    void menueNurRoot() {
        MenuAnnotation m = LoeschungMenu.class.getAnnotation(MenuAnnotation.class);
        assertThat(m.roles()).containsExactly("ROOT");
        assertThat(m.link()).isEqualTo("loeschung.html");
        assertThat(RESSOURCEN.resolve("META-INF/resources/loeschung.xhtml")).exists();
    }

    @Test
    void seiteHatFormularFmMitCsrf() throws IOException {
        assertThat(Files.readString(RESSOURCEN.resolve("META-INF/resources/loeschung.xhtml")))
                .contains("<h:form id=\"fm\">", "<input type=\"hidden\" name=\"_csrf\" value=\"#{_csrf.token}\"/>");
    }

    /** Karte 2588: jede Bean-Klasse tritt zurück, solange das alte Modul geladen ist (sonst Namenskonflikt beim Start). */
    @Test
    void jedeBeanTrittVorDemAltenModulZurueck() {
        for (Class<?> k : List.of(AnmeldungMerker.class, DrawioDateien.class, LoeschungBackingBean.class,
                LoeschungController.class, LoeschungCron.class, LoeschungDienst.class, LoeschungKonfiguration.class,
                LoeschungMenu.class, LoeschungModuleDescriptor.class, LoeschungSpeicher.class, MandantLoescher.class)) {
            assertThat(k.isAnnotationPresent(OhneAltesModul.class)).as(k.getSimpleName()).isTrue();
        }
        assertThat(OhneAltesModul.ALTES_MODUL).isEqualTo("ch.plaintext.loeschung.LoeschungDienst");
    }

    @Test
    void eigeneTabelleHatKeineSpalteMandat() throws IOException {
        try (Stream<Path> s = Files.list(RESSOURCEN.resolve("db/migration"))) {
            for (Path f : s.toList()) {
                assertThat(Files.readString(f)).as(f.toString()).doesNotContainPattern("(?m)^\\s+mandat\\s");
            }
        }
    }
}
