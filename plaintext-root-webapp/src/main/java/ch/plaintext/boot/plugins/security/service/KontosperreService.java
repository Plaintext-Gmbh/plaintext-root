/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.service;

import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Karte 3243: locks and unlocks an account. A locked account cannot sign in on any way and its API tokens are refused;
 * its data stays. Who may lock whom is checked by the caller.
 */
@Service
@RequiredArgsConstructor
public class KontosperreService {

    public enum Ergebnis { GEAENDERT, UNVERAENDERT, LETZTES_ROOT, UNBEKANNT }

    private record Konto(long id, String username, boolean root, boolean gesperrt) {
    }

    private final JdbcTemplate jdbc;
    private final MyUserRepository userRepository;
    private final AnmeldedatenWiderruf anmeldedatenWiderruf;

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
        userRepository.setzeGesperrt(userId, sperren);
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

    /** For every request of a signed-in person; JDBC, so no connection stays bound to the request (card 659). */
    public boolean istGesperrt(long userId) {
        return !jdbc.queryForList("SELECT id FROM my_user_entity WHERE id = ? AND gesperrt", Long.class, userId).isEmpty();
    }

    /** {@code roles} is a flat XStream list of {@code <string>} elements. */
    private static boolean istRoot(String roles) {
        return roles != null && roles.toUpperCase(Locale.ROOT).contains("<STRING>ROOT</STRING>");
    }
}
