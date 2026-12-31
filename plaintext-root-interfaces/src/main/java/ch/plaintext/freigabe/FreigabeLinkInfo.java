/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.freigabe;

import ch.plaintext.modules.ModulApi;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A share link as a module's own page shows it (card 3397). It has no token and no address: both exist only right
 * after creation, in the return value of {@link FreigabeLinks#erzeugeAdresse}.
 *
 * @param id                running number for {@link FreigabeLinks#widerrufe}; not secret
 * @param teil              part of the object, {@code null} = the whole object
 * @param zweck             free text, {@code null} = none
 * @param erstellt          time of creation, {@code null} if unknown
 * @param gueltigBis        last valid day, {@code null} = unlimited
 * @param aufrufe           number of calls
 * @param zuletztAufgerufen last call, {@code null} = never
 */
@ModulApi(art = ModulApi.Art.DTO)
public record FreigabeLinkInfo(Long id, String teil, String zweck, Instant erstellt, LocalDate gueltigBis, int aufrufe,
                               Instant zuletztAufgerufen) {

    /** @return {@code true} if the last valid day lies before {@code heute} */
    public boolean abgelaufen(LocalDate heute) {
        return gueltigBis != null && heute.isAfter(gueltigBis);
    }
}
