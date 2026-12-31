/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.boot.performance.PerformanceMenu;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for menu annotation classes - AdminSuperMenu, DebugMenu, HomeMenu,
 * RootSuperMenu, PerformanceMenu.
 */
class MenuClassesTest {

    @Test
    void adminSuperMenu_shouldHaveCorrectAnnotation() {
        MenuAnnotation annotation = AdminSuperMenu.class.getAnnotation(MenuAnnotation.class);

        assertNotNull(annotation);
        assertEquals("Admin", annotation.title());
        assertEquals("index.html", annotation.link());
        assertEquals("", annotation.parent());
        assertEquals(2, annotation.order());
        assertEquals("pi pi-cog", annotation.icon());
        assertArrayEquals(new String[]{"ADMIN"}, annotation.roles());
    }

    @Test
    void debugMenu_shouldHaveCorrectAnnotation() {
        MenuAnnotation annotation = DebugMenu.class.getAnnotation(MenuAnnotation.class);

        assertNotNull(annotation);
        assertEquals("Debug", annotation.title());
        assertEquals("debug.html", annotation.link());
        assertEquals("Admin", annotation.parent());
        assertEquals(50, annotation.order());
        assertEquals("pi pi-wrench", annotation.icon());
        // Status report 29.08.2026 (H4): /debug.* stands in ADMIN_PAGES (ADMIN|ROOT).
        assertArrayEquals(new String[]{"ADMIN", "ROOT"}, annotation.roles());
    }

    @Test
    void homeMenu_folgtDemSchalterVonRoot() {
        ch.plaintext.boot.web.HomeSeite seite = org.mockito.Mockito.mock(ch.plaintext.boot.web.HomeSeite.class);
        HomeMenu menu = new HomeMenu(new org.springframework.beans.factory.support.StaticListableBeanFactory(java.util.Map.of("s", seite))
                .getBeanProvider(ch.plaintext.boot.web.HomeSeite.class));
        assertEquals("Home", menu.getTitle());
        assertEquals("home", menu.getEffectiveMenuId(), "Karte 3435: MenuModelBuilder puts this id on top");
        assertEquals("home.html", menu.getCommand());
        assertFalse(menu.isSichtbar());
        org.mockito.Mockito.when(seite.isHomeSichtbar()).thenReturn(true);
        assertTrue(menu.isSichtbar());
    }

    @Test
    void rootSuperMenu_shouldHaveCorrectAnnotation() {
        MenuAnnotation annotation = RootSuperMenu.class.getAnnotation(MenuAnnotation.class);

        assertNotNull(annotation);
        assertEquals("Root", annotation.title());
        assertEquals("index.html", annotation.link());
        assertEquals("", annotation.parent());
        assertEquals(1, annotation.order());
        assertEquals("pi pi-prime", annotation.icon());
        assertArrayEquals(new String[]{"ROOT"}, annotation.roles());
    }

    @Test
    void performanceMenu_shouldHaveCorrectAnnotation() {
        MenuAnnotation annotation = PerformanceMenu.class.getAnnotation(MenuAnnotation.class);

        assertNotNull(annotation);
        assertEquals("Performance", annotation.title());
        assertEquals("performance.html", annotation.link());
        assertEquals("Root", annotation.parent());
        assertEquals(1, annotation.order());
        assertEquals("pi pi-prime", annotation.icon());
        assertArrayEquals(new String[]{"ROOT"}, annotation.roles());
    }

    @Test
    void adminSuperMenu_shouldBeInstantiable() {
        assertDoesNotThrow(AdminSuperMenu::new);
    }

    @Test
    void debugMenu_shouldBeInstantiable() {
        assertDoesNotThrow(DebugMenu::new);
    }

    @Test
    void rootSuperMenu_shouldBeInstantiable() {
        assertDoesNotThrow(RootSuperMenu::new);
    }

    @Test
    void performanceMenu_shouldBeInstantiable() {
        assertDoesNotThrow(PerformanceMenu::new);
    }
}
