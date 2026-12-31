/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.primefaces.model.menu.MenuElement;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3443: two modules bring the same parent menu, one of them is strict. The result must not depend on which comes first. */
@DisplayName("Ein Obermenü mehrerer Module")
class ModuleRoleGeteiltesObermenueTest {

    private final ModuleRoleProperties regeln = new ModuleRoleProperties();
    private ModuleRoleService dienst;

    ModuleRoleGeteiltesObermenueTest() {
        regeln.setModuleRoles(Map.of("streng", "streng"));
        regeln.setStrengeModuleRoles(List.of("streng"));
    }

    private static MenuItemImpl punkt(String titel, String eltern, String modul, String... rollen) {
        MenuItemImpl m = new MenuItemImpl();
        m.setTitle(titel);
        m.setParent(eltern);
        m.setCommand((titel + "-" + modul).toLowerCase(java.util.Locale.ROOT) + ".html");
        m.setModuleId(modul);
        m.setRoles(List.of(rollen));
        return m;
    }

    private static List<MenuItemImpl> geteilt() {
        return new ArrayList<>(List.of(
                punkt("Gemeinsam", "", "streng", "STRENG"), punkt("Heikel", "Gemeinsam", "streng", "STRENG"),
                punkt("Gemeinsam", "", "offen", "OFFEN", "ROOT"), punkt("Liste", "Gemeinsam", "offen", "OFFEN", "ROOT")));
    }

    private void loeseAuf(List<MenuItemImpl> menues, boolean umgekehrt, String... rollen) {
        if (umgekehrt) {
            Collections.reverse(menues);
        }
        menues.forEach(m -> m.setSecurityProvider(benutzer(rollen)));
        dienst = new ModuleRoleService(null, regeln);
        dienst.resolve(menues);
    }

    private static SecurityProvider benutzer(String... rollen) {
        return mock(SecurityProvider.class, a -> "hasRole".equals(a.getMethod().getName())
                ? Set.of(rollen).contains(String.valueOf((Object) a.getArgument(0)).replaceFirst("^ROLE_", ""))
                : org.mockito.Answers.RETURNS_DEFAULTS.answer(a));
    }

    private static List<String> menue(List<MenuItemImpl> menues) {
        Map<String, MenuItemImpl> beans = new LinkedHashMap<>();
        menues.forEach(m -> beans.put("m" + beans.size(), m));
        ApplicationContext kontext = mock(ApplicationContext.class);
        when(kontext.getBeansOfType(MenuItemImpl.class)).thenReturn(beans);
        MenuModelBuilder bauer = new MenuModelBuilder();
        ReflectionTestUtils.setField(bauer, "applicationContext", kontext);
        List<String> zeilen = new ArrayList<>();
        for (MenuElement e : bauer.buildMenuModel().getElements()) {
            PrimefacesSubmenu oben = (PrimefacesSubmenu) e;
            for (MenuElement kind : oben.getElements()) {
                zeilen.add(oben.getMenuItem().getTitle() + " > " + ((PrimefacesMenuItem) kind).getMenuItem().getTitle());
            }
        }
        return zeilen;
    }

    private static MenuItemImpl finde(List<MenuItemImpl> menues, String titel) {
        return menues.stream().filter(m -> titel.equals(m.getTitle())).findFirst().orElseThrow();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("der Punkt folgt dem Obermenü des eigenen Moduls, das strenge Modul bleibt auch für ROOT zu")
    void folgtDemEigenenModul(boolean umgekehrt) {
        List<MenuItemImpl> root = geteilt();
        loeseAuf(root, umgekehrt, "ROOT");
        assertThat(finde(root, "Liste").getModuleKeys()).containsExactlyInAnyOrder("offen", "gemeinsam");
        assertThat(finde(root, "Heikel").getModuleKeys()).containsExactlyInAnyOrder("streng", "gemeinsam");
        assertThat(finde(root, "Heikel").isOn()).isFalse();
        assertThat(menue(root)).containsExactly("Gemeinsam > Liste");

        List<MenuItemImpl> streng = geteilt();
        loeseAuf(streng, umgekehrt, "STRENG");
        assertThat(menue(streng)).containsExactly("Gemeinsam > Heikel");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("ohne Obermenü des eigenen Moduls bleibt der Schutz der fremden")
    void behaeltFremdenSchutz(boolean umgekehrt) {
        List<MenuItemImpl> menues = geteilt();
        menues.add(punkt("Dritter", "Gemeinsam", "dritter", "ROOT"));
        menues.add(punkt("Namenlos", "Gemeinsam", "", "ROOT"));
        loeseAuf(menues, umgekehrt, "ROOT");
        assertThat(finde(menues, "Dritter").getModuleKeys()).containsExactlyInAnyOrder("dritter", "streng", "offen", "gemeinsam");
        assertThat(finde(menues, "Dritter").isOn()).isFalse();
        assertThat(finde(menues, "Namenlos").isOn()).isFalse();
    }

    @Test
    @DisplayName("unter einem einzelnen fremden, strengen Obermenü bleibt der Punkt zu")
    void einzelnesFremdesObermenue() {
        List<MenuItemImpl> menues = new ArrayList<>(List.of(punkt("Gemeinsam", "", "streng", "STRENG"),
                punkt("Dritter", "Gemeinsam", "dritter", "ROOT")));
        loeseAuf(menues, false, "ROOT");
        assertThat(finde(menues, "Dritter").getModuleKeys()).containsExactlyInAnyOrder("dritter", "streng", "gemeinsam");
        assertThat(finde(menues, "Dritter").isOn()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("eine Kachel am Titel des Obermenüs ist offen, sobald ein Modul es ohne Rolle bringt")
    void kachelAmTitel(boolean umgekehrt) {
        regeln.setNichtSichtbar(List.of("streng"));
        loeseAuf(geteilt(), umgekehrt, "ROOT");
        assertThat(dienst.isAllowedForLink("kachel.html", "Gemeinsam", benutzer("ROOT"))).isTrue();
        assertThat(dienst.isModuleSichtbarForLink("kachel.html", "Gemeinsam")).isTrue();
        assertThat(dienst.isAllowedForLink("heikel-streng.html", "Gemeinsam", benutzer("ROOT"))).isFalse();
        assertThat(dienst.isModuleSichtbarForLink("heikel-streng.html", "Gemeinsam")).isFalse();
        assertThat(dienst.isAllowedForLink("kachel.html", "Heikel", benutzer("ROOT"))).isFalse();

        List<MenuItemImpl> nurStreng = new ArrayList<>(geteilt().subList(0, 2));
        loeseAuf(nurStreng, umgekehrt, "ROOT");
        assertThat(dienst.isAllowedForLink("kachel.html", "Gemeinsam", benutzer("ROOT"))).isFalse();
    }
}
