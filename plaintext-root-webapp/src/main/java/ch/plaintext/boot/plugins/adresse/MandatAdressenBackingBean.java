/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import ch.plaintext.boot.plugins.adresse.MandatAdresse.Status;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;

/** Card 3280: page «Adressen» (mandat-adressen.xhtml). Every rule is in {@link AdressenService}, shared with the MCP tools. */
@Component
@Scope("request")
@RequiredArgsConstructor
public class MandatAdressenBackingBean {

    private final AdressenService service;
    private List<MandatAdresse> adressen;

    @Getter
    @Setter
    private String name;

    public List<MandatAdresse> getAdressen() {
        if (adressen == null) {
            adressen = service.isAn() ? service.adressen() : List.of();
        }
        return adressen;
    }

    public String getEndung() {
        return service.getEndung();
    }

    public void hinzufuegen() {
        ausfuehren(() -> {
            String adresse = service.hinzufuegen(name).getAdresse();
            name = null;
            melden(service.jetztPruefen(adresse));
        });
    }

    public void pruefen() {
        ausfuehren(() -> melden(service.jetztPruefen(ZeilenSchluessel.text())));
    }

    public void alsHauptadresse() {
        ausfuehren(() -> {
            service.alsHauptadresse(ZeilenSchluessel.text());
            FacesMessages.info("Die Links in Mails führen jetzt auf diese Adresse.");
        });
    }

    public void entfernen() {
        ausfuehren(() -> {
            service.entfernen(ZeilenSchluessel.text());
            FacesMessages.info("Die Adresse ist entfernt.");
        });
    }

    public void freigeben() {
        ausfuehren(() -> {
            service.freigeben(ZeilenSchluessel.text());
            FacesMessages.info("Die Adresse ist wieder frei für alle.");
        });
    }

    public boolean isDarfFreigeben() {
        return service.isDarfFreigeben();
    }

    private void ausfuehren(Runnable aktion) {
        try {
            aktion.run();
        } catch (IllegalArgumentException e) {
            FacesMessages.error(e.getMessage());
        }
        adressen = null;
    }

    private static void melden(Status status) {
        if (status == Status.AKTIV) {
            FacesMessages.info("Die Adresse ist aktiv.");
        } else {
            FacesMessages.warn("Die Adresse führt noch nicht hierher. Wir prüfen sie jede Stunde und schalten sie dann ein.");
        }
    }
}
