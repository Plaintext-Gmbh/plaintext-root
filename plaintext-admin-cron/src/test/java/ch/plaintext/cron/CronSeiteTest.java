/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.cron;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import it.sauronsoftware.cron4j.Predictor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.RedirectView;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: scheduled jobs without JSF. */
class CronSeiteTest {

    static class GiessenCron extends SuperCron {
        @Override
        public void run(String mandant) {
            // nothing to do
        }

        @Override
        public String getDisplayName() {
            return "Giessen";
        }
    }

    private final CronController controller = mock(CronController.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final MockHttpSession sitzung = new MockHttpSession();
    private final CronConfigEntity garten = zeile("garten");
    private final CronConfigEntity teich = zeile("teich");
    private MockMvc mvc;

    private static CronConfigEntity zeile(String mandat) {
        CronConfigEntity c = new CronConfigEntity();
        c.setCronName("GiessenCron");
        c.setMandat(mandat);
        c.setCronExpression("5 6 * * *");
        c.setCron(new GiessenCron());
        return c;
    }

    @BeforeEach
    void seite() {
        MockHttpServletRequest anfrage = new MockHttpServletRequest();
        anfrage.setSession(sitzung);
        StaticListableBeanFactory leer = new StaticListableBeanFactory(Map.of());
        Tabellen tabellen = new Tabellen(leer.getBeanProvider(TableStateStore.class), leer.getBeanProvider(TableStateOwner.class), anfrage);
        mvc = MockMvcBuilders.standaloneSetup(new CronSeite(controller, security, tabellen)).setViewResolvers((name, sprache) -> name.startsWith("redirect:")
                ? new RedirectView(name.substring(9)) : (m, a, b) -> { }).build();
        when(controller.getCronsMap()).thenReturn(Map.of("garten", List.of(garten), "teich", List.of(teich)));
        when(controller.save(any())).thenAnswer(i -> i.getArgument(0));
        when(security.getMandat()).thenReturn("garten");
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
    }

    private ResultActions zeige(String abfrage) throws Exception {
        return mvc.perform(get("/cron.html" + abfrage).session(sitzung));
    }

    private ResultActions sende(String aktion, String mandat, String... paare) throws Exception {
        MockHttpServletRequestBuilder p = post("/cron.html").session(sitzung).param("aktion", aktion).param("name", "GiessenCron").param("mandat", mandat);
        for (int i = 0; i < paare.length; i += 2) {
            p.param(paare[i], paare[i + 1]);
        }
        return mvc.perform(p);
    }

    @SuppressWarnings("unchecked")
    private List<CronSeite.Zeile> zeilen() throws Exception {
        return ((Tabellen.Sicht<CronSeite.Zeile>) zeige("").andReturn().getModelAndView().getModel().get("tabelle")).blatt().zeilen();
    }

    private static Meldung meldung(ResultActions antwort) {
        return (Meldung) antwort.andReturn().getFlashMap().get("meldung");
    }

    @Test
    void nurFuerAdminUndRootBeiAnzeigeUndAktion() throws Exception {
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(false);
        assertThatThrownBy(() -> zeige("")).hasRootCauseInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> sende("starten", "garten")).hasRootCauseInstanceOf(AccessDeniedException.class);
        verify(controller, never()).trigger(any(), any());

        when(security.ifGranted("root")).thenReturn(true);
        zeige("").andExpect(status().isOk());
    }

    @Test
    void nurRootSiehtAndereMandate() throws Exception {
        assertThat(zeilen()).extracting(CronSeite.Zeile::mandat).containsExactly("garten");
        zeige("?bearbeiten=GiessenCron&mandat=teich").andExpect(status().isNotFound());
        for (String aktion : List.of("aktiv", "autostart", "starten")) {
            sende(aktion, "teich").andExpect(status().isNotFound());
        }
        sende("speichern", "teich", "ausdruck", "* * * * *").andExpect(status().isNotFound());
        verify(controller, never()).save(any());
        verify(controller, never()).trigger(any(), any());

        when(security.ifGranted("root")).thenReturn(true);
        assertThat(zeilen()).extracting(CronSeite.Zeile::mandat).containsExactlyInAnyOrder("garten", "teich");
        zeige("?bearbeiten=GiessenCron&mandat=teich").andExpect(status().isOk());
    }

    @Test
    void zeigtStandDesJobs() throws Exception {
        CronSeite.Zeile neu = zeilen().getFirst();
        assertThat(neu.titel()).isEqualTo("Giessen");
        assertThat(neu.bereich()).isEqualTo("Mandat");
        assertThat(neu.letzterText()).isEmpty();
        assertThat(neu.naechsterText()).matches("\\d\\d\\.\\d\\d\\.\\d\\d \\d\\d:\\d\\d");
        assertThat(neu.wann()).isNotBlank().isNotEqualTo("-");
        zeige("").andExpect(model().attribute("laeuftEiner", false));

        garten.getCron().start();
        zeige("").andExpect(model().attribute("laeuftEiner", true));
        assertThat(meldung(sende("starten", "garten")).text()).isEqualTo("Der Cron Job läuft bereits.");
        verify(controller, never()).trigger(any(), any());

        garten.setCronExpression("");
        assertThat(zeilen().getFirst().wann()).isEqualTo("-");
    }

