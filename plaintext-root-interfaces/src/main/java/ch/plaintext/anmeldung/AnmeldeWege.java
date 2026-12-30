/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.anmeldung;

import ch.plaintext.modules.ModulApi;

import java.io.Serializable;
import java.util.List;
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

    /** What a way lacks, although its switch may be on (Karte 3425): the settings page says so beside the switch. */
    enum Fehlt {
        /** {@code plaintext.login.form=false} on this instance. */
        FORMULAR,
        /** The module that sends the mail is not loaded. */
        MAILMODUL,
        /** No system mail account is chosen. */
        MAILKONTO,
        /** No active OpenID provider. */
        ANBIETER,
        /** No address for the passkeys. */
        ADRESSE
    }

    /**
     * An address for the passkeys as it would be stored.
     *
     * @param origin     {@code https://host[:port]}
     * @param andereSeite the page is open under another host right now, there the passkeys would not work
     * @param betroffen  existing passkeys that stop working with it
     */
    record PasskeyPruefung(String origin, boolean andereSeite, long betroffen) {
    }

    /** Session attribute with the name of the {@link Weg} this session signed in with; absent for remember-me. */
    String SESSION_WEG = "plaintext.anmeldung.weg";

    /** The ways that are on and have what they need (mail account, active provider), as stored now. */
    Set<Weg> nutzbar();

    /**
     * The address (rpId) passkeys of this instance are bound to, from {@code plaintext.login.passkey.adresse}, else
     * {@code plaintext.app.ownhost}, else what ROOT entered beside the switch; {@code null} without any of them, then the
     * passkey way stays off.
     */
    String passkeyAdresse();

    /** The address comes from the configuration of the instance: it wins and the page only shows it. */
    boolean passkeyAdresseFest();

    /** What the field for the address starts with: the entered one, else {@code plaintext.baseurl} when public, else empty. */
    String passkeyVorschlag();

    /**
     * Checks an address ROOT entered: https, a public host name, no path.
     *
     * @throws IllegalStateException with the sentence to show
     */
    PasskeyPruefung pruefePasskeyAdresse(String eingabe);

    /** The switch as ROOT stored it, also when the way does not work. */
    boolean gespeichert(Weg weg);

    /** What {@code weg} lacks right now, {@code null} = nothing. */
    Fehlt fehlt(Weg weg);

    /** The switch is on and nothing is missing; only then the settings page shows «Ein». */
    boolean wirkt(Weg weg);

    /** An account as the settings page names it. */
    record Konto(long id, String name, String mandat) implements Serializable {
    }

    /**
     * Karte 3425: the open accounts of all tenants that may not use {@code weg} although it is on, because of the tick
     * «Nur über OpenID anmelden» in the user administration. Only for ROOT, the caller checks that.
     */
    List<Konto> ausgenommen(Weg weg);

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
