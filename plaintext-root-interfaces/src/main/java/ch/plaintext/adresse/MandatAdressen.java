/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.adresse;

/**
 * Card 3280: several tenants on one instance, each with an address of its own. Without the setting
 * {@code plaintext.adressen.endung} nothing changes: one tenant before the sign-in, one address for links.
 */
public interface MandatAdressen {

    /** Tenant of the pages open without a sign-in: the one of the requested address, otherwise {@code default-mandat}. */
    String oeffentlichesMandat();

    /**
     * Address for links that leave the application, without a slash at the end.
     *
     * @param mandat  tenant the link belongs to, may be {@code null}
     * @param vorgabe applies when the tenant has no active main address
     */
    String basis(String mandat, String vorgabe);
}
