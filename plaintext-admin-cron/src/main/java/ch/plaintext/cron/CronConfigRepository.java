/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.cron;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Repository for CronConfigEntity.
 */
@Repository
public interface CronConfigRepository extends JpaRepository<CronConfigEntity, Long> {

    Optional<CronConfigEntity> findByCronNameAndMandat(String cronName, String mandat);

    List<CronConfigEntity> findByMandat(String mandat);

    List<CronConfigEntity> findByCronName(String cronName);

    void deleteByCronNameAndMandat(String cronName, String mandat);

    /**
     * Finds the existing row of the same job stored under a proxy name (prefix {@code <name>$$}).
     * See {@link CronConfigStore#findLegacyProxyRow(String, String)}. Oldest match first:
     * with several proxy generations the original row is the one that carries the settings.
     */
    Optional<CronConfigEntity> findFirstByCronNameStartingWithAndMandatOrderByIdAsc(String prefix, String mandat);

    /**
     * Creates the row unless the job already has one. Safe when two slots start at once (card 3186): the later one
     * waits for the unique index and then does nothing. No conflict target: the demo runs on H2, which knows none.
     */
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO cron_config (cron_name, mandat, cron_expression, enabled, startup, counter, last_seconds, "
            + "created_date, last_modified_date) VALUES (:#{#z.cronName}, :#{#z.mandat}, :#{#z.cronExpression}, "
            + ":#{#z.enabled}, :#{#z.startup}, 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    void anlegenFallsNeu(@Param("z") CronConfigEntity zeile);

}
