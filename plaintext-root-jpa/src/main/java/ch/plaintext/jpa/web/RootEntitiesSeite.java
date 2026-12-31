/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuAnnotation;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.service.EntityRegistryService;
import ch.plaintext.jpa.service.JpaEntityService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/** Data management across all tenants, with JSON export and import. */
@Slf4j
@Controller
@RequestMapping("/rootentities.html")
@MenuAnnotation(
    title = "Datenverwaltung",
    link = "rootentities.html",
    parent = "Root",
    order = 100,
    icon = "pi pi-database",
    roles = {"ROOT"},
    moduleId = "root", // the key it already has through the menu «Root»; another one could lock the page
    menuId = "root_datenverwaltung" // the id derived so far, ROLE_MENU roles and placements refer to it
)
public class RootEntitiesSeite extends DatenverwaltungSeite {

    private final TransactionOperations transaktion;

    public RootEntitiesSeite(EntityRegistryService registryService, JpaEntityService entityService, PlaintextSecurity plaintextSecurity,
                             Tabellen tabellen, EntityManager entityManager, TransactionOperations transaktion) {
        super("rootentities", registryService, entityService, plaintextSecurity, tabellen, entityManager);
        this.transaktion = transaktion;
    }

    /** Before every display and every action, besides the page access guard. */
    @ModelAttribute
    void nurRoot() {
        if (!plaintextSecurity.ifGranted("ROLE_ROOT")) {
            throw new AccessDeniedException("ROOT only");
        }
    }

    @Override
    protected List<EntityDescriptor> arten() {
        return registryService.getAllEntities();
    }

    @Override
    protected List<?> eintraege(EntityDescriptor art) {
        return entityService.findAll(art.getEntityName());
    }

    @Override
    protected List<String> mandate() {
        return List.copyOf(plaintextSecurity.getAllowedMandate());
    }

    @Override
    protected boolean ohneMandatErlaubt() {
        return true;
    }

    /** Karte 3255: Arten mit eigener Verwaltung werden dort gepflegt, ihr Export bleibt. */
    @Override
    protected boolean importErlaubt(EntityDescriptor art) {
        return nurLesen(art) == null && !EntityRegistryService.isSecuritySensitive(art.getEntityName());
    }

    /** Writes the file itself; without one it leads back to the page with the reason. */
    @PostMapping(params = "aktion=export")
    String exportieren(@RequestParam String art, RedirectAttributes ziel, HttpServletResponse antwort) {
        EntityDescriptor typ = art(art);
        byte[] json;
        try {
            List<?> daten = eintraege(typ).stream().filter(e -> !istVerborgeneEinstellung(typ, e)).toList();
            if (daten.isEmpty()) {
                return zurueck(typ, Meldung.fehler(FacesMessages.TITEL_FEHLER, "Keine Daten zum Exportieren vorhanden."), ziel);
            }
            json = EntityJson.exportMapper().writeValueAsBytes(daten);
            log.info("Exporting {} entities of type {}", daten.size(), typ.getEntityName());
        } catch (Exception e) {
            return zurueck(typ, Meldung.fehler("Fehler beim Export", FacesMessages.grund(e)), ziel);
        }
        String datei = typ.getEntityName() + "_export_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".json";
        antwort.setContentType(MediaType.APPLICATION_JSON_VALUE);
        antwort.setContentLength(json.length);
        antwort.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        antwort.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(datei).build().toString());
        try {
            antwort.getOutputStream().write(json);
        } catch (IOException e) {
            log.warn("Export of {} aborted by the client", typ.getEntityName());
        }
        return null;
    }

    @PostMapping(params = "aktion=import")
    String importieren(@RequestParam String art, @RequestParam(required = false) MultipartFile datei, RedirectAttributes ziel) {
        EntityDescriptor typ = art(art);
        return zurueck(typ, importiere(typ, datei), ziel);
    }

    private Meldung importiere(EntityDescriptor art, MultipartFile datei) {
        if (istKonto(art)) {
            return Meldung.fehler("Benutzerkonten lassen sich nicht importieren",
                    "Bitte die Benutzerverwaltung verwenden. Es wurde nichts importiert.");
        }
        if (!importErlaubt(art)) {
            return Meldung.fehler("Diese Art lässt sich nicht importieren", "Es wurde nichts importiert.");
        }
        if (datei == null || datei.isEmpty()) {
            return Meldung.fehler(FacesMessages.TITEL_FEHLER, "Bitte wählen Sie eine JSON-Datei aus.");
        }
        try {
            Optional<List<Object>> gelesen = EntityJson.lies(datei.getOriginalFilename(), new String(datei.getBytes(), StandardCharsets.UTF_8), art, arten());
            if (gelesen.isEmpty()) {
                return Meldung.fehler("Falsche Datei", "Die Datei passt nicht zur gewählten Art oder enthält nicht alle Felder. Es wurde nichts importiert.");
            }
            List<Object> eintraege = gelesen.get();
            if (eintraege.isEmpty()) {
                return Meldung.fehler(FacesMessages.TITEL_FEHLER, "Die importierte Datei enthält keine Daten.");
            }
            // Alles oder nichts. Der Abschluss gehoert in dieses try: auch dort kann die Datenbank noch ablehnen (Karte 3252)
            transaktion.executeWithoutResult(t -> eintraege.forEach(e -> entityService.save(art.getEntityName(), e)));
            log.info("Imported {} entities of type {}", eintraege.size(), art.getEntityName());
            return Meldung.info("Import erfolgreich", eintraege.size() + " Einträge importiert.");
        } catch (Exception e) {
            return Meldung.fehler("Fehler beim Import", "Import fehlgeschlagen: " + FacesMessages.grund(e));
        }
    }
}
