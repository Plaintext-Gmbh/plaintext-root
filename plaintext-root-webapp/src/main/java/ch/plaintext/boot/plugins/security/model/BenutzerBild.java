/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Karte 3445: the picture of an account, a small JPEG drawn by the server. */
@Entity
@Table(name = "benutzer_bild")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class BenutzerBild {

    @Id
    @Column(name = "konto_id")
    private Long kontoId;

    @Column(name = "bild", nullable = false)
    private byte[] bild;

    /** Milliseconds of the upload; part of the address, so that a new picture is not hidden by the browser's cache. */
    @Column(name = "stand", nullable = false)
    private long stand;
}
