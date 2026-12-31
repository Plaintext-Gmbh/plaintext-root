/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController;
import ch.plaintext.boot.plugins.security.model.MyRememberMe;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyRememberMeRepository;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.boot.plugins.security.service.KontosperreService;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for MyUserBackingBean
 */
@ExtendWith(MockitoExtension.class)
class MyUserBackingBeanTest {

    @Mock
    private MyUserRepository repo;

    @Mock
    private MyRememberMeRepository rememberMeRepo;

    @Mock
    private PlaintextSecurity plaintextSecurity;

    @Mock
    private FacesContext facesContext;

    @Mock
    private ExternalContext externalContext;

    @Mock
    private HttpServletRequest httpRequest;

    @Mock
    private UserMandateRepository userMandateRepo;

    @Mock
    private EmailAnmeldungController emailAnmeldung;

    /** Forensics 23.08.2026: audit log for role changes and deletions. */
    @Mock
    private ch.plaintext.audit.DestructiveActionAuditService auditService;

    /** Card 1451: the password tests need an encoder; the other tests keep a stored hash. */
    @Mock
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    /** Card 1495 (S-5): ends remember-me logins and sessions after a password set by the admin. */
    @Mock
    private ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf anmeldedatenWiderruf;

    @Mock
    private ch.plaintext.boot.plugins.security.service.KontosperreService kontosperre;

    @InjectMocks
    private MyUserBackingBean backingBean;

    private MyUserEntity testUser;

    @BeforeEach
    void setUp() {
        testUser = new MyUserEntity();
        testUser.setId(1L);
        testUser.setUsername("test@example.com");
        testUser.setPassword("$2a$10$hashedPassword");
        testUser.setMandat("test_mandat");

        lenient().when(plaintextSecurity.getMandat()).thenReturn("test_mandat");
        // Mock admin role so init() will call repo.findAll()
        lenient().when(plaintextSecurity.ifGranted("ROLE_admin")).thenReturn(true);
        lenient().when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(false);
        // Karte 3243: another open ROOT account exists, so the action runs
        lenient().when(kontosperre.wennNichtLetztesRoot(anyLong(), any())).thenAnswer(i -> {
            i.getArgument(1, Runnable.class).run();
            return true;
        });
    }

    @Test
    void testInit_ShouldLoadUsersAndRememberMes() {
        // Given
        List<MyUserEntity> usersList = new ArrayList<>();
        usersList.add(testUser);
        List<MyRememberMe> rememberMes = new ArrayList<>();

        when(repo.findAll()).thenReturn(usersList);
        when(rememberMeRepo.findAll()).thenReturn(rememberMes);

        // When
        backingBean.init();

        // Then
        assertNotNull(backingBean.getUsers());
        assertEquals(1, backingBean.getUsers().size(),
            "Expected 1 user to be loaded for mandate test_mandat");
        assertEquals(testUser, backingBean.getUsers().get(0));
        verify(repo, times(1)).findAll();
        verify(rememberMeRepo, times(1)).findAll();
    }

    /**
     * Forensics 23.08.2026, item 4: "New user" no longer creates a row. The empty entity that used to
     * be persisted immediately left an orphan row with an empty {@code username} behind on every
     * cancelled dialog.
     */
    @Test
    void testNewUser_ShouldNotPersistEmptyEntity() {
        // When
        backingBean.newUser();

        // Then
        assertNotNull(backingBean.getSelected());
        assertNull(backingBean.getSelected().getId(), "Die neue Entity darf noch keine ID haben");
        // Card 1449 S-8: a non-ROOT gets their own tenant, not "default".
        assertEquals("test_mandat", backingBean.getSelected().getMandat());
        verify(repo, never()).save(any(MyUserEntity.class));
        verify(repo, never()).findAll();
    }

    /**
     * 27.11.2026: a table request (filter, sort) while the "Neuer Benutzer" dialog is open writes an
     * empty row selection; it must not wipe the dialog entity.
     */
    @Test
    void newUser_tabellenAuswahlNullLaesstDialogEntityStehen() {
        backingBean.newUser();
        MyUserEntity neu = backingBean.getSelected();
        backingBean.setTabellenAuswahl(null);
        assertSame(neu, backingBean.getSelected());
    }

