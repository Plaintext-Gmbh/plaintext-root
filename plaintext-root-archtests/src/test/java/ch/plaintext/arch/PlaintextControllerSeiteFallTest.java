/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.boot.menu.MenuAnnotation;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3159: {@link PlaintextControllerSeiteTest} catches the three ways past the page access guard. */
class PlaintextControllerSeiteFallTest {

    @Controller
    @RequestMapping("/gut.html")
    @MenuAnnotation(title = "Gut", link = "gut.html", moduleId = "probe", menuId = "gut")
    static class Gut {
        @GetMapping
        String seite() {
            return "x";
        }

        @PostMapping(params = "aktion=speichern")
        String speichern() {
            return "x";
        }
    }

    @Controller
    static class GetrenntesMenue {
        @GetMapping("/getrennt.html")
        String seite() {
            return "x";
        }
    }

    @MenuAnnotation(title = "Getrennt", link = "/getrennt.html", moduleId = "probe", menuId = "getrennt")
    static class Menue {
    }

    @Controller
    static class KeineSeite {
        @GetMapping("/daten")
        ResponseEntity<String> daten() {
            return ResponseEntity.ok("x");
        }

        @GetMapping("/text")
        @ResponseBody
        String text() {
            return "x";
        }
    }

    @Controller
    static class AlteWeiterleitung {
        @GetMapping("/swagger")
        String weiter() {
            return "redirect:/swagger-ui/index.html";
        }
    }

    @Controller
    @RequestMapping("/probe")
    @MenuAnnotation(title = "Falsch", link = "probe.html", moduleId = "probe", menuId = "probe")
    static class OhneHtml {
        @GetMapping({"/a.html", "/b"})
        String seite() {
            return "x";
        }
    }

    @Controller
    @MenuAnnotation(title = "Ohne", link = "ohne.html", menuId = "ohne")
    static class OhneModuleId {
        @GetMapping("/ohne.html")
        String seite() {
            return "x";
        }
    }

    private static void pruefe(Class<?>... klassen) {
        PlaintextControllerSeiteTest.controllerSeitenSindGeschuetzt.check(new ClassFileImporter().importClasses(klassen));
    }

    @Test
    void geschuetzteSeitenUndDatenAdressenSindFrei() {
        assertDoesNotThrow(() -> pruefe(Gut.class, GetrenntesMenue.class, Menue.class, KeineSeite.class, AlteWeiterleitung.class));
    }

    @Test
    void andereEndungFehlendeModuleIdUndFehlenderMenueeintragSindVerstoesse() {
        assertTrue(assertThrows(AssertionError.class, () -> pruefe(OhneHtml.class)).getMessage().contains("«/probe/b»"));
        assertTrue(assertThrows(AssertionError.class, () -> pruefe(OhneModuleId.class)).getMessage().contains("ohne.html"));
        assertTrue(assertThrows(AssertionError.class, () -> pruefe(GetrenntesMenue.class)).getMessage().contains("getrennt.html"));
    }
}
