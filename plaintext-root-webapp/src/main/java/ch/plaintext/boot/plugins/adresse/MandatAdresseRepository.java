/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface MandatAdresseRepository extends JpaRepository<MandatAdresse, Long> {

    List<MandatAdresse> findByMandatOrderByAdresse(String mandat);

    Optional<MandatAdresse> findByAdresseAndMandat(String adresse, String mandat);

    Optional<MandatAdresse> findByAdresse(String adresse);

    /** For every change of the status: the hourly check must not bring back an address that is being removed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<MandatAdresse> findWithLockById(Long id);

    /** One statement, so that the partial unique index never sees two main addresses of a tenant. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE MandatAdresse a SET a.haupt = FALSE WHERE a.mandat = ?1 AND a.haupt = TRUE")
    void ohneHauptadresse(String mandat);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM MandatAdresse a WHERE LOWER(a.mandat) = ?1 AND a.status = WARTET")
    int loescheWartende(String mandat);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE MandatAdresse a SET a.mandat = '', a.status = ENTFERNT, a.haupt = FALSE, a.erstelltVon = NULL WHERE LOWER(a.mandat) = ?1")
    int sperreOhneMandat(String mandat);
}
