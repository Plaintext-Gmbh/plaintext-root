/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.entity;

import ch.plaintext.boot.plugins.security.helpers.TotpSecretCrypto;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;

/**
 * Karte 3393: the client secret at rest, encrypted like the TOTP secret. Reading always understands both forms; writing encrypts only
 * with {@code plaintext.oidc.secret-verschluesseln=true}, because a release before this one cannot read the encrypted form.
 */
@Slf4j
@Converter
public class OidcSecretConverter implements AttributeConverter<String, String> {

    private final boolean verschluesseln;
    private volatile boolean gemeldet;

    public OidcSecretConverter(@Value("${plaintext.oidc.secret-verschluesseln:false}") boolean verschluesseln) {
        this.verschluesseln = verschluesseln;
    }

    @Override
    public String convertToDatabaseColumn(String secret) {
        // still encrypted = could not be read: keep it as it is until the key is back
        if (!verschluesseln || secret == null || secret.isEmpty() || TotpSecretCrypto.istVerschluesselt(secret)) {
            return secret;
        }
        return TotpSecretCrypto.encrypt(secret);
    }

    /** Hands on the stored value if the key is missing or wrong: an exception here would take the whole login page down. */
    @Override
    public String convertToEntityAttribute(String gespeichert) {
        try {
            return TotpSecretCrypto.decrypt(gespeichert);
        } catch (IllegalStateException e) {
            if (!gemeldet) {
                gemeldet = true;
                log.error("Client-Secret eines OIDC-Anbieters nicht lesbar, seine Anmeldung fehlt: {}", e.getMessage());
            }
            return gespeichert;
        }
    }
}
