/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.impersonation;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Karte 3442: who may act as which invented people. Empty by default, then nobody gains anything ({@code docs/security/PERSON_SWITCH.md}). */
@Component
@ConfigurationProperties(prefix = "plaintext.personenwechsel")
@Data
public class PersonenwechselProperties {

    /** Tenant that holds nothing but invented people and data. */
    private String mandat = "";

    /** Account id to the roles an invented person may have at most, for example {@code 12: [terminbuchung]}. */
    private Map<Long, List<String>> konten = new HashMap<>();

    /** Nothing is invented without the setting. */
    public boolean istErfunden(String einMandat) {
        return einMandat != null && !mandat.isBlank() && mandat.strip().equalsIgnoreCase(einMandat.strip());
    }
}
