/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.boot.plugins.security.persistence.BenutzerBildRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Karte 3445: always the picture of the signed-in account. The address takes no name or id, so nobody can ask for somebody
 * else's picture or find out whether an account exists. The type is fixed, {@code nosniff} comes from the security chain.
 */
@RestController
@RequiredArgsConstructor
public class ProfilBildController {

    static final String ADRESSE = "/api/profil/bild";

    private final BenutzerBildRepository bilder;

    @GetMapping(ADRESSE)
    public ResponseEntity<byte[]> bild(Authentication anmeldung) {
        return bilder.bild(anmeldung.getName())
                .map(b -> ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                        .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()).body(b))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
