/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.impersonation;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.security.Systemlauf;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Karte 3442: the tenant of the invented people holds only locked accounts with an address no mail reaches, and only ROOT creates or
 * unlocks them. The other way round, whoever acts as one of them changes no account outside. Hangs on the entities, so it holds for
 * every way an account comes into being. Providers, because JPA needs this class before the rest of the application exists.
 */
@Component
@RequiredArgsConstructor
public class ErfundeneKonten {

    static final String NUR_ROOT = "In diesem Mandat legt nur ROOT Konten an, mit einem Benutzernamen auf .invalid.";

    private final ObjectProvider<PersonenwechselProperties> liste;
    private final ObjectProvider<PlaintextSecurity> security;
    private final ObjectProvider<JdbcTemplate> jdbc;

    @PrePersist
    void vorDemAnlegen(Object entitaet) {
        if (entitaet instanceof MyUserEntity konto && (imErfundenenMandat(konto) || alsErfundenePerson())) {
            pruefe(konto);
        } else if (entitaet instanceof UserMandate zusatz && (istErfunden(zusatz.getMandat()) || alsErfundenePerson()) && !istEchtesRoot()) {
            throw new AccessDeniedException(NUR_ROOT);
        }
    }

    @PostPersist
    void nachDemAnlegen(Object entitaet) {
        if (entitaet instanceof MyUserEntity konto && imErfundenenMandat(konto)) {
            sperre(konto.getId());
        }
    }

    /** Also when an existing account moves into the tenant, or one is created by claiming its name first ({@code neuesKonto}). */
    @PreUpdate
    void vorDemAendern(Object entitaet) {
        if (!(entitaet instanceof MyUserEntity konto)) {
            return;
        }
        if (!imErfundenenMandat(konto)) {
            if (alsErfundenePerson()) { // an account outside, or one on its way out
                throw new AccessDeniedException(NUR_ROOT);
            }
        } else if (!istGesperrt(konto.getId())) {
            pruefe(konto);
            sperre(konto.getId());
        }
    }

    public boolean darfEntsperren(MyUserEntity konto) {
        return istEchtesRoot() || !imErfundenenMandat(konto) && !alsErfundenePerson();
    }

    private void pruefe(MyUserEntity konto) {
        if (!istEchtesRoot() || konto.getUsername() == null || !konto.getUsername().toLowerCase(Locale.ROOT).endsWith(".invalid")) {
            throw new AccessDeniedException(NUR_ROOT);
        }
    }

    /** Not from a switch: whoever acts as somebody else creates nothing that outlasts it. */
    private boolean istEchtesRoot() {
        PlaintextSecurity s = security.getIfAvailable();
        return s != null && s.ifGranted("ROLE_ROOT") && !s.isImpersonating();
    }

    private boolean alsErfundenePerson() {
        PlaintextSecurity s = security.getIfAvailable();
        return s != null && s.isImpersonating() && istErfunden(s.getMandat());
    }

    /** All tenants among the roles, not only the first. */
    private boolean imErfundenenMandat(MyUserEntity konto) {
        return konto.getRoles() != null && konto.getRoles().stream()
                .anyMatch(r -> r != null && r.toUpperCase(Locale.ROOT).startsWith(Systemlauf.MANDAT_PREFIX) && istErfunden(r.substring(Systemlauf.MANDAT_PREFIX.length())));
    }

    private boolean istErfunden(String mandat) {
        PersonenwechselProperties p = liste.getIfAvailable();
        return p != null && p.istErfunden(mandat);
    }

    private boolean istGesperrt(Long id) {
        return !jdbc.getObject().queryForList("SELECT 1 FROM my_user_entity WHERE id = ? AND gesperrt", id).isEmpty();
    }

    private void sperre(Long id) {
        jdbc.getObject().update("UPDATE my_user_entity SET gesperrt = TRUE WHERE id = ?", id);
    }
}
