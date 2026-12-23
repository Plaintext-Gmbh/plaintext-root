/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.objstore;

import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Tests for GenericEntityService - generic object storage service.
 *
 * <p>Uses a test type of its own instead of TestPref: the service has lived
 * in plaintext-root-common since it was moved out, and a test there must not
 * point at the webapp module.</p>
 */
@ExtendWith(MockitoExtension.class)
class GenericEntityServiceTest {

    @Getter
    @Setter
    public static class TestPref implements SimpleStorable<TestPref> {
        private String uniqueId;
        private String darkMode;
    }

    @Mock
    private SimpleStorableEntityRepository repository;

    @InjectMocks
    private GenericEntityService<TestPref> service;

    @Test
    void save_shouldCreateNewEntity_whenNotExists() {
        TestPref pref = new TestPref();
        pref.setUniqueId("user1");
        when(repository.findByUniqueId("user1")).thenReturn(null, new SimpleStorableEntity());

        service.save(pref);

        verify(repository).anlegenFallsNeu("user1");
        ArgumentCaptor<SimpleStorableEntity> captor = ArgumentCaptor.forClass(SimpleStorableEntity.class);
        verify(repository).save(captor.capture());

        SimpleStorableEntity savedEntity = captor.getValue();
        assertNotNull(savedEntity.getMyObject());
    }

    @Test
    void save_shouldUpdateExistingEntity_whenExists() {
        TestPref pref = new TestPref();
        pref.setUniqueId("user1");

        SimpleStorableEntity existingEntity = new SimpleStorableEntity();
        when(repository.findByUniqueId("user1")).thenReturn(existingEntity);

        service.save(pref);

        ArgumentCaptor<SimpleStorableEntity> captor = ArgumentCaptor.forClass(SimpleStorableEntity.class);
        verify(repository).save(captor.capture());

        assertSame(existingEntity, captor.getValue());
    }

    @Test
    void save_shouldHandleException() {
        TestPref pref = new TestPref();
        pref.setUniqueId("user1");
        when(repository.findByUniqueId("user1")).thenThrow(new RuntimeException("DB error"));

        assertDoesNotThrow(() -> service.save(pref));
    }

    @Test
    void findByUniqueId_shouldReturnObject_whenExists() {
        TestPref pref = new TestPref();
        pref.setUniqueId("user1");
        pref.setDarkMode("dark");

        SimpleStorableEntity entity = new SimpleStorableEntity();
        entity.setMyObject(pref);
        when(repository.findByUniqueId("user1")).thenReturn(entity);

        TestPref result = service.findByUniqueId("user1");

        assertNotNull(result);
        assertEquals("dark", result.getDarkMode());
    }

    @Test
    void findByUniqueId_shouldReturnNull_whenNotExists() {
        when(repository.findByUniqueId("nonexistent")).thenReturn(null);

        TestPref result = service.findByUniqueId("nonexistent");

        assertNull(result);
    }

    @Test
    void deleteByUniqueId_shouldDeleteEntity() {
        SimpleStorableEntity entity = new SimpleStorableEntity();
        when(repository.findByUniqueId("user1")).thenReturn(entity);

        service.deleteByUniqueId("user1");

        verify(repository).delete(entity);
    }
}
