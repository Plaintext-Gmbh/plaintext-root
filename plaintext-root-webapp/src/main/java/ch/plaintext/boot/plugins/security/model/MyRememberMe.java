/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

@Entity
@Data
@Table(name = "persistent_logins")
public class MyRememberMe implements Serializable {

    /** Karte 3379 (java:S1948): flache Entitaet (Strings und Datum), darf in einer session-scoped Bean mitgespeichert werden. */
    private static final long serialVersionUID = 1L;

    @Id
    private String series;

    private String username;

    private String token;

    private Date lastUsed;


}
