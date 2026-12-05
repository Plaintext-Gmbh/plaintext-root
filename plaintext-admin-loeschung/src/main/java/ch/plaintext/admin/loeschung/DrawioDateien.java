/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.MandantDaten;
import ch.plaintext.ablagen.DateiAblage;
import ch.plaintext.ablagen.DateiAblagenRegister;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Karte 2578: die Diagramm-Dateien eines Kunden in den Speicher-Ablagen. drawio legt sie unter
 * {@code <Ordner aus drawio_einstellung, sonst «drawio»>/<Mandat>} ab; die Zeilen fallen danach über die Spalte
 * {@code mandat} weg, die Dateien blieben ohne diesen Schritt liegen. drawio selbst kennt {@link MandantDaten} noch nicht
 * (Parent unter root 3.95.0), darum steht es hier. Ohne drawio (keine Tabelle) tut es nichts.
 */
@OhneAltesModul
@Component
public class DrawioDateien implements MandantDaten {

    static final String STANDARD_ORDNER = "drawio";

    private final JdbcTemplate jdbc;
    private final ObjectProvider<DateiAblagenRegister> register;

    public DrawioDateien(JdbcTemplate jdbc, ObjectProvider<DateiAblagenRegister> register) {
        this.jdbc = jdbc;
        this.register = register;
    }

    @Override
    public String modul() {
        return "drawio-dateien";
    }

    @Override
    public int loesche(String mandat) {
        DateiAblagenRegister r = register.getIfAvailable();
        if (r == null || !tabelle("drawio_einstellung")) {
            return 0;
        }
        // Kundenmandanten sind k + 10 Zeichen a-z0-9: der Ordnername ist der Mandant selbst (wie drawio mandatsOrdner).
        if (mandat == null || !mandat.matches("[a-z0-9_-]+")) {
            throw new IllegalArgumentException("Kein Kundenmandant: " + mandat);
        }
        Set<String> ordner = new LinkedHashSet<>();
        ordner.add(STANDARD_ORDNER);
        jdbc.queryForList("SELECT ordner FROM drawio_einstellung WHERE LOWER(mandat) = LOWER(?) AND ordner IS NOT NULL",
                String.class, mandat).stream().map(String::strip).filter(o -> !o.isEmpty()).forEach(ordner::add);
        int n = 0;
        for (String name : r.namen()) {
            DateiAblage a = r.ablage(name).orElse(null);
            for (String o : ordner) {
                String pfad = o + "/" + mandat;
                try {
                    if (a != null && a.existiert(pfad)) {
                        a.loescheOrdner(pfad, true);
                        n++;
                    }
                } catch (IOException e) {
                    throw new IllegalStateException("Ablage " + name + ": " + pfad + " nicht gelöscht: " + e.getMessage(), e);
                }
            }
        }
        return n;
    }

    private boolean tabelle(String name) {
        return !jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema() "
                + "AND LOWER(table_name) = ?", String.class, name).isEmpty();
    }
}
