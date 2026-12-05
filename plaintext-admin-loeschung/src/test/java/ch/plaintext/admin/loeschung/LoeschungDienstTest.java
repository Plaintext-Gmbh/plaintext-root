/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.MandantDaten;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.mailversand.MailAttachment;
import ch.plaintext.mailversand.MailSender;
import ch.plaintext.settings.ISettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 2571: der ganze Lebenszyklus gegen die echte Migration und ein kleines Schema wie auf folien (PostgreSQL). */
class LoeschungDienstTest {

    private static final String KUNDE = "kabcdefgh23";
    private static final Instant JETZT = Instant.parse("2026-12-01T10:00:00Z");

    private JdbcTemplate jdbc;
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final MailSender mail = mock(MailSender.class);
    private final ISettingsService settings = mock(ISettingsService.class);
    private final UserPrefsSimpleStorage prefs = mock(UserPrefsSimpleStorage.class);
    private final List<String[]> mails = new ArrayList<>();
    private final AtomicReference<byte[]> anhang = new AtomicReference<>();
    private final List<String> geloeschteModule = new ArrayList<>();
    private LoeschungProperties p;
    private LoeschungSpeicher speicher;
    private LoeschungDienst dienst;

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(List<T> beans) {
        ObjectProvider<T> o = mock(ObjectProvider.class);
        when(o.orderedStream()).thenAnswer(i -> beans.stream());
        when(o.getIfAvailable()).thenAnswer(i -> beans.isEmpty() ? null : beans.get(0));
        return o;
    }

    @BeforeEach
    void setUp() throws Exception {
        jdbc = TestDb.neu("loeschung_dienst");
        try (Stream<Path> s = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path f : s.toList()) {
                for (String stmt : Files.readString(f).replaceAll("(?m)^--.*$", "").split(";")) {
                    if (!stmt.isBlank()) {
                        jdbc.execute(stmt);
                    }
                }
            }
        }
        jdbc.execute("CREATE TABLE mandate_menu_config (id BIGINT, mandate_name TEXT)");
        jdbc.execute("CREATE TABLE praesentation_foliensatz (id BIGINT PRIMARY KEY, mandat TEXT)");
        jdbc.execute("CREATE TABLE praesentation_stand (id BIGINT, foliensatz BIGINT REFERENCES praesentation_foliensatz(id), mandat TEXT)");
        jdbc.execute("CREATE TABLE rechnung (id BIGINT, mandat TEXT, kunde TEXT)");
        jdbc.execute("CREATE TABLE my_user_entity (id BIGINT, username TEXT)");
        jdbc.execute("CREATE TABLE user_mandate (username TEXT, mandat TEXT)");
        jdbc.execute("CREATE TABLE simple_storable_entity (id BIGINT, unique_id TEXT)");
        jdbc.execute("CREATE TABLE registration_token (id BIGINT, email TEXT, mandat TEXT)");
        jdbc.update("INSERT INTO registration_token VALUES (1, 'A@kunde.invalid', 'default'), (2, 'c@kunde.invalid', 'default')");
        jdbc.update("INSERT INTO mandate_menu_config VALUES (1, 'default'), (2, ?), (3, 'kandererku2')", KUNDE);
        jdbc.update("INSERT INTO praesentation_foliensatz VALUES (1, ?), (2, 'kandererku2'), (3, 'default')", KUNDE);
        jdbc.update("INSERT INTO praesentation_stand VALUES (1, 1, ?)", KUNDE);
        jdbc.update("INSERT INTO rechnung VALUES (1, 'default', ?)", KUNDE);
        jdbc.update("INSERT INTO my_user_entity VALUES (1, 'a@kunde.invalid'), (2, 'b@kunde.invalid'), (3, 'root@root.root')");
        jdbc.update("INSERT INTO user_mandate VALUES ('b@kunde.invalid', 'kandererku2')");
        jdbc.update("INSERT INTO simple_storable_entity VALUES (1, 'a@kunde.invalid'), (2, 'root@root.root')");

        when(security.getUsersForMandat(KUNDE)).thenReturn(List.of("a@kunde.invalid", "b@kunde.invalid"));
        doAnswer(i -> {
            mails.add(new String[]{i.getArgument(3), i.getArgument(4), i.getArgument(5)});
            List<MailAttachment> a = i.getArgument(6);
            if (!a.isEmpty()) {
                anhang.set(a.get(0).data());
            }
            return null;
        }).when(mail).sendWithAttachments(eq(7L), eq("default"), any(), anyString(), anyString(), anyString(), any());

