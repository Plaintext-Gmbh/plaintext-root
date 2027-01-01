/*
 * Copyright (C) plaintext.ch, 2027.
 */
package ch.plaintext.boot.security;

import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuRegistryImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3450: shows that {@link PageGuardZuordnungTest} still turns red, now that it counts pages with a controller too. */
class PageGuardZuordnungFallTest {

    private static final Map<String, String> EINE = Map.of("a", "x");

    @Controller
    @RequestMapping("/fall-liste.html")
    static class FallSeite {
        @GetMapping
        String zeige() {
            return "fall";
        }

        @PostMapping(params = "aktion=speichern")
        String speichern() {
            return "fall";
        }
    }

    @Controller
    static class FallDetail {
        @GetMapping({"/fall-detail.html", "/fall-daten"})
        String zeige() {
            return "fall";
        }
    }

    abstract static class FallBasis {
        @GetMapping
        String zeige() {
            return "fall";
        }

        @GetMapping("/fall-geerbt.html")
        String geerbt() {
            return "fall";
        }
    }

    /** Path at the class, every method inherited. */
    @Controller
    @RequestMapping("/fall-nur-klasse.html")
    static class FallNurKlasse extends FallBasis {
    }

    /** No path at the class, the inherited method brings its own. */
    @Controller
    static class FallErbt extends FallBasis {
    }

    @TempDir
    Path ordner;

    @Test
    void emptyClasspathIsRed() throws Exception {
        try (URLClassLoader leer = new URLClassLoader(new URL[]{ordner.toUri().toURL()}, null)) {
            Map<String, String> views = PageGuardZuordnungTest.ausgelieferteViews(leer);
            Map<String, String> controller = PageGuardZuordnungTest.controllerSeiten(leer);
            assertEquals(0, views.size() + controller.size());
            assertThrows(AssertionError.class, () -> PageGuardZuordnungTest.pruefeUmfang(views, controller, 1));
        }
    }

    @Test
    void oneSourceAloneOrTooFewPagesAreRed() {
        assertThrows(AssertionError.class, () -> PageGuardZuordnungTest.pruefeUmfang(Map.of(), EINE, 1));
        assertThrows(AssertionError.class, () -> PageGuardZuordnungTest.pruefeUmfang(EINE, Map.of(), 1));
        assertThrows(AssertionError.class, () -> PageGuardZuordnungTest.pruefeUmfang(EINE, Map.of("b", "y"), 3));
        assertThrows(AssertionError.class, () -> PageGuardZuordnungTest.pruefeUmfang(EINE, EINE, 2), "the same page counts once");
        assertDoesNotThrow(() -> PageGuardZuordnungTest.pruefeUmfang(EINE, Map.of("b", "y"), 2));
    }

    @Test
    void controllerPageWithoutRuleIsReported() throws Exception {
        for (Class<?> k : List.of(FallSeite.class, FallDetail.class, FallBasis.class, FallNurKlasse.class, FallErbt.class)) {
            String datei = k.getName().replace('.', '/') + ".class";
            Path ziel = ordner.resolve(datei);
            Files.createDirectories(ziel.getParent());
            try (InputStream in = k.getClassLoader().getResourceAsStream(datei)) {
                Files.copy(in, ziel);
            }
        }
        try (URLClassLoader lader = new URLClassLoader(new URL[]{ordner.toUri().toURL()}, getClass().getClassLoader()) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                return findResources(name); // the originals under test-classes would hide the copies
            }
        }) {
            Map<String, String> seiten = PageGuardZuordnungTest.controllerSeiten(lader);
            assertTrue(seiten.keySet().containsAll(List.of("fall-liste", "fall-detail", "fall-nur-klasse", "fall-geerbt")), seiten.toString());
            assertFalse(seiten.containsKey("fall-daten"), "no address on .html, no page");

            List<String> ohneRegel = PageGuardZuordnungTest.ohneRegel(guard("fall-liste.html"), seiten, Set.of());
            for (String seite : List.of("fall-detail ", "fall-nur-klasse ", "fall-geerbt ")) {
                assertTrue(ohneRegel.stream().anyMatch(z -> z.startsWith(seite)), seite + ohneRegel);
            }
            assertTrue(ohneRegel.stream().noneMatch(z -> z.startsWith("fall-liste ")), ohneRegel.toString());
        }
    }

    @Test
    void pagesWithAMenuEntryAtRuntimeAreListedOneByOne() {
        ClassLoader lader = getClass().getClassLoader();
        String klasse = getClass().getName();
        Set<String> gelistet = PageGuardZuordnungTest.laufzeitSeiten(vertrag("laufzeit.fallNeu", klasse + " | registers at start"), lader);
        assertEquals(Set.of("fallneu"), gelistet);
        assertEquals(Set.of(), PageGuardZuordnungTest.laufzeitSeiten(new Properties(), lader), "no file, no change");

        Map<String, String> seiten = Map.of("fallneu", "x", "fallanders", "y", "fallmenue", "z");
        PageAccessGuardService guard = guard("fallmenue.html");
        assertEquals(List.of("fallanders   (y)"), PageGuardZuordnungTest.ohneRegel(guard, seiten, gelistet), "only the listed page is excused");

        assertEquals(List.of(), PageGuardZuordnungTest.ueberfluessig(guard, seiten, gelistet));
        assertEquals(1, PageGuardZuordnungTest.ueberfluessig(guard, seiten, Set.of("fallmenue")).size(), "has a rule by now");
        assertEquals(1, PageGuardZuordnungTest.ueberfluessig(guard, seiten, Set.of("fallweg")).size(), "no longer delivered");
    }

    @Test
    void patternsAndIncompleteEntriesAreRed() {
        ClassLoader lader = getClass().getClassLoader();
        String gut = getClass().getName() + " | reason";
        for (Properties p : List.of(vertrag("laufzeit.fall*", gut), vertrag("laufzeit.", gut), vertrag("laufzeit.fall", getClass().getName()),
                vertrag("laufzeit.fall", getClass().getName() + " | "), vertrag("laufzeit.fall", "ch.plaintext.GibtEsNicht | reason"))) {
            assertThrows(AssertionError.class, () -> PageGuardZuordnungTest.laufzeitSeiten(p, lader), p.toString());
        }
    }

    private static Properties vertrag(String schluessel, String wert) {
        Properties p = new Properties();
        p.setProperty(schluessel, wert);
        return p;
    }

    private static PageAccessGuardService guard(String link) {
        MenuItemImpl menue = new MenuItemImpl();
        menue.setTitle("Fall");
        menue.setCommand(link);
        GenericApplicationContext kontext = new GenericApplicationContext();
        kontext.refresh();
        kontext.getBeanFactory().registerSingleton("menuepunkt", menue);
        return new PageAccessGuardService(new MenuRegistryImpl(kontext), new PageGuardProperties());
    }
}
