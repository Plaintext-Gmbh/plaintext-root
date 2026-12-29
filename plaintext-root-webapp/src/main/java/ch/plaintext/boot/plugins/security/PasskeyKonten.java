/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Karte 3388 (Teil 2): the user entity of WebAuthn is the account itself. Spring would keep a table of its own
 * ({@code user_entities}); here the random passkey id (user handle) lives in {@code my_user_entity.passkey_kennung},
 * so the foreign key of {@code user_credentials} deletes the passkeys with the account, and a new account with the
 * same name never inherits them. The display name is what the authenticator shows, never the password.
 */
@Component
public class PasskeyKonten implements PublicKeyCredentialUserEntityRepository {

    private final MyUserRepository konten;

    public PasskeyKonten(MyUserRepository konten) {
        this.konten = konten;
    }

    @Override
    public PublicKeyCredentialUserEntity findById(Bytes id) {
        return entity(konten.findByPasskeyKennung(id.toBase64UrlString()));
    }

    @Override
    public PublicKeyCredentialUserEntity findByUsername(String username) {
        return entity(konten.findByUsername(username));
    }

    /** Called once per account, before the first passkey; later calls only refresh the display name (ignored). */
    @Override
    @Transactional
    public void save(PublicKeyCredentialUserEntity userEntity) {
        MyUserEntity konto = konten.findByUsername(userEntity.getName());
        if (konto != null && konto.getPasskeyKennung() == null) {
            konto.setPasskeyKennung(userEntity.getId().toBase64UrlString());
            konten.save(konto);
        }
    }

    /** Not used by the sign-in; the id goes with the account (foreign key), never on its own. */
    @Override
    public void delete(Bytes id) {
        // deliberately empty: see class comment
    }

    /** The passkey id of this account, {@code null} before the first passkey. */
    public Bytes kennung(String username) {
        MyUserEntity konto = konten.findByUsername(username);
        return konto == null || konto.getPasskeyKennung() == null ? null : Bytes.fromBase64(konto.getPasskeyKennung());
    }

    private static PublicKeyCredentialUserEntity entity(MyUserEntity konto) {
        if (konto == null || konto.getPasskeyKennung() == null) {
            return null;
        }
        String anzeige = konto.getAnzeigename();
        return ImmutablePublicKeyCredentialUserEntity.builder()
                .id(Bytes.fromBase64(konto.getPasskeyKennung()))
                .name(konto.getUsername())
                .displayName(anzeige.isEmpty() ? konto.getUsername() : anzeige)
                .build();
    }
}
