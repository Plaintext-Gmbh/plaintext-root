/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.service;

import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3197: the language of a person who is not signed in; German whenever nothing is known. */
class I18nServiceLanguageOfTest {

    private final I18nService service = new I18nService(null, null);

    @Test
    void usesTheProfileOfThatPersonAndFallsBackToGerman() {
        assertEquals("de", service.languageOf("anna"), "no storage");

        UserPrefsSimpleStorage storage = mock(UserPrefsSimpleStorage.class);
        ReflectionTestUtils.setField(service, "userPreferences", storage);
        UserPreference french = new UserPreference();
        french.setLanguage("fr");
        when(storage.findByUniqueId("anna")).thenReturn(french);
        when(storage.findByUniqueId("carl")).thenThrow(new IllegalStateException("database"));

        assertEquals("fr", service.languageOf("anna"));
        assertEquals("de", service.languageOf("beat"), "unknown person");
        assertEquals("de", service.languageOf("carl"), "storage fails");
        assertEquals("de", service.languageOf(null));
    }
}
