/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.service.EntityMetadataService;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.JacksonAnnotationIntrospector;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** The JSON file of the data management: what an export writes and an import accepts. */
@Slf4j
final class EntityJson {

    private EntityJson() {
    }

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
     * Karte 3252: Eine Exportdatei nennt ihre Art nicht, und unbekannte Felder uebergeht der Mapper still. Darum muss jeder
     * Eintrag genau die Felder der gewaehlten Art haben. Zwei Arten mit gleichen Feldern trennt nur der Dateiname des Exports.
     *
     * @return leer, wenn die Datei nicht zur Art passt
     */
    static Optional<List<Object>> lies(String datei, String json, EntityDescriptor art, List<EntityDescriptor> alleArten) {
        if (datei != null && alleArten.stream().map(EntityDescriptor::getEntityName)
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
