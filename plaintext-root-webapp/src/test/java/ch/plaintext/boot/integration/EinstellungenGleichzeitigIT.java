/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.integration;

import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 3449: vier Abrufe einer Sitzung speichern gleichzeitig in die echte Datenbank; keine Änderung geht verloren. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class EinstellungenGleichzeitigIT {

    private static final int GLEICHZEITIG = 4;
    private static final int JE_ABRUF = 25;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "einstellungengleichzeitigit");
    }

    @Autowired
    private UserPrefsSimpleStorage storage;

    @Test
    void jedeAenderungEinerSitzungKommtInDerDatenbankAn() throws Exception {
        String benutzer = "gleichzeitig@example.ch";
        UserPreferencesBackingBean bean = sitzung(benutzer);
        CyclicBarrier start = new CyclicBarrier(GLEICHZEITIG);
        try (var pool = Executors.newFixedThreadPool(GLEICHZEITIG)) {
            List<Future<?>> laeufe = new ArrayList<>();
            for (int i = 0; i < GLEICHZEITIG; i++) {
                int abruf = i;
                laeufe.add(pool.submit(() -> {
                    anmelden(benutzer);
                    start.await();
                    for (int k = 0; k < JE_ABRUF; k++) {
                        bean.merkeTabellenSpalten("t" + abruf + "-" + k, List.of("name"));
                    }
                    return null;
                }));
            }
            for (Future<?> lauf : laeufe) {
                lauf.get();
            }
        }

        UserPreference gespeichert = storage.findByUniqueId(benutzer);
        assertThat(gespeichert).isNotNull();
        assertThat(gespeichert.getTabellenSpalten()).hasSize(GLEICHZEITIG * JE_ABRUF);
    }

    private UserPreferencesBackingBean sitzung(String benutzer) {
        anmelden(benutzer);
        UserPreferencesBackingBean bean = new UserPreferencesBackingBean();
        ReflectionTestUtils.setField(bean, "storage", storage);
        bean.init();
        return bean;
    }

    private static void anmelden(String benutzer) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(benutzer, "x", List.of()));
    }
}
