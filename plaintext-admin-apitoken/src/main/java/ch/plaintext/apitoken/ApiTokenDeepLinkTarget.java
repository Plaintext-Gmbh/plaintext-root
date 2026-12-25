/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.deeplink.DeepLinkTarget;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Link from a calendar entry to the page of the API tokens, in the tenant of the token (card 3194). */
@Component
@RequiredArgsConstructor
public class ApiTokenDeepLinkTarget implements DeepLinkTarget {

    private final ApiTokenService service;
    private final PlaintextSecurity security;

    @Override
    public String getType() {
        return ApiTokenAblaufQuelle.TYP;
    }

    @Override
    public String getView() {
        return "api-token.html";
    }

    @Override
    public String getLabel() {
        return "API Token";
    }

    /** The own tokens in this tenant, without a difference for ADMIN and ROOT. */
    @Override
    public boolean isAccessible(String mandat, String id) {
        Long person = security.getId();
        return person != null && service.getAllTokens(person, mandat).stream().anyMatch(t -> String.valueOf(t.getId()).equals(id));
    }
}
