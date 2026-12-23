/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.settings.service.BrandingService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BrandingBeanTest {

    private final BrandingService service = mock(BrandingService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);

    @Test
    void jederMandantSiehtSeineEigenenWerte() {
        when(service.getAppName("a")).thenReturn("App A");
        when(service.getAppName("b")).thenReturn("App B");
        when(security.getMandat()).thenReturn("a");
        BrandingBean bean = new BrandingBean(service, security);
        bean.refresh();
        assertEquals("App A", bean.getEffectiveAppName());

        when(security.getMandat()).thenReturn("b");
        assertEquals("App B", bean.getEffectiveAppName());
        assertFalse(bean.isShowVersion());

        when(security.getMandat()).thenReturn("NO_AUTH");
        assertEquals("Plaintext App", bean.getEffectiveAppName());
    }

    @Test
    void refreshLiestDenEigenenMandantenNeu() {
        when(security.getMandat()).thenReturn("a");
        when(service.getAppName("a")).thenReturn("alt", "neu");
        BrandingBean bean = new BrandingBean(service, security);
        assertEquals("alt", bean.getEffectiveAppName());
        assertEquals("alt", bean.getEffectiveAppName());
        bean.refresh();
        assertEquals("neu", bean.getEffectiveAppName());
    }
}
