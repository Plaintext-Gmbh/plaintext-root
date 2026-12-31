/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext;

import java.util.List;

/**
 * Karte 3442: an invented person the signed-in account may act as, see {@link PlaintextSecurity#getWechselziele()}.
 *
 * @param id    for {@link PlaintextSecurity#startImpersonation(Long)}
 * @param name  first and last name, without them the user name
 * @param roles lower case, without {@code ROLE_}, sorted
 */
public record Wechselziel(Long id, String name, List<String> roles) {
}
