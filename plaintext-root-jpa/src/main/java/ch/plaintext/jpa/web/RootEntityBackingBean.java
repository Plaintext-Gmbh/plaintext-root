/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.service.EntityMetadataService;
import ch.plaintext.jpa.service.EntityRegistryService;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.JacksonAnnotationIntrospector;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.SerializationFeature;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;
import org.primefaces.model.file.UploadedFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * Root Entity Management Backing Bean
 * Allows root users to manage all entities across all mandates.
 *
 * <p>The entire management logic lives in {@link AbstractEntityBackingBean}; only what sets the
 * Root apart from the Admin is here: all entities across all tenants, plus JSON export/import.
 *
 * @author info@plaintext.ch
 * @since 2024
 */
@Component
@Named("rootEntityBackingBean")
@Getter
@Setter
@Slf4j
@Scope(scopeName = "session")
@MenuAnnotation(
    title = "Datenverwaltung",
    link = "rootentities.html",
    parent = "Root",
    order = 100,
    icon = "pi pi-database",
    roles = {"ROOT"}
)
public class RootEntityBackingBean extends AbstractEntityBackingBean {
    private static final long serialVersionUID = 1L;

    @Autowired
    @SuppressWarnings("java:S6813") // Bean je Sitzung, siehe AbstractEntityBackingBean
    private transient TransactionOperations transaktion;

    private transient UploadedFile uploadedFile;
    private transient StreamedContent exportFile;
    private ObjectMapper objectMapper;

    @PostConstruct
    @Override
    public void initThis() {
        super.initThis();
        initializeObjectMapper();
    }

    @Override
    protected List<EntityDescriptor> ladeVerfuegbareEntities() {
        log.info("Loading all entities for Root");
        return registryService.getAllEntities();
    }

    @Override
    protected List<?> ladeEntities(String entityName) {
        return entityService.findAll(entityName);
    }

    private void initializeObjectMapper() {
        objectMapper = exportMapper();
    }

    /** Paket-sichtbar fuer den Formatvertrag (Karte 1423). */
    static ObjectMapper exportMapper() {
        // Karte 1423: Jackson 3 mit den Vorgaben von Jackson 2; das Exportformat ist ein Vertrag
        // (RootEntityExportVertragTest). java.time ist in Jackson 3 eingebaut.
        // Hibernate module disabled (not yet compatible with Hibernate 7/SB4)
        return mapper(new JacksonAnnotationIntrospector() {
            @Override
            public boolean hasIgnoreMarker(MapperConfig<?> config, AnnotatedMember feld) {
                return EntityMetadataService.istVerborgen(feld.getName()) || super.hasIgnoreMarker(config, feld);
            }
        });
    }

