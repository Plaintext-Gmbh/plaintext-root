/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.service.EntityMetadataService;
import ch.plaintext.jpa.service.EntityRegistryService;
import ch.plaintext.jpa.service.JpaEntityService;
import jakarta.persistence.Column;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Id;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.servlet.view.RedirectView;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Karte 3448: data management for Root and Admin without JSF, with the real {@link JpaEntityService} on invented records. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DatenverwaltungSeiteTest {

    enum Farbe { ROT, BLAU }

    public static class Fahrzeug { // public: JpaEntityService.createNew calls the constructor
        @Id Long id;
        String mandat;
        @Column(nullable = false) String rufname;
        String notiz;
        Integer plaetze;
        BigDecimal preis;
        Boolean aktiv;
        LocalDateTime gebaut;
        Farbe farbe;
        int raeder;
    }

    /** Same fields as an own class: only the file name tells the types apart. */
    static class Person {
        @Id Long id;
        String nachname;
    }

    static class Kind {
        @Id Long id;
        String nachname;
    }

    static class Setting {
        @Id String key;
        @Id String mandat;
        String value;
    }

    static class MyUserEntity {
        @Id Long id;
        String username;
    }

    static class DestructiveActionAudit {
        @Id Long id;
        String mandat;
    }

    static class Zugang {
        @Id Long id;
        String name;
        String apiToken;
    }

    /** The tenant query as Spring Data offers it on a repository of its own. */
    interface MitMandat extends JpaRepository<Object, Long> {
        List<Object> findByMandat(String mandat);
    }

    @Mock EntityRegistryService registry;
    @Mock PlaintextSecurity security;
    @Mock EntityManager entityManager;

    private final MockHttpSession sitzung = new MockHttpSession();
    private final Map<String, MitMandat> ablagen = new HashMap<>();
    private final Fahrzeug tlf = fahrzeug(7L, "garten", "TLF");
    private final Fahrzeug fremd = fahrzeug(8L, "teich", "Boot");
    private MockMvc root;
    private MockMvc admin;

    private static Fahrzeug fahrzeug(Long id, String mandat, String rufname) {
        Fahrzeug f = new Fahrzeug();
        f.id = id;
        f.mandat = mandat;
        f.rufname = rufname;
        f.preis = new BigDecimal("1234.567");
        f.gebaut = LocalDateTime.of(2026, 10, 6, 7, 15, 30, 123_000_000);
        f.farbe = Farbe.BLAU;
        f.raeder = 6;
        return f;
    }

    @BeforeEach
    void seiten() {
        List<EntityDescriptor> arten = new ArrayList<>();
        for (Class<?> klasse : List.of(Fahrzeug.class, Person.class, Kind.class, Setting.class, MyUserEntity.class, DestructiveActionAudit.class, Zugang.class)) {
            EntityDescriptor art = new EntityMetadataService().analyzeEntity(klasse);
            arten.add(art);
            MitMandat ablage = mock(MitMandat.class);
            ablagen.put(art.getEntityName(), ablage);
            when(registry.getEntity(art.getEntityName())).thenReturn(art);
            when(registry.getRepository(art.getEntityName())).thenReturn(ablage);
        }
        when(registry.getAllEntities()).thenReturn(arten);
        when(registry.getMandatAwareEntities()).thenReturn(List.of(arten.get(0), arten.get(5)));
        when(ablagen.get("Fahrzeug").findAll()).thenReturn(List.of(tlf, fremd));
        when(ablagen.get("Fahrzeug").findByMandat("garten")).thenReturn(List.of(tlf));
        when(security.getMandat()).thenReturn("garten");
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(true);
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        when(security.getAllowedMandate()).thenReturn(Set.of("teich", "garten"));

        MockHttpServletRequest anfrage = new MockHttpServletRequest();
        anfrage.setSession(sitzung);
        StaticListableBeanFactory leer = new StaticListableBeanFactory(Map.of());
        Tabellen tabellen = new Tabellen(leer.getBeanProvider(TableStateStore.class), leer.getBeanProvider(TableStateOwner.class), anfrage);
        JpaEntityService service = new JpaEntityService(registry, security);
        root = mvc(new RootEntitiesSeite(registry, service, security, tabellen, entityManager, TransactionOperations.withoutTransaction()));
        admin = mvc(new AdminEntitiesSeite(registry, service, security, tabellen, entityManager));
    }

    private static MockMvc mvc(Object seite) {
        return MockMvcBuilders.standaloneSetup(seite).setViewResolvers((name, sprache) -> name.startsWith("redirect:")
                ? new RedirectView(name.substring(9)) : (m, a, b) -> { }).build();
    }

    private ResultActions zeige(MockMvc seite, String abfrage) throws Exception {
        String adresse = seite == root ? "/rootentities.html" : "/adminentities.html";
        return seite.perform(get(adresse + abfrage).session(sitzung));
    }

    private ResultActions sende(MockMvc seite, String aktion, String... paare) throws Exception {
        MockHttpServletRequestBuilder p = post(seite == root ? "/rootentities.html" : "/adminentities.html").session(sitzung).param("aktion", aktion);
        for (int i = 0; i < paare.length; i += 2) {
            p.param(paare[i], paare[i + 1]);
        }
        return seite.perform(p);
    }

    private static Meldung meldung(ResultActions antwort) {
        Object flash = antwort.andReturn().getFlashMap().get("meldung");
        return (Meldung) (flash != null ? flash : antwort.andReturn().getModelAndView().getModel().get("meldung"));
    }

    @SuppressWarnings("unchecked")
    private static List<EntityFeld> felder(ResultActions antwort) {
        return (List<EntityFeld>) antwort.andReturn().getModelAndView().getModel().get("felder");
    }

    /** What a browser sends back for the open dialog, with some values changed; {@code null} takes the parameter out. */
    private String[] formular(ResultActions dialog, String... geaendert) {
        Map<String, String> werte = new HashMap<>();
        felder(dialog).stream().filter(EntityFeld::aenderbar).filter(f -> !"haken".equals(f.eingabe()) || "true".equals(f.wert()))
                .forEach(f -> werte.put("feld_" + f.name(), f.wert()));
        Map<String, Object> model = dialog.andReturn().getModelAndView().getModel();
        werte.put("stand", (String) model.get("stand"));
        werte.put("art", ((EntityDescriptor) model.get("art")).getEntityName());
        if (model.get("eintragId") != null) {
            werte.put("id", (String) model.get("eintragId"));
        }
        for (int i = 0; i < geaendert.length; i += 2) {
            werte.put(geaendert[i], geaendert[i + 1]);
        }
        return werte.entrySet().stream().filter(e -> e.getValue() != null).flatMap(e -> java.util.stream.Stream.of(e.getKey(), e.getValue())).toArray(String[]::new);
    }

    private List<?> zeilen(ResultActions antwort) {
        return ((Tabellen.Sicht<?>) antwort.andReturn().getModelAndView().getModel().get("tabelle")).blatt().zeilen();
    }

    // ---------- show ----------

    @Test
    void ohneWahlKeineTabelleUndDieWahlBleibtInDerSitzung() throws Exception {
        zeige(root, "").andExpect(model().attributeDoesNotExist("tabelle"));
        assertThat(zeilen(zeige(root, "?art=Fahrzeug"))).hasSize(2);
        assertThat(zeilen(zeige(root, ""))).hasSize(2);
        zeige(admin, "").andExpect(model().attributeDoesNotExist("tabelle")); // each page remembers its own
        zeige(root, "?art=").andExpect(model().attributeDoesNotExist("tabelle"));
        zeige(root, "").andExpect(model().attributeDoesNotExist("tabelle"));
    }

    @Test
    void adminSiehtNurArtenUndEintraegeDesEigenenMandats() throws Exception {
        assertThat(zeilen(zeige(admin, "?art=Fahrzeug")).toString()).isEqualTo(List.of(tlf).toString());
        zeige(admin, "?art=Setting").andExpect(status().isNotFound());
        zeige(admin, "?art=Fahrzeug&bearbeiten=8").andExpect(status().isNotFound());
        zeige(root, "?art=GibtEsNicht").andExpect(status().isNotFound());
    }

    @Test
    void dieLinksDerTabelleNennenNurDieTabelle() throws Exception {
        zeige(root, "?art=Person");
        assertThat(zeilen(zeige(root, "?tabelle=rootentities-Fahrzeug&seite=1"))).hasSize(2);
        sende(root, "tabelle", "tabelle", "rootentities-Fahrzeug", "was", "sortieren", "spalte", "gebaut")
                .andExpect(redirectedUrl("/rootentities.html?art=Fahrzeug"));
        sende(admin, "tabelle", "tabelle", "adminentities-Person", "was", "sortieren", "spalte", "id").andExpect(status().isNotFound());
    }

    @Test
    void fehlerBeimLadenWirdGemeldet() throws Exception {
        when(ablagen.get("Fahrzeug").findAll()).thenThrow(new IllegalStateException("kaputt"));
        ResultActions antwort = zeige(root, "?art=Fahrzeug");
        assertThat(meldung(antwort).titel()).isEqualTo("Fehler beim Laden der Daten");
        assertThat(zeilen(antwort)).isEmpty();
    }

    // ---------- edit ----------

    @Test
    void unveraendertGespeichertAendertNichts() throws Exception {
        ResultActions dialog = zeige(root, "?art=Fahrzeug&bearbeiten=7");
        sende(root, "speichern", formular(dialog)).andExpect(redirectedUrl("/rootentities.html?art=Fahrzeug"));

        verify(entityManager).detach(tlf);
        verify(ablagen.get("Fahrzeug")).save(tlf);
        assertThat(tlf).usingRecursiveComparison().isEqualTo(fahrzeug(7L, "garten", "TLF")); // null, decimals, milliseconds, enum
    }

    @Test
    void speichertJedenTyp() throws Exception {
        ResultActions dialog = zeige(root, "?art=Fahrzeug&bearbeiten=7");
        ResultActions antwort = sende(root, "speichern", formular(dialog, "feld_mandat", "teich", "feld_rufname", "DLK", "feld_notiz", "a\r\nb",
                "feld_plaetze", "3", "feld_preis", "99.95", "feld_aktiv", "true", "feld_gebaut", "2026-12-31T10:20", "feld_raeder", "8", "feld_farbe", "ROT", "feld_id", "9"));

        assertThat(meldung(antwort).fehler()).isFalse();
        assertThat(tlf.mandat).isEqualTo("teich");
        assertThat(tlf.rufname).isEqualTo("DLK");
        assertThat(tlf.notiz).isEqualTo("a\nb");
        assertThat(tlf.plaetze).isEqualTo(3);
        assertThat(tlf.preis).isEqualByComparingTo("99.95");
        assertThat(tlf.aktiv).isTrue();
        assertThat(tlf.gebaut).isEqualTo(LocalDateTime.of(2026, 12, 31, 10, 20));
        assertThat(tlf.raeder).isEqualTo(8);
        assertThat(tlf.farbe).isEqualTo(Farbe.BLAU); // not editable here
        assertThat(tlf.id).isEqualTo(7L);
    }

    @ParameterizedTest
    @CsvSource({"feld_rufname, ''", "feld_plaetze, 1.5", "feld_preis, viel", "feld_preis, 1e999999999", "feld_preis, 1E-999999999", "feld_preis, .",
            "feld_gebaut, morgen", "feld_raeder, ''", "feld_mandat, fremd"})
    void ungueltigerWertBleibtImDialogStehen(String feld, String wert) throws Exception {
        ResultActions antwort = sende(root, "speichern", formular(zeige(root, "?art=Fahrzeug&bearbeiten=7"), "feld_notiz", "getippt", feld, wert));

        antwort.andExpect(status().isOk());
        assertThat(felder(antwort)).filteredOn(f -> f.fehler() != null).extracting(f -> "feld_" + f.name()).containsExactly(feld);
        assertThat(felder(antwort)).filteredOn(f -> "notiz".equals(f.name())).extracting(EntityFeld::wert).containsExactly("getippt");
        verify(ablagen.get("Fahrzeug"), never()).save(any());
        assertThat(tlf.notiz).isNull();
    }

    @ParameterizedTest
    @CsvSource({"1.5", "-0.25", ".5", "' 12345678901234567890.123456789 '"})
    void normaleZahlWirdGespeichert(String wert) throws Exception {
        sende(root, "speichern", formular(zeige(root, "?art=Fahrzeug&bearbeiten=7"), "feld_preis", wert));
        assertThat(tlf.preis).isEqualByComparingTo(wert.trim());
    }

    @Test
    void inzwischenGeaenderterEintragWirdNichtUeberschrieben() throws Exception {
        String[] formular = formular(zeige(root, "?art=Fahrzeug&bearbeiten=7"), "feld_rufname", "DLK");
        tlf.notiz = "von jemand anderem";
        assertThat(meldung(sende(root, "speichern", formular)).text()).startsWith("Der Eintrag wurde inzwischen geändert");
        verify(ablagen.get("Fahrzeug"), never()).save(any());
    }

    @Test
    void scheitertDasSpeichernBleibtDerDialogOffen() throws Exception {
        when(ablagen.get("Fahrzeug").save(any())).thenThrow(new IllegalStateException("kaputt"));
        ResultActions antwort = sende(root, "speichern", formular(zeige(root, "?art=Fahrzeug&bearbeiten=7"), "feld_rufname", "DLK"));
        assertThat(meldung(antwort).titel()).isEqualTo("Fehler beim Speichern");
        assertThat(felder(antwort)).extracting(EntityFeld::wert).contains("DLK");
    }

    @Test
    void neuerEintragGehoertDemMandatDerSitzung() throws Exception {
        sende(root, "speichern", formular(zeige(root, "?art=Fahrzeug&dialog=neu"), "feld_rufname", "MTF"));
        verify(ablagen.get("Fahrzeug")).save(org.mockito.ArgumentMatchers.argThat(f -> ((Fahrzeug) f).id == null
                && "garten".equals(((Fahrzeug) f).mandat) && "MTF".equals(((Fahrzeug) f).rufname)));
    }

    @Test
    void adminSpeichertNurImEigenenMandat() throws Exception {
        String[] eigenes = formular(zeige(admin, "?art=Fahrzeug&bearbeiten=7"));
        sende(admin, "speichern", formular(zeige(admin, "?art=Fahrzeug&bearbeiten=7"), "id", "8")).andExpect(status().isNotFound());
        ResultActions fremdesMandat = sende(admin, "speichern", formular(zeige(admin, "?art=Fahrzeug&bearbeiten=7"), "feld_mandat", "teich"));
        assertThat(felder(fremdesMandat)).filteredOn(f -> f.fehler() != null).extracting(EntityFeld::name).containsExactly("mandat");
        verify(ablagen.get("Fahrzeug"), never()).save(any());

        sende(admin, "speichern", formular(zeige(admin, "?art=Fahrzeug&bearbeiten=7"), "feld_mandat", ""));
        assertThat(tlf.mandat).as("forced by the server").isEqualTo("garten");
        assertThat(eigenes).contains("garten");

        when(security.ifGranted("ROLE_root")).thenReturn(true);
        sende(admin, "speichern", formular(zeige(admin, "?art=Fahrzeug&bearbeiten=7"), "feld_mandat", "teich"));
        assertThat(tlf.mandat).as("ROOT may set it").isEqualTo("teich");
    }

    // ---------- delete ----------

    @Test
    void loeschtNurWasDiePersonSieht() throws Exception {
        sende(admin, "loeschen", "art", "Fahrzeug", "id", "8").andExpect(status().isNotFound());
        verify(ablagen.get("Fahrzeug"), never()).deleteById(any());

        assertThat(meldung(sende(admin, "loeschen", "art", "Fahrzeug", "id", "7")).fehler()).isFalse();
        verify(ablagen.get("Fahrzeug")).deleteById(7L);
        when(ablagen.get("Fahrzeug").findByMandat("garten")).thenReturn(List.of()); // second click
        sende(admin, "loeschen", "art", "Fahrzeug", "id", "7").andExpect(status().isNotFound());
        verify(ablagen.get("Fahrzeug")).deleteById(any());
    }

    // ---------- protected types ----------

    @ParameterizedTest
    @CsvSource({"MyUserEntity, Benutzerkonten lassen sich hier nur lesen", "DestructiveActionAudit, Audit-Log ist anhängend"})
    void nurLesen(String art, String titel) throws Exception {
        MyUserEntity konto = new MyUserEntity();
        konto.id = 1L;
        DestructiveActionAudit audit = new DestructiveActionAudit();
        audit.id = 1L;
        when(ablagen.get(art).findAll()).thenReturn(List.of("MyUserEntity".equals(art) ? konto : audit));

        assertThat(zeilen(zeige(root, "?art=" + art).andExpect(model().attribute("nurLesen", true)))).hasSize(1);
        for (ResultActions antwort : List.of(zeige(root, "?art=" + art + "&dialog=neu"), zeige(root, "?art=" + art + "&bearbeiten=1"),
                sende(root, "speichern", "art", art, "stand", "x"), sende(root, "speichern", "art", art, "id", "1", "stand", "x"),
                sende(root, "loeschen", "art", art, "id", "1"))) {
            assertThat(meldung(antwort).titel()).isEqualTo(titel);
        }
        verify(ablagen.get(art), never()).save(any());
        verify(ablagen.get(art), never()).deleteById(any());
    }

    private Setting einstellung(String key, String mandat, String value) {
        Setting s = new Setting();
        s.key = key;
        s.mandat = mandat;
        s.value = value;
        return s;
    }

    @Test
    void einstellungZeigtIhrenWertNurWoDerSchluesselEsErlaubt() throws Exception {
        Setting offen = einstellung("mail.host", "garten", "a");
        Setting anderesMandat = einstellung("mail.host", "teich", "b");
        Setting verborgen = einstellung("mail.passwort", "garten", "geheim");
        Setting verweis = einstellung("speicher.files.passwort-secret", "garten", "speicher.files.passwort");
        Setting keinVerweis = einstellung("speicher.files.client-secret", "garten", "geheim");
        Setting kennwort = einstellung("dienst.kennwort", "garten", "geheim");
        when(ablagen.get("Setting").findAll()).thenReturn(List.of(offen, anderesMandat, verborgen, verweis, keinVerweis, kennwort));

        Tabellen.Sicht<?> sicht = (Tabellen.Sicht<?>) zeige(root, "?art=Setting").andReturn().getModelAndView().getModel().get("tabelle");
        var spalte = sicht.spalten().stream().filter(s -> "value".equals(s.schluessel())).findFirst().orElseThrow();
        assertThat(sicht.blatt().zeilen().stream().map(spalte::text)).containsExactly("a", "b", "•••", "speicher.files.passwort", "•••", "•••");

        assertThat(meldung(zeige(root, "?art=Setting&bearbeiten=mail.passwort|garten")).titel()).isEqualTo("Dieser Wert ist geschützt");
        assertThat(meldung(sende(root, "speichern", "art", "Setting", "id", "mail.passwort|garten", "stand", "x")).titel()).isEqualTo("Dieser Wert ist geschützt");
        verify(ablagen.get("Setting"), never()).save(any());

        sende(root, "speichern", formular(zeige(root, "?art=Setting&bearbeiten=mail.host|teich"), "feld_value", "neu"));
        assertThat(anderesMandat.value).isEqualTo("neu");
        assertThat(offen.value).isEqualTo("a");

        String export = sende(root, "export", "art", "Setting").andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(export).contains("speicher.files.passwort-secret").doesNotContain("geheim");
    }

    // ---------- export, import ----------

    private Meldung importiere(String art, String datei, String json) throws Exception {
        return meldung(root.perform(multipart("/rootentities.html").file(new MockMultipartFile("datei", datei, "application/json",
                json.getBytes(StandardCharsets.UTF_8))).param("aktion", "import").param("art", art).session(sitzung)));
    }

    @Test
    void einEigenerExportLaesstSichImportieren() throws Exception {
        Person anna = new Person();
        anna.id = 7L; // nachname stays empty: the export writes empty fields too
        when(ablagen.get("Person").findAll()).thenReturn(List.of(anna));
        var antwort = sende(root, "export", "art", "Person").andReturn().getResponse();
        assertThat(antwort.getHeader("Content-Disposition")).matches("attachment; filename=\"Person_export_\\d{8}_\\d{6}\\.json\"");

        assertThat(importiere("Person", "daten.json", antwort.getContentAsString()).titel()).isEqualTo("Import erfolgreich");
        verify(ablagen.get("Person")).save(org.mockito.ArgumentMatchers.argThat(p -> ((Person) p).id == 7L));
        assertThat(meldung(sende(root, "export", "art", "Kind")).text()).startsWith("Keine Daten");
    }

    @Test
    void exportOhneVerborgeneFelderPasstNichtZumImport() throws Exception {
        Zugang z = new Zugang();
        z.name = "Tor";
        z.apiToken = "beispiel";
        when(ablagen.get("Zugang").findAll()).thenReturn(List.of(z));
        String export = sende(root, "export", "art", "Zugang").andReturn().getResponse().getContentAsString();
        assertThat(export).contains("Tor").doesNotContain("beispiel");
        assertThat(importiere("Zugang", "daten.json", export).titel()).isEqualTo("Falsche Datei");
    }

    @ParameterizedTest
    @ValueSource(strings = {"[{\"id\":7,\"rufname\":\"TLF\"}]", "[{\"id\":7,\"nachname\":\"A\"},{\"id\":8,\"rufname\":\"B\"}]", "[{\"id\":7}]",
            "[{\"id\":\"x\",\"nachname\":\"A\"}]", "{\"id\":7,\"nachname\":\"A\"}", "kein JSON"})
    void falscheDateiSchreibtNichts(String json) throws Exception {
        assertThat(importiere("Person", "daten.json", json).titel()).isEqualTo("Falsche Datei");
        verify(ablagen.get("Person"), never()).save(any());
    }

    @Test
    void gleicheFelderTrenntDerDateiname() throws Exception {
        assertThat(importiere("Person", "Kind_export_20261225_120000.json", "[{\"id\":7,\"nachname\":\"A\"}]").titel()).isEqualTo("Falsche Datei");
        assertThat(importiere("Person", "daten.json", "[]").text()).isEqualTo("Die importierte Datei enthält keine Daten.");
        assertThat(importiere("Person", "daten.json", "").text()).isEqualTo("Bitte wählen Sie eine JSON-Datei aus.");
    }

    @Test
    void meldetKeinenErfolgWennEinEintragScheitert() throws Exception {
        when(ablagen.get("Person").save(any())).thenReturn(new Object()).thenThrow(new RuntimeException("weg"));
        assertThat(importiere("Person", "daten.json", "[{\"id\":7,\"nachname\":\"A\"},{\"id\":8,\"nachname\":\"B\"}]").titel()).isEqualTo("Fehler beim Import");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ApiToken", "MyRememberMe", "MagicLinkToken", "EmailAnmeldung", "UserMandate", "MyUserEntity", "DestructiveActionAudit"})
    void keinImportFuerArtenMitEigenerVerwaltung(String name) throws Exception {
        EntityDescriptor art = new EntityMetadataService().analyzeEntity(Person.class);
        art.setEntityName(name);
        when(registry.getAllEntities()).thenReturn(List.of(art));
        lenient().when(registry.getRepository(name)).thenReturn(ablagen.get("Person"));

        zeige(root, "?art=" + name + "&dialog=import").andExpect(model().attribute("importErlaubt", false)).andExpect(model().attribute("importieren", false));
        assertThat(importiere(name, "daten.json", "[{\"id\":7,\"nachname\":\"A\"}]").fehler()).isTrue();
        verify(ablagen.get("Person"), never()).save(any());
    }

    @Test
    void adminHatWederExportNochImport() throws Exception {
        sende(admin, "export", "art", "Fahrzeug").andExpect(status().isBadRequest());
        sende(admin, "import", "art", "Fahrzeug").andExpect(status().isBadRequest());
        zeige(admin, "?art=Fahrzeug&dialog=import").andExpect(model().attribute("importieren", false)).andExpect(model().attribute("root", false));
    }

    @Test
    void rootSeiteNurFuerRootBeiAnzeigeUndAktion() {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false); // ADMIN is not enough
        assertThatThrownBy(() -> zeige(root, "?art=Fahrzeug")).hasRootCauseInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> sende(root, "loeschen", "art", "Fahrzeug", "id", "7")).hasRootCauseInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> sende(root, "export", "art", "Fahrzeug")).hasRootCauseInstanceOf(AccessDeniedException.class);
        verify(ablagen.get("Fahrzeug"), never()).deleteById(any());
        verify(ablagen.get("Fahrzeug"), never()).findAll();
    }

    @Test
    void adminSeiteNurFuerAdminUndRootBeiAnzeigeUndAktion() throws Exception {
        when(security.ifGranted("ROLE_ADMIN")).thenReturn(false);
        when(security.ifGranted("ROLE_ROOT")).thenReturn(false);
        assertThatThrownBy(() -> zeige(admin, "?art=Fahrzeug")).hasRootCauseInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> sende(admin, "loeschen", "art", "Fahrzeug", "id", "7")).hasRootCauseInstanceOf(AccessDeniedException.class);
        verify(ablagen.get("Fahrzeug"), never()).deleteById(any());

        when(security.ifGranted("ROLE_root")).thenReturn(true);
        zeige(admin, "?art=Fahrzeug").andExpect(status().isOk());
    }
}
