/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.persistence;

import ch.plaintext.boot.plugins.security.model.BenutzerBild;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface BenutzerBildRepository extends JpaRepository<BenutzerBild, Long> {

    @Query("SELECT b.stand FROM BenutzerBild b JOIN MyUserEntity u ON u.id = b.kontoId WHERE u.username = :name")
    Optional<Long> stand(@Param("name") String name);

    @Query("SELECT b.bild FROM BenutzerBild b JOIN MyUserEntity u ON u.id = b.kontoId WHERE u.username = :name")
    Optional<byte[]> bild(@Param("name") String name);

    /**
     * Stores or replaces. Two at the same time (double click) both succeed: {@code save} would look first and then insert, and
     * the second insert would fail. Without a conflict target, because H2 in the demo knows none.
     */
    default void speichere(long konto, byte[] bild, long stand) {
        if (ersetze(konto, bild, stand) == 0 && legeAn(konto, bild, stand) == 0) {
            ersetze(konto, bild, stand);
        }
    }

    @Transactional
    @Modifying
    @Query("UPDATE BenutzerBild b SET b.bild = :bild, b.stand = :stand WHERE b.kontoId = :konto")
    int ersetze(@Param("konto") long konto, @Param("bild") byte[] bild, @Param("stand") long stand);

    @Transactional
    @Modifying
    @Query(value = "INSERT INTO benutzer_bild (konto_id, bild, stand) VALUES (:konto, :bild, :stand) ON CONFLICT DO NOTHING", nativeQuery = true)
    int legeAn(@Param("konto") long konto, @Param("bild") byte[] bild, @Param("stand") long stand);

    /** Fine as well when there is nothing left to remove. */
    @Transactional
    @Modifying
    @Query("DELETE FROM BenutzerBild b WHERE b.kontoId = :konto")
    void entferne(@Param("konto") long konto);
}
