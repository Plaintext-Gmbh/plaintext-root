/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.service;

import ch.plaintext.boot.plugins.security.impersonation.ErfundeneKonten;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Karte 3243: locks and unlocks an account. A locked account cannot sign in on any way and its API tokens are refused;
 * its data stays. Who may lock whom is checked by the caller.
 */
@Service
@Slf4j
public class KontosperreService {

    public enum Ergebnis { GEAENDERT, UNVERAENDERT, LETZTES_ROOT, UNBEKANNT, NUR_ROOT }

    private record Konto(long id, String username, boolean root, boolean gesperrt) {
    }

    /** One running query; everybody who asks for the same account meanwhile waits for its answer. */
    private record Abfrage(CompletableFuture<Boolean> antwort, long beginn) {
        long alter() {
            return System.nanoTime() - beginn;
        }
    }

    private static final long WARTEN = TimeUnit.SECONDS.toNanos(1);
    private static final long EINE_MINUTE = TimeUnit.MINUTES.toNanos(1);

    private final JdbcTemplate jdbc;
    /** For the query on every request: gives its connection back when the table is blocked. */
    private final JdbcTemplate jdbcMitZeitgrenze;
    private final MyUserRepository userRepository;
    private final AnmeldedatenWiderruf anmeldedatenWiderruf;
    /** Accounts last seen as locked on this instance; only asked when the database does not answer. */
    private final Set<Long> gesperrtGesehen = ConcurrentHashMap.newKeySet();
    /** Changes to one account's entry and to {@link #gesperrtGesehen} happen together, inside {@code compute}. */
    private final Map<Long, Abfrage> laufend = new ConcurrentHashMap<>();
    /** Karte 3442 */
    @Setter(onMethod_ = @Autowired(required = false))
    private ErfundeneKonten erfundeneKonten;
    private final AtomicLong letzteWarnung = new AtomicLong(System.nanoTime() - EINE_MINUTE);

    public KontosperreService(JdbcTemplate jdbc, MyUserRepository userRepository, AnmeldedatenWiderruf anmeldedatenWiderruf) {
        this.jdbc = jdbc;
        this.userRepository = userRepository;
        this.anmeldedatenWiderruf = anmeldedatenWiderruf;
        this.jdbcMitZeitgrenze = new JdbcTemplate(jdbc.getDataSource());
        this.jdbcMitZeitgrenze.setQueryTimeout(1);
    }

    /** Locks the rows first: two simultaneous clicks must not lock the last two ROOT accounts. */
    @Transactional
    public Ergebnis setze(long userId, boolean sperren) {
        List<Konto> konten = kontenMitZeilensperre();
        Konto konto = konten.stream().filter(k -> k.id() == userId).findFirst().orElse(null);
        if (konto == null) {
            return Ergebnis.UNBEKANNT;
        }
        if (konto.gesperrt() == sperren) {
            return Ergebnis.UNVERAENDERT;
        }
        if (sperren && istLetztesOffenesRoot(konten, userId)) {
            return Ergebnis.LETZTES_ROOT;
        }
        if (!sperren && erfundeneKonten != null && !userRepository.findById(userId).map(erfundeneKonten::darfEntsperren).orElse(false)) {
            return Ergebnis.NUR_ROOT;
        }
        userRepository.setzeGesperrt(userId, sperren);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                laufend.compute(userId, (id, veraltet) -> { // a query from before must not bring back the old state
                    merke(id, sperren);
                    return null;
                });
            }
        });
        if (sperren) {
            anmeldedatenWiderruf.widerrufe(konto.username());
        }
        return Ergebnis.GEAENDERT;
    }

    /**
     * Runs an action that takes the ROOT role away from an account or deletes it, in the same transaction as the check.
     *
     * @return {@code false} if this is the last open ROOT account; the action did not run
     */
    @Transactional
    public boolean wennNichtLetztesRoot(long userId, Runnable aktion) {
        if (istLetztesOffenesRoot(kontenMitZeilensperre(), userId)) {
            return false;
        }
        aktion.run();
        return true;
    }

    private List<Konto> kontenMitZeilensperre() {
        return jdbc.query("SELECT id, username, roles, gesperrt FROM my_user_entity ORDER BY id FOR UPDATE",
                (rs, i) -> new Konto(rs.getLong("id"), rs.getString("username"), istRoot(rs.getString("roles")),
                        rs.getBoolean("gesperrt")));
    }

    private static boolean istLetztesOffenesRoot(List<Konto> konten, long userId) {
        List<Konto> offen = konten.stream().filter(k -> k.root() && !k.gesperrt()).toList();
        return offen.size() == 1 && offen.get(0).id() == userId;
    }

    /**
     * For every request of a signed-in person; JDBC, so no connection stays bound to the request (card 659). Waits a second at
     * most, also for a free connection. Without an answer, whoever this instance has seen as locked stays out and everybody
     * else gets through.
     */
    public boolean istGesperrt(long userId) {
        Abfrage abfrage = laufend.compute(userId, (id, laeuft) -> {
            if (laeuft != null && laeuft.alter() < EINE_MINUTE) { // older: the connection is dead, ask again
                return laeuft;
            }
            Abfrage neu = new Abfrage(new CompletableFuture<>(), System.nanoTime());
            Thread.startVirtualThread(() -> frage(id, neu));
            return neu;
        });
        try {
            return abfrage.antwort().get(Math.max(0, WARTEN - abfrage.alter()), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            warne(e);
        }
        return gesperrtGesehen.contains(userId);
    }

    private void frage(long userId, Abfrage abfrage) {
        Boolean[] gesperrt = {null};
        try {
            gesperrt[0] = jdbcMitZeitgrenze.query("SELECT 1 FROM my_user_entity WHERE id = ? AND gesperrt",
                    (ResultSetExtractor<Boolean>) ResultSet::next, userId);
        } catch (RuntimeException e) {
            warne(e);
        } finally {
            laufend.computeIfPresent(userId, (id, aktuell) -> {
                if (aktuell != abfrage) {
                    return aktuell;
                }
                if (gesperrt[0] != null) {
                    merke(id, gesperrt[0]);
                }
                return null;
            });
            abfrage.antwort().complete(gesperrtGesehen.contains(userId));
        }
    }

    private void warne(Exception e) {
        long jetzt = System.nanoTime();
        long zuletzt = letzteWarnung.get();
        if (jetzt - zuletzt >= EINE_MINUTE && letzteWarnung.compareAndSet(zuletzt, jetzt)) {
            log.warn("Kontosperre nicht abfragbar, es gilt der letzte bekannte Stand (Meldung hoechstens einmal je Minute)", e);
        }
    }

    private void merke(long userId, boolean gesperrt) {
        if (gesperrt) {
            gesperrtGesehen.add(userId);
        } else {
            gesperrtGesehen.remove(userId);
        }
    }

    /** {@code roles} is a flat XStream list of {@code <string>} elements. */
    private static boolean istRoot(String roles) {
        return roles != null && roles.toUpperCase(Locale.ROOT).contains("<STRING>ROOT</STRING>");
    }
}
