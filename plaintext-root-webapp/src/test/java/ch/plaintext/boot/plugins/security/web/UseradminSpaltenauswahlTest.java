/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyRememberMeRepository;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.table.TableState;
import ch.plaintext.boot.table.TableStateStore;
import jakarta.faces.model.SelectItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Request by Daniel, 25.08.2026: "I would also like a selection with a checkbox at the top, so that
 * the choice of columns can be saved per user. Whenever you open that up and make the
 * column selection, it should be saved."
 *
 * <p>Since Karte 1077 the selection lives in the shared table state ({@link TableStateStore},
 * per user and tenant) instead of {@code UserPreference.tabellenSpalten}; the fallback to the
 * old storage is the store's business and is tested there
 * ({@code UserPreferenceTableStateStoreTest}).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UseradminSpaltenauswahlTest {

    @Mock private MyUserRepository repo;
    @Mock private PlaintextSecurity plaintextSecurity;
    @Mock private MyRememberMeRepository rememberMeRepo;
    @Mock private TableStateStore store;

    private MyUserBackingBean bean;

    private static MyUserEntity user(long id, String name, String mandat) {
        MyUserEntity u = new MyUserEntity();
        u.setId(id);
        u.setUsername(name);
        if (mandat != null) {
            u.setMandat(mandat);
        }
        return u;
    }

    /** A stored state in which exactly the named columns are visible and all others hidden. */
    private static TableState stand(List<String> sichtbar) {
        TableState state = new TableState();
        for (String key : List.of("id", "username", "vorname", "nachname", "mandat", "startpage", "sperre", "remember", "impersonate")) {
            state.getColumnVisible().put(key, sichtbar.contains(key));
        }
        return state;
    }

    @BeforeEach
    void setUp() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        when(repo.findAll()).thenReturn(List.of(
                user(1L, "a@x.ch", "plaintext"),
                user(2L, "b@x.ch", "trimstein"),
                user(3L, "c@x.ch", "plaintext"),
                user(4L, "ohne@x.ch", null)));
        when(store.load(anyString(), anyList())).thenReturn(new TableState());
        bean = new MyUserBackingBean(null, repo, null, rememberMeRepo, plaintextSecurity,
                null, null, null, store, null, null);
    }

    // ------------------------------------------------------------- Default setting / loading

    @Test
    @DisplayName("Ohne gespeicherte Auswahl gilt die Voreinstellung - der bisherige Bestand")
    void ohneGespeichertesGiltDieVoreinstellung() {
        bean.init();

        assertThat(bean.getAnzeige().getVisibleColumns())
                .contains("username", "mandat", "startpage", "id", "remember", "impersonate")
                .contains("vorname", "nachname", "bearbeiten");
        verify(store).load(eq(MyUserBackingBean.TABELLE), anyList());
    }

    @Test
    @DisplayName("Eine gespeicherte Auswahl wird uebernommen - Bearbeiten bleibt als Pflichtspalte")
    void gespeicherteAuswahlWirdUebernommen() {
        when(store.load(eq(MyUserBackingBean.TABELLE), anyList()))
                .thenReturn(stand(List.of("username", "mandat")));

        bean.init();

        assertThat(bean.getAnzeige().getVisibleColumns()).containsExactly("username", "mandat", "bearbeiten");
        assertThat(bean.spalteSichtbar("username")).isTrue();
        assertThat(bean.spalteSichtbar("startpage")).isFalse();
    }

    /**
     * The distinction on which such a feature otherwise founders: "never selected anything"
     * and "explicitly selected nothing" are two different things. If the empty selection were
     * treated like "never set", the full default setting would come back — the user would have
     * deselected and on the next login everything would be there again.
     */
    @Test
    @DisplayName("Eine ausdruecklich leere Auswahl bleibt leer - bis auf die Pflichtspalte")
    void leereAuswahlBleibtLeer() {
        when(store.load(eq(MyUserBackingBean.TABELLE), anyList())).thenReturn(stand(List.of()));

        bean.init();

        assertThat(bean.getAnzeige().getVisibleColumns()).containsExactly("bearbeiten");
        assertThat(bean.spalteSichtbar("username")).isFalse();
    }

    // ------------------------------------------------------------------- Saving

    @Test
    @DisplayName("Jeder Schalter im Panel speichert sofort - ohne Speichern-Knopf")
    void aenderungWirdSofortGespeichert() {
        bean.init();
        bean.getAnzeige().setVisible("id", false);
        bean.getAnzeige().setVisible("startpage", false);

        bean.getAnzeige().onSichtbarkeitGeaendert();

        ArgumentCaptor<TableState> gespeichert = ArgumentCaptor.forClass(TableState.class);
        verify(store, atLeastOnce()).save(eq(MyUserBackingBean.TABELLE), gespeichert.capture());
        TableState letzter = gespeichert.getValue();
        assertThat(letzter.getColumnVisible())
                .containsEntry("id", false)
                .containsEntry("startpage", false)
                .containsEntry("bearbeiten", true);
        assertThat(bean.spalteSichtbar("username")).isTrue();
    }

    @Test
    @DisplayName("«Alle aus» wird als solches gespeichert, nicht als Vorgabe; Bearbeiten bleibt")
    void leereAuswahlWirdGespeichert() {
        bean.init();

        bean.getAnzeige().alleSpaltenAus();

        ArgumentCaptor<TableState> gespeichert = ArgumentCaptor.forClass(TableState.class);
        verify(store, atLeastOnce()).save(eq(MyUserBackingBean.TABELLE), gespeichert.capture());
        assertThat(gespeichert.getValue().getColumnVisible())
                .containsEntry("bearbeiten", true)
                .containsEntry("username", false)
                .containsEntry("impersonate", false);
        assertThat(bean.getAnzeige().getVisibleColumns()).containsExactly("bearbeiten");
    }

    /** Karte 1904: "Bearbeiten" is the only way to open a user - a manipulated request cannot hide it. */
    @Test
    @DisplayName("Bearbeiten laesst sich nicht abschalten, auch nicht per manipuliertem Request")
    void bearbeitenIstPflicht() {
        bean.init();
        bean.getAnzeige().setVisible("bearbeiten", false);

        bean.getAnzeige().onSichtbarkeitGeaendert();

        assertThat(bean.getAnzeige().isPflichtspalte("bearbeiten")).isTrue();
        assertThat(bean.spalteSichtbar("bearbeiten")).isTrue();
    }

    @Test
    @DisplayName("Ohne Ablage wird nichts gespeichert und nichts geworfen")
    void ohneAblageKeinFehler() {
        MyUserBackingBean ohne = new MyUserBackingBean(null, repo, null, rememberMeRepo, plaintextSecurity,
                null, null, null, null, null, null);
        ohne.init();

        ohne.getAnzeige().onSichtbarkeitGeaendert();

        assertThat(ohne.getAnzeige().getVisibleColumns()).isNotEmpty();
        verify(store, never()).save(anyString(), any());
    }

    @Test
    @DisplayName("Das Panel listet jede Spalte mit ihrem Kopftext, in Tabellenreihenfolge")
    void spaltenliste() {
        bean.init();

        assertThat(bean.getAnzeige().getSpaltenReihenfolge()).containsExactly("id", "username", "vorname",
                "nachname", "mandat", "startpage", "bearbeiten", "sperre", "remember", "impersonate");
        assertThat(bean.getAnzeige().columnLabel("username")).isEqualTo("Benutzername");
        // Kopftext = Label: Breite und Reihenfolge werden ueber den Kopftext zugeordnet.
        assertThat(bean.getAnzeige().keyFromHeader("Rem.Me")).isEqualTo("remember");
    }

    // ------------------------------------------------------------------ Multiple tenant filter

    @Test
    @DisplayName("Der Mandantenfilter zeigt jeden vorkommenden Mandanten genau einmal, sortiert")
    void mandatFilterIstEindeutigUndSortiert() {
        bean.init();

        List<String> werte = bean.getMandatFilterAuswahl().stream()
                .map(i -> String.valueOf(i.getValue())).toList();

        assertThat(werte).containsExactly("", "plaintext", "trimstein");
    }

    /**
     * A user without a tenant must not become impossible to find. They get their own,
     * named entry instead of an empty box.
     */
    @Test
    @DisplayName("Benutzer ohne Mandant sind ueber einen eigenen Eintrag auffindbar")
    void ohneMandantEigenerEintrag() {
        bean.init();

        SelectItem leer = bean.getMandatFilterAuswahl().stream()
                .filter(i -> "".equals(i.getValue())).findFirst().orElseThrow();

        assertThat(leer.getLabel()).isEqualTo("(ohne Mandant)");
    }

    // --------------------------------------------------------------- Display name

    @Test
    @DisplayName("Der Anzeigename haelt auch aus, wenn nur ein Teil gesetzt ist")
    void anzeigename() {
        MyUserEntity u = new MyUserEntity();
        assertThat(u.getAnzeigename()).isEmpty();

        u.setVorname("Jerome");
        assertThat(u.getAnzeigename()).isEqualTo("Jerome");

        u.setNachname("Trimstein");
        assertThat(u.getAnzeigename()).isEqualTo("Jerome Trimstein");

        u.setVorname(null);
        assertThat(u.getAnzeigename()).isEqualTo("Trimstein");
    }
}
