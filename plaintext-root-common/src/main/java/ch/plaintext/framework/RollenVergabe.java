/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.framework;

import ch.plaintext.arch.StabileApi;

/**
 * Karte 3456: lets a module give or take its own role on a page of its own, for example in its settings. The rules are those of
 * the user administration: same lock, same log, every other role of the account stays. Guide: {@code docs/ROLE_REGISTRY.md}.
 */
@StabileApi("Ein Modul vergibt auf seiner eigenen Seite die Rolle, die es selbst anmeldet")
public interface RollenVergabe {

    /** Nothing was changed; the message is meant for the person. */
    class Abgelehnt extends RuntimeException {
        public Abgelehnt(String meldung) {
            super(meldung);
        }
    }

    /**
     * Only for ROOT, and not while acting as somebody else. The role must be declared by {@code modul} and by no other module;
     * a privileged role ({@link PrivilegedRoleRules}) is always refused. A signed-in person has the change in the session after
     * the next sign-in.
     *
     * @param modul    the provider bean of the calling module, as injected by Spring
     * @param rolle    role name in any spelling
     * @param username login name of the account
     * @param geben    {@code true} gives the role, {@code false} takes it
     * @return {@code false} if the account was already as wanted
     * @throws Abgelehnt if refused
     */
    boolean setze(PlaintextRoleProvider modul, String rolle, String username, boolean geben);
}
