/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.bus;

import ch.plaintext.security.Systemlauf;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/**
 * Central delivery point of the internal event bus. Collects all {@link PlaintextBusSubscriber}
 * beans (standard collection injection) and distributes every {@link PlaintextBusEvent} after
 * commit to all matching subscribers (type and scope match, see {@link #passtScope}).
 *
 * <p><b>Context:</b> before every {@code onEvent} call a {@link SecurityContext} is set following
 * the pattern of {@code SuperCron.loginMandat} (tenant from the event, with
 * {@link ExecutionScope#PERSOENLICH} additionally the user) and is reset afterwards without fail
 * (finally) — important, because the dedicated bus thread pool reuses threads across several
 * events and a context leak between independent events would arise otherwise.</p>
 *
 * <p><b>Error isolation:</b> try/catch + {@code log.warn} per subscriber — a broken subscriber
 * must disturb neither the other subscribers nor the publisher (the best-effort philosophy of
 * {@code DestructiveActionAuditService}/{@code WebhookDispatchService}).</p>
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PlaintextBusDispatcher {

    private final List<PlaintextBusSubscriber<?>> subscribers;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Async(PlaintextBusConfig.EXECUTOR_BEAN_NAME)
    public void onBusEvent(PlaintextBusEvent<?> envelope) {
        for (PlaintextBusSubscriber<?> subscriber : subscribers) {
            if (!subscriber.eventType().isInstance(envelope.payload())) {
                continue;
            }
            if (!passtScope(subscriber.scope(), envelope.scope())) {
                continue;
            }
            zustellen(subscriber, envelope);
        }
    }

    /**
     * Delivery rule: exactly the level the event was published with. A personal event therefore never reaches a tenant
     * subscriber (card 3197; before that it did, and Flow listens to every event of the tenant).
     */
    private boolean passtScope(ExecutionScope subscriberScope, ExecutionScope eventScope) {
        return subscriberScope == eventScope;
    }

    @SuppressWarnings("unchecked")
    private void zustellen(PlaintextBusSubscriber<?> subscriber, PlaintextBusEvent<?> envelope) {
        // Karte 1863: Maschinenkontext des Events (Mandat, Benutzer oder SYSTEM), danach der vorherige zurueck.
        Systemlauf.alsBenutzer(envelope.mandant(), envelope.userId(), () -> {
            try {
                PlaintextBusSubscriber<Object> typed = (PlaintextBusSubscriber<Object>) subscriber;
                PlaintextBusEvent<Object> typedEnvelope = (PlaintextBusEvent<Object>) envelope;
                typed.onEvent(envelope.payload(), typedEnvelope);
            } catch (Exception e) {
                log.warn("Bus-Subscriber {} fehlgeschlagen fuer Event {}: {}",
                        subscriber.getClass().getName(), envelope.payload().getClass().getSimpleName(), e.toString());
            }
        });
    }

}
