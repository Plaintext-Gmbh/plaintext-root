/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import java.util.Map;
import org.mockito.MockedStatic;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import jakarta.faces.context.FacesContext;
import ch.plaintext.boot.menu.PrimefacesMenuItem;
import ch.plaintext.boot.menu.MenuSeitenAlias;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuModelBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.primefaces.model.menu.DefaultMenuModel;
import org.primefaces.model.menu.MenuModel;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Tests for MenuBean - view-scoped menu model backing bean.
 */
@ExtendWith(MockitoExtension.class)
class MenuBeanTest {

    @Mock
    private MenuModelBuilder menuModelBuilder;

    @Mock
    private MenuSeitenAlias menuSeitenAlias;

    @InjectMocks
    private MenuBean menuBean;

    private MockedStatic<FacesContext> faces;

    @BeforeEach
    void ohneFaces() {
        faces = mockStatic(FacesContext.class);
    }

    @AfterEach
    void aufraeumen() {
        faces.close();
    }

    @Test
    void init_markiertDenEintragDerOffenenSeite_ueberDenAlias() {
        MenuItemImpl item = new MenuItemImpl();
        item.setCommand("rechnungen.html");
        PrimefacesMenuItem eintrag = new PrimefacesMenuItem(item);
        MenuModel model = new DefaultMenuModel();
        model.getElements().add(eintrag);
        when(menuModelBuilder.buildMenuModel()).thenReturn(model);
        FacesContext context = mock(FacesContext.class, RETURNS_DEEP_STUBS);
        when(context.getViewRoot().getViewId()).thenReturn("/kundenbeleg.xhtml");
        when(context.getExternalContext().getRequestParameterMap()).thenReturn(Map.of());
        faces.when(FacesContext::getCurrentInstance).thenReturn(context);
        when(menuSeitenAlias.menuSeite("/kundenbeleg.xhtml")).thenReturn("rechnungen");

        menuBean.init();

        assertTrue(eintrag.isAktiv());
    }

    @Test
    void init_shouldBuildMenuModel() {
        MenuModel model = new DefaultMenuModel();
        when(menuModelBuilder.buildMenuModel()).thenReturn(model);

        menuBean.init();

        assertNotNull(menuBean.getModel());
        assertSame(model, menuBean.getModel());
        verify(menuModelBuilder).buildMenuModel();
    }

    @Test
    void rebuildMenu_shouldRebuildMenuModel() {
        MenuModel model1 = new DefaultMenuModel();
        MenuModel model2 = new DefaultMenuModel();
        when(menuModelBuilder.buildMenuModel()).thenReturn(model1).thenReturn(model2);

        menuBean.init();
        assertSame(model1, menuBean.getModel());

        menuBean.rebuildMenu();
        assertSame(model2, menuBean.getModel());

        verify(menuModelBuilder, times(2)).buildMenuModel();
    }

    /** Karte 3379: das Modell ist transient — nach einem Session-Restore (Feld null) baut der Getter es neu, ohne NPE. */
    @Test
    void getModel_bautNachSessionRestoreNeu() throws Exception {
        MenuModel model1 = new DefaultMenuModel();
        MenuModel model2 = new DefaultMenuModel();
        when(menuModelBuilder.buildMenuModel()).thenReturn(model1).thenReturn(model2);

        menuBean.init();
        assertSame(model1, menuBean.getModel());

        java.lang.reflect.Field f = MenuBean.class.getDeclaredField("model");
        f.setAccessible(true);
        f.set(menuBean, null); // simuliert Wiederherstellen aus der Sitzung

        assertSame(model2, menuBean.getModel());
        verify(menuModelBuilder, times(2)).buildMenuModel();
    }
}