    @Test
    void verwaisteNurDesEigenenMandatsUndZuerstAusgeblendet() throws Exception {
        CronConfigEntity a = zeile("garten");
        CronConfigEntity b = zeile("teich");
        when(controller.getVerwaiste()).thenReturn(List.of(a, b));
        zeige("").andExpect(model().attribute("verwaiste", List.of(a))).andExpect(model().attribute("verwaisteZeigen", false));
        sende("verwaiste", "garten").andExpect(redirectedUrl("/cron.html"));
        when(security.ifGranted("root")).thenReturn(true);
        zeige("").andExpect(model().attribute("verwaiste", List.of(a, b))).andExpect(model().attribute("verwaisteZeigen", true));
        sende("verwaiste", "garten", "ausblenden", "true");
        zeige("").andExpect(model().attribute("verwaisteZeigen", false));
    }

    @Test
    void speichertUndPlantNeu() throws Exception {
        assertThat(meldung(sende("speichern", "garten", "ausdruck", "0 7 * * *")).text()).isEqualTo("Cron wurde gespeichert und neu geplant");
        assertThat(garten.getCronExpression()).isEqualTo("0 7 * * *");
        InOrder reihe = inOrder(controller);
        reihe.verify(controller).save(garten);
        reihe.verify(controller).unschedule(garten);
        reihe.verify(controller).schedule(garten);

        garten.setEnabled(false);
        sende("speichern", "garten", "ausdruck", "0 8 * * *");
        verify(controller, times(1)).schedule(any()); // a job that is off stays off
    }

    @ParameterizedTest
    @CsvSource({"'', Wert ist nicht gesetzt", "jeden Tag, Wert ist nicht gültig", "0 0 7 * * *, Wert ist nicht gültig"})
    void ungueltigerAusdruckWirdNichtGespeichert(String ausdruck, String fehler) throws Exception {
        sende("speichern", "garten", "ausdruck", ausdruck).andExpect(status().isOk()).andExpect(model().attribute("fehler", fehler))
                .andExpect(model().attribute("ausdruck", ausdruck));
        assertThat(garten.getCronExpression()).isEqualTo("5 6 * * *");
        verify(controller, never()).save(any());
    }

    @Test
    void dialogZeigtDieNaechstenLaeufeDesGetipptenAusdrucks() throws Exception {
        zeige("?bearbeiten=GiessenCron&mandat=garten").andExpect(model().attribute("ausdruck", "5 6 * * *"));
        var model = zeige("?bearbeiten=GiessenCron&mandat=garten&ausdruck=30 9 * * *").andReturn().getModelAndView().getModel();
        assertThat((List<?>) model.get("naechste")).hasSize(5).allMatch(t -> t.toString().contains("09:30"));
        zeige("?bearbeiten=GiessenCron&mandat=garten&ausdruck=30 9").andExpect(model().attribute("fehler", "Wert ist nicht gültig"));
        assertThat(garten.getCronExpression()).isEqualTo("5 6 * * *");
    }

    @Test
    void schalterSetzenDenGezeigtenStand() throws Exception {
        for (int i = 0; i < 2; i++) { // the second click of a double click changes nothing
            sende("aktiv", "garten").andExpect(redirectedUrl("/cron.html"));
            assertThat(garten.isEnabled()).isFalse();
        }
        verify(controller, times(1)).unschedule(garten);
        sende("aktiv", "garten", "an", "true");
        assertThat(garten.isEnabled()).isTrue();
        verify(controller).schedule(garten);

        sende("autostart", "garten", "an", "true");
        sende("autostart", "garten", "an", "true");
        assertThat(garten.isStartup()).isTrue();
        verify(controller, times(3)).save(garten);
    }

    @Test
    void startenVonHand() throws Exception {
        assertThat(meldung(sende("starten", "garten")).text()).isEqualTo("Der Cron Job 'Giessen' wurde manuell gestartet");
        verify(controller).trigger("GiessenCron", "garten");
        doThrow(new IllegalStateException("not planned")).when(controller).trigger(any(), any());
        assertThat(meldung(sende("starten", "garten")).fehler()).isTrue();
    }

    /** Same answers as the predictor of the library, and an answer where that one searches for ever. */
    @ParameterizedTest
    @ValueSource(strings = {"* * * * *", "*/5 * * * *", "0 5 * * *|8 10 * * *", "59 11 * * 1-5", "15 4 L * *", "30 2 * * Sun"})
    void naechsteLaeufeWieDieBibliothek(String ausdruck) {
        List<Date> laeufe = CronSeite.laeufe(ausdruck, 3);
        Predictor bibliothek = new Predictor(ausdruck, laeufe.getFirst().getTime() - 60_000);
        assertThat(laeufe).containsExactly(bibliothek.nextMatchingDate(), bibliothek.nextMatchingDate(), bibliothek.nextMatchingDate());
        assertThat(new Predictor(ausdruck).nextMatchingDate()).isCloseTo(laeufe.getFirst(), 60_000);
    }

    @Test
    void ausdruckOhneLaufAntwortetTrotzdem() {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThat(CronSeite.laeufe("0 0 31 2 *", 5)).isEmpty());
        garten.setCronExpression("0 0 31 2 *");
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThat(zeilen().getFirst().naechster()).isNull());
        garten.setCronExpression("5 6 * * *");
        garten.setEnabled(false);
        assertThatCode(() -> assertThat(zeilen().getFirst().naechster()).isNull()).doesNotThrowAnyException();
    }
}