    /** Ohne {@link JacksonAnnotationIntrospector} mit Feldliste liest der Import alle Felder und merkt so, wenn welche fehlen. */
    private static ObjectMapper mapper(JacksonAnnotationIntrospector annotationen) {
        return JsonMapper.builderWithJackson2Defaults()
                .annotationIntrospector(annotationen)
                .enable(SerializationFeature.INDENT_OUTPUT)
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                .disable(SerializationFeature.FAIL_ON_SELF_REFERENCES)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.ACCEPT_EMPTY_STRING_AS_NULL_OBJECT)
                // Set visibility to ensure all fields are serialized
                .changeDefaultVisibility(v -> v.withVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
                        .withVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY))
                .build();
    }

    /**
     * Export entities to JSON file
     */
    public void exportEntities() {
        exportFile = null; // nur die Datei dieses Klicks
        EntityDescriptor selectedEntityType = getSelectedEntityType();
        if (selectedEntityType == null) {
            addErrorMessage(FacesMessages.TITEL_FEHLER, "Bitte wählen Sie zuerst einen Entitätstyp aus.");
            return;
        }

        try {
            log.info("Exporting entities for type: {}", selectedEntityType.getEntityName());

            // Load all entities for the selected type
            List<?> entitiesToExport = entityService.findAll(selectedEntityType.getEntityName()).stream()
                    .filter(entity -> !istVerborgeneEinstellung(entity)).toList();

            if (entitiesToExport.isEmpty()) {
                addErrorMessage(FacesMessages.TITEL_FEHLER, "Keine Daten zum Exportieren vorhanden.");
                return;
            }

            // Serialize to JSON
            String jsonContent = objectMapper.writeValueAsString(entitiesToExport);

            // Create filename with timestamp
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            String filename = selectedEntityType.getEntityName() + "_export_" + timestamp + ".json";

            // Create download stream
            InputStream stream = new ByteArrayInputStream(jsonContent.getBytes(StandardCharsets.UTF_8));
            exportFile = DefaultStreamedContent.builder()
                    .name(filename)
                    .contentType("application/json")
                    .stream(() -> stream)
                    .build();

            log.info("Successfully exported {} entities to {}", entitiesToExport.size(), filename);
            addInfoMessage("Export erfolgreich", entitiesToExport.size() + " Einträge exportiert.");

        } catch (Exception e) {
            log.error("Error exporting entities", e);
            addErrorMessage("Fehler beim Export", FacesMessages.grund(e));
        }
    }

    /** Karte 3255: Arten mit eigener Verwaltung werden dort gepflegt, ihr Export bleibt. */
    public boolean isImportErlaubt() {
        EntityDescriptor art = getSelectedEntityType();
        return art != null && !isNurLesen() && !EntityRegistryService.isSecuritySensitive(art.getEntityName());
    }

    /**
     * Import entities from JSON file
     */
    public void importEntities() {
        EntityDescriptor selectedEntityType = getSelectedEntityType();
        if (selectedEntityType == null) {
            addErrorMessage(FacesMessages.TITEL_FEHLER, "Bitte wählen Sie zuerst einen Entitätstyp aus.");
            return;
        }

        if (isKontoSelected()) {
            uploadedFile = null;
            addErrorMessage("Benutzerkonten lassen sich nicht importieren",
                    "Bitte die Benutzerverwaltung verwenden. Es wurde nichts importiert.");
            return;
        }

        if (!isImportErlaubt()) {
            uploadedFile = null;
            addErrorMessage("Diese Art lässt sich nicht importieren", "Es wurde nichts importiert.");
            return;
        }

        if (uploadedFile == null) {
            addErrorMessage(FacesMessages.TITEL_FEHLER, "Bitte wählen Sie eine JSON-Datei aus.");
            return;
        }

        try {
            log.info("Importing entities for type: {}", selectedEntityType.getEntityName());

            // Read uploaded file content
            InputStream inputStream = uploadedFile.getInputStream();
            String jsonContent = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);

            Optional<List<Object>> gelesen = lies(jsonContent, selectedEntityType);
            if (gelesen.isEmpty()) {
                addErrorMessage("Falsche Datei", "Die Datei passt nicht zur gewählten Art oder enthält nicht alle Felder. Es wurde nichts importiert.");
                return;
            }
            List<Object> importedEntities = gelesen.get();

            if (importedEntities.isEmpty()) {
                addErrorMessage(FacesMessages.TITEL_FEHLER, "Die importierte Datei enthält keine Daten.");
                return;
            }

            // Alles oder nichts. Der Abschluss gehoert in dieses try: auch dort kann die Datenbank noch ablehnen (Karte 3252)
            transaktion.executeWithoutResult(t ->
                    importedEntities.forEach(entity -> entityService.save(selectedEntityType.getEntityName(), entity)));

            // Reload entities to show updated data
            loadEntities();

            log.info("Successfully imported {} entities", importedEntities.size());
            addInfoMessage("Import erfolgreich", importedEntities.size() + " Einträge importiert.");

        } catch (Exception e) {
            log.error("Error importing entities", e);
            addErrorMessage("Fehler beim Import", "Import fehlgeschlagen: " + FacesMessages.grund(e));
        } finally {
            uploadedFile = null; // die Bean lebt je Sitzung, der naechste Import braucht seine eigene Datei
        }
    }

    /**
     * Karte 3252: Eine Exportdatei nennt ihre Art nicht, und unbekannte Felder uebergeht der Mapper still. Darum muss jeder
     * Eintrag genau die Felder der gewaehlten Art haben. Zwei Arten mit gleichen Feldern trennt nur der Dateiname des Exports.
     *
     * @return leer, wenn die Datei nicht zur Art passt
     */
    private Optional<List<Object>> lies(String json, EntityDescriptor art) {
        String datei = uploadedFile.getFileName();
        if (datei != null && getAvailableEntities().stream().map(EntityDescriptor::getEntityName)
                .anyMatch(name -> !name.equals(art.getEntityName()) && datei.startsWith(name + "_export_"))) {
            return Optional.empty();
        }
        try {
            ObjectMapper alleFelder = mapper(new JacksonAnnotationIntrospector());
            JsonNode zeilen = alleFelder.readTree(json);
            if (!zeilen.isArray()) {
                return Optional.empty();
            }
            List<Object> eintraege = new ArrayList<>();
            for (JsonNode zeile : zeilen) {
                Object eintrag = alleFelder.treeToValue(zeile, art.getEntityClass());
                if (!gleicheFelder(alleFelder.valueToTree(eintrag), zeile)) {
                    return Optional.empty();
                }
                eintraege.add(eintrag);
            }
            return Optional.of(eintraege);
        } catch (JacksonException e) {
            log.warn("Import file does not match entity type {}: {}", art.getEntityName(), e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Auch in eingebetteten Objekten: ein fehlendes Feld wuerde beim Speichern geleert. */
    private static boolean gleicheFelder(JsonNode a, JsonNode b) {
        if (a.isObject() && b.isObject()) {
            return new HashSet<>(a.propertyNames()).equals(new HashSet<>(b.propertyNames()))
                    && a.propertyNames().stream().allMatch(name -> gleicheFelder(a.get(name), b.get(name)));
        }
        if (a.isArray() && b.isArray()) {
            return a.size() == b.size() && IntStream.range(0, a.size()).allMatch(i -> gleicheFelder(a.get(i), b.get(i)));
        }
        return true;
    }
}
