/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.table;

import jakarta.faces.component.UIData;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

/**
 * Die Anzeige-Steuerung ohne Faces-Kontext: Sichtbarkeiten, Breiten und Profile rechnen allein
 * auf dem Stand. Das ist kein Zufall, sondern die Bedingung dafuer, dass sie hier ueberhaupt
 * pruefbar ist — alles, was eine Seite von {@link TableSettings} sieht, laeuft ueber genau diese
 * Methoden.
 *
 * @author info@plaintext.ch
 * @since 2026
 */
class TableSettingsTest {

    private static final List<TableColumn> COLUMNS = List.of(
            new TableColumn("name", "Name", 160),
            new TableColumn("team", "TeamKey", 110),
            new TableColumn("extra", "Extra", 200, false));

    private TableStateStore store;

    private TableSettings anzeige;

    @BeforeEach
    void setUp() {
        store = Mockito.mock(TableStateStore.class);
        Mockito.when(store.load(any())).thenReturn(new TableState());
        anzeige = new TableSettings("testpage", true);
        anzeige.init(store, COLUMNS);
    }

    @Test
    @DisplayName("Vorgaben greifen, solange nichts verstellt ist — und das Standardprofil entsteht sofort")
    void vorgabenUndStandardprofil() {
        assertThat(anzeige.isVisible("name")).isTrue();
        assertThat(anzeige.isVisible("extra")).isFalse();
        assertThat(anzeige.getVisibleColumns()).containsExactly("name", "team");
        assertThat(anzeige.getSelectedProfile()).isEqualTo(TableSettings.PROFILE_DEFAULT);
        assertThat(anzeige.getState().getProfiles()).containsKey(TableSettings.PROFILE_DEFAULT);
    }

    @Test
    @DisplayName("Ohne Ablage bleibt die Bedienung nutzbar, nur das Speichern setzt aus")
    void ohneAblageBedienbar() {
        TableSettings frei = new TableSettings("testpage", true);
        frei.init(null, COLUMNS);

        frei.alleSpaltenEin();

        assertThat(frei.getVisibleColumns()).containsExactly("name", "team", "extra");
    }

    @Test
    @DisplayName("Breitenstil kommt aus dem Stand, sonst aus der Vorgabe; die Summe folgt den sichtbaren Spalten")
    void breitenUndSumme() {
        assertThat(anzeige.widthStyle("name")).isEqualTo("width:180px;");   // 160 x 1.3 - 28 Innenabstand (Karte 3044)
        assertThat(anzeige.spaltenSumme()).isEqualTo(295);   // 180 + 115, extra ist aus

        anzeige.getState().getColumnWidths().put("name", "300px");
        assertThat(anzeige.widthStyle("name")).isEqualTo("width:300px;");
        assertThat(anzeige.spaltenSumme()).isEqualTo(415);
        assertThat(anzeige.getTabellenBreite()).isEqualTo("width: 415px;");

        anzeige.setVisibleColumns(List.of("name", "team", "extra"));
        assertThat(anzeige.spaltenSumme()).isEqualTo(647);   // 300 + 115 + 232
    }

    @Test
    @DisplayName("Eine Seite ohne Breiten liefert leere Stile und keine Tabellenbreite")
    void ohneBreitenKeineStile() {
        TableSettings ohne = new TableSettings("andereseite", false);
        ohne.init(store, COLUMNS);
        assertThat(ohne.widthStyle("name")).isEmpty();
        assertThat(ohne.getTabellenBreite()).isEmpty();
    }

    @Test
    @DisplayName("Profil anlegen, umstellen, zurueckwechseln: der Stand folgt dem Profil")
    void profileWechseln() {
        // Stand einrichten und als "Breit" sichern
        anzeige.getState().getColumnWidths().put("name", "500px");
        anzeige.setNewProfileName("Breit");
        anzeige.createProfile();
        assertThat(anzeige.getProfileNames()).containsExactly("Breit", TableSettings.PROFILE_DEFAULT);

        // Anders einrichten — landet im aktiven Profil "Breit"
        anzeige.getState().getColumnWidths().put("name", "80px");
        anzeige.persist();

        // Das Standardprofil hat noch die Vorgabenbreite (kein name-Eintrag)
        anzeige.setSelectedProfile(TableSettings.PROFILE_DEFAULT);
        anzeige.onProfileSelected();
        assertThat(anzeige.getState().getColumnWidths()).doesNotContainKey("name");

        // Zurueck zu "Breit": die 80px von der letzten Aenderung stehen drin
        anzeige.setSelectedProfile("Breit");
        anzeige.onProfileSelected();
        assertThat(anzeige.getState().getColumnWidths()).containsEntry("name", "80px");
    }