    /** Card 1449 S-8: ROOT keeps "default" as the preset and chooses the tenant in the dialog. */
    @Test
    void newUser_alsRoot_behaeltDefaultVorgabe() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        backingBean.newUser();
        assertEquals("default", backingBean.getSelected().getMandat());
    }

    /**
     * Card 1449 S-8: an ADMIN creates a new account in their OWN tenant and the role allowlist lets
     * that tenant role through. Before, the account landed in "default" (or the allowlist rejected it).
     */
    @Test
    void save_neuerBenutzerDesAdminsLandetImEigenenMandanten() {
        backingBean.newUser();
        MyUserEntity neu = backingBean.getSelected();
        neu.setUsername("neu@example.com");
        neu.setPassword("geheim-123");
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user")));
        when(passwordEncoder.encode(any())).thenReturn("$2a$10$encoded");
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(repo.findAll()).thenReturn(new ArrayList<>());
        lenient().when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(facesContext, never()).validationFailed();
        org.mockito.ArgumentCaptor<MyUserEntity> gespeichert = org.mockito.ArgumentCaptor.forClass(MyUserEntity.class);
        verify(repo).save(gespeichert.capture());
        assertEquals("test_mandat", gespeichert.getValue().getMandat());
    }

    @Test
    void testSelect_ShouldSetPasswordField() {
        // Given
        backingBean.setSelected(testUser);

        // When
        backingBean.select();

        // Then
        assertEquals(testUser.getPassword(), backingBean.getMyUserPw());
    }

    //@Test
    void testDelete_ShouldDeleteUserAndReload() {
        // Given
        backingBean.setSelected(testUser);
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        // When
        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            backingBean.delete();
        }

        // Then
        assertNull(backingBean.getSelected());
        verify(repo, times(1)).delete(testUser);
        verify(repo, times(1)).findAll();
        verify(facesContext, times(1)).addMessage(isNull(), any(FacesMessage.class));
    }

    //@Test
    void testDeleteRememberMe_ShouldDeleteAndReload() {
        // Given
        MyRememberMe rememberMe = new MyRememberMe();
        backingBean.setSelectedRememberMe(rememberMe);
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        // When
        backingBean.deleteRememberMe();

        // Then
        verify(rememberMeRepo, times(1)).delete(rememberMe);
        verify(repo, times(1)).findAll();
        verify(rememberMeRepo, times(1)).findAll(); // once in init (called by deleteRememberMe)
    }

    @Test
    void testOnToggle_ShouldToggleRemlistColapsed() {
        // Given
        boolean initialState = backingBean.isRemlistcolapsed();

        // When
        backingBean.onToggle();

        // Then
        assertEquals(!initialState, backingBean.isRemlistcolapsed());

        // Toggle again
        backingBean.onToggle();
        assertEquals(initialState, backingBean.isRemlistcolapsed());
    }

    @Test
    void testSendMagicLink_ShouldSendAndShowInfo() {
        // Given
        backingBean.setSelected(testUser);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            when(emailAnmeldung.linkSenden("test@example.com")).thenReturn(true);

            // When
            backingBean.sendMagicLink();

            // Then
            verify(emailAnmeldung).linkSenden("test@example.com");
            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_INFO));
        }
    }

    @Test
    void testSendMagicLink_ShouldShowWarn_WhenNotSent() {
        // Given
        backingBean.setSelected(testUser);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            when(emailAnmeldung.linkSenden("test@example.com")).thenReturn(false);

            // When
            backingBean.sendMagicLink();

            // Then
            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_WARN));
        }
    }

    @Test
    void testHasRememberMeEntries_WhenEntriesExist_ShouldReturnTrue() {
        // Given
        String username = "test@example.com";
        List<MyRememberMe> entries = Arrays.asList(new MyRememberMe());

        when(rememberMeRepo.findAllByUsername(username)).thenReturn(entries);

        // When
        boolean result = backingBean.hasRememberMeEntries(username);

        // Then
        assertTrue(result);
        verify(rememberMeRepo, times(1)).findAllByUsername(username);
    }

    @Test
    void testHasRememberMeEntries_WhenNoEntriesExist_ShouldReturnFalse() {
        // Given
        String username = "test@example.com";
        when(rememberMeRepo.findAllByUsername(username)).thenReturn(new ArrayList<>());

        // When
        boolean result = backingBean.hasRememberMeEntries(username);

        // Then
        assertFalse(result);
        verify(rememberMeRepo, times(1)).findAllByUsername(username);
    }

    @Test
    void testDeleteRememberMeForUser_ShouldDeleteAndReload() {
        // Given
        String username = "test@example.com";
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        // When
        backingBean.deleteRememberMeForUser(username);

        // Then
        verify(rememberMeRepo, times(1)).deleteAllByUsername(username);
        verify(repo, times(1)).findAll();
        verify(rememberMeRepo, times(1)).findAll();
    }

    /**
     * Card 318: when saving the additional tenants the delete has to go into the DB BEFORE the inserts
     * (with a flush in between). Otherwise Hibernate flushes the inserts first and a re-inserted
     * (username, mandat) that still exists as an old row violates the unique index uq_user_mandate
     * (DataIntegrityViolation, e.g. simon+guild42). Additionally guarantees that the home tenant and
     * duplicates are filtered out.
     */
    @Test
    void saveZusatzMandate_flushtDeleteVorInserts_undFiltertHeimatUndDuplikate() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        testUser.setUsername("user@example.com");
        testUser.setMandat("lauftage2026"); // home tenant
        backingBean.setSelected(testUser);
        // Form list: guild42 (already exists in the DB), home lauftage2026 (skip),
        // guild42 again (duplicate, skip), plaintext (new).
        backingBean.setSelectedZusatzMandate(new ArrayList<>(
                Arrays.asList("guild42", "lauftage2026", "guild42", "plaintext")));

        backingBean.saveZusatzMandate();

        org.mockito.InOrder ordered = inOrder(userMandateRepo);
        ordered.verify(userMandateRepo).deleteByUsername("user@example.com");
        ordered.verify(userMandateRepo).flush(); // <-- the fix: forces the delete before the insert
        ordered.verify(userMandateRepo, times(2)).save(any()); // only guild42 + plaintext (home/duplicate filtered out)
        verifyNoMoreInteractions(userMandateRepo);
    }

    // ---- Card 1331: a start page that does not exist is not saved ----

    @Test
    void save_lehntNichtExistierendeStartseiteAb() {
        testUser.setMandat("test_mandat");
        testUser.setStartpage("Index.html"); // the value of 23.09.2026 (capital I)
        backingBean.setSelected(testUser);
        jakarta.servlet.ServletContext servletContext = mock(jakarta.servlet.ServletContext.class);
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getContext()).thenReturn(servletContext);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_nimmtExistierendeStartseite_positivkontrolle() throws Exception {
        testUser.setMandat("test_mandat");
        testUser.setStartpage("auszahlungen.html");
        backingBean.setSelected(testUser);
        jakarta.servlet.ServletContext servletContext = mock(jakarta.servlet.ServletContext.class);
        when(servletContext.getResource("/auszahlungen.xhtml")).thenReturn(java.net.URI.create("file:/a").toURL());
        when(facesContext.getExternalContext()).thenReturn(externalContext);
        when(externalContext.getContext()).thenReturn(servletContext);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user")));
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    @Test
    void save_laesstUnveraenderteAltStartseiteDurch() {
        // schuetu-prod: drei Benutzer auf "dashboard.htm" (Form ungueltig, der Resolver ignoriert sie
        // schon immer). Wer an so einem Benutzer etwas anderes aendert, darf nicht daran scheitern.
        testUser.setMandat("test_mandat");
        testUser.setStartpage("dashboard.htm");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user")));
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setStartpage("dashboard.htm");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    // ---- Card 307, K1: server-side role allowlist (an ADMIN must not make themselves/others ROOT) ----

    // ---- Karte 3207: mandate on saving ----

    private void speichereAlsAdminMitMandat(String mandat) {
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_BISHER")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        lenient().when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        testUser.setRoles(new HashSet<>(Arrays.asList("user")));
        testUser.setMandat(mandat);
        testUser.setPassword("$2a$10$hashed"); // save() leaves it empty for the next round
        backingBean.setSelected(testUser);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }
    }

    @Test
    void save_mandatAlsAdmin_anderesWirdAbgelehnt() {
        speichereAlsAdminMitMandat("anderes");
        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_mandatAlsAdmin_leeresWirdAbgelehnt() {
        speichereAlsAdminMitMandat("");
        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_mandatAlsAdmin_bisherigesUndEigenesBleibenErlaubt() {
        speichereAlsAdminMitMandat("bisher");
        speichereAlsAdminMitMandat("test_mandat");
        verify(repo, times(2)).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    @Test
    void save_lehntRootRolleAb_wennAkteurNichtRootIst() {
        // Actor = ADMIN (setUp: ROLE_root=false, ROLE_admin=true). Attack: "root" into the role field.
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("admin", "root")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("admin", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        // The ROOT grant must NOT be persisted.
        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_erlaubtRootRolle_wennAkteurRootIst() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true); // Actor = ROOT
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("admin", "root")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("admin", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    /** Karte 3442: an account that moves into the tenant of the invented people is refused at commit, so the reason arrives wrapped. */
    @Test
    void save_erstBeimCommitAbgelehnt_nenntDenGrund() {
        speichernScheitertAn(new IllegalStateException("commit", new AccessDeniedException("nur ROOT")));
        verify(facesContext).validationFailed();
        assertEquals("", testUser.getPassword(), "das Formular lässt sich nochmals speichern");
    }

    @Test
    void save_andererFehlerBleibtEinFehler() {
        IllegalStateException weg = new IllegalStateException("Datenbank weg");
        assertSame(weg, assertThrows(IllegalStateException.class, () -> speichernScheitertAn(weg)));
        verify(facesContext, never()).validationFailed();
    }

    private void speichernScheitertAn(RuntimeException fehler) {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(List.of("user")));
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenThrow(fehler);
        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }
    }

    // ---- Separation of responsibilities: admin grants module roles, root grants administration rights ----

    @Test
    void save_erlaubtModulRolle_wennAkteurAdminIst() {
        // Module roles are NOT privileged roles — granting them is the admin's job.
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user", "wiki", "finanzen")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    @Test
    void save_lehntAdminRolleAb_wennAkteurNichtRootIst() {
        // Previously only "root" was privileged — so an admin could appoint further admins and
        // thereby circumvent their own restriction.
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user", "admin")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_erlaubtBestehendeAdminRolle_auchFuerNichtRoot() {
        // Existing data stays editable: the restriction only applies to granting anew.
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("admin", "wiki")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("admin", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    // ---- Forensics 23.08.2026, K1: the REVOCATION side. The allowlist only checks what WAS submitted —
    // ---- what is missing went unseen so far. Exactly that is how an administrator account silently lost root/admin.

    /**
     * A non-root must not be able to revoke privileged roles at all: hard rejection,
     * nothing is saved.
     */
    @Test
    void save_lehntEntzugPrivilegierterRolleAb_wennAkteurNichtRootIst() {
        // Actor = ADMIN (setUp). The user has 'admin' persisted — the submission omits it.
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(List.of("user")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("admin", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
        verify(facesContext).addMessage(isNull(), argThat(msg ->
                msg.getSeverity() == FacesMessage.SEVERITY_ERROR
                        && msg.getDetail().contains("admin")));
        assertFalse(backingBean.isRollenEntzugAusstehend(),
                "Ein Nicht-root bekommt keine Rueckfrage, sondern eine Ablehnung");
    }

    /**
     * The incident of that evening: a <b>root</b> actor revokes root/admin. Do not block, but
     * do not save without comment either — an explicit confirmation is required.
     */
    @Test
    void save_verlangtBestaetigung_wennRootPrivilegierteRollenEntzieht() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>()); // empty selection from the phone

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("root", "admin", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
        assertTrue(backingBean.isRollenEntzugAusstehend());
        assertTrue(backingBean.getRollenEntzugFrage().contains("test@example.com"));
        assertTrue(backingBean.getRollenEntzugFrage().contains("admin"));
        assertTrue(backingBean.getRollenEntzugFrage().contains("root"));
    }

    /** After the confirmation by root it is saved — and the change lands in the audit log. */
    @Test
    void bestaetigterEntzug_speichertUndSchreibtAudit() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        when(plaintextSecurity.getUser()).thenReturn("root@root.root");
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(List.of("user")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("root", "admin", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();                                   // 1st attempt: query back
            assertTrue(backingBean.isRollenEntzugAusstehend());
            backingBean.bestaetigeRollenEntzugUndSpeichere();      // 2nd attempt: confirmed
        }

        verify(repo).save(any(MyUserEntity.class));
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(auditService).logDestructiveAction(eq("UI"), eq("USER_ROLES_CHANGED"),
                eq("MyUserEntity"), eq("1"), detail.capture());
        assertTrue(detail.getValue().contains("entzogen: [admin, root]"), detail.getValue());
        assertTrue(detail.getValue().contains("root@root.root"), detail.getValue());
        assertFalse(backingBean.isRollenEntzugAusstehend(), "Bestaetigung darf nicht weitergelten");
    }

    /** "Cancel" saves nothing and clears the confirmation state. */
    @Test
    void brichRollenEntzugAb_speichertNichtsUndSetztZustandZurueck() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        testUser.setMandat("test_mandat");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(List.of("user")));

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("root", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
            assertTrue(backingBean.isRollenEntzugAusstehend());
            backingBean.brichRollenEntzugAb();
        }

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(auditService, never()).logDestructiveAction(any(), any(), any(), any(), any());
        assertFalse(backingBean.isRollenEntzugAusstehend());
    }

    /**
     * A tenant switch formally revokes the privileged role {@code PROPERTY_MANDAT_*} — but there
     * is a separate, visible field for that. A query back on every tenant switch would
     * devalue the warning, so it stays out of scope.
     */
    @Test
    void save_fragtNichtNach_beiReinemMandatswechsel() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(List.of("user")));
        testUser.setMandat("neuer_mandant");

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        assertFalse(backingBean.isRollenEntzugAusstehend());
    }

    // ---- Forensics 23.08.2026, K2: an incomplete submission must not mean a total loss ----

    /**
     * The roles hidden in the dialog ({@code PROPERTY_*}, tenant) never come back from the form.
     * Previously every save silently deleted them along the way.
     */
    @Test
    void setSelectedRolesList_bewahrtImDialogAusgeblendeteRollen() {
        testUser.setRoles(new HashSet<>(Arrays.asList(
                "user", "admin", "PROPERTY_QUERZUGRIFF", "PROPERTY_MANDAT_TEST_MANDAT")));
        backingBean.setSelected(testUser);

        backingBean.setSelectedRolesList(new ArrayList<>(List.of("user")));

        assertTrue(testUser.getRoles().contains("PROPERTY_QUERZUGRIFF"),
                "PROPERTY_-Rollen sind im Dialog unsichtbar und duerfen nicht mitgeloescht werden");
        assertTrue(testUser.getRoles().contains("PROPERTY_MANDAT_TEST_MANDAT"));
        assertTrue(testUser.getRoles().contains("user"));
        assertFalse(testUser.getRoles().contains("admin"),
                "Sichtbare, abgewaehlte Rollen bleiben abgewaehlt — darueber entscheidet der Entzugs-Schutz");
    }

    // ---- Forensics 23.08.2026, K3: a deletion is visible in production and in the audit log ----

    @Test
    void delete_schreibtAuditEintrag() {
        when(plaintextSecurity.getUser()).thenReturn("admin@example.com");
        testUser.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        backingBean.setSelected(testUser);
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo).delete(testUser);
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(auditService).logDestructiveAction(eq("UI"), eq("USER_DELETE"),
                eq("MyUserEntity"), eq("1"), detail.capture());
        assertTrue(detail.getValue().contains("test@example.com"), detail.getValue());
        assertTrue(detail.getValue().contains("admin@example.com"), detail.getValue());
    }

    /** Karte 3050: mit dem Konto enden seine Anmeldungen und Zusatzmandate, massgebend ist der gespeicherte Name. */
    @Test
    void delete_beendetAnmeldungenUndZusatzmandate() {
        MyUserEntity gespeichert = new MyUserEntity();
        gespeichert.setUsername("test@example.com");
        when(repo.findById(1L)).thenReturn(java.util.Optional.of(gespeichert));
        testUser.setUsername("im-dialog-geaendert@example.com");
        backingBean.setSelected(testUser);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(userMandateRepo).deleteByUsername("test@example.com");
        verify(anmeldedatenWiderruf).widerrufe("test@example.com");
    }

    // ---- Karte 3243: Konto sperren ----

    /** The account is ROOT in the database; the service refuses, so nothing may be written. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void letztesOffenesRootWirdWederGeloeschtNochEntzogen(boolean loeschen) {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        MyUserEntity gespeichert = new MyUserEntity();
        gespeichert.setId(1L);
        gespeichert.setUsername("test@example.com");
        gespeichert.setRoles(new HashSet<>(Arrays.asList("root", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichert));
        doReturn(false).when(kontosperre).wennNichtLetztesRoot(anyLong(), any());
        testUser.addRole("user");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(List.of("user")));
        ReflectionTestUtils.setField(backingBean, "myUserPw", testUser.getPassword());
        ReflectionTestUtils.setField(backingBean, "rollenEntzugBestaetigt", true);
        try (MockedStatic<FacesContext> faces = mockStatic(FacesContext.class)) {
            faces.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            if (loeschen) {
                backingBean.delete();
            } else {
                backingBean.save();
            }
        }
        verify(kontosperre).wennNichtLetztesRoot(eq(1L), any());
        verify(repo, never()).delete(any());
        verify(repo, never()).save(any());
        verify(auditService, never()).logDestructiveAction(any(), any(), any(), any(), any());
    }

    /** The click as {@code pt:zeilenAktion} sends it; {@code testUser} is the row and the stored account. */
    private void klickeSperre(boolean sperren) {
        lenient().when(repo.findById(1L)).thenReturn(Optional.of(testUser));
        backingBean.getUsers().add(testUser);
        try (MockedStatic<FacesContext> faces = mockStatic(FacesContext.class);
             MockedStatic<ZeilenSchluessel> schluessel = mockStatic(ZeilenSchluessel.class)) {
            faces.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            schluessel.when(ZeilenSchluessel::text).thenReturn("test@example.com");
            if (sperren) {
                backingBean.sperrenBySchluessel();
            } else {
                backingBean.entsperrenBySchluessel();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void sperre_imEigenenMandatMitAudit(boolean sperren) {
        when(kontosperre.setze(1L, sperren)).thenReturn(KontosperreService.Ergebnis.GEAENDERT);
        klickeSperre(sperren);
        verify(kontosperre).setze(1L, sperren);
        verify(auditService).logDestructiveAction(eq("UI"), eq(sperren ? "USER_LOCK" : "USER_UNLOCK"), eq("MyUserEntity"),
                eq("1"), contains("test@example.com"));
    }

    @Test
    void sperre_letztesRootKontoOhneAudit() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        testUser.addRole("root");
        when(kontosperre.setze(1L, true)).thenReturn(KontosperreService.Ergebnis.LETZTES_ROOT);
        klickeSperre(true);
        verify(auditService, never()).logDestructiveAction(any(), any(), any(), any(), any());
    }

    @Test
    void sperre_adminNichtFuerRootKonto() {
        testUser.addRole("root");
        klickeSperre(true);
        klickeSperre(false);
        verifyNoInteractions(kontosperre);
    }

    @Test
    void sperre_adminNichtImFremdenMandat() {
        testUser.setMandat("fremd");
        klickeSperre(true);
        klickeSperre(false);
        verifyNoInteractions(kontosperre);
    }

    @Test
    void sperre_adminNichtFuerMehrmandantenKonto() {
        ch.plaintext.boot.plugins.security.model.UserMandate zusatz = new ch.plaintext.boot.plugins.security.model.UserMandate();
        zusatz.setMandat("fremd");
        when(userMandateRepo.findByUsernameAndActiveTrue("test@example.com")).thenReturn(List.of(zusatz));
        klickeSperre(true);
        verifyNoInteractions(kontosperre);
    }

    @Test
    void sperre_ohneVerwalterrolle() {
        when(plaintextSecurity.ifGranted("ROLE_admin")).thenReturn(false);
        klickeSperre(true);
        verifyNoInteractions(kontosperre);
    }

    /** Signed in as somebody else, the own account is still the original one. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void sperre_nieDasEigeneKonto(boolean alsAnderePerson) {
        lenient().when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        when(plaintextSecurity.getId()).thenReturn(alsAnderePerson ? 99L : 1L);
        lenient().when(plaintextSecurity.getOriginalUserId()).thenReturn(alsAnderePerson ? 1L : null);
        klickeSperre(true);
        verifyNoInteractions(kontosperre);
    }

    @Test
    void rollenauswahlZeigtDemAdminNurRollenDesEigenenMandanten() {
        MyUserEntity fremd = new MyUserEntity();
        fremd.setMandat("fremd");
        fremd.addRole("rolle-fremd");
        when(plaintextSecurity.getMandat()).thenReturn("eigen");
        when(repo.findAll()).thenReturn(List.of(fremd));

        assertFalse(backingBean.getAvailableRoles().contains("rolle-fremd"));
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        assertTrue(backingBean.getAvailableRoles().contains("rolle-fremd"));
    }

    @Test
    void delete_schreibtKeinAudit_wennLoeschenFehlschlaegt() {
        backingBean.setSelected(testUser);
        doThrow(new RuntimeException("DB weg")).when(repo).delete(any());
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(auditService, never()).logDestructiveAction(any(), any(), any(), any(), any());
    }

    /** A save without a role change must not flood the audit log. */
    @Test
    void save_schreibtKeinAudit_ohneRollenaenderung() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        testUser.setMandat("test_mandat");
        testUser.addRole("user");
        backingBean.setSelected(testUser);
        backingBean.setMyUserPw(testUser.getPassword());

        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(auditService, never()).logDestructiveAction(any(), any(), any(), any(), any());
        // Card 1495: no password change -> the account's logins stay.
        verify(anmeldedatenWiderruf, never()).passwortGeaendert(any(), any());
    }

    // ---- Card 1451 (review 1449, S-1): an ADMIN must not take over a root account of their tenant ----

    /** Persisted root account of the actor's tenant, as the repository returns it. */
    private MyUserEntity gespeichertesRootKonto() {
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setPasswordless(true);
        persisted.setRoles(new HashSet<>(Arrays.asList("root", "admin", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        return persisted;
    }

    @Test
    void save_lehntPasswortAmRootKontoAb_wennAkteurNichtRootIst() {
        // Actor = ADMIN (setUp). Attack: untick "Ohne Passwort" and set an own password on the root account.
        testUser.setRoles(new HashSet<>(Arrays.asList("root", "admin", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        testUser.setPasswordless(false);
        testUser.setPassword("Uebernahme-2026!");
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesRootKonto()));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_erlaubtPasswortAmRootKonto_wennAkteurRootIst() {
        // Positive control: the same change by ROOT goes through.
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        when(plaintextSecurity.getUser()).thenReturn("root2@example.com");
        testUser.setRoles(new HashSet<>(Arrays.asList("root", "admin", "user", "PROPERTY_MANDAT_TEST_MANDAT")));
        testUser.setPasswordless(false);
        testUser.setPassword("Neu-2026!");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("root", "admin", "user")));
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesRootKonto()));
        when(passwordEncoder.encode("Neu-2026!")).thenReturn("$2a$12$neu");
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
        // The takeover path is now audited (review AR-1): password and "Ohne Passwort" of a foreign account.
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(auditService).logDestructiveAction(eq("UI"), eq("USER_CREDENTIALS_CHANGE"),
                eq("MyUserEntity"), eq("1"), detail.capture());
        assertTrue(detail.getValue().contains("Passwort"), detail.getValue());
        assertTrue(detail.getValue().contains("Ohne Passwort true -> false"), detail.getValue());
        assertTrue(detail.getValue().contains("root2@example.com"), detail.getValue());
    }

    @Test
    void save_erlaubtPasswortAmUserKonto_fuerAdmin() {
        // Negative control of the lock: an ordinary account of the tenant stays administrable by ADMIN.
        when(plaintextSecurity.getUser()).thenReturn("admin@example.com");
        testUser.setPassword("Neu-2026!");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user")));
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(passwordEncoder.encode("Neu-2026!")).thenReturn("$2a$12$neu");
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
        verify(auditService).logDestructiveAction(eq("UI"), eq("USER_CREDENTIALS_CHANGE"),
                eq("MyUserEntity"), eq("1"), anyString());
        // Card 1495 (S-5): the new password ends remember-me tokens and sessions of the account.
        verify(anmeldedatenWiderruf).passwortGeaendert(1L, "test@example.com");
    }

    @Test
    void save_schreibtKeinAnmeldedatenAudit_beiEigenemKonto() {
        // A user changing their own password is not an account takeover.
        when(plaintextSecurity.getUser()).thenReturn("test@example.com");
        testUser.setPassword("Neu-2026!");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user")));
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        when(repo.findById(1L)).thenReturn(Optional.of(persisted));
        when(passwordEncoder.encode("Neu-2026!")).thenReturn("$2a$12$neu");
        when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo).save(any(MyUserEntity.class));
        verify(auditService, never()).logDestructiveAction(anyString(), eq("USER_CREDENTIALS_CHANGE"),
                anyString(), anyString(), anyString());
    }

    @Test
    void delete_lehntRootKontoAb_wennAkteurNichtRootIst() {
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesRootKonto()));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo, never()).delete(any(MyUserEntity.class));
    }

    @Test
    void delete_erlaubtRootKonto_wennAkteurRootIst() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesRootKonto()));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo).delete(testUser);
    }

    // ---- Card 3051: an account with an operator role is as protected as a root account ----

    private MyUserEntity gespeichertesKonto(String... rollen) {
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList(rollen)));
        return persisted;
    }

    @ParameterizedTest
    @ValueSource(strings = {"herdr", "support-betreiber", "ROLE_SHORTSRENDERER"})
    void save_lehntPasswortAmBetreiberKontoAb_wennAkteurNichtRootIst(String rolle) {
        testUser.setRoles(new HashSet<>(Arrays.asList("user", rolle, "PROPERTY_MANDAT_TEST_MANDAT")));
        testUser.setPassword("Uebernahme-2026!");
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(
                gespeichertesKonto("user", rolle, "PROPERTY_MANDAT_TEST_MANDAT")));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void delete_lehntBetreiberKontoAb_wennAkteurNichtRootIst() {
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesKonto("user", "support-betreiber")));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo, never()).delete(any(MyUserEntity.class));
    }

    @Test
    void delete_nullInDenRollenHebtDenSchutzNichtAuf() {
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesKonto(null, "user", "support-betreiber")));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo, never()).delete(any(MyUserEntity.class));
    }

    @Test
    void delete_erlaubtAdminKontoDesEigenenMandanten_fuerAdmin() {
        // Negative control: "admin" and the tenant role are privileged to grant, but do not lock the account.
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(
                gespeichertesKonto("user", "admin", "PROPERTY_MANDAT_TEST_MANDAT")));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo).delete(testUser);
    }

    // ---- Card 1460 (review 2, N-1): an ADMIN must not take over an account with a foreign additional tenant ----

    /** Active additional tenant of the login, as user_mandate returns it. */
    private static ch.plaintext.boot.plugins.security.model.UserMandate zusatzmandat(String login, String mandat) {
        ch.plaintext.boot.plugins.security.model.UserMandate um = new ch.plaintext.boot.plugins.security.model.UserMandate();
        um.setUsername(login);
        um.setMandat(mandat);
        um.setActive(true);
        return um;
    }

    /** Persisted ordinary account of the actor's tenant (test_mandat). */
    private MyUserEntity gespeichertesUserKonto() {
        MyUserEntity persisted = new MyUserEntity();
        persisted.setId(1L);
        persisted.setUsername("test@example.com");
        persisted.setRoles(new HashSet<>(Arrays.asList("user", "PROPERTY_MANDAT_TEST_MANDAT")));
        return persisted;
    }

    /** Runs save() as ADMIN (setUp) with a new password on the persisted ordinary account. */
    private void speichereNeuesPasswortAlsAdmin() {
        lenient().when(plaintextSecurity.getUser()).thenReturn("admin@example.com");
        testUser.setPassword("Uebernahme-2026!");
        backingBean.setSelected(testUser);
        backingBean.setSelectedRolesList(new ArrayList<>(Arrays.asList("user")));
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesUserKonto()));
        lenient().when(passwordEncoder.encode("Uebernahme-2026!")).thenReturn("$2a$12$neu");
        lenient().when(repo.save(any(MyUserEntity.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(repo.findAll()).thenReturn(new ArrayList<>());
        lenient().when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());
        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.save();
        }
    }

    @Test
    void save_lehntPasswortAmMehrmandantenKontoAb_wennAkteurNichtRootIst() {
        when(userMandateRepo.findByUsernameAndActiveTrue("test@example.com"))
                .thenReturn(List.of(zusatzmandat("test@example.com", "fremd_b")));

        speichereNeuesPasswortAlsAdmin();

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_lehntUmbenennungAufLoginMitFremdemZusatzmandatAb() {
        // user_mandate is keyed by login: renaming onto a login that still has rows would inherit them.
        lenient().when(userMandateRepo.findByUsernameAndActiveTrue("test@example.com")).thenReturn(List.of());
        when(userMandateRepo.findByUsernameAndActiveTrue("altkonto@example.com"))
                .thenReturn(List.of(zusatzmandat("altkonto@example.com", "fremd_b")));
        testUser.setUsername("altkonto@example.com");

        speichereNeuesPasswortAlsAdmin();

        verify(repo, never()).save(any(MyUserEntity.class));
        verify(facesContext).validationFailed();
    }

    @Test
    void save_erlaubtKonto_mitZusatzmandatNurImEigenenMandanten() {
        // Negative control: a row for the actor's own tenant opens nothing new.
        when(userMandateRepo.findByUsernameAndActiveTrue("test@example.com"))
                .thenReturn(List.of(zusatzmandat("test@example.com", "TEST_MANDAT")));

        speichereNeuesPasswortAlsAdmin();

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    @Test
    void save_erlaubtMehrmandantenKonto_wennAkteurRootIst() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        lenient().when(userMandateRepo.findByUsernameAndActiveTrue("test@example.com"))
                .thenReturn(List.of(zusatzmandat("test@example.com", "fremd_b")));

        speichereNeuesPasswortAlsAdmin();

        verify(repo).save(any(MyUserEntity.class));
        verify(facesContext, never()).validationFailed();
    }

    @Test
    void delete_lehntMehrmandantenKontoAb_wennAkteurNichtRootIst() {
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesUserKonto()));
        when(userMandateRepo.findByUsernameAndActiveTrue("test@example.com"))
                .thenReturn(List.of(zusatzmandat("test@example.com", "fremd_b")));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo, never()).delete(any(MyUserEntity.class));
    }

    @Test
    void delete_erlaubtMehrmandantenKonto_wennAkteurRootIst() {
        when(plaintextSecurity.ifGranted("ROLE_root")).thenReturn(true);
        backingBean.setSelected(testUser);
        when(repo.findById(1L)).thenReturn(Optional.of(gespeichertesUserKonto()));
        lenient().when(userMandateRepo.findByUsernameAndActiveTrue("test@example.com"))
                .thenReturn(List.of(zusatzmandat("test@example.com", "fremd_b")));
        when(repo.findAll()).thenReturn(new ArrayList<>());
        when(rememberMeRepo.findAll()).thenReturn(new ArrayList<>());

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.delete();
        }

        verify(repo).delete(testUser);
    }

    // ---------- Karte 3173: Sicherheitsbedingung «fremde Nummer» ----------

    @Test
    void editBySchluesselMitFremderNummerTutNichts() {
        testUser.setUsername("mia");
        ReflectionTestUtils.setField(backingBean, "users", List.of(testUser));
        when(externalContext.getRequestParameterMap())
                .thenReturn(Map.of(ZeilenSchluessel.PARAM, "fremd"));
        when(facesContext.getExternalContext()).thenReturn(externalContext);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.editBySchluessel();
        }

        assertNull(backingBean.getSelected());
        ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
        verify(facesContext).addMessage(isNull(), captor.capture());
        assertEquals(FacesMessage.SEVERITY_WARN, captor.getValue().getSeverity());
    }

    /** Karte 3427: a rejected save left the empty password field and the rejected role in the list of the session. */
    @Test
    void abgewiesenesSpeichernVerdirbtDenBenutzerNicht() {
        ReflectionTestUtils.setField(backingBean, "users", List.of(testUser));
        when(repo.findById(1L)).thenAnswer(i -> {
            MyUserEntity gespeichert = gespeichertesUserKonto();
            gespeichert.setPassword("$2a$10$hashedPassword");
            return Optional.of(gespeichert);
        });

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.edit(testUser);
            backingBean.getSelected().setPassword(""); // the form submits the password field empty
            backingBean.getSelected().addRole("root");
            backingBean.save();
            verify(facesContext).validationFailed();
            verify(repo, never()).save(any(MyUserEntity.class));

            backingBean.edit(backingBean.getUsers().getFirst());
        }

        assertFalse(backingBean.getMyUserPw().isEmpty(), "an empty one makes the page ask for the password of a new user");
        assertFalse(backingBean.getSelected().getRoles().contains("root"));
        assertFalse(testUser.getRoles().contains("root"), "the list shows what is stored");
    }

    /** Karte 3427: the list can be old, an ADMIN must not open an account that has moved to another tenant. */
    @Test
    void editOeffnetKeinKontoDasInzwischenEinemAnderenMandantenGehoert() {
        MyUserEntity umgezogen = gespeichertesUserKonto();
        umgezogen.setMandat("fremd_b");
        when(repo.findById(1L)).thenReturn(Optional.of(umgezogen));

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.edit(testUser);
        }

        assertNull(backingBean.getSelected());
        verify(facesContext).validationFailed();
    }

    @Test
    void editBySchluesselMitEigenemBenutzerOeffnetDenDialog() {
        testUser.setUsername("mia");
        when(repo.findById(1L)).thenReturn(Optional.of(testUser));
        ReflectionTestUtils.setField(backingBean, "users", List.of(testUser));
        when(externalContext.getRequestParameterMap())
                .thenReturn(Map.of(ZeilenSchluessel.PARAM, "mia"));
        when(facesContext.getExternalContext()).thenReturn(externalContext);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.editBySchluessel();
        }

        assertSame(testUser, backingBean.getSelected());
    }

    @Test
    void deleteRememberMeBySchluesselMitFremderNummerTutNichts() {
        testUser.setUsername("mia");
        ReflectionTestUtils.setField(backingBean, "users", List.of(testUser));
        when(externalContext.getRequestParameterMap())
                .thenReturn(Map.of(ZeilenSchluessel.PARAM, "fremd"));
        when(facesContext.getExternalContext()).thenReturn(externalContext);

        try (MockedStatic<FacesContext> facesContextMock = mockStatic(FacesContext.class)) {
            facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            backingBean.deleteRememberMeForUserBySchluessel();
        }

        verify(rememberMeRepo, never()).deleteAllByUsername(anyString());
    }

    /** Karte 3425: password way off: a new account goes without, and a password sent by hand changes nothing. */
    @Test
    void save_passwortWegAus() {
        ch.plaintext.settings.ISetupConfigService setup = org.mockito.Mockito.mock(ch.plaintext.settings.ISetupConfigService.class);
        backingBean.setSetup(setup); // every way off
        backingBean.newUser();
        MyUserEntity neu = backingBean.getSelected();
        neu.setUsername("ohne@example.com");
        neu.setMandat("test_mandat");
        neu.setPassword("von-hand");
        backingBean.save();
        verify(repo).save(neu);
        assertTrue(neu.getPassword() == null || neu.getPassword().isEmpty());

        testUser.setMandat("test_mandat");
        testUser.setPassword("$2a$12$gespeichert");
        backingBean.setSelected(testUser);
        backingBean.select();
        testUser.setPassword("von-hand");
        backingBean.save();
        assertEquals("$2a$12$gespeichert", testUser.getPassword());
    }
}
