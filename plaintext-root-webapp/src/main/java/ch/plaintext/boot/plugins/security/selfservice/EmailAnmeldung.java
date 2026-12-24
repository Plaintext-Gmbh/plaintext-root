/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;

/** Karte 3156: one requested sign-in by e-mail. Written for every address, known or not; hashes only. */
@Entity
@Table(name = "EMAIL_ANMELDUNG")
@Data
public class EmailAnmeldung {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Hash of the secret in the session of the browser that asked; the code only works together with it. */
    @Column(name = "VORGANG_HASH", nullable = false, unique = true, length = 64)
    private String vorgangHash;

    @Column(name = "CODE_HASH", nullable = false, length = 64)
    private String codeHash;

    @Column(name = "LINK_HASH", nullable = false, unique = true, length = 64)
    private String linkHash;

    @Column(name = "EMAIL", nullable = false)
    private String email;

    @Column(name = "TITEL", columnDefinition = "text")
    private String titel;

    @Column(name = "ZEILEN", columnDefinition = "text")
    private String zeilen;

    @Column(name = "ZIEL", columnDefinition = "text")
    private String ziel;

    @Column(name = "VERSUCHE", nullable = false)
    private int versuche;

    @Column(name = "ISSUED_AT", nullable = false)
    private Instant issuedAt;

    @Column(name = "EXPIRES_AT", nullable = false)
    private Instant expiresAt;

    @Column(name = "CONSUMED_AT")
    private Instant consumedAt;
}
