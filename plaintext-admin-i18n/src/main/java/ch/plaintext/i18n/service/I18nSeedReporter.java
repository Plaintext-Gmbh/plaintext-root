/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.service;

import ch.plaintext.bus.ExecutionScope;
import ch.plaintext.bus.PlaintextEventBus;
import ch.plaintext.i18n.seeds.I18nSeedsRead;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Puts the result of the seed import on the bus (Karte 3190); the board module turns contradictions into a card. Only
 * once the application is ready: the import itself runs in a {@code @PostConstruct}, before the subscribers exist.
 */
@Component
@RequiredArgsConstructor
public class I18nSeedReporter {

    private final I18nSeedImporter importer;
    private final PlaintextEventBus bus;

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        I18nSeedsRead read = importer.lastRead();
        if (read != null) {
            bus.publish(read, ExecutionScope.APPLICATION);
        }
    }
}
