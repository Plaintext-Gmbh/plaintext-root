/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.MenuRegistry;
import ch.plaintext.MenuVisibilityProvider;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Tests for DelegatingMenuVisibilityProvider - delegates to MandateMenuVisibilityService.
 */
@ExtendWith(MockitoExtension.class)
class DelegatingMenuVisibilityProviderTest {

    @Mock
    private MandateMenuVisibilityService mandateMenuVisibilityService;

    @InjectMocks
    private DelegatingMenuVisibilityProvider provider;

    @Test
    void isMenuVisible_shouldDelegateToService() {
        when(mandateMenuVisibilityService.isMenuVisible("Kontakte")).thenReturn(true);

        assertTrue(provider.isMenuVisible("Kontakte"));
        verify(mandateMenuVisibilityService).isMenuVisible("Kontakte");
    }

    @Test
    void isMenuVisible_shouldReturnFalse_whenServiceReturnsFalse() {
        when(mandateMenuVisibilityService.isMenuVisible("HiddenMenu")).thenReturn(false);

        assertFalse(provider.isMenuVisible("HiddenMenu"));
    }

    @Test
    void isMenuVisibleForMandate_shouldDelegateToService() {
        when(mandateMenuVisibilityService.isMenuVisibleForMandate("Kontakte", "production")).thenReturn(true);

        assertTrue(provider.isMenuVisibleForMandate("Kontakte", "production"));
        verify(mandateMenuVisibilityService).isMenuVisibleForMandate("Kontakte", "production");
    }

    @Test
    void isMenuVisibleForMandate_shouldReturnFalse_whenHidden() {
        when(mandateMenuVisibilityService.isMenuVisibleForMandate("Admin", "default")).thenReturn(false);

        assertFalse(provider.isMenuVisibleForMandate("Admin", "default"));
    }

    /** Karte 3422: {@code modul:<key>} works in both kinds of list, for the menu item as for its tenant variant. */
    @ParameterizedTest(name = "whitelist={0}, key={1} -> visible={2}")
    @CsvSource({"false,wiki,false", "false,quiz,true", "true,wiki,true", "true,quiz,false"})
    void moduleEntryCountsInBothKindsOfList(boolean whitelist, String key, boolean visible) {
        MandateMenuConfig config = new MandateMenuConfig();
        config.setMandateName("alpha");
        config.setWhitelistMode(whitelist);
        config.setHiddenMenus(new HashSet<>(Set.of("modul:wiki")));
        MandateMenuConfigRepository repository = mock(MandateMenuConfigRepository.class);
        when(repository.findByMandateName("alpha")).thenReturn(Optional.of(config));
        PlaintextSecurity security = mock(PlaintextSecurity.class);
        when(security.getMandat()).thenReturn("alpha");
        MenuVisibilityProvider echt = new DelegatingMenuVisibilityProvider(
                new MandateMenuVisibilityService(repository, security, mock(MenuRegistry.class)));

        assertEquals(visible, echt.isMenuVisible("Any | Page", List.of(key)));
        assertEquals(visible, echt.isMenuVisibleForMandate("Any | Page", List.of(key), "alpha"));
    }
}
