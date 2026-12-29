/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.anmeldung;

import ch.plaintext.modules.ModulApi;

import java.util.Set;

/**
 * Karte 3388: the ways into an instance, each switched on or off under <i>Root → Einstellungen</i>. What is off is
 * missing on the login page and refused by the server. The settings pages ask here before they save, so that no change
 * leaves ROOT without a way in.
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.NEU)
public interface AnmeldeWege {

    /** {@code PASSKEY} (part 2) never counts in {@link #nutzbar()}: one has to sign in another way to create one. */
    enum Weg { PASSWORT, EMAIL, OIDC, PASSKEY }

    /** Session attribute with the name of the {@link Weg} this session signed in with; absent for remember-me. */
    String SESSION_WEG = "plaintext.anmeldung.weg";

    /** The ways that are on and have what they need (mail account, active provider), as stored now. */
    Set<Weg> nutzbar();

    /**
     * The address (rpId) passkeys of this instance are bound to, from {@code plaintext.login.passkey.adresse}, else
     * {@code plaintext.app.ownhost}; {@code null} when neither is set, then the passkey way stays off.
     */
    String passkeyAdresse();

    /** {@code plaintext.login.notzugang=true}: ROOT accounts may use the password although the way is off. */
    boolean notzugang();

    /**
     * Refuses the values the settings page is about to save: no usable way would remain, or a way is switched off that
     * the caller is signed in with right now, which is the only proof that the others work for ROOT.
     *
     * @throws IllegalStateException with the sentence to show
     */
    void pruefeSchalter(boolean passwort, boolean email, boolean oidc, Long mailkonto);

    /**
     * Refuses a change of the providers that would leave {@code aktiveAnbieterDanach == 0} while OpenID Connect is the
     * only usable way or the way of the caller.
     *
     * @throws IllegalStateException with the sentence to show
     */
    void pruefeAnbieter(int aktiveAnbieterDanach);
}