        MandantDaten praesentation = new MandantDaten() {
            @Override
            public String modul() {
                return "praesentation";
            }

            @Override
            public Map<String, byte[]> exportiere(String mandat) {
                return Map.of("bericht.pptx", "PK-pptx".getBytes());
            }

            @Override
            public int loesche(String mandat) {
                geloeschteModule.add(mandat);
                return 1;
            }
        };
        p = new LoeschungProperties();
        p.setMailKonto(7L);
        p.setAktiv(true);
        speicher = new LoeschungSpeicher(jdbc);
        ObjectProvider<MandantDaten> module = provider(List.of(praesentation));
        dienst = new LoeschungDienst(speicher, new MandantLoescher(jdbc, module), p, jdbc, security, provider(List.of(settings)),
                provider(List.of(mail)), module, new MockEnvironment().withProperty("plaintext.baseurl", "https://folien.example"),
                provider(List.of()), provider(List.of(prefs)));
    }

    @Test
    void nurKundenmandantenUndNieDerBetreiber() {
        assertThat(dienst.istKunde(KUNDE)).isTrue();
        assertThat(dienst.istKunde("default")).isFalse();
        assertThat(dienst.istKunde("plaintext")).isFalse();
        assertThat(dienst.istKunde("k'; drop--x")).isFalse();
        // Karte 2612: Mandantname aus der E-Mail (root 3.102, Karte 2596)
        assertThat(dienst.istKunde("daniel-marthaler-io")).isTrue();
        assertThat(dienst.istKunde("a-b-ch")).isTrue();
        assertThat(dienst.istKunde("gilles-zimmermann-gmail-com-2")).isTrue();
        assertThat(dienst.istKunde("plaintext-admin")).isFalse();
        assertThat(dienst.istKunde("a--ch")).isFalse();
        assertThat(dienst.uebersicht(JETZT)).extracting(u -> u.zeile().kunde()).containsExactly(KUNDE, "kandererku2");
        assertThatThrownBy(() -> dienst.offboarding("default", JETZT)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anfrageVerlaengernUndNurEinmal() {
        dienst.uebersicht(JETZT);
        dienst.frageAn(KUNDE, JETZT);
        assertThat(mails).hasSize(2).allMatch(m -> m[2].contains("https://folien.example/nosec/konto-verlaengern?t="));
        String link = mails.get(0)[2].replaceAll("(?s).*\\?t=([A-Za-z0-9_-]+).*", "$1");
        assertThat(speicher.zeile(KUNDE).orElseThrow().angefragt()).isEqualTo(JETZT);

        assertThat(dienst.verlaengere(link, JETZT.plusSeconds(60))).isTrue();
        assertThat(dienst.verlaengere(link, JETZT.plusSeconds(61))).isFalse();
        LoeschungSpeicher.Zeile z = speicher.zeile(KUNDE).orElseThrow();
        assertThat(z.angefragt()).isNull();
        assertThat(z.verlaengert()).isEqualTo(JETZT.plusSeconds(60));
    }

    @Test
    void laufFragtNachDreiMonatenAnUndOffboardetNachDreiTagen() {
        dienst.uebersicht(JETZT);
        assertThat(dienst.lauf(JETZT.plusSeconds(86400))).isEmpty();
        Instant spaeter = JETZT.plusSeconds(95L * 86400);
        assertThat(dienst.lauf(spaeter)).contains(KUNDE + ": Anfrage (INAKTIVITAET)")
                .contains("kandererku2: FEHLER Mandant kandererku2 hat keine Person mit Adresse");
        assertThat(mails).hasSize(2);
        assertThat(dienst.lauf(spaeter.plusSeconds(2 * 86400))).noneMatch(b -> b.startsWith(KUNDE));
        assertThat(dienst.lauf(spaeter.plusSeconds(3 * 86400))).contains(KUNDE + ": Offboarding");
        assertThat(speicher.zeile(KUNDE).orElseThrow().geloescht()).isNotNull();
    }

    /** Karte 2612: gleicher Mandantenname nach der Löschung (E-Mail-Form) beginnt neu, statt «gelöscht» zu bleiben. */
    @Test
    void neueRegistrierungMitGleichemNamenBeginntNeu() {
        dienst.uebersicht(JETZT);
        Instant spaeter = JETZT.plusSeconds(95L * 86400);
        dienst.lauf(spaeter);
        dienst.lauf(spaeter.plusSeconds(3 * 86400));
        assertThat(speicher.zeile(KUNDE).orElseThrow().geloescht()).isNotNull();
        Instant neu = spaeter.plusSeconds(10 * 86400);
        jdbc.update("INSERT INTO mandate_menu_config VALUES (9, ?)", KUNDE);
        speicher.anmeldung(KUNDE, neu);
        LoeschungSpeicher.Zeile z = speicher.zeile(KUNDE).orElseThrow();
        assertThat(z.geloescht()).isNull();
        assertThat(z.erfasst()).isEqualTo(neu);
        assertThat(z.letzteAnmeldung()).isEqualTo(neu);
        assertThat(z.protokoll()).contains("neu angelegt");
        assertThat(dienst.uebersicht(neu).stream().filter(u -> u.zeile().kunde().equals(KUNDE)).findFirst().orElseThrow()
                .naechster()).isPresent();
    }

    /** Karte 2587 (shorts): 1 Monat nur Inaktivität, eigene Texte, eine Anmeldung nach der Anfrage nimmt sie zurück. */
    @Test
    void shortsEinMonatUndAnmeldungNimmtAnfrageZurueck() {
        p.setFrist(java.time.Period.ofMonths(1));
        p.setGratisOhneBezahlung(false);
        p.setAnmeldungNimmtAnfrageZurueck(true);
        p.setProdukt("Plaintext Shorts");
        p.setProduktUrl("https://shorts.plaintext.ch");
        p.setKonto("Konto");
        p.setExportInhalt("die Skripte Ihrer Shorts als Textdateien");
        dienst.uebersicht(JETZT);
        assertThat(dienst.lauf(JETZT.plusSeconds(20L * 86400))).noneMatch(b -> b.startsWith(KUNDE));
        Instant spaeter = JETZT.plusSeconds(32L * 86400);
        assertThat(dienst.lauf(spaeter)).contains(KUNDE + ": Anfrage (INAKTIVITAET)");
        String[] anfrage = mails.stream().filter(m -> String.join(" ", m).contains("Plaintext Shorts")).findFirst().orElseThrow();
        assertThat(String.join(" ", anfrage)).contains("seit einem Monat ohne Anmeldung").contains("um einen weiteren Monat")
                .contains("https://shorts.plaintext.ch/login.html").contains("die Skripte Ihrer Shorts")
                .doesNotContain("folien.plaintext").doesNotContain("Bezahlung");
        speicher.anmeldung(KUNDE, spaeter.plusSeconds(3600));
        assertThat(dienst.lauf(spaeter.plusSeconds(4L * 86400))).contains(KUNDE + ": Anfrage zurueckgenommen (angemeldet)");
        assertThat(speicher.zeile(KUNDE).orElseThrow().angefragt()).isNull();
        assertThat(speicher.zeile(KUNDE).orElseThrow().geloescht()).isNull();
    }

    /** Karte 2587: mit den Vorgaben bleibt der Text von folien. */
    @Test
    void vorgabenWieFolien() {
        String t = LoeschungDienst.anfrageText(p, "LINK", "BIS");
        assertThat(t).contains("Ihr Gratis-Konto bei Plaintext Präsentationen (folien.plaintext.ch) ist seit drei Monaten ohne Bezahlung\noder Anmeldung")
                .contains("um weitere drei Monate:").contains("am BIS alle Foliensätze als PowerPoint-Dateien per E-Mail")
                .doesNotContain("login.html");
        assertThat(Fristen.dauer(java.time.Period.ofDays(45), true)).isEqualTo("45 Tagen");
    }

    @Test
    void probelaufVerschicktNichts() {
        p.setAktiv(false);
        dienst.uebersicht(JETZT);
        assertThat(dienst.lauf(JETZT.plusSeconds(100L * 86400))).isNotEmpty();
        assertThat(mails).isEmpty();
        assertThat(speicher.zeile(KUNDE).orElseThrow().angefragt()).isNull();
    }

    @Test
    void offboardingSchicktDenExportUndLoeschtNurDenKunden() throws Exception {
        dienst.uebersicht(JETZT);
        dienst.offboarding(KUNDE, JETZT);

        assertThat(mails).hasSize(2).allMatch(m -> m[1].contains("Löschung"));
        try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(anhang.get()))) {
            assertThat(z.getNextEntry().getName()).isEqualTo("praesentation/bericht.pptx");
        }
        assertThat(geloeschteModule).containsExactly(KUNDE);
        assertThat(jdbc.queryForList("SELECT mandat FROM praesentation_foliensatz", String.class))
                .containsExactlyInAnyOrder("kandererku2", "default");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM praesentation_stand", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rechnung", Integer.class)).isEqualTo(1);
        // b ist auch in einem anderen Mandanten: das Konto bleibt
        assertThat(jdbc.queryForList("SELECT username FROM my_user_entity", String.class))
                .containsExactlyInAnyOrder("b@kunde.invalid", "root@root.root");
        assertThat(jdbc.queryForList("SELECT unique_id FROM simple_storable_entity", String.class)).containsExactly("root@root.root");
        assertThat(jdbc.queryForList("SELECT mandate_name FROM mandate_menu_config", String.class))
                .containsExactlyInAnyOrder("default", "kandererku2");
        // Karte 2578: Registrierung des gelöschten Kontos weg (Gross/klein egal), fremde bleibt
        assertThat(jdbc.queryForList("SELECT email FROM registration_token", String.class)).containsExactly("c@kunde.invalid");
        LoeschungSpeicher.Zeile z = speicher.zeile(KUNDE).orElseThrow();
        assertThat(z.geloescht()).isEqualTo(JETZT);
        assertThat(z.protokoll()).contains("Offboarding-Mail", "gelöscht", "1 Konto/Konten bleiben");
        assertThatThrownBy(() -> dienst.offboarding(KUNDE, JETZT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ohneVersandtenExportWirdNichtGeloescht() {
        dienst.uebersicht(JETZT);
        doThrow(new IllegalStateException("SMTP weg")).when(mail)
                .sendWithAttachments(any(), any(), any(), anyString(), anyString(), anyString(), any());
        assertThatThrownBy(() -> dienst.offboarding(KUNDE, JETZT)).hasMessageContaining("SMTP");
        assertThat(geloeschteModule).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM praesentation_foliensatz WHERE mandat = ?", Integer.class, KUNDE)).isEqualTo(1);
        assertThat(speicher.zeile(KUNDE).orElseThrow().geloescht()).isNull();
    }

    @Test
    void zuGrosserExportWirdNichtGeloescht() {
        p.setMaxAnhangBytes(10);
        dienst.uebersicht(JETZT);
        assertThatThrownBy(() -> dienst.offboarding(KUNDE, JETZT)).hasMessageContaining("zu gross");
        assertThat(mails).isEmpty();
        assertThat(speicher.zeile(KUNDE).orElseThrow().protokoll()).contains("NICHT gelöscht");
    }

    /** Karte 2588: Empfänger mit Sprache en bekommen die Mail englisch, wenn die Instanz englische Texte hat. */
    @Test
    void anfrageInDerSpracheDesEmpfaengers() {
        UserPreference en = new UserPreference();
        en.setLanguage("en");
        when(prefs.findByUniqueId("a@kunde.invalid")).thenReturn(en);
        LoeschungProperties.Texte t = new LoeschungProperties.Texte();
        t.setKonto("free account");
        t.setExportInhalt("all slide decks as PowerPoint files");
        p.getSprachen().put("en", t);
        dienst.uebersicht(JETZT);
        dienst.frageAn(KUNDE, JETZT);
        String[] a = mails.stream().filter(m -> m[0].equals("a@kunde.invalid")).findFirst().orElseThrow();
        String[] b = mails.stream().filter(m -> m[0].equals("b@kunde.invalid")).findFirst().orElseThrow();
        assertThat(a[1]).isEqualTo("Your free account at Plaintext Präsentationen: extend?");
        assertThat(a[2]).contains("has been without payment\nor sign-in for 3 months").contains("by another 3 months")
                .contains("send you all slide decks as PowerPoint files").contains("&l=en");
        assertThat(b[1]).isEqualTo("Ihr Gratis-Konto bei Plaintext Präsentationen: verlängern?");
        assertThat(b[2]).contains("seit drei Monaten").doesNotContain("&l=");
    }

    /** Karte 2588: ohne Texte der Instanz für diese Sprache bleibt es deutsch (kein deutscher Kontoname im englischen Satz). */
    @Test
    void ohneTexteDerSpracheDeutsch() {
        UserPreference fr = new UserPreference();
        fr.setLanguage("fr");
        when(prefs.findByUniqueId("a@kunde.invalid")).thenReturn(fr);
        assertThat(dienst.spracheVon("a@kunde.invalid")).isEqualTo("de");
        p.getSprachen().put("fr", new LoeschungProperties.Texte());
        assertThat(dienst.spracheVon("a@kunde.invalid")).isEqualTo("fr");
        assertThat(dienst.spracheVon("unbekannt@kunde.invalid")).isEqualTo("de");
    }
}
