/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package beispiel;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.TreeSet;

/** Karte 3448: JSF page {@code nosec/zeilen-probe.xhtml}, whose lists live in the session like those of the applications. */
@Component("zeilenProbe") // @Import would name it after the whole class
@Scope("session")
@RequiredArgsConstructor
public class ZeilenProbe {

    private final PlaintextSecurity security;
    private final MyUserRepository konten;
    @Getter
    private List<String> mandate = List.of();
    @Getter
    private List<MyUserEntity> users = List.of();
    @Getter
    @Setter
    private List<MyUserEntity> filteredUsers;
    @Getter
    private String selectedMandat;

    public void reload() {
        mandate = List.copyOf(new TreeSet<>(security.getAllMandate()));
        users = konten.findAll();
    }

    public List<String> getAllMandate() {
        return mandate;
    }

    public void selectMandatBySchluessel() {
        String schluessel = ZeilenSchluessel.text();
        if (schluessel != null && mandate.contains(schluessel)) {
            selectedMandat = schluessel;
        } else {
            ZeilenSchluessel.fehltMeldung();
        }
    }

    public void saveUserMandat(MyUserEntity user) {
        konten.save(user);
        FacesMessages.info("Gespeichert");
    }
}
