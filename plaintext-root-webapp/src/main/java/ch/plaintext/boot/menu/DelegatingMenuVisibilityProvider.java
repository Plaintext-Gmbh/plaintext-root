/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.MenuVisibilityProvider;
import ch.plaintext.menuesteuerung.service.MandateMenuVisibilityService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.Collection;

@Service
@Primary
@Slf4j
public class DelegatingMenuVisibilityProvider implements MenuVisibilityProvider {

    private final MandateMenuVisibilityService mandateMenuVisibilityService;

    public DelegatingMenuVisibilityProvider(
            MandateMenuVisibilityService mandateMenuVisibilityService) {
        this.mandateMenuVisibilityService = mandateMenuVisibilityService;
    }

    @Override
    public boolean isMenuVisible(String menuTitle) {
        return mandateMenuVisibilityService.isMenuVisible(menuTitle);
    }

    @Override
    public boolean isMenuVisibleForMandate(String menuTitle, String mandate) {
        return mandateMenuVisibilityService.isMenuVisibleForMandate(menuTitle, mandate);
    }

    // Karte 3422: the defaults of the interface drop the module keys, entries «modul:<key>» then have no effect.
    @Override
    public boolean isMenuVisible(String menuTitle, Collection<String> moduleKeys) {
        return mandateMenuVisibilityService.isMenuVisible(menuTitle, moduleKeys);
    }

    @Override
    public boolean isMenuVisibleForMandate(String menuTitle, Collection<String> moduleKeys, String mandate) {
        return mandateMenuVisibilityService.isMenuVisibleForMandate(menuTitle, moduleKeys, mandate);
    }
}
