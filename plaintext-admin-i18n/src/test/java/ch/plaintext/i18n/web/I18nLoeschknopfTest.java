/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.i18n.service.I18nService;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class I18nLoeschknopfTest {

    /** Karte 3173: Die Auswahl der Sitzung gehört einem anderen Tab, der Knopf nennt den eigenen Eintrag. */
    @Test
    void loeschtNurDieAngezeigteUebersetzung() {
        I18nService service = mock(I18nService.class);
        I18nBackingBean bean = new I18nBackingBean();
        ReflectionTestUtils.setField(bean, "i18nService", service);
        I18nTranslation angezeigt = new I18nTranslation();
        angezeigt.setId(2L);
        I18nTranslation vomAnderenTab = new I18nTranslation();
        vomAnderenTab.setId(3L);
        ReflectionTestUtils.setField(bean, "translations", List.of(angezeigt, vomAnderenTab));
        ReflectionTestUtils.setField(bean, "selected", vomAnderenTab);

        klick("1", bean::deleteBySchluessel);
        verifyNoInteractions(service);

        klick("2", bean::deleteBySchluessel);
        verify(service).deleteTranslation(2L);
    }

    private void klick(String schluessel, Runnable aktion) {
        ExternalContext ext = mock(ExternalContext.class);
        FacesContext faces = mock(FacesContext.class);
        when(faces.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(Map.of(ZeilenSchluessel.PARAM, schluessel));
        try (MockedStatic<FacesContext> statisch = mockStatic(FacesContext.class)) {
            statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
            aktion.run();
        }
    }
}
