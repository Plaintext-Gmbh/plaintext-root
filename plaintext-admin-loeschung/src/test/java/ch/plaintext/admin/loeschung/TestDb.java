/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.testsupport.EmbeddedPg;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Karte 2588: je Test eine frische PostgreSQL-Datenbank (eingebettet, in CI die der Pipeline) statt H2 wie im Modul. */
final class TestDb {

    private TestDb() {
    }

    static JdbcTemplate neu(String name) {
        Map<String, Supplier<Object>> m = new HashMap<>();
        EmbeddedPg.registrieren(m::put, name);
        return new JdbcTemplate(new DriverManagerDataSource((String) m.get("spring.datasource.url").get(),
                (String) m.get("spring.datasource.username").get(), (String) m.get("spring.datasource.password").get()));
    }
}
