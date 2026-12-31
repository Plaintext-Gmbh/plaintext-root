/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.persistence;

import ch.plaintext.boot.plugins.security.model.BenutzerBild;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BenutzerBildRepository extends JpaRepository<BenutzerBild, Long> {

    @Query("SELECT b.stand FROM BenutzerBild b JOIN MyUserEntity u ON u.id = b.kontoId WHERE u.username = :name")
    Optional<Long> stand(@Param("name") String name);

    @Query("SELECT b.bild FROM BenutzerBild b JOIN MyUserEntity u ON u.id = b.kontoId WHERE u.username = :name")
    Optional<byte[]> bild(@Param("name") String name);
}
