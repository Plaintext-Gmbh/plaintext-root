/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import ch.plaintext.framework.SuperModel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.metamodel.EntityType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * Karte 2693 (Idee 1467/3): «Was hat sich geändert» je Mandant.
 *
 * <p>Ein allgemeines Audit-Log gibt es nicht, aber jede Entität erbt von {@link SuperModel}
 * {@code createdDate}, {@code lastModifiedDate}, {@code deleted} und {@code mandat}. Darum zählt
 * dieses Werkzeug über das JPA-Metamodell alle Entitäten aller geladenen Module, ohne dass ein Modul
 * etwas beitragen muss. Nur Zahlen, keine Inhalte.
 *
 * <p>Die Mandanten-Sicht zählt auch Daten anderer Benutzer im Mandanten mit. Darum prüft der Rumpf
 * zusätzlich zur Scope-Annotation die Rolle ADMIN oder ROOT (gleiche Bauart wie
 * {@code BenutzerMcpTools}).
 */
@Slf4j
@Component
@ConditionalOnClass(name = "org.springframework.ai.mcp.annotation.McpTool")
public class AenderungenMcpTools {

    private static final Set<String> VERWALTER_ROLLEN = Set.of("ROLE_ADMIN", "ROLE_ROOT");
    private static final int STANDARD_TAGE = 7;
    private static final int MAX_TAGE = 366;

    @PersistenceContext
    private EntityManager em;

    /** Zählung eines Entitätstyps; {@code geaendert} ohne die neuen und die gelöschten. */
    record Zeile(String typ, long neu, long geaendert, long geloescht) {
        long summe() {
            return neu + geaendert + geloescht;
        }
    }

    @McpTool(name = "was_hat_sich_geaendert",
            description = "Digest of what changed in the caller's tenant during the last N days (default 7, "
            + "max 366): per entity type (e.g. Rechnung, WikiSeite, Vertrag) the number of records created, "
            + "modified and (soft-)deleted, across all loaded modules. Counts only, no contents. Read only. "
            + "Requires the role ADMIN or ROOT.")
    @PreAuthorize("hasAuthority('SCOPE_READ')")
    public String wasHatSichGeaendert(
            @McpToolParam(required = false, description = "Number of days back, 1-366; omit for 7") Integer tage) {
        String fehler = rollePruefen();
        if (fehler != null) {
            return fehler;
        }
        int t = tage == null ? STANDARD_TAGE : tage;
        if (t < 1 || t > MAX_TAGE) {
            return "FEHLER: tage muss zwischen 1 und " + MAX_TAGE + " liegen, war: " + t;
        }
        String mandat = PlaintextSecurityHolder.getMandat();
        Instant seit = Instant.now().minus(t, ChronoUnit.DAYS);
        List<Zeile> zeilen = new ArrayList<>();
        List<String> unlesbar = new ArrayList<>();
        for (EntityType<?> et : em.getMetamodel().getEntities()) {
            if (!istWurzelVonSuperModel(et)) {
                continue;
            }
            try {
                Zeile z = zaehle(et, mandat, Date.from(seit));
                if (z.summe() > 0) {
                    zeilen.add(z);
                }
            } catch (RuntimeException e) {
                // Ein Typ ohne Tabelle (Modul ohne Migration) darf den Überblick nicht kippen.
                log.warn("was_hat_sich_geaendert: {} nicht lesbar: {}", et.getName(), e.getMessage());
                unlesbar.add(et.getName());
            }
        }
        log.info("MCP: was_hat_sich_geaendert tage={} mandat={} typen={}", t, mandat, zeilen.size());
        return text(mandat, t, zeilen, unlesbar);
    }

    /** Nur die oberste Entität einer Vererbung, sonst würden Unterklassen doppelt gezählt. */
    static boolean istWurzelVonSuperModel(EntityType<?> et) {
        return SuperModel.class.isAssignableFrom(et.getJavaType()) && !(et.getSupertype() instanceof EntityType);
    }

    /** Criteria statt zusammengesetztem JPQL: die Entität kommt als Typ aus dem Metamodell, nie als Text (Karte 2893). */
    private Zeile zaehle(EntityType<?> typ, String mandat, Date seit) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Object[]> q = cb.createQuery(Object[].class);
        Root<?> e = q.from(typ);
        Predicate istNeu = cb.greaterThanOrEqualTo(e.<Date>get("createdDate"), seit);
        Expression<Long> neuZaehler = cb.<Long>selectCase().when(istNeu, 1L).otherwise(0L);
        Expression<Long> geloeschtZaehler = cb.<Long>selectCase().when(istNeu, 0L)
                .when(cb.isTrue(e.<Boolean>get("deleted")), 1L).otherwise(0L);
        q.multiselect(cb.sum(neuZaehler), cb.sum(geloeschtZaehler), cb.count(e))
                .where(cb.equal(e.get("mandat"), mandat),
                        cb.or(cb.greaterThanOrEqualTo(e.<Date>get("lastModifiedDate"), seit), istNeu));
        Object[] r = em.createQuery(q).getSingleResult();
        long neu = zahl(r[0]);
        long geloescht = zahl(r[1]);
        return new Zeile(typ.getName(), neu, zahl(r[2]) - neu - geloescht, geloescht);
    }

    private static long zahl(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }

    static String text(String mandat, int tage, List<Zeile> zeilen, List<String> unlesbar) {
        StringBuilder sb = new StringBuilder("Änderungen im Mandanten ").append(mandat)
                .append(" in den letzten ").append(tage).append(" Tagen");
        if (zeilen.isEmpty()) {
            sb.append(": keine.");
        } else {
            sb.append(":\n");
            zeilen.stream()
                    .sorted(Comparator.comparingLong(Zeile::summe).reversed().thenComparing(Zeile::typ))
                    .forEach(z -> sb.append("- ").append(z.typ()).append(": ").append(z.neu()).append(" neu, ")
                            .append(z.geaendert()).append(" geändert, ").append(z.geloescht()).append(" gelöscht\n"));
        }
        if (!unlesbar.isEmpty()) {
            sb.append("\nNicht lesbar: ").append(String.join(", ", unlesbar));
        }
        return sb.toString().strip();
    }

    private static String rollePruefen() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return "FEHLER: nicht authentisiert.";
        }
        boolean verwalter = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(VERWALTER_ROLLEN::contains);
        return verwalter ? null : "FEHLER: was_hat_sich_geaendert erfordert die Rolle ADMIN oder ROOT.";
    }
}
