/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import jakarta.servlet.ServletContext;
import org.springframework.beans.factory.ObjectProvider;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/** Builds a real {@link HomeSeite} for tests of its callers: no menu entries, nothing saved, no content file. */
public final class HomeSeiteFixture {

    private HomeSeiteFixture() {
    }

    public static HomeSeite ohneEingabe(PlaintextSecurityProperties properties, ServletContext servletContext) {
        return new HomeSeite(properties, servletContext, provider(null), provider(null), provider(settings(new HashMap<>())), "/gibt-es-nicht");
    }

    @SuppressWarnings("unchecked")
    static <T> ObjectProvider<T> provider(T wert) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        lenient().when(provider.getObject()).thenReturn(wert);
        lenient().when(provider.getIfAvailable()).thenReturn(wert);
        lenient().when(provider.stream()).thenAnswer(i -> Stream.ofNullable(wert));
        return provider;
    }

    /** Global settings in a map. */
    static ISettingsService settings(Map<String, String> werte) {
        ISettingsService settings = mock(ISettingsService.class);
        String global = SettingsKeys.MANDAT_GLOBAL;
        lenient().when(settings.getString(any(), eq(global))).thenAnswer(i -> werte.get(i.<String>getArgument(0)));
        lenient().when(settings.exists(any(), eq(global))).thenAnswer(i -> werte.containsKey(i.<String>getArgument(0)));
        lenient().doAnswer(i -> werte.put(i.getArgument(0), i.getArgument(2)))
                .when(settings).setSetting(any(), eq(global), any(), any(), any());
        lenient().doAnswer(i -> werte.remove(i.<String>getArgument(0))).when(settings).deleteSetting(any(), eq(global));
        return settings;
    }

    static MenuItemImpl eintrag(String titel, String link) {
        MenuItemImpl eintrag = new MenuItemImpl();
        eintrag.setTitle(titel);
        eintrag.setCommand(link);
        return eintrag;
    }
}
