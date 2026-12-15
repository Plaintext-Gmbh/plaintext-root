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
        // Karte 2888: Das Audit-Log ist anhaengend, DELETE wird vom Trigger abgewiesen. Die
        // Datenbank gehoert nur dieser Testklasse (EmbeddedPg «aenderungen2693»), darum reicht TRUNCATE.
        jdbc.update("truncate destructive_action_audit");
    }

    @Test
    void zaehltNeuGeaendertGeloeschtNurImEigenenMandanten() {
        speichere(MANDAT, false);
        speichere(MANDAT, false);
        einfuegeAlt(MANDAT, false, false);  // geändert: vor 30 Tagen erstellt, heute zuletzt geändert
        einfuegeAlt(MANDAT, true, false);   // gelöscht: vor 30 Tagen erstellt, heute als gelöscht markiert
        einfuegeAlt(MANDAT, false, true);   // ganzAlt: beide Daten ausserhalb des Fensters, zählt nicht
        speichere("anderer", false);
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

    /**
     * Karte 2888: Das Audit-Log ist anhaengend, UPDATE/DELETE werden vom Trigger abgewiesen.
     * Eintraege mit «Vergangenheit» werden deshalb gleich mit altem Erstell-/Aenderungsdatum
     * eingefuegt (INSERT ist weiterhin erlaubt und der einzige Schreibweg).
     */
    private void einfuegeAlt(String mandat, boolean geloescht, boolean ganzAlt) {
        String modified = ganzAlt ? "now() - interval '30 days'" : "now()";
        jdbc.update("insert into destructive_action_audit (mandat, action_type, deleted,"
                + " created_date, last_modified_date)"
                + " values (?, 'TEST_2693', ?, now() - interval '30 days', " + modified + ")",
                mandat, geloescht);
    }

    private static void anmelden(String rolle) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("t", "x",
                AuthorityUtils.createAuthorityList(rolle, "SCOPE_READ", "PROPERTY_MANDAT_" + MANDAT)));
    }
}
