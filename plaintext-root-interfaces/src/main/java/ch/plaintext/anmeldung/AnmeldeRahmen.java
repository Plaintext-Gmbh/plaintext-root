/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.anmeldung;

import ch.plaintext.modules.ModulApi;

import java.util.List;
import java.util.Optional;

/**
 * Karte 3156: what the sign-in by e-mail code ({@code plaintext.login.art=email-code}) shows around the form. A module
 * that sends anonymous visitors to the sign-in (e.g. an appointment booking) implements it as a Spring bean; without one
 * the pages carry the application name only.
 *
 * <p>Called within a request, also for anonymous visitors. All texts are plain text, root escapes them.</p>
 */
@ModulApi(art = ModulApi.Art.ERWEITERUNG, stabilitaet = ModulApi.Stabilitaet.NEU)
public interface AnmeldeRahmen {

    /** Who the visitor signs in with: name on every page and in the mail, address and phone where a person can help. */
    Anbieter anbieter();

    /** What the visitor had chosen before the sign-in, or empty. */
    Optional<Vorhaben> vorhaben();

    /** @param adresse may be {@code null}; @param telefon may be {@code null} */
    record Anbieter(String name, String adresse, String telefon) {
    }

    /**
     * @param titel  what it is about, e.g. the chosen service
     * @param zeilen further lines, e.g. date and price
     * @param ziel   local path to continue with after the sign-in. It is stored with the mail and must restore the
     *               choice by itself: the link of the mail may open in another browser without this session.
     */
    record Vorhaben(String titel, List<String> zeilen, String ziel) {
    }
}
