/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot;

import ch.plaintext.primeunit.PlaintextPrimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import primeunit.PrimeUnit;
import primeunit.Report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * All pages of this repository against the shared rules (Karte 3151). It lives in the webapp because only here every
 * library of the pages is on the class path. What existed before is frozen in {@code primeunit-frozen.txt}.
 */
class PlaintextPrimeUnitTest {

    @Test
    void pagesFollowTheRules() {
        assertDoesNotThrow(PlaintextPrimeUnit::pruefe);
    }

    /** The example everybody copies from docs/ui/UI_GRUNDLAGE.md; only its texts are not in our translations. */
    @Test
    void theExampleInTheGuideFollowsTheRules(@TempDir Path project) throws IOException {
        String guide = Files.readString(Path.of("../docs/ui/UI_GRUNDLAGE.md"));
        String example = guide.substring(guide.indexOf("```xml") + 6, guide.indexOf("```", guide.indexOf("```xml") + 6));
        Path page = project.resolve("src/main/resources/META-INF/resources/example.xhtml");
        Files.createDirectories(page.getParent());
        Files.writeString(page, "<ui:composition xmlns:ui=\"jakarta.faces.facelets\" xmlns:h=\"jakarta.faces.html\""
                + " xmlns:p=\"http://primefaces.org/ui\" xmlns:pt=\"http://plaintext.ch/ui\"" + " xmlns:a=\"jakarta.faces.passthrough\" xmlns=\"http://www.w3.org/1999/xhtml\">"
                + example + "</ui:composition>");
        Report report = PrimeUnit.with(PlaintextPrimeUnit.regeln()).project(project).check();
        assertEquals(List.of(), Stream.concat(report.errors().stream(), report.hints().stream())
                .filter(v -> !v.rule().id().startsWith("uebersetzung-")).map(Object::toString).toList());
    }
}
