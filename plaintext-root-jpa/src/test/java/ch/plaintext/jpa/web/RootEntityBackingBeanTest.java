/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.audit.DestructiveActionAudit;
import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.model.FieldMetadata;
import ch.plaintext.jpa.service.EntityRegistryService;
import ch.plaintext.jpa.service.JpaEntityService;
import jakarta.faces.context.FacesContext;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.file.UploadedFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import jakarta.faces.application.FacesMessage;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RootEntityBackingBeanTest {

    @Mock
    private EntityRegistryService registryService;

    @Mock
    private JpaEntityService entityService;

    @Mock
    private PlaintextSecurity plaintextSecurity;

    @InjectMocks
    private RootEntityBackingBean bean;

    private FacesContext facesContext;
    private EntityDescriptor descriptor;
    private MockedStatic<FacesContext> facesContextMock;

    @BeforeEach
    void setUp() {
        facesContext = mock(FacesContext.class);
        facesContextMock = mockStatic(FacesContext.class);
        facesContextMock.when(FacesContext::getCurrentInstance).thenReturn(facesContext);

        descriptor = new EntityDescriptor();
        descriptor.setEntityName("TestEntity");
        descriptor.setDisplayName("Test Entity");
        descriptor.setEntityClass(String.class);

        FieldMetadata idField = new FieldMetadata();
        idField.setFieldName("id");
        idField.setId(true);
        idField.setReadOnly(true);

        FieldMetadata nameField = new FieldMetadata();
        nameField.setFieldName("name");
        nameField.setFieldType(String.class);

        FieldMetadata mandatField = new FieldMetadata();
        mandatField.setFieldName("mandat");
        mandatField.setMandat(true);

        descriptor.setFields(List.of(idField, nameField, mandatField));
    }

    @AfterEach
    void tearDown() {
        facesContextMock.close();
    }

    @Test
    void loadAvailableEntities_loadsAllEntities() {
        List<EntityDescriptor> entities = List.of(descriptor);
        when(registryService.getAllEntities()).thenReturn(entities);

        bean.loadAvailableEntities();

        assertEquals(entities, bean.getAvailableEntities());
        verify(registryService).getAllEntities();
    }

    @Test
    void loadEntities_clearsWhenNoEntityTypeSelected() {
        bean.setSelectedEntityType(null);

        bean.loadEntities();

        assertTrue(bean.getEntities().isEmpty());
    }

    @Test
    void loadEntities_loadsAllEntitiesForSelectedType() {
        bean.setSelectedEntityType(descriptor);
        List<Object> expected = List.of("entity1", "entity2", "entity3");
        doReturn(expected).when(entityService).findAll("TestEntity");

        bean.loadEntities();

        assertEquals(expected, bean.getEntities());
    }

    @Test
    void entityTypeChanged_laedtListeUndVerwirftAlteAuswahl() {
        // Request by Daniel, 29.08.2026: Ajax listener of the type selection.
        bean.setSelectedEntityType(descriptor);
        bean.setSelectedEntity("altes-objekt");
        bean.setEditMode(true);
        List<Object> expected = List.of("entity1", "entity2");
        doReturn(expected).when(entityService).findAll("TestEntity");

        bean.entityTypeChanged();

        assertEquals(expected, bean.getEntities());
        assertNull(bean.getSelectedEntity());
        assertFalse(bean.isEditMode());
    }

    @Test
    void loadEntities_handlesException() {
        bean.setSelectedEntityType(descriptor);
        when(entityService.findAll("TestEntity")).thenThrow(new RuntimeException("DB error"));

        bean.loadEntities();

        assertTrue(bean.getEntities().isEmpty());
    }

    @Test
    void newEntity_doesNothingWhenNoEntityTypeSelected() {
        bean.setSelectedEntityType(null);

        bean.newEntity();

        assertNull(bean.getSelectedEntity());
        assertFalse(bean.isEditMode());
    }

    @Test
    void newEntity_createsEntityAndEntersEditMode() throws Exception {
        bean.setSelectedEntityType(descriptor);
        Object newEntity = new Object();
        when(entityService.createNew("TestEntity")).thenReturn(newEntity);

        bean.newEntity();

        assertSame(newEntity, bean.getSelectedEntity());
        assertTrue(bean.isEditMode());
    }

    @Test
    void newEntity_handlesException() throws Exception {
        bean.setSelectedEntityType(descriptor);
        when(entityService.createNew("TestEntity")).thenThrow(new RuntimeException("Creation failed"));

        bean.newEntity();

        assertNull(bean.getSelectedEntity());
    }

    @Test
    void selectEntity_setsEditModeWhenEntitySelected() {
        Object entity = new Object();
        bean.setSelectedEntity(entity);
        bean.setSelectedEntityType(descriptor);

        bean.selectEntity();

        assertTrue(bean.isEditMode());
    }

    @Test
    void selectEntity_doesNothingWhenEntityNull() {
        bean.setSelectedEntity(null);

        bean.selectEntity();

        assertFalse(bean.isEditMode());
    }

    @Test
    void clearSelection_resetsState() {
        bean.setSelectedEntity(new Object());
        bean.setEditMode(true);
        bean.getFieldValues().put("key", "value");

        bean.clearSelection();

        assertNull(bean.getSelectedEntity());
        assertFalse(bean.isEditMode());
        assertTrue(bean.getFieldValues().isEmpty());
    }

    @Test
    void saveEntity_doesNothingWhenNoEntitySelected() {
        bean.setSelectedEntity(null);
        bean.setSelectedEntityType(null);

        bean.saveEntity();

        verify(entityService, never()).save(any(), any());
    }

    @Test
    void saveEntity_savesEntityWithFieldValues() {
        bean.setSelectedEntityType(descriptor);
        Object entity = new Object();
        bean.setSelectedEntity(entity);
        bean.getFieldValues().put("name", "newValue");
        bean.getFieldValues().put("mandat", "m1");

        when(entityService.save("TestEntity", entity)).thenReturn(entity);
        doReturn(new ArrayList<>()).when(entityService).findAll("TestEntity");

        bean.saveEntity();

        verify(entityService).setFieldValue(entity, "name", "newValue");
        verify(entityService).setFieldValue(entity, "mandat", "m1");
        verify(entityService).save("TestEntity", entity);
    }

    @Test
    void saveEntity_handlesException() {
        bean.setSelectedEntityType(descriptor);
        Object entity = new Object();
        bean.setSelectedEntity(entity);
        when(entityService.save(eq("TestEntity"), any())).thenThrow(new RuntimeException("Save failed"));

        bean.saveEntity();

        verify(facesContext).addMessage(isNull(), any());
    }

    @Test
    void deleteEntity_doesNothingWhenNoEntitySelected() {
        bean.setSelectedEntity(null);
        bean.setSelectedEntityType(null);

        bean.deleteEntity();

        verify(entityService, never()).delete(any(), any());
    }

    @Test
    void deleteEntity_deletesEntityById() {
        bean.setSelectedEntityType(descriptor);
        Object entity = new Object();
        bean.setSelectedEntity(entity);

        when(entityService.getFieldValue(entity, "id")).thenReturn(42L);
        doReturn(new ArrayList<>()).when(entityService).findAll("TestEntity");

        bean.deleteEntity();

        verify(entityService).delete("TestEntity", 42L);
    }

    @Test
    void deleteEntity_handlesNullId() {
        bean.setSelectedEntityType(descriptor);
        Object entity = new Object();
        bean.setSelectedEntity(entity);

        when(entityService.getFieldValue(entity, "id")).thenReturn(null);

        bean.deleteEntity();

        verify(entityService, never()).delete(any(), any());
    }

    @Test
    void deleteEntity_handlesException() {
        bean.setSelectedEntityType(descriptor);
        Object entity = new Object();
        bean.setSelectedEntity(entity);

        when(entityService.getFieldValue(entity, "id")).thenReturn(42L);
        doThrow(new RuntimeException("Delete failed")).when(entityService).delete("TestEntity", 42L);

        bean.deleteEntity();

        verify(facesContext).addMessage(isNull(), any());
    }

    @Test
    void getFieldValue_delegatesToService() {
        Object entity = new Object();
        FieldMetadata field = new FieldMetadata();
        field.setFieldName("name");

        when(entityService.getFieldValueAsString(entity, field)).thenReturn("testValue");

        String result = bean.getFieldValue(entity, field);
        assertEquals("testValue", result);
    }

    @Test
    void getFieldValueForEdit_returnsNullWhenNoEntity() {
        bean.setSelectedEntity(null);
        FieldMetadata field = new FieldMetadata();
        field.setFieldName("name");

        assertNull(bean.getFieldValueForEdit(field));
    }

    @Test
    void getFieldValueForEdit_delegatesToService() {
        Object entity = new Object();
        bean.setSelectedEntity(entity);
        FieldMetadata field = new FieldMetadata();
        field.setFieldName("name");

        when(entityService.getFieldValue(entity, "name")).thenReturn("testValue");

        Object result = bean.getFieldValueForEdit(field);
        assertEquals("testValue", result);
    }

    @Test
    void setFieldValueForEdit_doesNothingWhenNoEntity() {
        bean.setSelectedEntity(null);
        FieldMetadata field = new FieldMetadata();
        field.setFieldName("name");

        bean.setFieldValueForEdit(field, "value");

        verify(entityService, never()).setFieldValue(any(), any(), any());
    }

    @Test
    void setFieldValueForEdit_delegatesToService() {
        Object entity = new Object();
        bean.setSelectedEntity(entity);
        FieldMetadata field = new FieldMetadata();
        field.setFieldName("name");

        bean.setFieldValueForEdit(field, "newValue");

        verify(entityService).setFieldValue(entity, "name", "newValue");
    }

    @Test
    void getDisplayFields_returnsEmptyWhenNoEntityType() {
        bean.setSelectedEntityType(null);

        List<FieldMetadata> result = bean.getDisplayFields();

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void getDisplayFields_delegatesToDescriptor() {
        bean.setSelectedEntityType(descriptor);

        List<FieldMetadata> result = bean.getDisplayFields();

        assertNotNull(result);
        assertEquals(3, result.size());
    }

    @Test
    void getEditableFields_returnsEmptyWhenNoEntityType() {
        bean.setSelectedEntityType(null);

        List<FieldMetadata> result = bean.getEditableFields();

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void getEditableFields_delegatesToDescriptor() {
        bean.setSelectedEntityType(descriptor);

        List<FieldMetadata> result = bean.getEditableFields();

        assertNotNull(result);
        assertEquals(2, result.size());
    }

    @Test
    void getEntityId_returnsNullWhenEntityNull() {
        bean.setSelectedEntityType(descriptor);

        Object result = bean.getEntityId(null);

        assertNull(result);
    }

    @Test
    void getEntityId_returnsNullWhenNoEntityType() {
        bean.setSelectedEntityType(null);

        Object result = bean.getEntityId(new Object());

        assertNull(result);
    }

    @Test
    void getEntityId_unterscheidetMandateBeiZweiIdFeldern() {
        descriptor.getField("mandat").setId(true);
        bean.setSelectedEntityType(descriptor);
        Object a = new Object(), b = new Object();
        when(entityService.getFieldValue(any(), eq("id"))).thenReturn("farbe");
        when(entityService.getFieldValue(a, "mandat")).thenReturn("eins");
        when(entityService.getFieldValue(b, "mandat")).thenReturn("zwei");

        assertEquals("farbe|eins", bean.getEntityId(a)); // ohne Komma, PrimeFaces trennt die Auswahl daran
        assertEquals("farbe|zwei", bean.getEntityId(b));
    }

    @Test
    void getEntityId_delegatesToService() {
        bean.setSelectedEntityType(descriptor);
        Object entity = new Object();

        when(entityService.getFieldValue(entity, "id")).thenReturn(99L);

        Object result = bean.getEntityId(entity);
        assertEquals(99L, result);
    }

    @Test
    void exportEntities_doesNothingWhenNoEntityTypeSelected() {
        bean.setSelectedEntityType(null);

        bean.exportEntities();

        verify(entityService, never()).findAll(any());
    }

    @Test
    void exportEntities_handlesEmptyEntityList() {
        bean.setSelectedEntityType(descriptor);
        bean.setExportFile(DefaultStreamedContent.builder().name("vorige.json").stream(java.io.InputStream::nullInputStream).build());
        doReturn(new ArrayList<>()).when(entityService).findAll("TestEntity");

        bean.exportEntities();

        assertNull(bean.getExportFile());

        verify(facesContext).addMessage(isNull(), any());
    }

    @Test
    void importEntities_doesNothingWhenNoEntityTypeSelected() {
        bean.setSelectedEntityType(null);

        bean.importEntities();

        verify(facesContext).addMessage(isNull(), any());
    }

    @Test
    void importEntities_doesNothingWhenNoUploadedFile() {
        bean.setSelectedEntityType(descriptor);
        bean.setUploadedFile(null);

        bean.importEntities();

        verify(facesContext).addMessage(isNull(), any());
    }

    static class Fahrzeug {
        Long id;
        String rufname;
    }

    static class Person {
        Long id;
        String nachname;
    }

    /** Gleiche Felder wie {@link Fahrzeug}: nur der Dateiname verraet die Art. */
    static class Anhaenger {
        Long id;
        String rufname;
    }

    private static EntityDescriptor art(Class<?> klasse) {
        EntityDescriptor d = new EntityDescriptor();
        d.setEntityName(klasse.getSimpleName());
        d.setEntityClass(klasse);
        return d;
    }

    private void importiere(String datei, String json) throws Exception {
        bean.setObjectMapper(RootEntityBackingBean.exportMapper());
        bean.setTransaktion(TransactionOperations.withoutTransaction());
        bean.setAvailableEntities(List.of(art(Fahrzeug.class), art(Person.class), art(Anhaenger.class)));
        bean.setSelectedEntityType(art(Fahrzeug.class));
        UploadedFile hochgeladen = mock(UploadedFile.class);
        lenient().when(hochgeladen.getFileName()).thenReturn(datei);
        when(hochgeladen.getInputStream()).thenReturn(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        bean.setUploadedFile(hochgeladen);

        bean.importEntities();

        assertNull(bean.getUploadedFile(), "Datei bleibt fuer den naechsten Import liegen");
    }

    @Test
    void importEntities_speichertEinenEigenenExport() throws Exception {
        Fahrzeug tlf = new Fahrzeug();
        tlf.id = 7L; // rufname bleibt leer: der Export schreibt auch leere Felder
        String export = RootEntityBackingBean.exportMapper().writeValueAsString(List.of(tlf));

        importiere("Fahrzeug_export_20261225_120000.json", export);

        verify(entityService).save(eq("Fahrzeug"), argThat(e -> ((Fahrzeug) e).id == 7L));
    }

    @Test
    void importEntities_meldetKeinenErfolgWennEinEintragScheitert() throws Exception {
        when(entityService.save(eq("Fahrzeug"), any())).thenReturn(new Object()).thenThrow(new RuntimeException("weg"));

        importiere("daten.json", "[{\"id\":7,\"rufname\":\"TLF\"},{\"id\":8,\"rufname\":\"MTF\"}]");

        verify(facesContext).addMessage(isNull(), argThat(m -> "Fehler beim Import".equals(m.getSummary())));
        verifyNoMoreInteractions(ignoreStubs(facesContext));
    }

    @Test
    void importEntities_weistBenutzerkontenAb() {
        EntityDescriptor konten = art(Fahrzeug.class);
        konten.setEntityName("MyUserEntity");
        bean.setSelectedEntityType(konten);
        bean.setUploadedFile(mock(UploadedFile.class));

        bean.importEntities();

        assertNull(bean.getUploadedFile());
        verifyNoInteractions(entityService);
        verify(facesContext).addMessage(isNull(), argThat(m -> m.getSummary().startsWith("Benutzerkonten")));
    }

    static class Zugang {
        Long id;
        String name;
        String apiToken;
        Fahrzeug fahrzeug;
    }

    @Test
    void exportUndImport_nurVollstaendigeEintraege() throws Exception {
        Zugang z = new Zugang();
        z.name = "Tor";
        z.apiToken = "beispiel";
        String export = RootEntityBackingBean.exportMapper().writeValueAsString(List.of(z));
        assertTrue(export.contains("Tor"));
        assertFalse(export.contains("beispiel"), export);

        bean.setAvailableEntities(List.of());
        bean.setTransaktion(TransactionOperations.withoutTransaction());
        for (String json : List.of(export, "[{\"id\":1,\"name\":\"Tor\",\"apiToken\":\"b\",\"fahrzeug\":{\"id\":7}}]")) {
            bean.setSelectedEntityType(art(Zugang.class));
            UploadedFile datei = mock(UploadedFile.class);
            when(datei.getInputStream()).thenReturn(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
            bean.setUploadedFile(datei);
            bean.importEntities();
        }

        verify(entityService, never()).save(any(), any());
        verify(facesContext, times(2)).addMessage(isNull(), argThat(m -> "Falsche Datei".equals(m.getSummary())));
    }

    @Test
    void benutzerkonten_nurLesen() throws Exception {
        EntityDescriptor konten = art(Fahrzeug.class);
        konten.setEntityName("MyUserEntity");
        bean.setSelectedEntityType(konten);
        assertTrue(bean.isNurLesen());

        bean.newEntity();
        assertNull(bean.getSelectedEntity());
        bean.setSelectedEntity(new Fahrzeug());
        bean.selectEntity();
        assertFalse(bean.isEditMode());
        bean.saveEntity();
        bean.deleteEntity();

        verifyNoInteractions(entityService);
        verify(facesContext, times(4)).addMessage(isNull(), argThat(m -> m.getSummary().startsWith("Benutzerkonten")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ApiToken", "MyRememberMe", "MagicLinkToken", "EmailAnmeldung", "UserMandate", "MyUserEntity", "DestructiveActionAudit"})
    void import_nichtFuerArtenMitEigenerVerwaltung(String name) {
        EntityDescriptor art = art(Fahrzeug.class);
        assertTrue(importErlaubt(art));
        art.setEntityName(name);
        assertFalse(importErlaubt(art));

        UploadedFile datei = mock(UploadedFile.class);
        bean.setUploadedFile(datei);
        bean.importEntities();

        verifyNoInteractions(entityService, datei);
        assertNull(bean.getUploadedFile());
        verify(facesContext).addMessage(isNull(), argThat(m -> m.getSeverity() == FacesMessage.SEVERITY_ERROR));
    }

    private boolean importErlaubt(EntityDescriptor art) {
        bean.setSelectedEntityType(art);
        return bean.isImportErlaubt();
    }

    @Test
    void einstellung_wertNurWoDerSchluesselEsErlaubt() {
        EntityDescriptor einstellungen = art(Fahrzeug.class);
        einstellungen.setEntityName("Setting");
        bean.setSelectedEntityType(einstellungen);
        FieldMetadata wert = new FieldMetadata();
        wert.setFieldName("value");
        Object offen = new Object();
        Object verborgen = new Object();
        Object verweis = new Object();
        when(entityService.getFieldValue(offen, "key")).thenReturn("mail.host");
        when(entityService.getFieldValue(verborgen, "key")).thenReturn("mail.passwort");
        when(entityService.getFieldValue(verweis, "key")).thenReturn("speicher.files.passwort-secret");
        when(entityService.getFieldValueAsString(any(), eq(wert))).thenReturn("wert");

        assertEquals("wert", bean.getFieldValue(offen, wert));
        assertEquals("wert", bean.getFieldValue(verweis, wert));
        assertEquals("•••", bean.getFieldValue(verborgen, wert));
        bean.setSelectedEntity(offen);
        assertFalse(bean.isAuswahlVerborgen());
        bean.setSelectedEntity(verborgen);
        assertTrue(bean.isAuswahlVerborgen());
        bean.selectEntity();
        bean.saveEntity();
        assertFalse(bean.isEditMode());
        verify(entityService, never()).save(any(), any());
    }

    @Test
    void importEntities_weistEineDateiDerFalschenArtAb() throws Exception {
        for (String[] fall : new String[][]{
                {"daten.json", "[{\"id\":7,\"nachname\":\"Muster\"}]"},
                {"daten.json", "[{\"id\":7,\"rufname\":\"TLF\"},{\"id\":8,\"nachname\":\"Muster\"}]"},
                {"daten.json", "[{\"id\":7}]"},
                {"daten.json", "[{\"id\":\"x\",\"rufname\":\"TLF\"}]"},
                {"daten.json", "{\"id\":7,\"rufname\":\"TLF\"}"},
                {"daten.json", "kein JSON"},
                {"Anhaenger_export_20261225_120000.json", "[{\"id\":7,\"rufname\":\"TLF\"}]"}}) {
            importiere(fall[0], fall[1]);
        }

        verify(entityService, never()).save(any(), any());
        verify(facesContext, times(7)).addMessage(isNull(), argThat(m -> "Falsche Datei".equals(m.getSummary())));
    }

    @Test
    void newEntity_rejectedForAuditLog() throws Exception {
        bean.setSelectedEntityType(auditDescriptor());

        bean.newEntity();

        assertNull(bean.getSelectedEntity());
        assertFalse(bean.isEditMode());
        verify(entityService, never()).createNew(any());
        verify(facesContext).addMessage(isNull(), any());
    }

    @Test
    void saveEntity_rejectedForAuditLog() throws Exception {
        bean.setSelectedEntityType(auditDescriptor());
        bean.setSelectedEntity(new Object());

        bean.saveEntity();

        verify(entityService, never()).setFieldValue(any(), any(), any());
        verify(entityService, never()).save(any(), any());
        verify(facesContext).addMessage(isNull(), any());
    }

    @Test
    void deleteEntity_rejectedForAuditLog() throws Exception {
        bean.setSelectedEntityType(auditDescriptor());
        bean.setSelectedEntity(new Object());

        bean.deleteEntity();

        verify(entityService, never()).getFieldValue(any(), any());
        verify(entityService, never()).delete(any(), any());
        verify(facesContext).addMessage(isNull(), any());
    }

    private EntityDescriptor auditDescriptor() {
        EntityDescriptor audit = new EntityDescriptor();
        audit.setEntityName("DestructiveActionAudit");
        audit.setDisplayName("Audit-Log destruktiver Aktionen");
        audit.setEntityClass(DestructiveActionAudit.class);
        return audit;
    }

    @Test
    void defaultState_hasEmptyCollections() {
        RootEntityBackingBean fresh = new RootEntityBackingBean();
        assertNotNull(fresh.getAvailableEntities());
        assertTrue(fresh.getAvailableEntities().isEmpty());
        assertNotNull(fresh.getEntities());
        assertTrue(fresh.getEntities().isEmpty());
        assertNotNull(fresh.getFieldValues());
        assertTrue(fresh.getFieldValues().isEmpty());
        assertNotNull(fresh.getAllMandate());
        assertTrue(fresh.getAllMandate().isEmpty());
        assertFalse(fresh.isEditMode());
        assertNull(fresh.getSelectedEntity());
        assertNull(fresh.getSelectedEntityType());
        assertNull(fresh.getUploadedFile());
        assertNull(fresh.getExportFile());
    }

    @Test
    void initThis_loadsEntitiesAndMandateAndInitializesMapper() {
        List<EntityDescriptor> entities = List.of(descriptor);
        when(registryService.getAllEntities()).thenReturn(entities);
        when(plaintextSecurity.getAllowedMandate()).thenReturn(Set.of("m1", "m2"));

        bean.initThis();

        assertEquals(entities, bean.getAvailableEntities());
        assertEquals(2, bean.getAllMandate().size());
        assertNotNull(bean.getObjectMapper());
    }
}
