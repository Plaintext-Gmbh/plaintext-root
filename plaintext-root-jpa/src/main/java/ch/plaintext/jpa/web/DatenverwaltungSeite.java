/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.jpa.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.audit.DestructiveActionAudit;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.jpa.model.EntityDescriptor;
import ch.plaintext.jpa.model.FieldMetadata;
import ch.plaintext.jpa.service.EntityMetadataService;
import ch.plaintext.jpa.service.EntityRegistryService;
import ch.plaintext.jpa.service.JpaEntityService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Common part of the generic data management, pages without JSF (Karte 3448, docs/ui/THYMELEAF_PAGES.md): {@link RootEntitiesSeite}
 * across all tenants, {@link AdminEntitiesSeite} within the own tenant. Every form names its entity type, so a second tab with
 * another type cannot redirect an action; the session only remembers which type to show first.
 */
@Slf4j
@RequiredArgsConstructor
abstract class DatenverwaltungSeite {

    private static final String VERBORGEN = "•••";
    /** Prefix of the form fields, so that no field of an entity can collide with {@code id}, {@code art} or {@code aktion}. */
    static final String FELD = "feld_";

    /** Address without the leading slash and ending, also the prefix of the table settings. */
    private final String seite;
    protected final EntityRegistryService registryService;
    protected final JpaEntityService entityService;
    protected final PlaintextSecurity plaintextSecurity;
    private final Tabellen tabellen;
    private final EntityManager entityManager;

    /** Sorts by the value, shows its text. */
    private record Wert(Comparable<Object> wert, String text) implements Comparable<Wert> {
        @Override
        public int compareTo(Wert o) {
            return wert.compareTo(o.wert);
        }

        @Override
        public String toString() {
            return text;
        }
    }

    /** Which entity types the user is allowed to manage. */
    protected abstract List<EntityDescriptor> arten();

    /** The records of a type, with or without a tenant restriction. */
    @SuppressWarnings("java:S1452") // the entity type is only known at runtime
    protected abstract List<?> eintraege(EntityDescriptor art);

    /** Tenants a record may be given. */
    protected abstract List<String> mandate();

    /** Whether a record may be without a tenant. */
    protected abstract boolean ohneMandatErlaubt();

    protected abstract boolean importErlaubt(EntityDescriptor art);

    // ---------- show ----------

    @GetMapping
    String zeige(@RequestParam(required = false) String art, @RequestParam(required = false) String tabelle, @RequestParam(required = false) String bearbeiten,
                 @RequestParam(required = false) String dialog, HttpSession sitzung, RedirectAttributes ziel, Model model) {
        String gewaehlt = art == null && tabelle != null ? artVonTabelle(tabelle) : art; // the links of the pages only name the table
        String merker = getClass().getName() + ".art";
        if (gewaehlt == null) {
            gewaehlt = (String) sitzung.getAttribute(merker);
            if (gewaehlt != null && finde(gewaehlt) == null) { // remembered, but no longer offered
                gewaehlt = null;
            }
        } else {
            sitzung.setAttribute(merker, gewaehlt.isEmpty() ? null : art(gewaehlt).getEntityName());
        }
        if (gewaehlt == null || gewaehlt.isEmpty()) {
            return seite(null, model);
        }
        EntityDescriptor typ = art(gewaehlt);
        if (bearbeiten != null || "neu".equals(dialog)) {
            Meldung abgelehnt = nurLesen(typ);
            Object eintrag = abgelehnt == null && bearbeiten != null ? eintrag(typ, bearbeiten) : null;
            if (eintrag != null && istVerborgeneEinstellung(typ, eintrag)) {
                abgelehnt = verborgen();
            }
            if (abgelehnt != null) {
                return zurueck(typ, abgelehnt, ziel);
            }
            try {
                formular(typ, bearbeiten, felder(typ, eintrag == null ? entityService.createNew(typ.getEntityName()) : eintrag), model);
            } catch (Exception e) {
                return zurueck(typ, Meldung.fehler("Fehler beim Erstellen", FacesMessages.grund(e)), ziel);
            }
        }
        model.addAttribute("importieren", "import".equals(dialog) && importErlaubt(typ));
        return seite(typ, model);
    }

