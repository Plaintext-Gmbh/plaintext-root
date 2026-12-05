/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Karte 2571: Zustand je Kundenmandant (Tabelle {@code loeschung_mandant}). */
@OhneAltesModul
@Component
public class LoeschungSpeicher {

    public record Zeile(String kunde, Instant erfasst, Instant letzteAnmeldung, Instant gekuendigt, Instant verlaengert,
                        Instant angefragt, boolean ausgenommen, Instant geloescht, String protokoll) { }

    private static final String SPALTEN = "kunde, erfasst, letzte_anmeldung, gekuendigt, verlaengert, angefragt, ausgenommen, "
            + "geloescht, protokoll";

    private final JdbcTemplate jdbc;

    public LoeschungSpeicher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Legt die Zeile an, wenn es sie noch nicht gibt (Erfassung = heute). Karte 2612: Seit der Mandant wie die E-Mail
     * heisst (root 3.102), bekommt eine neue Registrierung nach einer Löschung denselben Namen. Lebt ein gelöschter
     * Mandant also wieder (Anmeldung oder Mandantenliste), beginnt seine Zeile neu; sonst übersähe ihn der Lauf für immer.
     */
    public void sichere(String kunde, Instant jetzt) {
        jdbc.update("INSERT INTO loeschung_mandant (kunde, erfasst) SELECT ?, ? WHERE NOT EXISTS "
                + "(SELECT 1 FROM loeschung_mandant WHERE kunde = ?)", kunde, ts(jetzt), kunde);
        if (jdbc.update("UPDATE loeschung_mandant SET erfasst = ?, geloescht = NULL, letzte_anmeldung = NULL, gekuendigt = NULL, "
                + "verlaengert = NULL, angefragt = NULL, token_hash = NULL WHERE kunde = ? AND geloescht IS NOT NULL",
                ts(jetzt), kunde) > 0) {
            protokoll(kunde, NEU.format(jetzt) + " neu angelegt (gleicher Name nach der Löschung)");
        }
    }

    private static final java.time.format.DateTimeFormatter NEU =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(java.time.ZoneId.of("Europe/Zurich"));

    public void anmeldung(String kunde, Instant jetzt) {
        sichere(kunde, jetzt);
        jdbc.update("UPDATE loeschung_mandant SET letzte_anmeldung = ? WHERE kunde = ?", ts(jetzt), kunde);
    }

    public List<Zeile> alle() {
        return jdbc.query("SELECT " + SPALTEN + " FROM loeschung_mandant ORDER BY erfasst", LoeschungSpeicher::zeile);
    }

    public Optional<Zeile> zeile(String kunde) {
        return jdbc.query("SELECT " + SPALTEN + " FROM loeschung_mandant WHERE kunde = ?", LoeschungSpeicher::zeile, kunde)
                .stream().findFirst();
    }

    public void angefragt(String kunde, Instant am, String tokenHash) {
        jdbc.update("UPDATE loeschung_mandant SET angefragt = ?, token_hash = ? WHERE kunde = ?", ts(am), tokenHash, kunde);
    }

    /** Anfrage zurücknehmen (bezahlt oder wieder aktiv). */
    public void anfrageZurueck(String kunde) {
        jdbc.update("UPDATE loeschung_mandant SET angefragt = NULL, token_hash = NULL WHERE kunde = ?", kunde);
    }

    /** Der Knopf in der Mail: verlängert genau einmal; leer = unbekannter oder schon benutzter Link. */
    public Optional<String> verlaengere(String tokenHash, Instant jetzt) {
        Optional<String> kunde = jdbc.queryForList("SELECT kunde FROM loeschung_mandant WHERE token_hash = ? "
                + "AND geloescht IS NULL", String.class, tokenHash).stream().findFirst();
        kunde.ifPresent(k -> jdbc.update("UPDATE loeschung_mandant SET verlaengert = ?, angefragt = NULL, token_hash = NULL, "
                + "gekuendigt = NULL WHERE kunde = ? AND token_hash = ?", ts(jetzt), k, tokenHash));
        return kunde;
    }

    public void kuendigung(String kunde, Instant am) {
        jdbc.update("UPDATE loeschung_mandant SET gekuendigt = ? WHERE kunde = ?", am == null ? null : ts(am), kunde);
    }

    public void ausnehmen(String kunde, boolean ja) {
        jdbc.update("UPDATE loeschung_mandant SET ausgenommen = ? WHERE kunde = ?", ja, kunde);
    }

    public void geloescht(String kunde, Instant am) {
        jdbc.update("UPDATE loeschung_mandant SET geloescht = ?, angefragt = NULL, token_hash = NULL WHERE kunde = ?",
                ts(am), kunde);
    }

    /** Ein Satz ins Protokoll der Zeile (für die Root-Seite); keine Personendaten. */
    public void protokoll(String kunde, String satz) {
        jdbc.update("UPDATE loeschung_mandant SET protokoll = SUBSTRING(protokoll || ? FROM 1 FOR 4000) WHERE kunde = ?",
                satz + "\n", kunde);
    }

    private static Zeile zeile(ResultSet rs, int i) throws SQLException {
        return new Zeile(rs.getString(1), in(rs.getTimestamp(2)), in(rs.getTimestamp(3)), in(rs.getTimestamp(4)),
                in(rs.getTimestamp(5)), in(rs.getTimestamp(6)), rs.getBoolean(7), in(rs.getTimestamp(8)), rs.getString(9));
    }

    private static Instant in(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }
}
