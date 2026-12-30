/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import lombok.RequiredArgsConstructor;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialCreationOptionsRequest;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;

import java.net.URI;
import java.util.Set;

/**
 * Karte 3425: Spring's operations are built for one address. ROOT may enter it at runtime, so they are built for the
 * address that counts now and kept until it changes. User verification is {@code required} when a passkey is created and
 * when it is used, and the library refuses an assertion without the UV flag: that is the condition under which no second
 * factor is asked afterwards (Daniel, 28.12.2026).
 */
@RequiredArgsConstructor
class PasskeyOperationen implements WebAuthnRelyingPartyOperations {

    private record Stand(String origin, WebAuthnRelyingPartyOperations ops) {
    }

    private final PasskeyKonten konten;
    private final UserCredentialRepository passkeys;
    private final PasskeyAdresse adresse;
    private volatile Stand stand;

    private WebAuthnRelyingPartyOperations ops() {
        String origin = adresse.origin();
        if (origin == null) { // AnmeldeWegeFilter has refused the request before
            throw new IllegalStateException("Keine Adresse für Passkeys");
        }
        Stand s = stand;
        if (s == null || !s.origin().equals(origin)) {
            s = new Stand(origin, fuer(origin));
            stand = s;
        }
        return s.ops();
    }

    private WebAuthnRelyingPartyOperations fuer(String origin) {
        String rpId = URI.create(origin).getHost();
        Webauthn4JRelyingPartyOperations ops = new Webauthn4JRelyingPartyOperations(konten, passkeys,
                PublicKeyCredentialRpEntity.builder().id(rpId).name(rpId).build(), Set.of(origin));
        ops.setCustomizeCreationOptions(o -> o.authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                .residentKey(ResidentKeyRequirement.REQUIRED)
                .userVerification(UserVerificationRequirement.REQUIRED).build()));
        ops.setCustomizeRequestOptions(o -> o.userVerification(UserVerificationRequirement.REQUIRED));
        return ops;
    }

    @Override
    public PublicKeyCredentialCreationOptions createPublicKeyCredentialCreationOptions(PublicKeyCredentialCreationOptionsRequest request) {
        return ops().createPublicKeyCredentialCreationOptions(request);
    }

    @Override
    public CredentialRecord registerCredential(RelyingPartyRegistrationRequest request) {
        return ops().registerCredential(request);
    }

    @Override
    public PublicKeyCredentialRequestOptions createCredentialRequestOptions(PublicKeyCredentialRequestOptionsRequest request) {
        return ops().createCredentialRequestOptions(request);
    }

    @Override
    public PublicKeyCredentialUserEntity authenticate(RelyingPartyAuthenticationRequest request) {
        return ops().authenticate(request);
    }
}
