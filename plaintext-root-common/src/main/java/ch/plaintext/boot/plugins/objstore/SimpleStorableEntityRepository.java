/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.objstore;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface SimpleStorableEntityRepository extends JpaRepository<SimpleStorableEntity, Long> {

    SimpleStorableEntity findByUniqueId(String uniqueId);

    /**
     * Legt die Zeile ohne Inhalt an, falls es sie noch nicht gibt. Verträgt gleichzeitige erste Aufrufe (Karte 3054):
     * der spätere wartet am eindeutigen Index und tut dann nichts. Den Inhalt schreibt die Transaktion des Aufrufers.
     * Ohne Konfliktziel, weil die Demo auf H2 läuft und H2 keines kennt.
     */
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO simple_storable_entity (unique_id, version) VALUES (:uniqueId, 0) "
            + "ON CONFLICT DO NOTHING", nativeQuery = true)
    void anlegenFallsNeu(@Param("uniqueId") String uniqueId);

}