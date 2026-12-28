/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.audit.DestructiveActionAudit;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.model.FieldMetadata;
import ch.plaintext.jpa.service.EntityMetadataService;
import ch.plaintext.jpa.service.EntityRegistryService;
import ch.plaintext.jpa.service.JpaEntityService;
import jakarta.annotation.PostConstruct;
import jakarta.faces.application.FacesMessage;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Common base of the generic data management ({@code rootentities.html} for ROOT across all
 * tenants, {@code adminentities.html} for ADMIN within their own tenant).
 *
 * <p>Status report 29.08.2026 (package R2): {@link RootEntityBackingBean} and
 * {@link AdminEntityBackingBean} were two copies sharing 162 identical lines — selection, loading,
 * edit dialog, saving, deleting, field access, messages. Every fix had to be made twice and was
 * not always (the Ajax listener of the type selection landed in both on the same day). The logic
 * now lives here once; the subclasses only supply what really differs:
 * <ul>
 *   <li>{@link #ladeVerfuegbareEntities()} — all entities (Root) resp. only tenant-capable ones (Admin);</li>
 *   <li>{@link #ladeEntities(String)} — {@code findAll} (Root) resp. {@code findByMandat} (Admin);</li>
 *   <li>{@link #vorSpeichern(Object)} — Admin enforces the own tenant server-side (Karte 307);</li>
 *   <li>roles/menu via the subclass' {@code @MenuAnnotation}; export/import only in Root.</li>
 * </ul>
 * For the same reason the two XHTML pages share {@code /includes/entityverwaltung.xhtml}.
 *
 * <p>Session-scoped, the service fields {@code transient} (Karte 915); {@code plaintextSecurity}
 * is a scoped proxy and deliberately stays non-transient, as it was before.
 *
 * @author info@plaintext.ch
 * @since 2026
 *
 * <h2>Why field injection stays here (java:S6813, card 1273)</h2>
 *
 * <p>The subclasses of this base are <b>session-scoped and serializable</b> and they inherit
 * these fields. On a deserialization <b>no constructor runs</b>: a service field set only
 * through the
 * constructor stays {@code null} forever, and being {@code final} nothing can set it afterwards,
 * not even the context. A {@code NotSerializableException} would thereby turn into a permanent
 * {@code NullPointerException} (cards 915/1246). Field injection ({@code @Autowired}, not
 * {@code final}) lets the context refill the field after a deserialization — that is the house
 * rule, and {@code PlaintextSessionBeanSerialisierbarTest} enforces it as a build-breaking
 * guard.</p>
 *
 * <p>{@code java:S6813} demands the exact opposite at these fields, so both cannot hold at once.
 * The guard wins: it protects against a defect that is silent and permanent, the rule protects a
 * style. The suppression sits on the class because every injected service of such a bean falls
 * under the house rule — card 1273 carries the measurement and the decision.</p>
 */
@Getter
@Setter
@Slf4j
@SuppressWarnings("java:S6813") // begruendet im Klassenkommentar oben (Karte 1273) — nicht umbauen
public abstract class AbstractEntityBackingBean implements Serializable {
    private static final long serialVersionUID = 1L;

    @Autowired
    protected transient EntityRegistryService registryService;

    @Autowired
    protected transient JpaEntityService entityService;

    @Autowired
    protected transient PlaintextSecurity plaintextSecurity;

    private List<EntityDescriptor> availableEntities = new ArrayList<>();
    private EntityDescriptor selectedEntityType;

    /**
     * {@code transient} (java:S1948, Karte 3379): the records are a view of the database, not
     * session state — the getter reloads them lazily after a session restore (see
     * {@link #getEntities()}), so nothing is lost and nothing throws.
     */
    private transient List<?> entities = new ArrayList<>();

    /**
     * The entity open in the edit dialog, with the typed, unsaved values in {@link #fieldValues}.
     * Not transient, not suppressible by type: the concrete entity class is only known at runtime,
     * so it cannot be made serializable generically; making it transient would silently discard the
     * open dialog after a session restore (a NullPointer in the dialog, typed input gone) — that is
     * the worse defect. Today no serialization happens at all: the embedded Tomcat only writes
     * sessions when persistence is switched on, and {@code application.yml} sets the cookie alone
     * (cards 915/1246). If persistence is ever switched on, the failure is a loud
     * {@code NotSerializableException} at write time, not silent damage. Session-state fields are
     * deliberately outside {@code PlaintextSessionBeanSerialisierbarTest} for exactly this
     * trade-off (documented there, card 915).
     */
    @SuppressWarnings("java:S1948") // begruendet am Feld — generischer Entitaetstyp, transient waere Datenverlust
    private Object selectedEntity;
    private boolean editMode;

    /**
     * Typed, unsaved values of the edit dialog, keyed by field name. Same decision as
     * {@link #selectedEntity}: {@code transient} would silently drop user input after a session
     * restore; the map itself is serializable as soon as the values are, the entity types of the
     * values are runtime-dependent.
     */
    @SuppressWarnings("java:S1948") // begruendet am Feld — ungespeicherte Benutzereingabe, transient waere Datenverlust
    private Map<String, Object> fieldValues = new HashMap<>();
    private List<String> allMandate = new ArrayList<>();

    /**
     * Records of the selected type — with or without a tenant restriction. After a session restore
     * {@link #entities} is {@code null}; instead of leaving the table empty the list is reloaded
     * from the database on first access. No state is lost (the records live in the database) and
     * nothing throws: without a selected type the getter returns an empty list.
     */
    public List<?> getEntities() {
        if (entities == null) {
            loadEntities();
        }
        return entities;
    }

    /** Which entity types the user is allowed to manage. */
    protected abstract List<EntityDescriptor> ladeVerfuegbareEntities();

    /** The records of the selected type — with or without a tenant restriction. */
    @SuppressWarnings("java:S1452") // the entity type is only known at runtime
    protected abstract List<?> ladeEntities(String entityName);

    /**
     * Hook invoked right before {@code entityService.save(...)}: the field values from the dialog
     * have already been copied into the entity. Default: do nothing.
     */
    protected void vorSpeichern(Object entity) {
        // Subclasses (Admin: enforce the tenant)
    }

    /**
     * SECURITY (Karte 2888): true, wenn der gewaehlte Entitaetstyp das anhaengende Audit-Log ist.
     * Das Audit-Log destruktiver Aktionen darf in der generischen Datenverwaltung weder erstellt
     * noch geaendert noch geloescht werden (Admin UND Root, "oder gar nicht" — Karte 2888);
     * gelesen wird es weiterhin (Admin nur im eigenen Mandat). Genutzt von den Aktionen unten
     * und als #{bean.auditLogSelected} in entityverwaltung.xhtml zum Deaktivieren der Buttons.
     */
    public boolean isAuditLogSelected() {
        return getSelectedEntityType() != null
                && DestructiveActionAudit.class.getSimpleName().equals(getSelectedEntityType().getEntityName());
    }

    /** Karte 3255: Benutzerkonten werden nur in der Benutzerverwaltung gepflegt. */
    public boolean isKontoSelected() {
        return selectedEntityType != null && JpaEntityService.BENUTZERKONTO.equals(selectedEntityType.getEntityName());
    }

    /** Zum Deaktivieren der Knoepfe; abgewiesen wird in den Aktionen und im {@link JpaEntityService}. */
    public boolean isNurLesen() {
        return isAuditLogSelected() || isKontoSelected();
    }

    /** Bei einer Einstellung zeigt erst der Schluessel, ob ihr Wert verborgen bleibt. «…-secret» ist nur ein Verweis (Karte 2425). */
    protected boolean istVerborgeneEinstellung(Object entity) {
        if (entity == null || selectedEntityType == null || !"Setting".equals(selectedEntityType.getEntityName())) {
            return false;
        }
        return entityService.getFieldValue(entity, "key") instanceof String key
                && EntityMetadataService.istVerborgen(key) && !key.endsWith("-secret");
    }

    public boolean isAuswahlVerborgen() {
        return istVerborgeneEinstellung(selectedEntity);
    }

    private boolean abweisenWennVerborgen() {
        if (isAuswahlVerborgen()) {
            addErrorMessage("Dieser Wert ist geschützt", "Bitte auf der Seite Einstellungen pflegen.");
            return true;
        }
        return false;
    }

    private boolean abweisenWennNurLesen() {
        if (isKontoSelected()) {
            addErrorMessage("Benutzerkonten lassen sich hier nur lesen", "Bitte die Benutzerverwaltung verwenden.");
            return true;
        }
        if (isAuditLogSelected()) {
            addErrorMessage("Audit-Log ist anhängend",
                    "Einträge des Audit-Logs können hier nicht erstellt, geändert oder gelöscht "
                            + "werden.");
            return true;
        }
        return false;
    }

    @PostConstruct
    public void initThis() {
        loadAvailableEntities();
        loadAllMandate();
    }

    private void loadAllMandate() {
        allMandate.clear();
        allMandate.addAll(plaintextSecurity.getAllowedMandate());
        log.info("Loaded {} mandate for dropdown", allMandate.size());
    }

    /**
     * Mandates offered in the selection, sorted. The value of the opened record is always part of it,
     * otherwise JSF rejects saving it as "not valid".
     */
    public List<String> getAllMandate() {
        List<String> auswahl = new ArrayList<>(allMandate);
        if (fieldValues.get("mandat") instanceof String aktuell && !aktuell.isBlank() && !auswahl.contains(aktuell)) {
            auswahl.add(aktuell);
        }
        auswahl.sort(String::compareTo);
        return auswahl;
    }

    public void loadAvailableEntities() {
        availableEntities = ladeVerfuegbareEntities();
        log.info("Found {} entities for {}", availableEntities.size(), getClass().getSimpleName());
    }

    public void onEntityTypeSelected(jakarta.faces.event.ValueChangeEvent event) {
        selectedEntityType = (EntityDescriptor) event.getNewValue();
        log.info("Entity type selected: {}", selectedEntityType != null ? selectedEntityType.getEntityName() : "null");
        loadEntities();
    }

    /**
     * Ajax listener of the type selection (request by Daniel, 29.08.2026). By the time it is called
     * the new value is already in {@code selectedEntityType} (UPDATE_MODEL_VALUES runs before the
     * listener); all this does is discard the selection of the old type and reload the list.
     */
    public void entityTypeChanged() {
        log.info("Entity type selected: {}", selectedEntityType != null ? selectedEntityType.getEntityName() : "null");
        selectedEntity = null;
        editMode = false;
        fieldValues.clear();
        loadEntities();
    }

    public void loadEntities() {
        if (selectedEntityType == null) {
            // A new list instead of clear(): findAll() may return an immutable list.
            entities = new ArrayList<>();
            return;
        }

        log.info("Loading entities for {}", selectedEntityType.getEntityName());

        try {
            entities = ladeEntities(selectedEntityType.getEntityName());
            log.info("Loaded {} entities", entities.size());
        } catch (Exception e) {
            log.error("Error loading entities", e);
            addErrorMessage("Fehler beim Laden der Daten", FacesMessages.grund(e));
            entities = new ArrayList<>();
        }
    }

    public void newEntity() {
        if (selectedEntityType == null) {
            addErrorMessage(FacesMessages.TITEL_FEHLER, "Bitte wählen Sie zuerst einen Entitätstyp aus.");
            return;
        }

        if (abweisenWennNurLesen()) {
            return;
        }

        try {
            selectedEntity = entityService.createNew(selectedEntityType.getEntityName());
            editMode = true;
            initializeFieldValues();
            log.debug("Created new entity: {}", selectedEntityType.getEntityName());
        } catch (Exception e) {
            log.error("Error creating new entity", e);
            addErrorMessage("Fehler beim Erstellen", FacesMessages.grund(e));
        }
    }

    public void selectEntity() {
        if (abweisenWennNurLesen() || abweisenWennVerborgen()) {
            return;
        }
        if (selectedEntity != null) {
            editMode = true;
            initializeFieldValues();
            log.debug("Selected entity for editing: {}", selectedEntityType == null ? null : selectedEntityType.getEntityName());
        }
    }

    private void initializeFieldValues() {
        fieldValues.clear();
        if (selectedEntity == null || selectedEntityType == null) {
            return;
        }

        // Load current values from entity into the map
        for (FieldMetadata field : selectedEntityType.getEditableFields()) {
            Object value = entityService.getFieldValue(selectedEntity, field.getFieldName());
            fieldValues.put(field.getFieldName(), value);
            // Card 1360 (HB7): field NAME only - the ROOT editor also shows password hashes and TOTP
            // secrets, and a value in the log outlives the editing session.
            log.debug("Initialized field {}", field.getFieldName());
        }
    }

    public void clearSelection() {
        selectedEntity = null;
        editMode = false;
        fieldValues.clear();
        log.debug("Cleared entity selection");
    }

    public void saveEntity() {
        if (selectedEntity == null || selectedEntityType == null) {
            addErrorMessage(FacesMessages.TITEL_FEHLER, "Keine Entität ausgewählt.");
            return;
        }

        if (abweisenWennNurLesen() || abweisenWennVerborgen()) {
            return;
        }

        try {
            // Copy values from map back to entity
            for (FieldMetadata field : selectedEntityType.getEditableFields()) {
                Object value = fieldValues.get(field.getFieldName());
                entityService.setFieldValue(selectedEntity, field.getFieldName(), value);
                log.debug("Set field {}", field.getFieldName());
            }

            vorSpeichern(selectedEntity);

            entityService.save(selectedEntityType.getEntityName(), selectedEntity);
            addInfoMessage(FacesMessages.TITEL_ERFOLG, "Daten wurden gespeichert.");
            loadEntities();
            clearSelection();
        } catch (Exception e) {
            log.error("Error saving entity", e);
            addErrorMessage("Fehler beim Speichern", FacesMessages.grund(e));
        }
    }

    public void deleteEntity() {
        if (selectedEntity == null || selectedEntityType == null) {
            addErrorMessage(FacesMessages.TITEL_FEHLER, "Keine Entität ausgewählt.");
            return;
        }

        if (abweisenWennNurLesen()) {
            return;
        }

        try {
            Long id = (Long) entityService.getFieldValue(selectedEntity, selectedEntityType.getIdField().getFieldName());
            if (id == null) {
                addErrorMessage(FacesMessages.TITEL_FEHLER, "Entität hat keine ID.");
                return;
            }

            entityService.delete(selectedEntityType.getEntityName(), id);
            addInfoMessage(FacesMessages.TITEL_ERFOLG, "Daten wurden gelöscht.");
            loadEntities();
            clearSelection();
        } catch (Exception e) {
            log.error("Error deleting entity", e);
            addErrorMessage("Fehler beim Löschen", FacesMessages.grund(e));
        }
    }

    /** Karte 3173: Löscht nur, was dieser Tab anzeigt. Die Auswahl der Sitzung kann ein zweiter Tab geändert haben. */
    public void deleteEntityBySchluessel() {
        if (!ZeilenSchluessel.ist(getLoeschSchluessel())) {
            ZeilenSchluessel.fehltMeldung();
            return;
        }
        deleteEntity();
    }

    /** Typ und Nummer: dieselbe Nummer gibt es in jeder Tabelle. */
    public String getLoeschSchluessel() {
        if (selectedEntity == null || selectedEntityType == null || selectedEntityType.getIdField() == null) {
            return null;
        }
        return selectedEntityType.getEntityName() + "|" + getEntityId(selectedEntity);
    }

    public String getFieldValue(Object entity, FieldMetadata field) {
        if ("value".equals(field.getFieldName()) && istVerborgeneEinstellung(entity)) {
            return "•••";
        }
        return entityService.getFieldValueAsString(entity, field);
    }

    public Object getFieldValueForEdit(FieldMetadata field) {
        if (selectedEntity == null) {
            return null;
        }
        return entityService.getFieldValue(selectedEntity, field.getFieldName());
    }

    public void setFieldValueForEdit(FieldMetadata field, Object value) {
        if (selectedEntity == null) {
            return;
        }
        entityService.setFieldValue(selectedEntity, field.getFieldName(), value);
    }

    public List<FieldMetadata> getDisplayFields() {
        if (selectedEntityType == null) {
            return new ArrayList<>();
        }
        return selectedEntityType.getDisplayFields();
    }

    public List<FieldMetadata> getEditableFields() {
        if (selectedEntityType == null) {
            return new ArrayList<>();
        }
        return selectedEntityType.getEditableFields();
    }

    /** Alle Id-Felder: eine Einstellung hat Schluessel und Mandat, der Schluessel allein trifft auch das andere Mandat. */
    public Object getEntityId(Object entity) {
        if (entity == null || selectedEntityType == null) {
            return null;
        }
        List<Object> ids = new ArrayList<>();
        for (FieldMetadata feld : selectedEntityType.getFields()) {
            if (feld.isId()) {
                ids.add(entityService.getFieldValue(entity, feld.getFieldName()));
            }
        }
        // Kein Komma: PrimeFaces trennt die ausgewaehlten Zeilen daran, der Klick auf die Zeile schluege fehl.
        return ids.size() == 1 ? ids.get(0) : ids.stream().map(String::valueOf).collect(Collectors.joining("|"));
    }

    protected String getMandat() {
        if (plaintextSecurity == null) {
            return "1";
        }
        return plaintextSecurity.getMandat();
    }

    protected void addInfoMessage(String summary, String detail) {
        FacesMessages.info(summary, detail);
    }

    protected void addErrorMessage(String summary, String detail) {
        FacesMessages.error(summary, detail);
    }
}
