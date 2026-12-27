/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;

/** Card 3280: one address of a tenant. It counts only while {@link Status#AKTIV}. */
@Entity
@Table(name = "mandat_adresse")
@Data
public class MandatAdresse {

    /** Whatever was {@link #AKTIV} once stays with its tenant: old links must never lead to another one. {@link #ENTFERNT} keeps the name. */
    public enum Status { WARTET, AKTIV, STILLGELEGT, ENTFERNT }

    /** Tenant of a name that stays reserved after its tenant was deleted. */
    static final String OHNE_MANDAT = "";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Host name in lower case, unique over all tenants. */
    private String adresse;

    private String mandat;

    @Enumerated(EnumType.STRING)
    private Status status = Status.WARTET;

    /** What {@link AdressController} answers under this address; proves that it leads to this installation. */
    private String pruefwert;

    /** Used for links in mails. */
    private boolean haupt;

    private int fehlversuche;

    @Column(name = "geprueft_am")
    private Instant geprueftAm;

    @Column(name = "erstellt_am")
    private Instant erstelltAm = Instant.now();

    @Column(name = "erstellt_von")
    private String erstelltVon;

    public boolean isOhneMandat() {
        return OHNE_MANDAT.equals(mandat);
    }
}
