/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext;

import ch.plaintext.modules.ModulApi;

/**
 * Karte 3451: an entry a module adds to the user menu of every page, with and without JSF, together with the script that
 * answers the click. A Spring bean is enough; without one every page stays as it is. Guide: {@code docs/ui/BENUTZERMENUE.md}.
 */
@ModulApi(art = ModulApi.Art.ERWEITERUNG, stabilitaet = ModulApi.Stabilitaet.STABIL)
public interface BenutzermenuBeitrag {

    /** Unique id, e.g. {@code "notiz"}; the script finds its button with {@code [data-pt-beitrag="notiz"]}. */
    String id();

    /** German text, translated through i18n. */
    String text();

    /** Icon class, e.g. {@code "pi pi-comment"}. */
    String icon();

    /**
     * Script of the module, starting with {@code /}, e.g. {@code "/jakarta.faces.resource/js/notiz.js.xhtml?ln=notiz"}.
     * Anyone can fetch the file without a login, so it must not contain anything confidential.
     */
    String skript();

    /**
     * Whether the signed-in person sees the entry; asked once per request, so keep it fast. Display only: the address
     * the script calls has to check the person itself.
     */
    boolean sichtbar();
}