    private String seite(EntityDescriptor art, Model model) {
        model.addAttribute("pfad", "/" + seite + ".html").addAttribute("root", "rootentities".equals(seite)).addAttribute("arten", arten()).addAttribute("art", art);
        if (art != null) {
            List<?> zeilen = List.of();
            try {
                zeilen = eintraege(art);
            } catch (RuntimeException e) {
                model.addAttribute("meldung", Meldung.fehler("Fehler beim Laden der Daten", FacesMessages.grund(e)));
            }
            FieldMetadata id = art.getIdField();
            model.addAttribute("nurLesen", nurLesen(art) != null).addAttribute("konto", istKonto(art)).addAttribute("auditLog", istAuditLog(art))
                    .addAttribute("loeschbar", nurLesen(art) == null && id != null && (id.getFieldType() == Long.class || id.getFieldType() == long.class))
                    .addAttribute("importErlaubt", importErlaubt(art))
                    .addAttribute("tabelle", tabellen.sicht(tabelle(art), new ArrayList<Object>(zeilen)))
                    .addAttribute("zeilenArt", new ZeilenArt(art));
        }
        return "datenverwaltung/datenverwaltung";
    }

    /** What the page asks per row. */
    public final class ZeilenArt {
        private final EntityDescriptor art;

        private ZeilenArt(EntityDescriptor art) {
            this.art = art;
        }

        public String id(Object eintrag) {
            return idVon(art, eintrag);
        }

        public boolean verborgen(Object eintrag) {
            return istVerborgeneEinstellung(art, eintrag);
        }
    }

    private void formular(EntityDescriptor art, String id, List<EntityFeld> felder, Model model) {
        model.addAttribute("felder", felder).addAttribute("eintragId", id).addAttribute("stand", stand(felder)).addAttribute("mandate", mandatswahl(felder))
                .addAttribute("ohneMandat", ohneMandatErlaubt());
    }

    /** Sorted; the tenant the record has now is always part of it. */
    private List<String> mandatswahl(List<EntityFeld> felder) {
        List<String> wahl = new ArrayList<>(mandate());
        felder.stream().filter(f -> "auswahl".equals(f.eingabe())).map(EntityFeld::wert).filter(m -> !m.isBlank() && !wahl.contains(m)).forEach(wahl::add);
        wahl.sort(null);
        return wahl;
    }

    private List<EntityFeld> felder(EntityDescriptor art, Object eintrag) {
        return art.getEditableFields().stream().map(f -> EntityFeld.von(f, entityService.getFieldValue(eintrag, f.getFieldName()))).toList();
    }

    /** Fingerprint of what the dialog showed: a change by somebody else in the meantime must not be overwritten. */
    private static String stand(List<EntityFeld> felder) {
        return Integer.toHexString(felder.stream().filter(EntityFeld::aenderbar).map(EntityFeld::wert).toList().hashCode());
    }

    // ---------- table ----------

    /** Built per call: the columns are those of the type. */
    private Tabelle<Object> tabelle(EntityDescriptor art) {
        List<Spalte<Object>> spalten = new ArrayList<>();
        spalten.add(Spalte.knopf(TableColumn.knopfSpalte("pt-aktionen", 100)));
        for (FieldMetadata feld : art.getDisplayFields()) {
            int breite = feld.isId() ? 60 : feld.isBooleanType() ? 80 : 100;
            spalten.add(Spalte.wert(new TableColumn(feld.getFieldName(), feld.getDisplayName(), breite), eintrag -> wert(art, eintrag, feld)));
        }
        return new Tabelle<>(seite + "-" + art.getEntityName(), PagingVorgabe.unten(100), spalten);
    }

    @SuppressWarnings("unchecked") // the values of a column have the same type
    private Comparable<?> wert(EntityDescriptor art, Object eintrag, FieldMetadata feld) {
        if ("value".equals(feld.getFieldName()) && istVerborgeneEinstellung(art, eintrag)) {
            return VERBORGEN;
        }
        Object wert = entityService.getFieldValue(eintrag, feld.getFieldName());
        if (wert == null) {
            return null;
        }
        String text = entityService.getFieldValueAsString(eintrag, feld);
        return feld.isNumeric() || feld.isDateTime() || feld.isBooleanType() ? new Wert((Comparable<Object>) wert, text) : text;
    }