    @Test
    @DisplayName("Ein Profilname wird nicht zweimal vergeben")
    void profilnameNurEinmal() {
        anzeige.setNewProfileName("Breit");
        anzeige.createProfile();
        anzeige.setNewProfileName("Breit");
        anzeige.createProfile();

        assertThat(anzeige.getProfileNames()).containsExactly("Breit", TableSettings.PROFILE_DEFAULT);
    }

    @Test
    @DisplayName("Profil loeschen behaelt den Arbeitsstand und waehlt wieder ein Profil")
    void profilLoeschen() {
        anzeige.setNewProfileName("Weg");
        anzeige.createProfile();
        anzeige.deleteProfile();
        assertThat(anzeige.getProfileNames()).containsExactly(TableSettings.PROFILE_DEFAULT);
        assertThat(anzeige.getSelectedProfile()).isEqualTo(TableSettings.PROFILE_DEFAULT);
    }

    @Test
    @DisplayName("Kopftext wird auf den Spaltenschluessel zurueckgerechnet, unbekannte Koepfe verwerfen")
    void kopftextZuordnung() {
        assertThat(anzeige.keyFromHeader("Name")).isEqualTo("name");
        assertThat(anzeige.keyFromHeader("  teamkey ")).isEqualTo("team");
        assertThat(anzeige.keyFromHeader("Gibtsnicht")).isNull();
        assertThat(anzeige.keyFromHeader(null)).isNull();
    }

    @Test
    @DisplayName("Karte 1904: uebersetzte Kopftexte (EN) finden die Spalte ueber das uebersetzte Label")
    void uebersetzterKopftext() {
        // Ohne Faces und ohne Uebersetzer: nur das deutsche Label trifft (Verhalten wie bisher).
        assertThat(anzeige.keyFromHeader("Team key")).isNull();

        anzeige.setUebersetzer(label -> "TeamKey".equals(label) ? "Team key" : label);
        assertThat(anzeige.keyFromHeader("Team key")).isEqualTo("team");
        assertThat(anzeige.keyFromHeader("TeamKey")).isEqualTo("team");
        assertThat(anzeige.keyFromHeader("Gibtsnicht")).isNull();

        anzeige.setUebersetzer(label -> null); // keine Uebersetzung vorhanden
        assertThat(anzeige.keyFromHeader("Team key")).isNull();
    }

    @Test
    @DisplayName("Jede Aenderung landet in der Ablage — unter dem Seitenschluessel")
    void persistiertUnterSeite() {
        anzeige.persist();
        Mockito.verify(store, Mockito.atLeastOnce()).save(eq("testpage"), any(TableState.class));
    }

    @Test
    @DisplayName("Ereignis-Differenzierung: beide Felder im Request — reorder nimmt _values, colReorder nimmt columnOrder, sonst nichts")
    void ereignisDifferenziertBeideFelder() {
        // Karte 1853: PF schickt _values der orderList UND columnOrder der Tabelle bei jedem
        // Submit mit (die orderList liegt im selben Formular). Nur das Behavior-Event sagt,
        // welche Reihenfolge gemeint ist — Feld-Reihenfolge entscheidet nicht mehr.
        UIData data = tabelleMitZweiSpalten();
        Map<String, String[]> values = Map.of("fm:anz:reihenfolge_values", new String[] {"team", "name"});
        Map<String, String> params = Map.of(
                "jakarta.faces.behavior.event", "reorder",
                "fm:tbl_columnOrder", "fm:tbl:j_idt1,fm:tbl:j_idt2");

        FacesContext faces1 = facesMit(params, values);
        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(faces1);

            anzeige.reihenfolgeAnwenden(data);
            assertThat(anzeige.getState().getColumnOrder()).containsExactly("team", "name", "extra");
        }

