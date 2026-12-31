/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.boot.plugins.security.persistence.BenutzerBildRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

/** Karte 3445: address of the own picture for both headers and the profile, without the context path. One query per page. */
@Component("profilBild")
@RequestScope
@RequiredArgsConstructor
public class ProfilBild {

    private final BenutzerBildRepository bilder;
    private boolean gelesen;
    private String adresse;

    /** @return {@code null} without a picture */
    public String getAdresse() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!gelesen && auth != null) {
            adresse = bilder.stand(auth.getName()).map(s -> ProfilBildController.ADRESSE + "?v=" + s).orElse(null);
            gelesen = true;
        }
        return adresse;
    }
}
