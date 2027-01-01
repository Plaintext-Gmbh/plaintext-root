/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.audit.DestructiveActionAuditService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyRememberMeRepository;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController;
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.boot.plugins.security.service.KontosperreService;
import ch.plaintext.boot.plugins.security.service.KontosperreService.Ergebnis;
import ch.plaintext.boot.plugins.security.web.BenutzerVerwaltung.Abgelehnt;
import ch.plaintext.boot.plugins.security.web.BenutzerVerwaltung.Eingabe;
import ch.plaintext.boot.plugins.security.web.BenutzerVerwaltung.EntzugBestaetigen;
import ch.plaintext.boot.plugins.security.web.BenutzerVerwaltung.Rolle;
import ch.plaintext.framework.ModuleRoleDeclarationProvider;
import ch.plaintext.framework.PlaintextRole;
import ch.plaintext.framework.PlaintextRoleProvider;
import ch.plaintext.framework.PlaintextRoleRegistry;
import ch.plaintext.framework.RollenVergabe;
import ch.plaintext.settings.ISetupConfigService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Karte 3446: rules of the user administration, taken over from the tests of the former JSF bean (Karten 307, 1331, 1449, 1451, 1460,
 * 1495, 3050, 3051, 3243, 3425, 3442, 3443). All names are invented; the caller is an ADMIN of «alpha» unless a test says ROOT.
 */
class BenutzerVerwaltungTest {

    private static final String ANNA = "anna.muster@example.com";

