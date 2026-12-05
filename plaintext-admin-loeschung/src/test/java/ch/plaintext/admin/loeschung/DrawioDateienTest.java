/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.ablagen.DateiAblage;
import ch.plaintext.ablagen.DateiAblagenRegister;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 2578: drawio-Dateien eines Kunden gehen mit, fremde bleiben. */
class DrawioDateienTest {

    private JdbcTemplate jdbc;
    private final DateiAblage ablage = mock(DateiAblage.class);
    private DrawioDateien dateien;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        jdbc = TestDb.neu("loeschung_drawio");
        DateiAblagenRegister r = mock(DateiAblagenRegister.class);
        when(r.namen()).thenReturn(List.of("folien"));
        when(r.ablage("folien")).thenReturn(Optional.of(ablage));
        ObjectProvider<DateiAblagenRegister> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(r);
        dateien = new DrawioDateien(jdbc, p);
    }

    @Test
    void ohneDrawioTutEsNichts() throws Exception {
        assertThat(dateien.loesche("kabcdefgh23")).isZero();
        verify(ablage, never()).loescheOrdner(anyString(), anyBoolean());
    }

    @Test
    void loeschtStandardUndEingestelltenOrdnerDesKunden() throws Exception {
        jdbc.execute("CREATE TABLE drawio_einstellung (id BIGINT, ordner TEXT, mandat TEXT)");
        jdbc.update("INSERT INTO drawio_einstellung VALUES (1, ' netz ', 'kabcdefgh23'), (2, 'fremd', 'kandererku2')");
        when(ablage.existiert("drawio/kabcdefgh23")).thenReturn(true);
        when(ablage.existiert("netz/kabcdefgh23")).thenReturn(true);

        assertThat(dateien.loesche("kabcdefgh23")).isEqualTo(2);
        verify(ablage).loescheOrdner("drawio/kabcdefgh23", true);
        verify(ablage).loescheOrdner("netz/kabcdefgh23", true);
        verify(ablage, never()).loescheOrdner("fremd/kabcdefgh23", true);
        assertThatThrownBy(() -> dateien.loesche("../default")).isInstanceOf(IllegalArgumentException.class);
    }
}
