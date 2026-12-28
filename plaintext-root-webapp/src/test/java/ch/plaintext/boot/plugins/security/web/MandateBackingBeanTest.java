/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * Tests for MandateBackingBean - mandate management UI bean.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MandateBackingBeanTest {

    @Mock
    private PlaintextSecurity plaintextSecurity;

    @Mock
    private MyUserRepository userRepository;

    @Mock
    private MandateMenuConfigRepository mandateMenuConfigRepository;

    @Mock
    private UserMandateRepository userMandateRepository;

    @Mock
    private FacesContext facesContext;

    @InjectMocks
    private MandateBackingBean bean;

    @BeforeEach
    void setUp() {
        when(plaintextSecurity.getAllMandate()).thenReturn(new LinkedHashSet<>(Arrays.asList("default", "dev")));
        when(userRepository.findAll()).thenReturn(new ArrayList<>());
    }

    @Test
    void init_shouldCallReload() {
        bean.init();

        verify(plaintextSecurity).getAllMandate();
        verify(userRepository).findAll();
    }

    @Test
    void reload_shouldLoadMandateAndUsers() {
        bean.reload();

        assertNotNull(bean.getMandate());
        assertNotNull(bean.getUsers());
        verify(plaintextSecurity).getAllMandate();
        verify(userRepository).findAll();
    }

    @Test
    void reload_shouldSetFirstMandateAsSelected_whenNoneSelected() {
        bean.setSelectedMandat(null);

        bean.reload();

        assertNotNull(bean.getSelectedMandat());
    }

    @Test
    void reload_shouldPreservePreviousMandate() {
        bean.reload();
        // After initial load, add a custom mandate
        bean.getMandate().add("custom");

        // Reload - custom should be preserved if not in getAllMandate
        when(plaintextSecurity.getAllMandate()).thenReturn(new LinkedHashSet<>(Arrays.asList("default")));
        bean.reload();

        assertTrue(bean.getMandate().contains("custom"));
    }

    @Test
    void selectMandat_shouldSetSelectedMandat() {
        bean.setSelectedMandat("dev");
        bean.selectMandat();
        assertEquals("dev", bean.getSelectedMandat());
    }

    @Test
    void createMandat_shouldAddNewMandat() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.reload();
            bean.setNewMandatName("newMandat");
            when(mandateMenuConfigRepository.existsByMandateName("newmandat")).thenReturn(false);
            when(mandateMenuConfigRepository.save(any(MandateMenuConfig.class)))
                    .thenAnswer(inv -> inv.getArgument(0));

            bean.createMandat();

            verify(mandateMenuConfigRepository).save(any(MandateMenuConfig.class));
            assertEquals("", bean.getNewMandatName());
        }
    }

    @Test
    void createMandat_shouldShowError_whenNameIsNull() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setNewMandatName(null);
            bean.createMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
            verify(mandateMenuConfigRepository, never()).save(any());
        }
    }

    @Test
    void createMandat_shouldShowError_whenNameIsEmpty() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setNewMandatName("   ");
            bean.createMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void createMandat_shouldShowError_whenMandateAlreadyExistsInList() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.reload();
            bean.setNewMandatName("default");

            bean.createMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
            verify(mandateMenuConfigRepository, never()).save(any());
        }
    }

    @Test
    void createMandat_shouldShowError_whenMandateAlreadyExistsInDB() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.reload();
            bean.setNewMandatName("existingInDb");
            when(mandateMenuConfigRepository.existsByMandateName("existingindb")).thenReturn(true);

            bean.createMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
            verify(mandateMenuConfigRepository, never()).save(any(MandateMenuConfig.class));
        }
    }

    @Test
    void createMandat_shouldShowError_whenExceptionOccurs() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.reload();
            bean.setNewMandatName("failMandat");
            when(mandateMenuConfigRepository.existsByMandateName("failmandat")).thenReturn(false);
            when(mandateMenuConfigRepository.save(any())).thenThrow(new RuntimeException("DB error"));

            bean.createMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void saveUserMandat_shouldSaveUser() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            MyUserEntity user = new MyUserEntity();
            user.setId(1L);
            user.setUsername("test@example.com");
            user.setMandat("dev");
            when(plaintextSecurity.getId()).thenReturn(2L);

            bean.saveUserMandat(user);

            verify(userRepository).save(user);
            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_INFO));
        }
    }

    @Test
    void saveUserMandat_shouldReloadMandate_whenCurrentUser() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            MyUserEntity user = new MyUserEntity();
            user.setId(1L);
            user.setUsername("test@example.com");
            when(plaintextSecurity.getId()).thenReturn(1L);

            bean.saveUserMandat(user);

            verify(userRepository).save(user);
            // Should reload mandates since current user's mandate changed
            verify(plaintextSecurity, atLeastOnce()).getAllMandate();
        }
    }

    @Test
    void saveUserMandat_shouldShowError_onException() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            MyUserEntity user = new MyUserEntity();
            user.setId(1L);
            when(userRepository.save(any())).thenThrow(new RuntimeException("DB error"));

            bean.saveUserMandat(user);

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void deleteMandat_shouldShowError_whenNoneSelected() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setSelectedMandat(null);
            bean.deleteMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void deleteMandat_shouldShowError_whenDeletingDefault() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.setSelectedMandat("default");
            bean.deleteMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void deleteMandat_shouldShowError_whenUsersAssigned() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            MyUserEntity user = new MyUserEntity();
            user.setMandat("dev");
            when(userRepository.findAll()).thenReturn(List.of(user));
            bean.reload();
            bean.setSelectedMandat("dev");

            bean.deleteMandat();

            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void deleteMandat_shouldRemoveMandat_whenNoUsersAssigned() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.reload();
            bean.setSelectedMandat("dev");

            bean.deleteMandat();

            assertFalse(bean.getMandate().contains("dev"));
            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_INFO));
        }
    }

    @Test
    void deleteMandat_shouldSelectFirstRemaining_afterDeletion() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.reload();
            bean.setSelectedMandat("dev");

            bean.deleteMandat();

            assertNotNull(bean.getSelectedMandat());
        }
    }

    @Test
    void deleteMandat_shouldSetNullSelected_whenListEmpty() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            when(plaintextSecurity.getAllMandate()).thenReturn(new LinkedHashSet<>(Arrays.asList("onlyone")));
            bean.reload();
            bean.setSelectedMandat("onlyone");

            bean.deleteMandat();

            assertNull(bean.getSelectedMandat());
        }
    }

    // ------------------------------------------------------------------
    // "Remove from administration" — what the action really does (part 7)
    // ------------------------------------------------------------------

    @Test
    void deleteMandat_shouldDeleteMenuConfig_notOnlyTheSessionList() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            MandateMenuConfig config = new MandateMenuConfig();
            config.setMandateName("dev");
            when(mandateMenuConfigRepository.findByMandateNameIgnoreCase("dev")).thenReturn(Optional.of(config));

            bean.reload();
            bean.setSelectedMandat("dev");
            bean.deleteMandat();

            // Previously the method removed the tenant ONLY from an ArrayList in the session and
            // still reported success — after reload() it was back again.
            verify(mandateMenuConfigRepository).delete(config);
            assertFalse(bean.getMandate().contains("dev"));
        }
    }

    @Test
    void deleteMandat_shouldSayWhatItActuallyDid() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            bean.reload();
            bean.setSelectedMandat("dev");
            bean.deleteMandat();

            ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
            verify(facesContext).addMessage(isNull(), captor.capture());
            FacesMessage message = captor.getValue();
            assertEquals(FacesMessage.SEVERITY_INFO, message.getSeverity());
            assertTrue(message.getDetail().contains("Fachdaten"),
                    "Die Meldung muss sagen, dass die Fachdaten bestehen bleiben: " + message.getDetail());
        }
    }

    @Test
    void deleteMandat_shouldBlock_whenUserHasMandatAsZusatzMandat() {
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

            // No user has 'dev' as their home tenant — but one has it as an additional tenant.
            UserMandate zuordnung = new UserMandate();
            zuordnung.setUsername("anna@example.com");
            zuordnung.setMandat("dev");
            when(userMandateRepository.findByMandatIgnoreCase("dev")).thenReturn(List.of(zuordnung));

            bean.reload();
            bean.setSelectedMandat("dev");
            bean.deleteMandat();

            verify(mandateMenuConfigRepository, never()).delete(any(MandateMenuConfig.class));
            assertTrue(bean.getMandate().contains("dev"));
            verify(facesContext).addMessage(isNull(), argThat(msg ->
                    msg.getSeverity() == FacesMessage.SEVERITY_ERROR));
        }
    }

    @Test
    void zugeordneteBenutzer_shouldCountBothFormsCaseInsensitively() {
        MyUserEntity heimat = new MyUserEntity();
        heimat.setUsername("bob@example.com");
        // Tenant names are not case-consistent in the existing data (user_session: 'BUTSCHER').
        heimat.setMandat("BUTSCHER");
        when(userRepository.findAll()).thenReturn(List.of(heimat));

        UserMandate zusatz = new UserMandate();
        zusatz.setUsername("anna@example.com");
        zusatz.setMandat("Butscher");
        when(userMandateRepository.findByMandatIgnoreCase("butscher")).thenReturn(List.of(zusatz));

        bean.reload();

        assertEquals(2, bean.zugeordneteBenutzer("butscher"));
    }

    @Test
    void zugeordneteBenutzer_shouldNotCountTheSameUserTwice() {
        MyUserEntity heimat = new MyUserEntity();
        heimat.setUsername("anna@example.com");
        heimat.setMandat("dev");
        when(userRepository.findAll()).thenReturn(List.of(heimat));

        UserMandate zusatz = new UserMandate();
        zusatz.setUsername("ANNA@example.com");
        zusatz.setMandat("dev");
        when(userMandateRepository.findByMandatIgnoreCase("dev")).thenReturn(List.of(zusatz));

        bean.reload();

        assertEquals(1, bean.zugeordneteBenutzer("dev"));
    }

    @Test
    void zugeordneteBenutzer_shouldBlockWhenLookupFails() {
        when(userMandateRepository.findByMandatIgnoreCase("dev")).thenThrow(new IllegalStateException("DB weg"));
        bean.reload();

        assertEquals(Integer.MAX_VALUE, bean.zugeordneteBenutzer("dev"),
                "Bei unbekanntem Zustand darf nicht geloescht werden");
    }

    @Test
    void getAllMandate_shouldReturnSortedCopy() {
        when(plaintextSecurity.getAllMandate()).thenReturn(new LinkedHashSet<>(Arrays.asList("zeta", "alpha", "beta")));
        bean.reload();

        List<String> result = bean.getAllMandate();

        assertEquals("alpha", result.get(0));
        assertEquals("beta", result.get(1));
        assertEquals("zeta", result.get(2));
    }

    @Test
    void getAllMandate_shouldReturnCopy_notOriginalList() {
        bean.reload();

        List<String> result1 = bean.getAllMandate();
        List<String> result2 = bean.getAllMandate();

        assertNotSame(result1, result2);
    }

    @Test
    void filteredUsers_getterSetter() {
        List<MyUserEntity> filtered = new ArrayList<>();
        bean.setFilteredUsers(filtered);
        assertSame(filtered, bean.getFilteredUsers());
    }

    // ---------- Karte 3173: Sicherheitsbedingung «fremde Nummer» ----------

    private void mitSchluessel(String wert) {
        ExternalContext ext = mock(ExternalContext.class);
        when(facesContext.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(Map.of(ZeilenSchluessel.PARAM, wert));
        mockedFaces.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
    }

    private MockedStatic<FacesContext> mockedFaces;

    @Test
    void selectMandatBySchluesselWaehltNurAusDerSichtbarenListe() {
        mockedFaces = mockStatic(FacesContext.class);
        bean.reload();
        mitSchluessel("dev");

        bean.selectMandatBySchluessel();

        assertEquals("dev", bean.getSelectedMandat());
        mockedFaces.close();
    }

    @Test
    void selectMandatBySchluesselMitFremderNummerTutNichts() {
        mockedFaces = mockStatic(FacesContext.class);
        bean.setSelectedMandat("default");
        bean.reload();
        mitSchluessel("fremd-mandat");

        bean.selectMandatBySchluessel();

        assertEquals("default", bean.getSelectedMandat());
        assertEquals(FacesMessage.SEVERITY_WARN, letzteMeldung().getSeverity());
        // Karte 3173: die Weiterleitung per oncomplete bleibt nur aus, wenn validationFailed gesetzt ist
        verify(facesContext).validationFailed();
        mockedFaces.close();
    }

    private FacesMessage letzteMeldung() {
        ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
        verify(facesContext).addMessage(isNull(), captor.capture());
        return captor.getValue();
    }

    /** Karte 3173: Die Auswahl der Sitzung gehört einem anderen Tab, der Knopf nennt den eigenen Eintrag. */
    @Test
    void loeschtNurDasAngezeigteMandat() {
        ExternalContext ext = mock(ExternalContext.class);
        when(facesContext.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(Map.of(ZeilenSchluessel.PARAM, "anderes"),
                Map.of(ZeilenSchluessel.PARAM, "dev"));
        try (MockedStatic<FacesContext> mocked = mockStatic(FacesContext.class)) {
            mocked.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            bean.reload();
            bean.setSelectedMandat("dev");

            bean.deleteMandatBySchluessel();
            assertTrue(bean.getMandate().contains("dev"));

            bean.deleteMandatBySchluessel();
            assertFalse(bean.getMandate().contains("dev"));
        }
    }

    /** Karte 3379: users ueberlebt die Sitzungs-Serialisierung (MyUserEntity ist serializable); filteredUsers faellt weg — null heisst «kein Filter». */
    @Test
    void serialisierung_erhaeltUsersVerwirftFilter() throws Exception {
        MyUserEntity user = new MyUserEntity();
        user.setUsername("u@example.com");
        bean.getUsers().add(user);
        bean.setFilteredUsers(List.of(user));
        bean.setSelectedMandat("acme");

        MandateBackingBean zurueck = runde(bean);

        assertEquals(1, zurueck.getUsers().size());
        assertEquals("u@example.com", zurueck.getUsers().get(0).getUsername());
        assertNull(zurueck.getFilteredUsers());
        assertEquals("acme", zurueck.getSelectedMandat());
    }

    @SuppressWarnings("unchecked")
    private static <T extends java.io.Serializable> T runde(T orig) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
            oos.writeObject(orig);
        }
        try (java.io.ObjectInputStream ois = new java.io.ObjectInputStream(
                new java.io.ByteArrayInputStream(bos.toByteArray()))) {
            return (T) ois.readObject();
        }
    }
}