    private final MyUserRepository konten = mock(MyUserRepository.class);
    private final UserMandateRepository zusatz = mock(UserMandateRepository.class);
    private final MyRememberMeRepository gemerkte = mock(MyRememberMeRepository.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final KontosperreService kontosperre = mock(KontosperreService.class);
    private final AnmeldedatenWiderruf widerruf = mock(AnmeldedatenWiderruf.class);
    private final EmailAnmeldungController email = mock(EmailAnmeldungController.class);
    private final PlatformTransactionManager transaktionen = mock(PlatformTransactionManager.class);
    private final PlaintextRoleRegistry register = mock(PlaintextRoleRegistry.class);
    private final DestructiveActionAuditService audit = mock(DestructiveActionAuditService.class);
    private final ISetupConfigService setup = mock(ISetupConfigService.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private final Map<Long, MyUserEntity> daten = new TreeMap<>();
    private final List<UserMandate> mandate = new ArrayList<>();
    private BenutzerVerwaltung verwaltung;

    @BeforeEach
    void aufbau() {
        verwaltung = new BenutzerVerwaltung(konten, zusatz, gemerkte, security, encoder, kontosperre, widerruf, email,
                mock(EntityManager.class), transaktionen, new MockServletContext("/") {
                    @Override
                    public java.net.URL getResource(String pfad) {
                        return null;
                    }
                }, von(register), von(audit), von(setup));
        when(konten.findAll()).thenAnswer(i -> List.copyOf(daten.values()));
        when(konten.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(daten.get(i.<Long>getArgument(0))));
        when(konten.findByUsername(anyString())).thenAnswer(i -> daten.values().stream()
                .filter(k -> i.getArgument(0).equals(k.getUsername())).findFirst().orElse(null));
        when(konten.save(any())).thenAnswer(i -> {
            MyUserEntity k = i.getArgument(0);
            if (k.getId() == null) {
                k.setId(100L + daten.size());
            }
            daten.put(k.getId(), k);
            return k;
        });
        when(zusatz.findByUsername(any())).thenAnswer(i -> mandate.stream().filter(z -> z.getUsername().equals(i.getArgument(0))).toList());
        when(zusatz.findByUsernameAndActiveTrue(any())).thenAnswer(i -> mandate.stream()
                .filter(z -> z.isActive() && z.getUsername().equals(i.getArgument(0))).toList());
        doAnswer(i -> mandate.removeIf(z -> z.getUsername().equals(i.getArgument(0)))).when(zusatz).deleteByUsername(any());
        when(zusatz.save(any())).thenAnswer(i -> {
            mandate.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(kontosperre.wennNichtLetztesRoot(anyLong(), any())).thenAnswer(i -> {
            i.getArgument(1, Runnable.class).run();
            return true;
        });
        when(setup.isPasswordManagementEnabled(any())).thenReturn(true);
        when(register.getDeclaredRoleNames()).thenReturn(Set.of("root", "admin", "user", "terminbuchung", "wiki"));
        when(security.getMandat()).thenReturn("alpha");
        when(security.getUser()).thenReturn("leitung@example.com");
        when(security.getId()).thenReturn(1L);
        when(security.getOriginalUserId()).thenReturn(1L);
        when(security.ifGranted("ROLE_admin")).thenReturn(true);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> von(T bean) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(bean);
        doAnswer(i -> {
            i.getArgument(0, java.util.function.Consumer.class).accept(bean);
            return null;
        }).when(p).ifAvailable(any());
        return p;
    }

    private void alsRoot() {
        when(security.ifGranted("ROLE_root")).thenReturn(true);
    }

    private MyUserEntity konto(long id, String mandat, String... rollen) {
        MyUserEntity k = new MyUserEntity();
        k.setId(id);
        k.setUsername(id == 5 ? ANNA : "person" + id + "@example.com");
        k.setPassword("$2a$04$alt");
        k.setRoles(new HashSet<>(Arrays.asList(rollen)));
        k.setMandat(mandat);
        daten.put(id, k);
        return k;
    }

    private void zusatzmandat(String login, String mandat, boolean aktiv) {
        UserMandate z = new UserMandate();
        z.setUsername(login);
        z.setMandat(mandat);
        z.setActive(aktiv);
        mandate.add(z);
    }

    /** Opens the form, changes it and saves, like a person. */
    private void aendere(MyUserEntity k, java.util.function.Consumer<Eingabe> wie, String passwort, String bestaetigt) {
        Eingabe e = verwaltung.eingabe(k);
        e.setRollen(new ArrayList<>(e.getRollen()));
        e.setZusatz(new ArrayList<>(e.getZusatz()));
        wie.accept(e);
        verwaltung.speichere(k.getId(), e, passwort, verwaltung.stand(k), bestaetigt);
    }

    private void aendere(MyUserEntity k, java.util.function.Consumer<Eingabe> wie) {
        aendere(k, wie, "", null);
    }

    private Eingabe neu(String login, String... rollen) {
        Eingabe e = verwaltung.eingabe(null);
        e.setUsername(login);
        e.setRollen(List.of(rollen));
        return e;
    }

    private void nichtsGeschrieben() {
        verify(konten, never()).save(any());
        verify(konten, never()).delete(any());
        verify(zusatz, never()).deleteByUsername(any());
        verify(kontosperre, never()).setze(anyLong(), anyBoolean());
        verifyNoInteractions(audit, widerruf);
    }

    // ---------- who sees and may what ----------

    @Test
    void rootSiehtAlle_adminDasEigeneMandat_andereNichts() {
        konto(5, "alpha", "user");
        konto(6, "beta", "user");
        assertThat(verwaltung.sichtbare()).extracting(MyUserEntity::getId).containsExactly(5L);
        assertThatThrownBy(() -> verwaltung.konto(6L)).isInstanceOf(Abgelehnt.class).hasMessageContaining("nicht zu Ihrem Mandanten");
        assertThatThrownBy(() -> verwaltung.konto(77L)).as("gleiche Antwort wie für ein fremdes").hasMessageContaining("nicht zu Ihrem Mandanten");
        alsRoot();
        assertThat(verwaltung.sichtbare()).hasSize(2);
        when(security.ifGranted(anyString())).thenReturn(false);
        assertThat(verwaltung.darfVerwalten()).isFalse();
        assertThat(verwaltung.sichtbare()).isEmpty();
    }

    @Test
    void ohneMandatSiehtDerAdminNichts() {
        konto(5, null, "user");
        when(security.getMandat()).thenReturn(null);
        assertThat(verwaltung.sichtbare()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"speichern", "loeschen", "sperren", "entsperren", "vergessen", "link", "wechseln"})
    void fremdesMandatUndFehlendeRolle_jedeAktionOhneWirkung(String aktion) {
        konto(6, "beta", "user");
        assertThatThrownBy(() -> fuehreAus(aktion, 6L)).isInstanceOf(Abgelehnt.class);
        konto(5, "alpha", "user");
        when(security.ifGranted(anyString())).thenReturn(false);
        assertThatThrownBy(() -> fuehreAus(aktion, 5L)).isInstanceOf(Abgelehnt.class);
        nichtsGeschrieben();
        verify(gemerkte, never()).deleteAllByUsername(any());
        verify(email, never()).linkSenden(any());
        verify(security, never()).startImpersonation(any());
    }

    private void fuehreAus(String aktion, Long id) {
        switch (aktion) {
            case "speichern" -> verwaltung.speichere(id, verwaltung.eingabe(daten.get(id)), "", verwaltung.stand(daten.get(id)), null);
            case "loeschen" -> verwaltung.loesche(id);
            case "sperren" -> verwaltung.sperre(id, true);
            case "entsperren" -> verwaltung.sperre(id, false);
            case "vergessen" -> verwaltung.vergissAnmeldung(id);
            case "link" -> verwaltung.sendeLink(id);
            default -> verwaltung.wechsleZu(id);
        }
    }

    // ---------- the form ----------

    @Test
    void rollenauswahl_deklarierteUndVergebeneDesEigenenMandats_ohneMandatsrollen() {
        when(register.getDescription("wiki")).thenReturn("Wissen");
        konto(6, "beta", "geheimprojekt");
        MyUserEntity k = konto(5, "alpha", "ADMIN", "altmodul", "PROPERTY_X");
        assertThat(verwaltung.waehlbareRollen(k)).extracting(Rolle::name).as("gespeicherte Schreibweise, sonst ginge sie verloren")
                .containsExactly("ADMIN", "altmodul", "root", "terminbuchung", "user", "wiki");
        assertThat(verwaltung.waehlbareRollen(k)).extracting(Rolle::label).contains("wiki — Wissen", "user");
        alsRoot();
        assertThat(verwaltung.waehlbareRollen(null)).extracting(Rolle::name).contains("geheimprojekt", "admin").doesNotContain("ADMIN");
        when(register.getDeclaredRoleNames()).thenReturn(null);
        assertThat(verwaltung.waehlbareRollen(k)).extracting(Rolle::name).containsExactly("ADMIN", "altmodul", "geheimprojekt");
    }

    @Test
    void mandatsauswahl_mitDenenDesKontos() {
        MyUserEntity k = konto(5, "alpha", "user");
        zusatzmandat(ANNA, "gamma", true);
        assertThat(verwaltung.waehlbareMandate(k)).as("ohne erlaubte Mandate").containsExactly("alpha", "gamma");
        when(security.getAllowedMandate()).thenReturn(Set.of("delta", "beta"));
        assertThat(verwaltung.waehlbareMandate(k)).containsExactly("alpha", "beta", "delta", "gamma");
        assertThat(verwaltung.waehlbareMandate(null)).containsExactly("beta", "delta");
    }

    @Test
    void neuesKonto_rootMitVorgabe_adminImEigenenMandat() {
        assertThat(verwaltung.eingabe(null).getMandat()).isEqualTo("alpha");
        Eingabe e = neu("neu@example.com", "user");
        e.setMandat("beta"); // sent by hand
        verwaltung.speichere(null, e, "geheim-1", "", null);
        MyUserEntity k = konten.findByUsername("neu@example.com");
        assertThat(k.getMandat()).isEqualTo("alpha");
        assertThat(encoder.matches("geheim-1", k.getPassword())).isTrue();
        verify(audit).logDestructiveAction(eq("UI"), eq("USER_ROLES_CHANGED"), any(), any(), any());
        verifyNoInteractions(widerruf);

        alsRoot();
        assertThat(verwaltung.eingabe(null).getMandat()).isEqualTo("default");
        e.setUsername("neu2@example.com");
        verwaltung.speichere(null, e, "geheim-1", "", null);
        assertThat(konten.findByUsername("neu2@example.com").getMandat()).isEqualTo("beta");
        e.setUsername("neu3@example.com");
        e.setMandat(null);
        verwaltung.speichere(null, e, "geheim-1", "", null);
        assertThat(konten.findByUsername("neu3@example.com").getMandat()).isEqualTo("default");
    }

    @ParameterizedTest
    @CsvSource({"'',nicht leer", "keine-adresse,gültige E-Mail", "person6@example.com,existiert bereits"})
    void benutzernameAbgelehnt(String login, String grund) {
        konto(6, "beta", "user");
        assertThatThrownBy(() -> verwaltung.speichere(null, neu(login), "x", "", null)).isInstanceOf(Abgelehnt.class).hasMessageContaining(grund);
        nichtsGeschrieben();
    }

    @Test
    void gleichzeitigAngelegterName_istEineMeldung_andereFehlerBleiben() {
        doThrow(new DataIntegrityViolationException("x")).when(transaktionen).commit(any());
        assertThatThrownBy(() -> verwaltung.speichere(null, neu("neu@example.com"), "x", "", null)).as("Konto von jemand anderem da")
                .isInstanceOf(Abgelehnt.class).hasMessageContaining("existiert bereits");
        MyUserEntity k = konto(5, "alpha", "user");
        assertThatThrownBy(() -> aendere(k, e -> e.setVorname("A"))).isInstanceOf(DataIntegrityViolationException.class);
        verifyNoInteractions(audit);
    }

    @Test
    void startseite_nurEineGeaenderteWirdGeprueft() {
        MyUserEntity k = konto(5, "alpha", "user");
        k.setStartpage("dashboard.htm");
        aendere(k, e -> e.setVorname("Anna"));
        assertThat(k.getVorname()).isEqualTo("Anna");
        assertThatThrownBy(() -> aendere(k, e -> e.setStartpage("gibtsnicht.html"))).isInstanceOf(Abgelehnt.class);
        assertThat(k.getStartpage()).isEqualTo("dashboard.htm");
        aendere(k, e -> e.setStartpage(null));
        assertThat(k.getStartpage()).isEmpty();
    }

    @Test
    void inzwischenGeaendert_nichtsWirdUeberschrieben() {
        MyUserEntity k = konto(5, "alpha", "user");
        Eingabe e = verwaltung.eingabe(k);
        String stand = verwaltung.stand(k);
        k.addRole("PROPERTY_NEU"); // even something the form does not show
        assertThatThrownBy(() -> verwaltung.speichere(5L, e, "", stand, null)).hasMessageContaining("inzwischen geändert");
        String danach = verwaltung.stand(k);
        zusatzmandat(ANNA, "alpha", true);
        assertThatThrownBy(() -> verwaltung.speichere(5L, e, "", danach, null)).hasMessageContaining("inzwischen geändert");
        nichtsGeschrieben();
        verify(konten, org.mockito.Mockito.times(2)).sperreZeilen();
    }

    // ---------- password ----------

    @Test
    void passwort_neuWirdVerschluesseltUndBeendetAnmeldungen_leerBleibt() {
        MyUserEntity k = konto(5, "alpha", "user");
        aendere(k, e -> { });
        assertThat(k.getPassword()).isEqualTo("$2a$04$alt");
        verifyNoInteractions(widerruf, audit);
        aendere(k, e -> { }, "$2a$10$sieht-wie-ein-hash-aus", null);
        assertThat(encoder.matches("$2a$10$sieht-wie-ein-hash-aus", k.getPassword())).as("nie roh übernommen").isTrue();
        verify(widerruf).passwortGeaendert(5L, ANNA);
        verify(audit).logDestructiveAction(eq("UI"), eq("USER_CREDENTIALS_CHANGE"), any(), eq("5"), contains("Passwort"));
    }

    @Test
    void passwort_pflichtNurFuerNeueMitPasswort() {
        assertThatThrownBy(() -> verwaltung.speichere(null, neu("neu@example.com"), "", "", null)).hasMessageContaining("nicht leer");
        Eingabe e = neu("neu@example.com");
        e.setPasswordless(true);
        verwaltung.speichere(null, e, "wird-verworfen", "", null);
        assertThat(konten.findByUsername("neu@example.com").getPassword()).isEmpty();
    }

    @Test
    void passwortWegAus_keinesWirdGesetzt() {
        when(setup.isPasswordManagementEnabled("alpha")).thenReturn(false);
        MyUserEntity k = konto(5, "alpha", "user");
        aendere(k, e -> { }, "von-hand", null);
        assertThat(k.getPassword()).isEqualTo("$2a$04$alt");
        verwaltung.speichere(null, neu("neu@example.com"), "", "", null);
        assertThat(konten.findByUsername("neu@example.com").getPassword()).isEmpty();
        verifyNoInteractions(widerruf);
    }

    @Test
    void ohnePasswort_behaeltDasGespeicherte_undStehtImProtokoll() {
        MyUserEntity k = konto(5, "alpha", "user");
        aendere(k, e -> e.setPasswordless(true), "wird-verworfen", null);
        assertThat(k.getPassword()).isEqualTo("$2a$04$alt");
        verify(audit).logDestructiveAction(any(), eq("USER_CREDENTIALS_CHANGE"), any(), any(), contains("Ohne Passwort false -> true"));
    }

    @Test
    void eigeneAnmeldedaten_ohneProtokoll() {
        MyUserEntity k = konto(5, "alpha", "user");
        when(security.getUser()).thenReturn(ANNA);
        aendere(k, e -> { }, "geheim-1", null);
        verifyNoInteractions(audit);
    }

    // ---------- roles ----------

    @ParameterizedTest
    @ValueSource(strings = {"root", "admin"})
    void adminVergibtKeinePrivilegierteRolle_rootSchon(String rolle) {
        MyUserEntity k = konto(5, "alpha", "user");
        assertThatThrownBy(() -> aendere(k, e -> e.getRollen().add(rolle))).hasMessageContaining("Nur ROOT darf die Rolle");
        nichtsGeschrieben();
        // the transaction would undo it; the mock does not
        k.getRoles().remove(rolle);
        alsRoot();
        aendere(k, e -> e.getRollen().add(rolle));
        assertThat(k.getRoles()).contains(rolle, "user");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROPERTY_MANDAT_BETA", "PROPERTY_ALLES", "unbekannt", "superuser"})
    void nichtAngeboteneRolle_auchNichtVonHand(String rolle) {
        MyUserEntity k = konto(5, "alpha", "user");
        assertThatThrownBy(() -> aendere(k, e -> e.getRollen().add(rolle))).hasMessageContaining("Keine Berechtigung");
        alsRoot();
        assertThatThrownBy(() -> aendere(k, e -> e.getRollen().add(rolle))).hasMessageContaining("Keine Berechtigung");
        nichtsGeschrieben();
    }

    @Test
    void systemrolle_vergibtNiemand() {
        alsRoot();
        MyUserEntity k = konto(5, "alpha", "user");
        assertThatThrownBy(() -> aendere(k, e -> e.getRollen().add("system"))).hasMessageContaining("nie vergebbar");
        nichtsGeschrieben();
    }

    @Test
    void adminVergibtModulrollen_bestehendeAdminRolleBleibt() {
        MyUserEntity k = konto(5, "alpha", "ADMIN", "user");
        aendere(k, e -> e.getRollen().add("wiki"));
        assertThat(k.getRoles()).containsExactlyInAnyOrder("ADMIN", "user", "wiki", "PROPERTY_MANDAT_ALPHA");
        verify(audit).logDestructiveAction(any(), eq("USER_ROLES_CHANGED"), any(), any(), contains("vergeben: [wiki]"));
    }

    @Test
    void ausgeblendeteRollenBleiben_auchBeiLeererAuswahl() {
        MyUserEntity k = konto(5, "alpha", "user", "PROPERTY_X", "PROPERTY_MANDATWECHSEL");
        aendere(k, e -> e.getRollen().clear());
        assertThat(k.getRoles()).containsExactlyInAnyOrder("PROPERTY_X", "PROPERTY_MANDATWECHSEL", "PROPERTY_MANDAT_ALPHA");
    }

    @Test
    void entzugPrivilegierterRollen_adminNie_rootNurMitGenauDieserBestaetigung() {
        MyUserEntity k = konto(5, "alpha", "admin", "user");
        assertThatThrownBy(() -> aendere(k, e -> e.getRollen().clear())).hasMessageContaining("entziehen");
        k.setRoles(new HashSet<>(Set.of("root", "admin", "user", "PROPERTY_MANDAT_ALPHA")));
        alsRoot();
        for (String bestaetigt : new String[]{null, "", "admin", "root"}) {
            Set<String> vorher = Set.copyOf(k.getRoles());
            EntzugBestaetigen frage = catchThrowableOfType(EntzugBestaetigen.class, () -> aendere(k, e -> e.setRollen(List.of("user")), "", bestaetigt));
            assertThat(frage).as(String.valueOf(bestaetigt)).hasMessage("admin, root");
            k.setRoles(new HashSet<>(vorher));
        }
        nichtsGeschrieben();
        aendere(k, e -> e.setRollen(List.of("user")), "", "admin, root");
        assertThat(k.getRoles()).containsExactlyInAnyOrder("user", "PROPERTY_MANDAT_ALPHA");
        verify(audit).logDestructiveAction(any(), eq("USER_ROLES_CHANGED"), any(), any(), contains("entzogen: [admin, root]"));
    }

    @Test
    void mandatswechsel_nurRoot_ohneRueckfrage() {
        MyUserEntity k = konto(5, "alpha", "user");
        aendere(k, e -> e.setMandat("beta"));
        assertThat(k.getMandat()).as("vom ADMIN von Hand geschickt").isEqualTo("alpha");
        alsRoot();
        aendere(k, e -> e.setMandat("Beta"));
        assertThat(k.getMandat()).isEqualTo("beta");
    }

    // ---------- accounts beyond the tenant ----------

    @ParameterizedTest
    @ValueSource(strings = {"root", "ROOT", "ROLE_root", "herdr", "support-betreiber"})
    void rootUndBetreiberKonten_nurRoot(String rolle) {
        MyUserEntity k = konto(5, "alpha", rolle);
        k.getRoles().add(null); // must not switch the protection off
        assertThatThrownBy(() -> aendere(k, e -> { }, "uebernommen", null)).hasMessageContaining("nur ROOT");
        assertThatThrownBy(() -> verwaltung.loesche(5L)).hasMessageContaining("nur ROOT");
        assertThatThrownBy(() -> verwaltung.sperre(5L, true)).hasMessageContaining("nur ROOT");
        assertThatThrownBy(() -> verwaltung.sperre(5L, false)).hasMessageContaining("nur ROOT");
        nichtsGeschrieben();
    }

    @Test
    void mehrmandantenKonten_nurRoot() {
        MyUserEntity k = konto(5, "alpha", "user");
        zusatzmandat(ANNA, "beta", true);
        assertThatThrownBy(() -> aendere(k, e -> { }, "uebernommen", null)).hasMessageContaining("Zusatzmandanten");
        assertThatThrownBy(() -> verwaltung.loesche(5L)).hasMessageContaining("Zusatzmandanten");
        assertThatThrownBy(() -> verwaltung.sperre(5L, true)).hasMessageContaining("Zusatzmandanten");
        nichtsGeschrieben();
        alsRoot();
        aendere(k, e -> e.setVorname("Anna"));
        verwaltung.loesche(5L);
        verify(konten).delete(k);
    }

    @Test
    void umbenennenAufEinenLoginMitFremdemZusatzmandat_nurRoot() {
        MyUserEntity k = konto(5, "alpha", "user");
        zusatzmandat("frueher@example.com", "beta", true);
        assertThatThrownBy(() -> aendere(k, e -> e.setUsername("frueher@example.com"))).hasMessageContaining("Zusatzmandanten");
        assertThatThrownBy(() -> verwaltung.speichere(null, neu("frueher@example.com"), "x", "", null)).hasMessageContaining("Zusatzmandanten");
        nichtsGeschrieben();
    }

    // ---------- additional tenants ----------

    @Test
    void zusatzmandate_nurRoot_ohneHeimatUndDoppelte_geloeschtVorDemEinfuegen() {
        MyUserEntity k = konto(5, "alpha", "user");
        when(security.getAllowedMandate()).thenReturn(Set.of("alpha", "beta", "Beta", "gamma"));
        aendere(k, e -> e.setZusatz(List.of("beta")));
        assertThat(mandate).as("vom ADMIN von Hand geschickt").isEmpty();
        alsRoot();
        assertThatThrownBy(() -> aendere(k, e -> e.setZusatz(List.of("fremd")))).hasMessageContaining("steht nicht zur Auswahl");
        aendere(k, e -> e.setZusatz(List.of("alpha", "beta", "Beta", "gamma")));
        assertThat(mandate).extracting(UserMandate::getMandat).containsExactly("beta", "gamma");
        var reihe = org.mockito.Mockito.inOrder(zusatz);
        reihe.verify(zusatz, org.mockito.Mockito.atLeastOnce()).deleteByUsername(ANNA);
        reihe.verify(zusatz).flush();
        reihe.verify(zusatz, org.mockito.Mockito.times(2)).save(any());
    }

    @Test
    void zusatzmandate_unveraendertBleibenUnberuehrt_abgeschalteteWerdenNichtScharf() {
        alsRoot();
        MyUserEntity k = konto(5, "alpha", "user");
        zusatzmandat(ANNA, "beta", false);
        when(security.getAllowedMandate()).thenReturn(Set.of("gamma"));
        aendere(k, e -> e.setVorname("Anna"));
        verify(zusatz, never()).deleteByUsername(any());
        aendere(k, e -> e.getZusatz().add("gamma"));
        assertThat(mandate).extracting(z -> z.getMandat() + z.isActive()).containsExactly("betafalse", "gammatrue");
    }

    @Test
    void zusatzmandate_ziehenBeimUmbenennenMit() {
        MyUserEntity k = konto(5, "alpha", "user");
        zusatzmandat(ANNA, "beta", false);
        aendere(k, e -> e.setUsername("anna.neu@example.com"));
        assertThat(mandate).extracting(z -> z.getUsername() + " " + z.getMandat() + z.isActive()).containsExactly("anna.neu@example.com betafalse");
        verify(audit).logDestructiveAction(any(), eq("USER_CREDENTIALS_CHANGE"), any(), any(), contains("Login '" + ANNA + "'"));
    }

    // ---------- last ROOT, delete, lock ----------

    @Test
    void letztesOffenesRoot_wederEntzogenNochGeloeschtNochGesperrt() {
        alsRoot();
        MyUserEntity k = konto(5, "alpha", "root", "user");
        org.mockito.Mockito.doReturn(false).when(kontosperre).wennNichtLetztesRoot(anyLong(), any());
        when(kontosperre.setze(5L, true)).thenReturn(Ergebnis.LETZTES_ROOT);
        assertThatThrownBy(() -> verwaltung.loesche(5L)).hasMessageContaining("letzte offene ROOT-Konto");
        assertThatThrownBy(() -> verwaltung.sperre(5L, true)).hasMessageContaining("letzte offene ROOT-Konto");
        assertThatThrownBy(() -> aendere(k, e -> e.setRollen(List.of("user")), "", "root")).hasMessageContaining("letzten offenen ROOT-Konto");
        verify(konten, never()).save(any());
        verify(konten, never()).delete(any());
        verifyNoInteractions(audit, widerruf);
    }

    @Test
    void loeschen_beendetAnmeldungenUndZusatzmandate_mitProtokoll() {
        MyUserEntity k = konto(5, "alpha", "user");
        zusatzmandat(ANNA, "alpha", true);
        verwaltung.loesche(5L);
        verify(konten).delete(k);
        assertThat(mandate).isEmpty();
        verify(widerruf).widerrufe(ANNA);
        verify(audit).logDestructiveAction(eq("UI"), eq("USER_DELETE"), any(), eq("5"), contains("Mandat alpha"));
    }

    @Test
    void loeschenMisslingt_keinProtokoll() {
        konto(5, "alpha", "user");
        doThrow(new DataIntegrityViolationException("hängt noch")).when(transaktionen).commit(any());
        assertThatThrownBy(() -> verwaltung.loesche(5L)).isInstanceOf(DataIntegrityViolationException.class);
        verifyNoInteractions(audit, widerruf);
    }

    @ParameterizedTest
    @CsvSource({"true,USER_LOCK", "false,USER_UNLOCK"})
    void sperren_imEigenenMandatMitProtokoll(boolean sperren, String aktion) {
        konto(5, "alpha", "admin");
        when(kontosperre.setze(5L, sperren)).thenReturn(Ergebnis.GEAENDERT, Ergebnis.UNVERAENDERT, Ergebnis.NUR_ROOT, Ergebnis.UNBEKANNT);
        verwaltung.sperre(5L, sperren);
        verify(audit).logDestructiveAction(eq("UI"), eq(aktion), any(), eq("5"), any());
        verwaltung.sperre(5L, sperren);
        assertThatThrownBy(() -> verwaltung.sperre(5L, sperren)).hasMessageContaining("nur ROOT entsperren");
        assertThatThrownBy(() -> verwaltung.sperre(5L, sperren)).hasMessageContaining("nicht mehr");
        org.mockito.Mockito.verifyNoMoreInteractions(audit);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void eigenesKonto_nieGesperrt_auchNichtImWechsel(boolean imWechsel) {
        konto(5, "alpha", "user");
        when(imWechsel ? security.getOriginalUserId() : security.getId()).thenReturn(5L);
        assertThatThrownBy(() -> verwaltung.sperre(5L, true)).hasMessageContaining("eigene Konto");
        nichtsGeschrieben();
    }

    /** Karte 3442, 3443: refused by a listener, partly only at commit and then wrapped. */
    @Test
    void ablehnungBeimSchreiben_istEineMeldung() {
        MyUserEntity k = konto(5, "alpha", "user");
        doThrow(new TransactionSystemException("commit", new RuntimeException(new AccessDeniedException("Nur für ROOT.")))).when(transaktionen).commit(any());
        assertThatThrownBy(() -> aendere(k, e -> { })).isInstanceOf(Abgelehnt.class).hasMessage("Nur für ROOT.");
        verifyNoInteractions(audit);
    }

    // ---------- sign-in ----------

    @Test
    void link_nurMitWegUndNichtFuerOpenIdKonten() {
        MyUserEntity k = konto(5, "alpha", "user");
        when(email.linkSenden(ANNA)).thenReturn(true, false);
        verwaltung.sendeLink(5L);
        assertThatThrownBy(() -> verwaltung.sendeLink(5L)).hasMessageContaining("Kein Versand");
        k.setPasswordless(true);
        assertThatThrownBy(() -> verwaltung.sendeLink(5L)).hasMessageContaining("Kein Versand");
        verify(email, org.mockito.Mockito.times(2)).linkSenden(ANNA);
        verwaltung.vergissAnmeldung(5L);
        verify(gemerkte).deleteAllByUsername(ANNA);
    }

    @Test
    void wechsel_nurRoot_nichtZuSichUndNichtAusEinemWechsel() {
        konto(1, "alpha", "root");
        konto(5, "alpha", "user");
        assertThatThrownBy(() -> verwaltung.wechsleZu(5L)).hasMessageContaining("Keine Berechtigung");
        alsRoot();
        assertThatThrownBy(() -> verwaltung.wechsleZu(1L)).hasMessageContaining("nicht selbst");
        verify(security, never()).startImpersonation(any());
        assertThatThrownBy(() -> verwaltung.wechsleZu(5L)).as("abgelehnt").hasMessageContaining("nicht ausgeführt");
        when(security.isImpersonating()).thenReturn(false, true);
        verwaltung.wechsleZu(5L);
        assertThatThrownBy(() -> verwaltung.wechsleZu(5L)).hasMessageContaining("bereits im Wechsel");
        verify(security, org.mockito.Mockito.times(2)).startImpersonation(5L);
    }

    // ---------- one role, for a page of a module (Karte 3456) ----------

    private static PlaintextRoleProvider modul(String... rollen) {
        return () -> Set.of(rollen);
    }

    private final PlaintextRoleProvider notiz = modul("notiz", "admin", "herdr", "mandat_x", "system", "geteilt");
    private final PlaintextRoleProvider anderes = modul("anderes", "geteilt");

    private void mitModulen() {
        alsRoot();
        ModuleRoleDeclarationProvider zuordnung = mock(ModuleRoleDeclarationProvider.class); // the configuration names the role as well
        when(zuordnung.getDeclaredRoles()).thenReturn(Set.of(PlaintextRole.of("notiz")));
        PlaintextRoleRegistry echt = new PlaintextRoleRegistry(List.of(notiz, anderes, zuordnung));
        when(register.gehoertNur(any(), any())).thenAnswer(i -> echt.gehoertNur(i.getArgument(0), i.getArgument(1)));
    }

    @Test
    void modulrolleGebenUndNehmen_alleAnderenRollenBleiben_mitProtokoll() {
        mitModulen();
        MyUserEntity k = konto(5, "beta", "user", "ROOT", "PROPERTY_MEHR", "unbekannt", "mandat_alt");
        Set<String> vorher = Set.copyOf(k.getRoles());
        assertThat(verwaltung.setze(notiz, "ROLE_Notiz", ANNA, true)).isTrue();
        assertThat(k.getRoles()).containsAll(vorher).contains("notiz").hasSize(vorher.size() + 1);
        assertThat(verwaltung.setze(notiz, "notiz", ANNA, true)).as("schon da").isFalse();
        verify(audit).logDestructiveAction(eq("UI"), eq("USER_ROLES_CHANGED"), any(), eq("5"), contains("vergeben: [notiz]; durch: leitung@example.com"));
        assertThat(verwaltung.setze(notiz, "notiz", ANNA, false)).isTrue();
        assertThat(k.getRoles()).isEqualTo(vorher);
        verify(audit).logDestructiveAction(any(), any(), any(), any(), contains("entzogen: [notiz]"));
    }

    @Test
    void modulrolleNehmen_jedeSchreibweise() {
        mitModulen();
        MyUserEntity k = konto(5, "beta", "user", "ROLE_NOTIZ", "Notiz");
        verwaltung.setze(notiz, "notiz", ANNA, false);
        assertThat(k.getRoles()).contains("user").noneMatch(r -> r.toLowerCase().contains("notiz"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"anderes", "geteilt", "admin", "ROLE_ADMIN", "root", "herdr", "mandat_x", "system", "unbekannt", " "})
    void modulrolle_nurDieEigeneUndKeinePrivilegierte(String rolle) {
        mitModulen();
        konto(5, "beta", "user");
        assertThatThrownBy(() -> verwaltung.setze(notiz, rolle, ANNA, true)).isInstanceOf(RollenVergabe.Abgelehnt.class);
        nichtsGeschrieben();
    }

    @Test
    void modulrolle_nurRoot_nichtImWechsel_nurAngemeldeteModule() {
        mitModulen();
        konto(5, "alpha", "user");
        assertThatThrownBy(() -> verwaltung.setze(modul("notiz"), "notiz", ANNA, true)).as("nicht registriert").isInstanceOf(Abgelehnt.class);
        assertThatThrownBy(() -> verwaltung.setze(null, "notiz", ANNA, true)).isInstanceOf(Abgelehnt.class);
        assertThatThrownBy(() -> verwaltung.setze(notiz, "notiz", "niemand@example.com", true)).isInstanceOf(Abgelehnt.class);
        when(security.isImpersonating()).thenReturn(true);
        assertThatThrownBy(() -> verwaltung.setze(notiz, "notiz", ANNA, true)).as("im Wechsel").isInstanceOf(Abgelehnt.class);
        when(security.isImpersonating()).thenReturn(false);
        when(security.ifGranted("ROLE_root")).thenReturn(false);
        assertThatThrownBy(() -> verwaltung.setze(notiz, "notiz", ANNA, true)).as("ADMIN").isInstanceOf(Abgelehnt.class);
        nichtsGeschrieben();
    }
}
