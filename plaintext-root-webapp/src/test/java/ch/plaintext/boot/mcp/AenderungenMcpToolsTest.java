/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

import ch.plaintext.audit.DestructiveActionAudit;
import ch.plaintext.audit.DestructiveActionAuditRepository;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 2693: zählt über das echte Metamodell gegen PostgreSQL. Bewusst ohne {@code @Transactional}:
 * Das Werkzeug läuft im Betrieb ohne Transaktion, und ein fehlschlagender Typ darf die übrigen nicht
 * mitreissen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class AenderungenMcpToolsTest {

    private static final String MANDAT = "m2693";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "aenderungen2693");
    }

    @Autowired
    private AenderungenMcpTools tools;
    @Autowired
    private DestructiveActionAuditRepository repo;
    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void aufraeumen() {
        SecurityContextHolder.clearContext();
        jdbc.update("delete from destructive_action_audit where mandat in (?, 'anderer')", MANDAT);
    }

    @Test
    void zaehltNeuGeaendertGeloeschtNurImEigenenMandanten() {
        speichere(MANDAT, false);
        speichere(MANDAT, false);
        Long alt = speichere(MANDAT, false);
        Long altGeloescht = speichere(MANDAT, true);
        Long ganzAlt = speichere(MANDAT, false);
        speichere("anderer", false);
        // alt: vor 30 Tagen angelegt, gestern geändert; ganzAlt: ausserhalb des Fensters
        jdbc.update("update destructive_action_audit set created_date = now() - interval '30 days'"
                + " where id in (?, ?)", alt, altGeloescht);
        jdbc.update("update destructive_action_audit set created_date = now() - interval '30 days',"
                + " last_modified_date = now() - interval '30 days' where id = ?", ganzAlt);
        anmelden("ROLE_ADMIN");

        String text = tools.wasHatSichGeaendert(null);

        assertTrue(text.contains("- DestructiveActionAudit: 2 neu, 1 geändert, 1 gelöscht"), text);
        assertFalse(text.contains("Nicht lesbar"), text);
    }

    @Test
    void ohneVerwalterRolleKeineAuskunft() {
        speichere(MANDAT, false);
        anmelden("ROLE_USER");
        assertEquals("FEHLER: was_hat_sich_geaendert erfordert die Rolle ADMIN oder ROOT.",
                tools.wasHatSichGeaendert(7));
    }

    @Test
    void tageAusserhalbDesBereichs() {
        anmelden("ROLE_ROOT");
        assertTrue(tools.wasHatSichGeaendert(0).startsWith("FEHLER: tage"));
        assertTrue(tools.wasHatSichGeaendert(367).startsWith("FEHLER: tage"));
    }

    private Long speichere(String mandat, boolean geloescht) {
        DestructiveActionAudit a = new DestructiveActionAudit();
        a.setMandat(mandat);
        a.setActionType("TEST_2693");
        a.setDeleted(geloescht);
        return repo.save(a).getId();
    }

    private static void anmelden(String rolle) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("t", "x",
                AuthorityUtils.createAuthorityList(rolle, "SCOPE_READ", "PROPERTY_MANDAT_" + MANDAT)));
    }
}
