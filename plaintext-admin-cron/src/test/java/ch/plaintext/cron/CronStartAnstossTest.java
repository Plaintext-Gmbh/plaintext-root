/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.cron;

import ch.plaintext.PlaintextCron;
import ch.plaintext.PlaintextSecurity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Karte 2784: die Start-Anstoesse laufen nicht mehr im ApplicationReadyEvent. trigger() wartet je
 * Anstoss 500 ms; synchron hielt das die Readiness der app um 48 s auf.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CronStartAnstossTest {

    @Mock
    private CronConfigStore cronConfigStore;
    @Spy
    private CronProperties cronProperties = new CronProperties();
    @Mock
    private ApplicationContext ctx;
    @Mock
    private PlaintextSecurity plaintextSecurity;
    @InjectMocks
    private CronController cronController;

    private SuperCron cron(String name) {
        SuperCron sc = new SuperCron() {
            @Override
            public void run(String mandant) {
                // no-op
            }

            @Override
            public boolean isGlobal() {
                return true;
            }

            @Override
            public String getName() {
                return name;
            }
        };
        sc.setBeanName(name + "Bean");
        sc.setApplicationContext(ctx);
        return sc;
    }

    private static CronConfigEntity zeile(String name) {
        CronConfigEntity e = new CronConfigEntity();
        e.setCronName(name);
        e.setMandat("global");
        e.setCronExpression("0 6 * * *");
        e.setEnabled(true);
        e.setStartup(true);
        return e;
    }

    @Test
    void initWartetNichtAufDieStartAnstoesse() throws Exception {
        Field f = CronController.class.getDeclaredField("crons");
        f.setAccessible(true);
        f.set(cronController, new ArrayList<>(List.<PlaintextCron>of(cron("ErsterCron"), cron("ZweiterCron"))));
        CronConfigEntity a = zeile("ErsterCron");
        CronConfigEntity b = zeile("ZweiterCron");
        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of());
        when(cronConfigStore.findAll()).thenReturn(List.of(a, b));
        when(cronConfigStore.findByCronNameAndMandat("ErsterCron", "global")).thenReturn(Optional.of(a));
        when(cronConfigStore.findByCronNameAndMandat("ZweiterCron", "global")).thenReturn(Optional.of(b));
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenAnswer(i -> i.getArgument(0));

        cronProperties.setStartanstossVerzoegerungMs(0);   // Karte 3369: ohne Verzoegerung, sonst warten die Anstoesse 60 s
        long t0 = System.nanoTime();
        cronController.init();
        long ms = (System.nanoTime() - t0) / 1_000_000;

        // init() speichert beim Aufbau selbst; gezaehlt werden nur die saves der Anstoesse danach
        long beimEnde = mockingDetails(cronConfigStore).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("save")).count();

        // synchron waeren es mindestens 2 x 500 ms
        assertThat(ms).isLessThan(900);
        // die Anstoesse laufen trotzdem: trigger() schreibt je Anstoss die Statistik zurueck
        verify(cronConfigStore, timeout(5000).atLeast((int) beimEnde + 2)).save(any(CronConfigEntity.class));
        long bis = System.currentTimeMillis() + 5000;
        while (!cronController.isStartAnstoesseFertig() && System.currentTimeMillis() < bis) {
            Thread.sleep(20);
        }
        assertThat(cronController.isStartAnstoesseFertig()).isTrue();
    }

    @Test
    void anstossKommtErstNachDerVerzoegerung() throws Exception {
        Field f = CronController.class.getDeclaredField("crons");
        f.setAccessible(true);
        f.set(cronController, new ArrayList<>(List.<PlaintextCron>of(cron("ErsterCron"))));
        CronConfigEntity a = zeile("ErsterCron");
        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of());
        when(cronConfigStore.findAll()).thenReturn(List.of(a));
        when(cronConfigStore.findByCronNameAndMandat("ErsterCron", "global")).thenReturn(Optional.of(a));
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenAnswer(i -> i.getArgument(0));
        cronProperties.setStartanstossVerzoegerungMs(200);

        long t0 = System.currentTimeMillis();
        cronController.init();
        assertThat(cronController.isStartAnstoesseFertig()).isFalse();   // noch in der Wartezeit
        long bis = System.currentTimeMillis() + 5000;
        while (!cronController.isStartAnstoesseFertig() && System.currentTimeMillis() < bis) {
            Thread.sleep(20);
        }
        assertThat(cronController.isStartAnstoesseFertig()).isTrue();
        assertThat(System.currentTimeMillis() - t0).isGreaterThanOrEqualTo(200);
    }

    @Test
    void inaktiverKontextBrichtVorDemAnstossAb() throws Exception {
        org.springframework.context.ConfigurableApplicationContext geschlossen =
                mock(org.springframework.context.ConfigurableApplicationContext.class);
        when(geschlossen.isActive()).thenReturn(false);
        Field ctxFeld = CronController.class.getDeclaredField("ctx");
        ctxFeld.setAccessible(true);
        ctxFeld.set(cronController, geschlossen);
        Field f = CronController.class.getDeclaredField("crons");
        f.setAccessible(true);
        f.set(cronController, new ArrayList<>(List.<PlaintextCron>of(cron("ErsterCron"))));
        CronConfigEntity a = zeile("ErsterCron");
        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of());
        when(cronConfigStore.findAll()).thenReturn(List.of(a));
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenAnswer(i -> i.getArgument(0));
        cronProperties.setStartanstossVerzoegerungMs(0);

        cronController.init();
        Thread.sleep(500);
        assertThat(cronController.isStartAnstoesseFertig()).isFalse();   // abgebrochen vor stosseAn
    }

    @Test
    void fehlerhafterAnstossHaeltDieUebrigenNichtAuf() {
        CronConfigEntity unbekannt = zeile("NieGeplant");
        cronController.stosseAn(List.of(unbekannt));
        // kein Wurf: trigger() wirft IllegalStateException (keine Task-ID), stosseAn protokolliert nur
        verify(cronConfigStore, never()).save(any(CronConfigEntity.class));
        assertThat(cronController.isStartAnstoesseFertig()).isTrue();
    }
}
