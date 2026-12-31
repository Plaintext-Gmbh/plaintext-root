/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.service.EntityRegistryService;
import ch.plaintext.jpa.service.JpaEntityService;
import jakarta.persistence.EntityManager;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

/** Data management of the own tenant: only entity types with a tenant, only records of the own one. */
@Controller
@RequestMapping("/adminentities.html")
@MenuAnnotation(
    title = "Datenverwaltung",
    link = "adminentities.html",
    parent = "Admin",
    order = 100,
    icon = "pi pi-database",
    roles = {"ADMIN", "ROOT"},
    moduleId = "admin", // the key it already has through the menu «Admin»; another one could lock the page
    menuId = "admin_datenverwaltung" // the id derived so far, ROLE_MENU roles and placements refer to it
)
public class AdminEntitiesSeite extends DatenverwaltungSeite {

    public AdminEntitiesSeite(EntityRegistryService registryService, JpaEntityService entityService, PlaintextSecurity plaintextSecurity,
                              Tabellen tabellen, EntityManager entityManager) {
        super("adminentities", registryService, entityService, plaintextSecurity, tabellen, entityManager);
    }

    /** Before every display and every action, besides the page access guard. */
    @ModelAttribute
    void nurAdmin() {
        if (!plaintextSecurity.ifGranted("ROLE_ADMIN") && !istRoot()) {
            throw new AccessDeniedException("ADMIN or ROOT only");
        }
    }

    @Override
    protected List<EntityDescriptor> arten() {
        return registryService.getMandatAwareEntities();
    }

    @Override
    protected List<?> eintraege(EntityDescriptor art) {
        return entityService.findByMandat(art.getEntityName(), plaintextSecurity.getMandat());
    }

    @Override
    protected List<String> mandate() {
        return istRoot() ? List.copyOf(plaintextSecurity.getAllowedMandate()) : List.of(plaintextSecurity.getMandat());
    }

    @Override
    protected boolean ohneMandatErlaubt() {
        return istRoot();
    }

    @Override
    protected boolean importErlaubt(EntityDescriptor art) {
        return false;
    }

    /**
     * SECURITY (Karte 307, MEDIUM): a non-ROOT admin may save records ONLY within their OWN tenant, regardless of what the form
     * delivered. Only ROOT may set the tenant freely.
     */
    @Override
    protected void vorSpeichern(EntityDescriptor art, Object eintrag) {
        if (art.isHasMandatField() && !istRoot()) {
            entityService.setFieldValue(eintrag, "mandat", plaintextSecurity.getMandat());
        }
    }

    private boolean istRoot() {
        return plaintextSecurity.ifGranted("ROLE_root");
    }
}
