/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import ch.plaintext.modules.ModuleDescriptor;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Karte 3259: root's own descriptors have no gap, without these cases the rule would be green there without proof. */
class PlaintextModulDatenFallTest {

    @Entity
    static class Angemeldet {
    }

    @Entity
    static class Vergessen {
    }

    static class KeineEntity {
    }

    static class MitListe implements ModuleDescriptor {
        @Override
        public String moduleId() {
            return "fall";
        }

        @Override
        public List<Class<?>> entities() {
            return List.of(Angemeldet.class);
        }
    }

    static class OhneListe implements ModuleDescriptor {
        @Override
        public String moduleId() {
            return "leer";
        }
    }

    private static Set<String> fehlt(Class<?>... klassen) {
        return PlaintextModulDatenTest.nichtAngemeldet(new ClassFileImporter().importClasses(klassen));
    }

    @Test
    @DisplayName("Nur die vergessene Entity wird gemeldet")
    void vergesseneEntity() {
        assertEquals(Set.of(Vergessen.class.getName()),
                fehlt(MitListe.class, Angemeldet.class, Vergessen.class, KeineEntity.class));
    }

    @Test
    @DisplayName("Ein ModuleDescriptor ohne entities() deckt nichts ab")
    void ohneListe() {
        assertEquals(Set.of(Vergessen.class.getName()), fehlt(OhneListe.class, Vergessen.class));
    }

    @Test
    @DisplayName("Ohne ModuleDescriptor wird nicht geprueft")
    void ohneDescriptor() {
        assertEquals(Set.of(), fehlt(Vergessen.class));
    }
}