        // colReorder: columnOrder (Kopf, neu) gewinnt gegen _values (Panel, alt = Stand).
        TableSettings zweite = new TableSettings("testpage", true);
        zweite.init(store, COLUMNS);
        Map<String, String> params2 = Map.of(
                "jakarta.faces.behavior.event", "colReorder",
                "fm:tbl_columnOrder", "fm:tbl:j_idt2,fm:tbl:j_idt1");
        Map<String, String[]> values2 = Map.of("fm:anz:reihenfolge_values", new String[] {"name", "team"});

        FacesContext faces2 = facesMit(params2, values2);
        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(faces2);

            zweite.reihenfolgeAnwenden(data);
            assertThat(zweite.getState().getColumnOrder()).containsExactly("team", "name", "extra");
        }

        // Ohne Behavior-Event (normaler Formular-Submit): nichts uebernehmen, nichts speichern.
        TableStateStore store3 = Mockito.mock(TableStateStore.class);
        Mockito.when(store3.load(any())).thenReturn(new TableState());
        TableSettings dritte = new TableSettings("testpage", true);
        dritte.init(store3, COLUMNS);
        Map<String, String> params3 = Map.of("fm:tbl_columnOrder", "fm:tbl:j_idt2,fm:tbl:j_idt1");
        Map<String, String[]> values3 = Map.of("fm:anz:reihenfolge_values", new String[] {"team", "name"});

        FacesContext faces3 = facesMit(params3, values3);
        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(faces3);

            Mockito.clearInvocations(store3);   // init() legt das Standardprofil ab — nicht zaehlen
            dritte.reihenfolgeAnwenden(data);
            assertThat(dritte.getState().getColumnOrder()).isNull();
            Mockito.verify(store3, Mockito.never()).save(eq("testpage"), any(TableState.class));
        }
    }

    private UIData tabelleMitZweiSpalten() {
        UIData data = Mockito.mock(UIData.class);
        org.primefaces.component.column.Column col1 = Mockito.mock(org.primefaces.component.column.Column.class);
        org.primefaces.component.column.Column col2 = Mockito.mock(org.primefaces.component.column.Column.class);
        Mockito.when(col1.getHeaderText()).thenReturn("Name");
        Mockito.when(col2.getHeaderText()).thenReturn("TeamKey");
        List<jakarta.faces.component.UIComponent> kinder = new java.util.ArrayList<>(java.util.List.of(col1, col2));
        Mockito.when(data.getChildren()).thenReturn(kinder);
        Mockito.when(data.getClientId(any())).thenReturn("fm:tbl");
        Mockito.when(col1.getClientId(any())).thenReturn("fm:tbl:j_idt1");
        Mockito.when(col2.getClientId(any())).thenReturn("fm:tbl:j_idt2");
        return data;
    }

    private FacesContext facesMit(Map<String, String> params, Map<String, String[]> values) {
        FacesContext faces = Mockito.mock(FacesContext.class);
        ExternalContext ext = Mockito.mock(ExternalContext.class);
        Mockito.when(faces.getExternalContext()).thenReturn(ext);
        Mockito.when(ext.getRequestParameterMap()).thenReturn(params);
        Mockito.when(ext.getRequestParameterValuesMap()).thenReturn(values);
        return faces;
    }

    @Test
    @DisplayName("Karte 1904: breite(key) liefert gespeicherte Breite, sonst skalierte Vorgabe, ohne Breiten null")
    void breiteFuerDasWidthAttribut() {
        TableSettings mit = new TableSettings("t1904", true);
        mit.init(null, java.util.List.of(new TableColumn("a", "A", 120), new TableColumn("b", "B", 0)));
        // breite() und widthStyle liefern bei einer Vorgabe dieselbe Breite
        String ausWidthStyle = mit.widthStyle("a").replace("width:", "").replace(";", "");
        org.junit.jupiter.api.Assertions.assertEquals(ausWidthStyle, mit.breite("a"));
        org.junit.jupiter.api.Assertions.assertNull(mit.breite("b"));
        // eine gespeicherte Breite kommt unskaliert zurueck
        mit.getState().getColumnWidths().put("a", "200px");
        org.junit.jupiter.api.Assertions.assertEquals("200px", mit.breite("a"));
        TableSettings ohne = new TableSettings("t1904b", false);
        ohne.init(null, java.util.List.of(new TableColumn("a", "A", 120)));
        org.junit.jupiter.api.Assertions.assertNull(ohne.breite("a"));
    }

    @Test
    @DisplayName("Dreifach-Schalter: anpassen -> Verschieben -> Vergroessern -> anpassen, NIE gespeichert (Daniel 15.11.)")
    void modusRotiertUndPersistiert() {
        Mockito.clearInvocations(store);   // init() legt das Standardprofil ab — nicht zaehlen
        assertThat(anzeige.getModus()).isZero();   // Start je Anmeldung: neutral = Anpassen
        assertThat(anzeige.isVerschiebenAktiv()).isFalse();

        anzeige.modusWechseln();
        assertThat(anzeige.getModus()).isEqualTo(1);
        assertThat(anzeige.isVerschiebenAktiv()).isTrue();
        assertThat(anzeige.isGroesseAendernAktiv()).isFalse();   // Karte 2333: Griff nur im Modus Vergroessern

        anzeige.modusWechseln();
        assertThat(anzeige.getModus()).isEqualTo(2);
        assertThat(anzeige.isVerschiebenAktiv()).isFalse();
        assertThat(anzeige.isGroesseAendernAktiv()).isTrue();

        anzeige.modusWechseln();
        assertThat(anzeige.getModus()).isZero();

        // Der Modus geht nicht in den Stand: kein persist() beim Wechsel.
        Mockito.verify(store, Mockito.never()).save(eq("testpage"), any(TableState.class));
    }

    @Test
    @DisplayName("Modus-Label und -Icon folgen dem Zustand")
    void modusLabelUndIcon() {
        assertThat(anzeige.getModusLabel()).isEqualTo(anzeige.text("modus.anpassen"));
        assertThat(anzeige.getModusIcon()).isEqualTo("pi pi-sliders-h");
        anzeige.modusWechseln();
        assertThat(anzeige.getModusLabel()).isEqualTo(anzeige.text("modus.verschieben"));
        assertThat(anzeige.getModusIcon()).isEqualTo("pi pi-arrow-right-arrow-left");
        anzeige.modusWechseln();
        assertThat(anzeige.getModusLabel()).isEqualTo(anzeige.text("modus.vergroessern"));
        assertThat(anzeige.getModusIcon()).isEqualTo("pi pi-arrows-h");
    }

    @Test
    @DisplayName("Runde 7: Modus Verschieben hat ein eigenes Symbol, Resize kein erfundenes")
    void modusIconsExistieren() {
        anzeige.modusWechseln();   // 0 -> 1 Verschieben
        assertThat(anzeige.getModusIcon()).isEqualTo("pi pi-arrow-right-arrow-left");
        assertThat(anzeige.text("modus.anpassen")).isEqualTo("Anpassen");
    }

    @Test
    @DisplayName("Karte 2333: Verbreitern-Griff nur im Modus Vergroessern, Verschieben nur im Modus Verschieben")
    void griffeJeModus() {
        TableSettings mitBreiten = new TableSettings("griffe", true);
        assertThat(mitBreiten.isGroesseAendernAktiv()).isFalse();
        assertThat(mitBreiten.isVerschiebenAktiv()).isFalse();
        mitBreiten.modusWechseln();   // Verschieben
        assertThat(mitBreiten.isVerschiebenAktiv()).isTrue();
        assertThat(mitBreiten.isGroesseAendernAktiv()).isFalse();
        mitBreiten.modusWechseln();   // Vergroessern
        assertThat(mitBreiten.isVerschiebenAktiv()).isFalse();
        assertThat(mitBreiten.isGroesseAendernAktiv()).isTrue();

        TableSettings ohneBreiten = new TableSettings("griffe", false);
        ohneBreiten.modusWechseln();
        ohneBreiten.modusWechseln();
        assertThat(ohneBreiten.isGroesseAendernAktiv()).isFalse();
    }

    @Test
    @DisplayName("Karte 2333: scheitert das Speichern, faellt der Altbestand weg und die neuen Werte werden gespeichert")
    void speichernScheitertAltbestandFaelltWeg() {
        TableStateStore ablage = Mockito.mock(TableStateStore.class);
        TableState alt = new TableState();
        alt.getProfiles().put("Alt", new TableColumnProfile());
        alt.setActiveProfile("Alt");
        Mockito.when(ablage.load(Mockito.any(), Mockito.any())).thenReturn(alt);
        TableSettings a = new TableSettings("kaputt", true);
        a.init(ablage, anzeige.getColumns());
        a.getState().getProfiles().put("Uralt", new TableColumnProfile());
        Mockito.doThrow(new IllegalStateException("kaputt")).doNothing().when(ablage).save(Mockito.any(), Mockito.any());

        a.getState().getColumnWidths().put("name", "200px");
        a.persist();

        assertThat(a.getState().getProfiles()).containsOnlyKeys("Alt");
        assertThat(a.getState().getProfiles().get("Alt").getColumnWidths()).containsEntry("name", "200px");
        Mockito.verify(ablage, Mockito.times(2)).save(Mockito.eq("kaputt"), Mockito.any());
    }

    @Test
    @DisplayName("Karte 2333: ein unlesbarer Stand sperrt die Seite nicht")
    void ladenScheitertFrischerStand() {
        TableStateStore ablage = Mockito.mock(TableStateStore.class);
        Mockito.when(ablage.load(Mockito.any(), Mockito.any())).thenThrow(new IllegalStateException("kaputt"));
        TableSettings a = new TableSettings("kaputt", true);
        a.init(ablage, anzeige.getColumns());
        assertThat(a.getSelectedProfile()).isEqualTo(TableSettings.PROFILE_DEFAULT);
    }

    @Test
    @DisplayName("Karte 2333: gezogene Hoehe der Spaltenliste wird gespeichert, Unsinn verworfen")
    void listenHoehe() {
        assertThat(anzeige.getListenHoehe()).isNull();
        anzeige.listenHoeheSetzen("abc");
        anzeige.listenHoeheSetzen("20");
        anzeige.listenHoeheSetzen(null);
        assertThat(anzeige.getListenHoehe()).isNull();
        anzeige.listenHoeheSetzen(" 340 ");
        assertThat(anzeige.getListenHoehe()).isEqualTo(340);
    }

    @Test
    @DisplayName("text(): Bundle-Aufloesung mit Locale, Fallback ohne Faces-Kontext")
    void textAusBundle() {
        assertThat(anzeige.text("meldung.reihenfolgeGeaendert")).isEqualTo("Spaltenreihenfolge wurde geändert.");
        assertThat(anzeige.text("meldung.breiteGespeichert")).isEqualTo("Spaltenbreite wurde gespeichert.");
        assertThat(anzeige.text("gibts.nicht")).isEqualTo("gibts.nicht");   // Fallback: der Schluessel
    }

    @Test
    @DisplayName("bundle(): liefert das Bundle in der Benutzer-Sprache (en), nicht der ViewRoot-Locale (de)")
    void bundleBenutzerSprache() {
        FacesContext faces = Mockito.mock(FacesContext.class);
        jakarta.faces.application.Application app = Mockito.mock(jakarta.faces.application.Application.class);
        jakarta.faces.component.UIViewRoot viewRoot = Mockito.mock(jakarta.faces.component.UIViewRoot.class);
        Mockito.when(faces.getApplication()).thenReturn(app);
        Mockito.when(faces.getViewRoot()).thenReturn(viewRoot);
        Mockito.when(viewRoot.getLocale()).thenReturn(Locale.GERMAN);
        Mockito.when(app.evaluateExpressionGet(faces, "#{userPreferencesBackingBean.language}", String.class))
                .thenReturn("en");

        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(faces);
            assertThat(TableSettingsTexte.bundle().getString("modus.anpassen")).isEqualTo("Adjust");
        }
    }

    @Test
    @DisplayName("text(): Benutzer-Sprache (userPreferences.language=en) hat Vorrang vor ViewRoot de")
    void textBenutzerSpracheVorViewRoot() {
        FacesContext faces = Mockito.mock(FacesContext.class);
        jakarta.faces.application.Application app = Mockito.mock(jakarta.faces.application.Application.class);
        jakarta.faces.component.UIViewRoot viewRoot = Mockito.mock(jakarta.faces.component.UIViewRoot.class);
        Mockito.when(faces.getApplication()).thenReturn(app);
        Mockito.when(faces.getViewRoot()).thenReturn(viewRoot);
        Mockito.when(viewRoot.getLocale()).thenReturn(Locale.GERMAN);
        Mockito.when(app.evaluateExpressionGet(faces, "#{userPreferencesBackingBean.language}", String.class))
                .thenReturn("en");

        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(faces);
            assertThat(TableSettingsTexte.text("modus.anpassen")).isEqualTo("Adjust");
            assertThat(TableSettingsTexte.text("meldung.reihenfolgeGeaendert")).isEqualTo("Column order changed.");
        }
    }

    // ── Karte 2097: Wrap-Binding request-gebunden ───────────────────────────

    private static FacesContext request() {
        FacesContext faces = Mockito.mock(FacesContext.class);
        Mockito.when(faces.getAttributes()).thenReturn(new java.util.HashMap<>());
        return faces;
    }

    @Test
    @DisplayName("Karte 2097: in Request 1 gesetzt - Request 2 sieht die Komponente nicht (JSF1104)")
    void reihenfolgeZielUeberlebtKeinenRequest() {
        jakarta.faces.component.UIComponent wrap = Mockito.mock(jakarta.faces.component.UIComponent.class);
        FacesContext request1 = request();
        FacesContext request2 = request();
        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(request1);
            anzeige.setReihenfolgeZiel(wrap);

            holder.when(FacesContext::getCurrentInstance).thenReturn(request2);
            assertThat(anzeige.getReihenfolgeZiel()).isNull();
            assertThat(anzeige.getReihenfolgeZielClientId()).isEmpty();
        }
        assertThat(anzeige.getReihenfolgeZiel()).isNull();   // ohne FacesContext
    }

    @Test
    @DisplayName("Karte 2097: im selben Request liefert der Getter die Komponente und ihre ClientId")
    void reihenfolgeZielImSelbenRequest() {
        jakarta.faces.component.UIComponent wrap = Mockito.mock(jakarta.faces.component.UIComponent.class);
        Mockito.when(wrap.getClientId()).thenReturn("fm:anz-bereich");
        FacesContext request = request();
        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(request);
            anzeige.setReihenfolgeZiel(wrap);

            assertThat(anzeige.getReihenfolgeZiel()).isSameAs(wrap);
            assertThat(anzeige.getReihenfolgeZielClientId()).isEqualTo("fm:anz-bereich");
        }
    }

    @Test
    @DisplayName("Karte 2097: zwei TableSettings im selben Request kommen sich nicht in die Quere")
    void zweiBereicheImSelbenRequest() {
        TableSettings zweite = new TableSettings("testpage", true);
        zweite.init(store, COLUMNS);
        jakarta.faces.component.UIComponent wrapA = Mockito.mock(jakarta.faces.component.UIComponent.class);
        jakarta.faces.component.UIComponent wrapB = Mockito.mock(jakarta.faces.component.UIComponent.class);
        FacesContext request = request();
        try (MockedStatic<FacesContext> holder = mockStatic(FacesContext.class)) {
            holder.when(FacesContext::getCurrentInstance).thenReturn(request);
            anzeige.setReihenfolgeZiel(wrapA);
            zweite.setReihenfolgeZiel(wrapB);

            assertThat(anzeige.getReihenfolgeZiel()).isSameAs(wrapA);
            assertThat(zweite.getReihenfolgeZiel()).isSameAs(wrapB);
        }
    }

    @Test
    @DisplayName("Ausgelagerte Rechnungen: from/to verschiebt (verteilen ist mit Karte 2160 weggefallen)")
    void ausgelagerteRechnungen() {
        org.primefaces.event.ReorderEvent event = Mockito.mock(org.primefaces.event.ReorderEvent.class);
        Mockito.when(event.getFromIndex()).thenReturn(2);
        Mockito.when(event.getToIndex()).thenReturn(0);
        assertThat(TableKomponenten.verschoben(java.util.List.of("x", "y", "z"), event)).containsExactly("z", "x", "y");
        Mockito.when(event.getToIndex()).thenReturn(2);
        assertThat(TableKomponenten.verschoben(java.util.List.of("x", "y", "z"), event)).isEmpty();
    }
}
