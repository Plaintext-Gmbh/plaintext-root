/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Card 3280: the counterpart of {@link AdressPruefung}. The value is no secret, it only tells the installations apart. */
@RestController
@RequiredArgsConstructor
class AdressController {

    private final AdressenService adressen;

    @GetMapping(path = AdressPruefung.PFAD, produces = MediaType.TEXT_PLAIN_VALUE)
    ResponseEntity<String> pruefwert(HttpServletRequest request) {
        String wert = adressen.pruefwert(request.getServerName());
        return wert == null ? ResponseEntity.notFound().build() : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(wert);
    }
}
