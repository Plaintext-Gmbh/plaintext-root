/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.persistence;

import ch.plaintext.boot.plugins.security.model.MyRememberMe;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface MyRememberMeRepository extends JpaRepository<MyRememberMe, String> {

    MyRememberMe findByUsername(String name);

    List<MyRememberMe> findAllByUsername(String username);

    /**
     * Bulk delete, not the derived load-then-delete-each (card 2898). Two parallel requests with
     * the same stale cookie both run the theft branch; with the derived variant the second one
     * deleted rows the first had already removed and died with a StaleStateException, i.e. HTTP
     * 500 instead of the login page or the 403 of the watch link. A bulk delete has no row-count
     * expectation: zero rows is a valid outcome.
     */
    @Transactional
    @Modifying
    @Query("delete from MyRememberMe m where m.username = :username")
    void deleteAllByUsername(@Param("username") String username);

}