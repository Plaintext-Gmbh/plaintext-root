/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface EmailAnmeldungRepository extends JpaRepository<EmailAnmeldung, Long> {

    Optional<EmailAnmeldung> findByVorgangHash(String vorgangHash);

    Optional<EmailAnmeldung> findByLinkHash(String linkHash);

    long countByEmailAndIssuedAtAfter(String email, Instant seit);

    /** Counts a try BEFORE the code is compared, atomically: parallel requests cannot get more than {@code max}. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE EmailAnmeldung a SET a.versuche = a.versuche + 1 "
            + "WHERE a.id = :id AND a.versuche < :max AND a.consumedAt IS NULL AND a.expiresAt > :now")
    int zaehleVersuch(@Param("id") Long id, @Param("max") int max, @Param("now") Instant now);

    /** Redeems code or link exactly once (same pattern as {@code MagicLinkTokenRepository.consumeToken}). */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE EmailAnmeldung a SET a.consumedAt = :now "
            + "WHERE a.id = :id AND a.consumedAt IS NULL AND a.expiresAt > :now")
    int einloesen(@Param("id") Long id, @Param("now") Instant now);

    /** A new mail makes the previous one of the same browser worthless. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE EmailAnmeldung a SET a.expiresAt = :now WHERE a.vorgangHash = :hash AND a.expiresAt > :now")
    int beenden(@Param("hash") String vorgangHash, @Param("now") Instant now);

    @Modifying
    @Query("DELETE FROM EmailAnmeldung a WHERE a.expiresAt < :cutoff")
    int loescheAbgelaufene(@Param("cutoff") Instant cutoff);
}
