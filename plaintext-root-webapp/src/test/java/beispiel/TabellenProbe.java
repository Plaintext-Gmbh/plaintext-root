/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package beispiel;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.table.TableSettings;
import ch.plaintext.boot.table.TableStateStore;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;

/** Karte 3446: JSF page {@code nosec/tabellen-probe.xhtml} for the tests of {@code pt:tableSettings}. */
@Component("tabellenProbe") // @Import would name it after the whole class
@Scope("session")
public class TabellenProbe {

    private final TableSettings anzeige = new TableSettings("useradmin", true, 200);
    private final List<MyUserEntity> users;

    public TabellenProbe(TableStateStore ablage, MyUserRepository konten) {
        anzeige.init(ablage, List.of(new TableColumn("id", "ID", 50), new TableColumn("username", "Benutzername", 200),
                new TableColumn("mandat", "Mandat", 100), new TableColumn("bearbeiten", "Bearbeiten", 80, true, true),
                new TableColumn("vorname", "Vorname", 100), new TableColumn("nachname", "Nachname", 100),
                new TableColumn("startpage", "Startseite", 100)));
        users = konten.findAll();
    }

    public TableSettings getAnzeige() {
        return anzeige;
    }

    public List<MyUserEntity> getUsers() {
        return users;
    }
}
