/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.objstore;

import ch.plaintext.framework.XstreamBaseJPAConverter;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DefaultTyping;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import lombok.extern.slf4j.Slf4j;

/**
 * Stores {@link SimpleStorable} objects as text in a database column.
 * <p>
 * <b>JSON is written, JSON and XML are read.</b> This is a migration without a
 * cut-off date: existing data sits in the column as XStream XML and stays
 * readable, while every write converts one record to JSON. After a while in
 * operation the stock has converted itself, without a migration script and
 * without a maintenance window.
 * <p>
 * The reason for the switch is XStream itself: the library has a long series of
 * deserialization CVEs behind it, and the way it is secured is by allowing types
 * through an allowlist. Jackson is the smaller attack surface here - the same
 * allowlist exists below nevertheless, see {@link #typeValidator()}.
 * <p>
 * <b>Careful with a rollback:</b> once this version has run, JSON values sit in
 * the column. An older program version reads XStream only and cannot do anything
 * with them. The way back therefore leads through restoring the backup, not
 * through merely rolling the version back.
 */
@Slf4j
@Converter(autoApply = true)
public class SimpleStorableConverter implements AttributeConverter<SimpleStorable, String> {

    /** Reads the legacy data. Goes away as soon as no XML values occur any more. */
    private final XstreamBaseJPAConverter<SimpleStorable> legacy = new XstreamBaseJPAConverter<>();

    private final ObjectMapper mapper = createMapper();

    private static ObjectMapper createMapper() {
        // Karte 1423: Jackson 3 mit den Vorgaben von Jackson 2 — die Spalte ist ein Vertrag, alte Zeilen
        // muessen lesbar bleiben und neue gleich aussehen (JsonFormatVertragTest, Vertragsdatei aus Jackson 2).
        // The concrete type is part of the JSON, otherwise the interface cannot be
        // reconstructed. activateDefaultTyping instead of an annotation on the
        // interface: SimpleStorable is meant to stay free of Jackson references.
        return JsonMapper.builderWithJackson2Defaults()
                .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
                .activateDefaultTyping(typeValidator(), DefaultTyping.NON_FINAL, JsonTypeInfo.As.PROPERTY)
                .build();
    }

    /**
     * The same restriction the XStream path had via {@code allowTypesByWildcard}:
     * only types of the product line and of the applications built on it, plus the
     * collections from {@code java.util}.
     * <p>
     * Without that barrier a manipulated column value could trigger the creation of
     * arbitrary classes - that is exactly the class of vulnerability that earned
     * XStream its reputation, and it would not be fixed automatically by moving to
     * Jackson.
     */
    private static PolymorphicTypeValidator typeValidator() {
        return BasicPolymorphicTypeValidator.builder()
                // Card 1449 S-15: "ch." also admitted ch.qos.logback.* and any other ch.* library.
                .allowIfSubType("ch.plaintext.")
                .allowIfSubType("java.util.")
                .build();
    }

    @Override
    public String convertToDatabaseColumn(SimpleStorable object) {
        if (object == null) {
            return null;
        }
        try {
            return mapper.writeValueAsString(object);
        } catch (Exception e) {
            // Karte 3449: returning null here would empty the column; the transaction fails and the stored state stays.
            Exception ohneWerte = ohneWerte(e);
            log.error("[SimpleStorableConverter] Serialisierung fehlgeschlagen | typ={} | feld={}",
                    object.getClass().getName(), feld(e), ohneWerte);
            throw new IllegalStateException("Serialisierung fehlgeschlagen: " + object.getClass().getName(), ohneWerte);
        }
    }

    @Override
    public SimpleStorable convertToEntityAttribute(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();

        // Telling them apart by the first character is enough and costs nothing: JSON
        // starts with '{', XStream XML with '<'. Guessing by way of a trial
        // deserialization would be more expensive and ambiguous when it fails.
        if (trimmed.startsWith("<")) {
            log.debug("[SimpleStorableConverter] Altbestand im XML-Format gelesen");
            return legacy.convertToEntityAttribute(trimmed);
        }

        try {
            return mapper.readValue(trimmed, SimpleStorable.class);
        } catch (Exception e) { // NOSONAR - a broken value must not blow up the query
            log.error("[SimpleStorableConverter] Deserialisierung fehlgeschlagen | feld={}", feld(e), ohneWerte(e));
            return null;
        }
    }

    /** Top-level field of the record; deeper levels are map keys and therefore data. */
    private static String feld(Exception e) {
        return e instanceof JacksonException j && !j.getPath().isEmpty() ? j.getPath().getFirst().getPropertyName() : "-";
    }

    /** Type and stack trace of each cause without its message: Jackson quotes values of the record there. */
    private static Exception ohneWerte(Throwable e) {
        Exception kopie = new Exception(e.getClass().getName(), e.getCause() == null ? null : ohneWerte(e.getCause()));
        kopie.setStackTrace(e.getStackTrace());
        return kopie;
    }
}
