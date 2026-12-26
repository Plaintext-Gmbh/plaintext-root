/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.menu.MenuModelBuilder;
import ch.plaintext.boot.menu.MenuSeitenAlias;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.primefaces.model.menu.DefaultMenuItem;
import org.primefaces.model.menu.DefaultMenuModel;
import org.primefaces.model.menu.DefaultSubMenu;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SeitenHuelleTest {

    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private final SeitenHuelle huelle = new SeitenHuelle(beans.getBeanProvider(MenuModelBuilder.class),
            beans.getBeanProvider(MenuSeitenAlias.class), beans);

    private static void anfrage(String uri) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", uri);
        r.setContextPath("/app");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(r));
    }

    @AfterEach
    void aufraeumen() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void menueMitUntermenue() {
        DefaultMenuModel model = new DefaultMenuModel();
        DefaultSubMenu oben = DefaultSubMenu.builder().label("Oben").build();
        oben.getElements().add(DefaultMenuItem.builder().value("Seite").url("seite.html").build());
        model.getElements().add(oben);
        MenuModelBuilder bauer = mock(MenuModelBuilder.class);
        when(bauer.buildMenuModel()).thenReturn(model);
        beans.addBean("menuModelBuilder", bauer);
        anfrage("/app/seite.html");

        var punkte = huelle.menue();

        assertEquals("/seite.html", huelle.pfad());
        assertEquals("/app", huelle.kontext());
        assertEquals("Oben", punkte.getFirst().titel());
        assertEquals("seite.html", punkte.getFirst().kinder().getFirst().url());
        assertNull(punkte.getFirst().kinder().getFirst().kinder());
    }

    @Test
    void andereEndungIstEinFehler() {
        anfrage("/app/seite");
        assertThrows(IllegalStateException.class, huelle::menue);
        assertThrows(IllegalStateException.class, huelle::pfad, "auch ohne Menü, siehe huelle/seite.html");
    }

    @Test
    void glockeNurMitModul() {
        assertNull(huelle.glocke());
        Object glocke = new Object();
        beans.addBean(SeitenHuelle.GLOCKE, glocke);
        assertSame(glocke, huelle.glocke());
    }
}
