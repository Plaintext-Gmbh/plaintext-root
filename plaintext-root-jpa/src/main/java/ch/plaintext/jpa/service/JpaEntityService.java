/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.service;

import ch.plaintext.audit.DestructiveActionAudit;
import ch.plaintext.framework.PlaintextRepository;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.jpa.model.FieldMetadata;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;

/**
 * Generic CRUD operations for all entities
 *
 * @author info@plaintext.ch
 * @since 2024
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional
public class JpaEntityService {

    /** Als Text, denn die Klasse liegt im Modul webapp. */
    public static final String BENUTZERKONTO = "MyUserEntity";

    private final EntityRegistryService registryService;
    private final PlaintextSecurity security;

    @SuppressWarnings({"unchecked", "java:S1452"}) // the entity type is only known at runtime
    public List<?> findAll(String entityName) {
        JpaRepository repository = getRepository(entityName);
        return repository.findAll();
    }

    @SuppressWarnings({"unchecked", "java:S1452"}) // the entity type is only known at runtime
    public List<?> findByMandat(String entityName, String mandat) {
        Object repository = registryService.getRepository(entityName);

        if (repository instanceof PlaintextRepository) {
            return ((PlaintextRepository<?>) repository).findByMandat(mandat);
        }

        try {
            Method method = repository.getClass().getMethod("findByMandat", String.class);
            Object result = method.invoke(repository, mandat);

            // Handle Optional return type
            if (result instanceof java.util.Optional) {
                java.util.Optional<?> optional = (java.util.Optional<?>) result;
                return optional.map(java.util.Collections::singletonList)
                              .orElse(java.util.Collections.emptyList());
            }

            // Handle List return type
            return (List<?>) result;
        } catch (NoSuchMethodException e) {
            // SECURITY (Karte 307, K2.1): FAIL-CLOSED. If a tenant-scoping findByMandat method is missing,
            // we must NOT fall back to findAll() — that would hand a tenant ADMIN every record of ALL
            // tenants (e.g. reset tokens). Better nothing at all than data across tenant boundaries.
            log.error("SECURITY: Entity {} hat keine findByMandat-Methode — mandantenscoped Zugriff verweigert "
                    + "(kein Fallback auf findAll). Entity gehoert nicht in die mandantenscopende Datenverwaltung.", entityName);
            throw new IllegalStateException(
                    "Entity '" + entityName + "' unterstuetzt keine mandantenscopende Abfrage (findByMandat fehlt).");
        } catch (Exception e) {
            log.error("Error calling findByMandat", e);
            throw new RuntimeException("Failed to query entities", e);
        }
    }

    public Object findById(String entityName, Long id) {
        JpaRepository repository = getRepository(entityName);
        return repository.findById(id).orElse(null);
    }

    public Object save(String entityName, Object entity) {
        verbieteAuditMutation(entityName, "Speichern");
        verbieteKontoMutation(entityName);
        JpaRepository repository = getRepository(entityName);
        return repository.save(entity);
    }

    public void delete(String entityName, Long id) {
        verbieteAuditMutation(entityName, "Löschen");
        verbieteKontoMutation(entityName);
        JpaRepository repository = getRepository(entityName);
        repository.deleteById(id);
    }

    /**
     * SECURITY (Karte 2888): das Audit-Log destruktiver Aktionen ist anhaengend. Weder Admin
     * noch Root duerfen Eintraege ueber die generische Datenverwaltung (UI, JSON-Import)
     * anlegen, aendern oder loeschen — sonst koennte ein Admin (oder ein kompromittiertes
     * Admin-Token) Spuren eigener Aenderungen entfernen. Geschrieben wird ausschliesslich
     * ueber {@link DestructiveActionAuditService#logDestructiveAction}, das direkt auf dem
     * Repository arbeitet und von dieser Sperre nicht beruehrt wird.
     */
    private void verbieteAuditMutation(String entityName, String aktion) {
        if (DestructiveActionAudit.class.getSimpleName().equals(entityName)) {
            log.error("SECURITY (Karte 2888): {} von {} abgewiesen — Audit-Log ist anhaengend",
                    aktion, entityName);
            throw new IllegalStateException(
                    "Das Audit-Log (DestructiveActionAudit) ist anhängend: " + aktion
                            + " ist nicht erlaubt (Karte 2888).");
        }
    }

    /** Karte 3255: Konten werden nur in der Benutzerverwaltung gepflegt, dort laufen die Pruefungen. */
    private static void verbieteKontoMutation(String entityName) {
        if (BENUTZERKONTO.equals(entityName)) {
            throw new IllegalStateException("Benutzerkonten lassen sich hier nur lesen.");
        }
    }

    public Object createNew(String entityName) throws Exception {
        Class<?> entityClass = registryService.getEntity(entityName).getEntityClass();
        Object instance = entityClass.getDeclaredConstructor().newInstance();

        if (registryService.getEntity(entityName).isHasMandatField()) {
            setMandatField(instance, security.getMandat());
        }

        return instance;
    }

    public Object getFieldValue(Object entity, String fieldName) {
        try {
            Field field = findField(entity.getClass(), fieldName);
            if (field != null) {
                field.setAccessible(true);
                return field.get(entity);
            }
        } catch (Exception e) {
            log.error("Failed to get field value: {}", fieldName, e);
        }
        return null;
    }

    public String getFieldValueAsString(Object entity, FieldMetadata fieldMetadata) {
        Object value = getFieldValue(entity, fieldMetadata.getFieldName());
        if (value == null) return "";

        if (value instanceof Date) {
            return new SimpleDateFormat("dd.MM.yyyy HH:mm").format((Date) value);
        }
        if (value instanceof LocalDateTime) {
            return ((LocalDateTime) value).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
        }
        if (value instanceof LocalDate) {
            return ((LocalDate) value).format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
        }

        return value.toString();
    }

    public void setFieldValue(Object entity, String fieldName, Object value) {
        try {
            Field field = findField(entity.getClass(), fieldName);
            if (field != null) {
                field.setAccessible(true);
                Object convertedValue = convertValue(value, field.getType());
                field.set(entity, convertedValue);
            }
        } catch (Exception e) {
            log.error("Failed to set field value: {}", fieldName, e);
        }
    }

    private void setMandatField(Object entity, String mandat) {
        try {
            Field field = findField(entity.getClass(), "mandat");
            if (field != null) {
                field.setAccessible(true);
                field.set(entity, mandat);
            }
        } catch (Exception e) {
            log.error("Failed to set mandat", e);
        }
    }

    private Field findField(Class<?> clazz, String fieldName) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(fieldName);
            } catch (NoSuchFieldException e) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private Object convertValue(Object value, Class<?> targetType) {
        if (value == null || targetType.isInstance(value)) return value;
        if (!(value instanceof String str)) return value;
        return str.isEmpty() ? null : parse(str, ClassUtils.resolvePrimitiveIfNecessary(targetType));
    }

    private static Object parse(String str, Class<?> targetType) {
        if (targetType == Long.class) return Long.parseLong(str);
        if (targetType == Integer.class) return Integer.parseInt(str);
        if (targetType == Float.class) return Float.parseFloat(str);
        if (targetType == Double.class) return Double.parseDouble(str);
        if (targetType == Boolean.class) return Boolean.parseBoolean(str);
        return str;
    }

    @SuppressWarnings("unchecked")
    private JpaRepository getRepository(String entityName) {
        Object repository = registryService.getRepository(entityName);
        if (repository == null) {
            throw new IllegalArgumentException("No repository: " + entityName);
        }
        if (!(repository instanceof JpaRepository)) {
            throw new IllegalArgumentException("Not a JpaRepository: " + entityName);
        }
        return (JpaRepository) repository;
    }
}
