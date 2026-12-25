/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 3243: the database is gone. Blocked table and real queries: {@code KontosperreIT}. */
class KontosperreServiceTest {

    @Test
    void ohneDatenbankKommtDurchWerNieGesperrtWar_undEsWarntNurEinmal() throws Exception {
        DataSource weg = mock(DataSource.class);
        when(weg.getConnection()).thenThrow(new SQLException("weg"));
        KontosperreService service = new KontosperreService(new JdbcTemplate(weg), null, null);
        Logger logger = (Logger) LoggerFactory.getLogger(KontosperreService.class);
        ListAppender<ILoggingEvent> meldungen = new ListAppender<>();
        meldungen.start();
        logger.addAppender(meldungen);
        try {
            assertThat(service.istGesperrt(7)).isFalse();
            assertThat(service.istGesperrt(8)).isFalse();
        } finally {
            logger.detachAppender(meldungen);
        }
        assertThat(meldungen.list).hasSize(1);
    }
}
