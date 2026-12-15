/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.security.model.MyRememberMe;
import ch.plaintext.boot.plugins.security.persistence.MyRememberMeRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Card 2898: two parallel requests with the same stale remember-me cookie both remove the user's
 * tokens. Before the bulk delete the second one failed with a StaleStateException (HTTP 500 on
 * {@code /nosec/watch}, PROD 14.12.2026 16:50:50 UTC). Removing must be idempotent and
 * race-free, and must not touch other users' rows.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class RememberMeParallelLoeschenIT {

    private static final String KONTO = "rennen@example.com";
    private static final String ANDERES = "anderes@example.com";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "remembermeparallelloeschenit");
    }

    @Autowired
    private MyRememberMeRepository repository;

    @Test
    void paralleleLoeschlaeufe_werfenNie_undLassenFremdeZeilenStehen() throws Exception {
        anlegen(ANDERES, "fremd");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            for (int runde = 0; runde < 20; runde++) {
                anlegen(KONTO, "a" + runde);
                anlegen(KONTO, "b" + runde);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<?>> laeufe = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    laeufe.add(pool.submit(() -> {
                        start.await();
                        repository.deleteAllByUsername(KONTO);
                        return null;
                    }));
                }
                start.countDown();
                for (Future<?> f : laeufe) {
                    f.get(); // wirft, wenn ein Lauf scheiterte
                }
                assertTrue(repository.findAllByUsername(KONTO).isEmpty(), "Runde " + runde);
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, repository.findAllByUsername(ANDERES).size());
        repository.deleteAllByUsername("gibt-es-nicht@example.com"); // null Zeilen ist kein Fehler
    }

    private void anlegen(String konto, String series) {
        MyRememberMe m = new MyRememberMe();
        m.setSeries(series);
        m.setUsername(konto);
        m.setToken("t-" + series);
        m.setLastUsed(new Date());
        repository.save(m);
    }
}
