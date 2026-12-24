/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Karte 3159: labels are found in JSF pages and in Thymeleaf templates, in both spellings. */
class I18nSeedLinterVorlagenTest {

    @Test
    void xhtmlUndHtml(@TempDir Path ordner) throws Exception {
        Files.writeString(ordner.resolve("a.html"), "<p th:text=\"${i18n.text('Eins')}\"></p><p th:text=\"${@i18n.t('Zwei')}\"></p>");
        Files.writeString(ordner.resolve("b.xhtml"), "#{i18n.t('Drei')} #{i18n.tOrKey('kein Text')}");
        Files.writeString(ordner.resolve("c.js"), "i18n.t('nein')");

        assertEquals(List.of("Eins", "Zwei", "Drei"), I18nSeedLinter.scanReferences(ordner).stream()
                .map(I18nSeedLinter.LabelReference::label).toList());
    }
}
