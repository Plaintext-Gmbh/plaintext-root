/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.MandantDaten;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Karte 2571: löscht Konto, Daten und Mandant eines Kunden.
 *
 * <ol>
 *   <li>jedes Modul mit {@link MandantDaten} (Dateien in der Ablage, etwa die Foliensätze);</li>
 *   <li>jede Tabelle mit einer Spalte {@code mandat}: die Zeilen dieses Mandanten. Ohne umschliessende Transaktion,
 *       damit eine Tabelle mit Fremdschlüssel einfach im nächsten Durchgang an die Reihe kommt;</li>
 *   <li>die Benutzer des Mandanten mit allem, was an ihrem Benutzernamen hängt (Anmeldung, Sitzungen, Einstellungen,
 *       Registrierungs-Token nach Adresse).
 *       Wer noch in einem anderen Mandanten ist, bleibt (Protokoll);</li>
 *   <li>der Eintrag in {@code mandate_menu_config}.</li>
 * </ol>
 * Rechnungen und Kontakte liegen im Betreibermandanten und bleiben (Aufbewahrungspflicht, Art. 958f OR).
 * Der Aufrufer prüft vorher, dass der Name ein Kundenmandant ist ({@link LoeschungDienst#istKunde}).
 */
@Slf4j
@OhneAltesModul
@Component
public class MandantLoescher {

    private final JdbcTemplate jdbc;
    private final ObjectProvider<MandantDaten> module;

    public MandantLoescher(JdbcTemplate jdbc, ObjectProvider<MandantDaten> module) {
        this.jdbc = jdbc;
        this.module = module;
    }

    /** @return Protokoll: Modul bzw. Tabelle → Zahl gelöschter Einträge */
    public Map<String, Integer> loesche(String kunde, List<String> benutzer) {
        Map<String, Integer> protokoll = new LinkedHashMap<>();
        for (MandantDaten m : module.orderedStream().toList()) {
            protokoll.put("modul " + m.modul(), m.loesche(kunde));
        }
        loescheMandatZeilen(kunde, protokoll);
        loescheBenutzer(benutzer, protokoll);
        protokoll.put("mandate_menu_config",
                jdbc.update("DELETE FROM mandate_menu_config WHERE LOWER(mandate_name) = LOWER(?)", kunde));
        log.info("Loeschung: Mandant {} geloescht: {}", kunde, protokoll);
        return protokoll;
    }

    /** Bis zu fünf Durchgänge: eine Tabelle mit Fremdschlüssel kommt einfach im nächsten an die Reihe. */
    private void loescheMandatZeilen(String kunde, Map<String, Integer> protokoll) {
        List<String> offen = new ArrayList<>(tabellenMit("mandat"));
        offen.remove("loeschung_mandant");
        for (int durchgang = 0; durchgang < 5 && !offen.isEmpty(); durchgang++) {
            List<String> spaeter = new ArrayList<>();
            for (String t : offen) {
                try {
                    loescheZeilen("DELETE FROM %I WHERE LOWER(mandat) = LOWER(?)", t, kunde, protokoll);
                } catch (DataAccessException fk) {
                    spaeter.add(t);
                }
            }
            offen = spaeter;
        }
        if (!offen.isEmpty()) {
            throw new IllegalStateException("Nicht geloescht (Fremdschluessel?): " + offen);
        }
    }

    private void loescheBenutzer(List<String> benutzer, Map<String, Integer> protokoll) {
        List<String> mitBenutzer = tabellenMit("username");
        boolean einstellungen = !tabellenMit("unique_id").isEmpty();
        boolean registrierung = tabellenMit("email").contains("registration_token");
        for (String b : benutzer) {
            for (String t : mitBenutzer) {
                loescheZeilen("DELETE FROM %I WHERE username = ?", t, b, protokoll);
            }
            // Karte 2578: die Registrierung hängt an der Adresse (Mandant default), nicht am Kundenmandanten.
            if (registrierung) {
                protokoll.merge("registration_token", jdbc.update("DELETE FROM registration_token WHERE LOWER(email) = LOWER(?)", b),
                        Integer::sum);
            }
            if (einstellungen) {
                protokoll.merge("simple_storable_entity", jdbc.update("DELETE FROM simple_storable_entity WHERE unique_id = ?", b),
                        Integer::sum);
            }
        }
    }

    /**
     * Ein Tabellenname lässt sich nicht als Parameter binden. Darum setzt ihn PostgreSQL selbst ein: {@code format} mit
     * {@code %I} liefert ihn als zitierten Bezeichner; der Wert bleibt ein gebundener Parameter (Karte 2893).
     *
     * @param vorlage feste Anweisung mit {@code %I} für die Tabelle und {@code ?} für den Wert
     */
    private void loescheZeilen(String vorlage, String tabelle, String wert, Map<String, Integer> protokoll) {
        String anweisung = jdbc.queryForObject("SELECT format(?::text, ?::text)", String.class, vorlage, tabelle);
        int n = jdbc.update(anweisung, wert);
        if (n > 0) {
            protokoll.merge(tabelle, n, Integer::sum);
        }
    }

    /** Benutzernamen, die (auch) in einem anderen Mandanten eingetragen sind; die bleiben bestehen. */
    public List<String> auchAnderswo(String kunde, List<String> benutzer) {
        if (tabellenMit("username").stream().noneMatch("user_mandate"::equals)) {
            return List.of();
        }
        return benutzer.stream().filter(b -> !jdbc.queryForList("SELECT 1 FROM user_mandate WHERE username = ? "
                + "AND LOWER(mandat) <> LOWER(?)", Integer.class, b, kunde).isEmpty()).toList();
    }

    /** Tabellennamen des aktuellen Schemas mit dieser Spalte; nur echte Namen aus dem Katalog, nie aus Eingaben. */
    List<String> tabellenMit(String spalte) {
        return jdbc.queryForList("SELECT c.table_name FROM information_schema.columns c JOIN information_schema.tables t "
                + "ON t.table_schema = c.table_schema AND t.table_name = c.table_name "
                + "WHERE c.table_schema = current_schema() AND LOWER(c.column_name) = ? AND t.table_type = 'BASE TABLE' "
                + "ORDER BY c.table_name", String.class, spalte).stream()
                .filter(n -> n.matches("[a-z0-9_]+")).toList();
    }
}