    private String artVonTabelle(String tabelle) {
        return tabelle.startsWith(seite + "-") ? tabelle.substring(seite.length() + 1) : null;
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        EntityDescriptor art = art(artVonTabelle(Objects.requireNonNullElse(werte.getFirst("tabelle"), "")));
        tabellen.aendere(tabelle(art), werte, ziel);
        return zurueck(art, null, ziel);
    }

    // ---------- change ----------

    @PostMapping(params = "aktion=speichern")
    String speichern(@RequestParam String art, @RequestParam(required = false) String id, @RequestParam String stand,
                     @RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel, Model model) {
        EntityDescriptor typ = art(art);
        Object eintrag = id == null ? null : eintrag(typ, id);
        Meldung abgelehnt = nurLesen(typ);
        if (abgelehnt == null && istVerborgeneEinstellung(typ, eintrag)) {
            abgelehnt = verborgen();
        }
        if (abgelehnt != null) {
            return zurueck(typ, abgelehnt, ziel);
        }
        List<EntityFeld> gesendet = List.of();
        try {
            if (eintrag == null) {
                eintrag = entityService.createNew(typ.getEntityName());
            } else {
                entityManager.detach(eintrag); // with open-in-view a refused value would otherwise be stored by the next transaction
            }
            List<EntityFeld> bisher = felder(typ, eintrag);
            List<String> mandate = mandatswahl(bisher);
            gesendet = bisher.stream().map(f -> pruefe(typ, f, werte.getFirst(FELD + f.name()), mandate)).toList();
            if (id != null && !stand(bisher).equals(stand)) {
                model.addAttribute("meldung", Meldung.fehler("Fehler beim Speichern", "Der Eintrag wurde inzwischen geändert. Bitte öffnen Sie ihn neu."));
            } else if (gesendet.stream().allMatch(f -> f.fehler() == null)) {
                uebernimm(typ, eintrag, bisher, gesendet);
                vorSpeichern(typ, eintrag);
                entityService.save(typ.getEntityName(), eintrag);
                return zurueck(typ, Meldung.info(FacesMessages.TITEL_ERFOLG, "Daten wurden gespeichert."), ziel);
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            model.addAttribute("meldung", Meldung.fehler("Fehler beim Speichern", FacesMessages.grund(e)));
        }
        Object meldung = model.getAttribute("meldung");
        formular(typ, id, gesendet, model);
        model.addAttribute("stand", stand);
        String sicht = seite(typ, model);
        if (meldung != null) {
            model.addAttribute("meldung", meldung);
        }
        return sicht;
    }

    private static EntityFeld pruefe(EntityDescriptor art, EntityFeld feld, String gesendet, List<String> mandate) {
        if (!feld.aenderbar()) {
            return feld;
        }
        boolean haken = "haken".equals(feld.eingabe());
        if (gesendet == null && !haken) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST); // the form always sends every field
        }
        String wert = haken ? String.valueOf(gesendet != null) : gesendet;
        if (feld.pflicht() && wert.isBlank()) {
            return feld.mit(wert, "Bitte einen gültigen Wert eingeben.");
        }
        if ("auswahl".equals(feld.eingabe()) && !wert.isEmpty() && !mandate.contains(wert)) {
            return feld.mit("", "Bitte einen gültigen Wert eingeben.");
        }
        try {
            EntityFeld.lies(art.getField(feld.name()).getFieldType(), wert);
            return feld.mit(wert, null);
        } catch (RuntimeException e) {
            return feld.mit(wert, "Bitte einen gültigen Wert eingeben.");
        }
    }

    /** Writes only what the person changed. */
    private void uebernimm(EntityDescriptor art, Object eintrag, List<EntityFeld> bisher, List<EntityFeld> gesendet) {
        for (int i = 0; i < bisher.size(); i++) {
            EntityFeld neu = gesendet.get(i);
            Class<?> typ = art.getField(neu.name()).getFieldType();
            if (neu.aenderbar() && !EntityFeld.gleich(typ, bisher.get(i).wert(), neu.wert())) {
                Object wert = EntityFeld.lies(typ, neu.wert());
                entityService.setFieldValue(eintrag, neu.name(), "".equals(wert) && typ != String.class ? null : wert);
            }
        }
    }

    /** Hook right before saving. */
    protected void vorSpeichern(EntityDescriptor art, Object eintrag) {
        // Admin: enforce the tenant
    }

    @PostMapping(params = "aktion=loeschen")
    String loeschen(@RequestParam String art, @RequestParam String id, RedirectAttributes ziel) {
        EntityDescriptor typ = art(art);
        Meldung abgelehnt = nurLesen(typ);
        if (abgelehnt != null) {
            return zurueck(typ, abgelehnt, ziel);
        }
        Object eintrag = eintrag(typ, id);
        try {
            entityService.delete(typ.getEntityName(), (Long) entityService.getFieldValue(eintrag, typ.getIdField().getFieldName()));
            return zurueck(typ, Meldung.info(FacesMessages.TITEL_ERFOLG, "Daten wurden gelöscht."), ziel);
        } catch (Exception e) {
            return zurueck(typ, Meldung.fehler("Fehler beim Löschen", FacesMessages.grund(e)), ziel);
        }
    }

    // ---------- type and record ----------

    protected String zurueck(EntityDescriptor art, Meldung meldung, RedirectAttributes ziel) {
        ziel.addAttribute("art", art.getEntityName());
        if (meldung != null) {
            ziel.addFlashAttribute("meldung", meldung);
        }
        return "redirect:/" + seite + ".html";
    }

    private EntityDescriptor finde(String name) {
        return arten().stream().filter(a -> a.getEntityName().equals(name)).findFirst().orElse(null);
    }

    /** The only way from a name to a type: one the person may not manage answers 404. */
    protected EntityDescriptor art(String name) {
        EntityDescriptor art = finde(name);
        if (art == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return art;
    }

    /** The only way from an id to a record, out of those the person sees: one of another tenant answers 404. */
    // shortcut: loads every record of the type, as the table does; with a query by all id fields once the table pages in the database
    private Object eintrag(EntityDescriptor art, String id) {
        return eintraege(art).stream().filter(e -> idVon(art, e).equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Alle Id-Felder: eine Einstellung hat Schluessel und Mandat, der Schluessel allein trifft auch das andere Mandat. */
    private String idVon(EntityDescriptor art, Object eintrag) {
        return art.getFields().stream().filter(FieldMetadata::isId)
                .map(f -> String.valueOf(entityService.getFieldValue(eintrag, f.getFieldName()))).collect(Collectors.joining("|"));
    }

    // ---------- protected types ----------

    /** SECURITY (Karte 2888): das Audit-Log ist anhaengend, fuer Admin und Root. Auch {@link JpaEntityService} weist ab. */
    private static boolean istAuditLog(EntityDescriptor art) {
        return DestructiveActionAudit.class.getSimpleName().equals(art.getEntityName());
    }

    /** Karte 3255: Benutzerkonten werden nur in der Benutzerverwaltung gepflegt. */
    protected static boolean istKonto(EntityDescriptor art) {
        return JpaEntityService.BENUTZERKONTO.equals(art.getEntityName());
    }

    /** Why this type can only be read here, otherwise {@code null}. */
    protected static Meldung nurLesen(EntityDescriptor art) {
        if (istKonto(art)) {
            return Meldung.fehler("Benutzerkonten lassen sich hier nur lesen", "Bitte die Benutzerverwaltung verwenden.");
        }
        return istAuditLog(art) ? Meldung.fehler("Audit-Log ist anhängend",
                "Einträge des Audit-Logs können hier nicht erstellt, geändert oder gelöscht werden.") : null;
    }

    private static Meldung verborgen() {
        return Meldung.fehler("Dieser Wert ist geschützt", "Bitte auf der Seite Einstellungen pflegen.");
    }

    /** Bei einer Einstellung zeigt erst der Schluessel, ob ihr Wert verborgen bleibt. «…-secret» ist nur ein Verweis (Karte 2425). */
    protected boolean istVerborgeneEinstellung(EntityDescriptor art, Object eintrag) {
        return eintrag != null && "Setting".equals(art.getEntityName()) && entityService.getFieldValue(eintrag, "key") instanceof String key
                && EntityMetadataService.istVerborgen(key) && !key.endsWith("-secret");
    }
}
