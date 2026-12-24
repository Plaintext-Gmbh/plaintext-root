/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.MenuRegistry;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.table.TableSettings;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.i18n.service.I18nService;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import org.primefaces.event.FileUploadEvent;
import org.primefaces.model.file.UploadedFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * <h2>Why field injection stays here (java:S6813, card 1273)</h2>
 *
 * <p>This bean is <b>session-scoped and serializable</b> — the one case in which constructor
 * injection is the wrong answer. On a deserialization <b>no constructor runs</b>: a service
 * field set only through the
 * constructor stays {@code null} forever, and being {@code final} nothing can set it afterwards,
 * not even the context. A {@code NotSerializableException} would thereby turn into a permanent
 * {@code NullPointerException} (cards 915/1246). Field injection ({@code @Autowired}, not
 * {@code final}) lets the context refill the field after a deserialization — that is the house
 * rule, and {@code PlaintextSessionBeanSerialisierbarTest} enforces it as a build-breaking
 * guard.</p>
 *
 * <p>{@code java:S6813} demands the exact opposite at these fields, so both cannot hold at once.
 * The guard wins: it protects against a defect that is silent and permanent, the rule protects a
 * style. The suppression sits on the class because every injected service of such a bean falls
 * under the house rule — card 1273 carries the measurement and the decision.</p>
 */
@Component
@Scope("session")
@Getter
@Setter
@Slf4j
@SuppressWarnings("java:S6813") // begruendet im Klassenkommentar oben (Karte 1273) — nicht umbauen
public class I18nBackingBean implements Serializable {

    // Feldinjektion, nicht Konstruktorinjektion (Karte 1269). Diese Bohne ist session-scoped und
    // serialisierbar: bei einer Deserialisierung laeuft KEIN Konstruktor. Als `final` gesetzte
    // Dienste blieben danach dauerhaft null, und final liesse sich auch nachtraeglich nicht mehr
    // setzen — aus einer NotSerializableException wuerde eine dauerhafte NullPointerException
    // (Karten 915/1246). Ueber @Autowired fuellt der Kontext die Felder nach dem Aufwachen wieder.
    // Das ist die Hausregel; java:S6813 gilt hier bewusst nicht.
    @Autowired
    private transient I18nService i18nService;
    @Autowired
    private transient PlaintextSecurity security;

    @Autowired(required = false)
    private transient MenuRegistry menuRegistry;

    /** Karte 2464: Tabelle «Übersetzungen» mit Tabellen-Einstellungen (Spalten, Breiten, Sortierung, Paging). */
    static final String TABELLE = "i18n-translations";
    private static final List<TableColumn> SPALTEN = List.of(
            new TableColumn("defaultLabel", "Default Label", 250),
            new TableColumn("language", "Sprache", 100),
            new TableColumn("translation", "Übersetzung", 300),
            new TableColumn("aktionen", "Aktionen", 80, true, false, false));

    /** Vorbild useradmin (Karte 1904): Sichtbarkeit/Reihenfolge/Breiten/Sortierung je Benutzer und Mandant. */
    private final TableSettings anzeige = new TableSettings(TABELLE, true, 20);

    /** Optional, wie im Vorbild: ohne Store bleibt der Standard wirksam und nichts wird gespeichert. */
    @Autowired(required = false)
    private transient TableStateStore tableStateStore;

    /** @return {@code true}, wenn die Spalte für diesen Benutzer sichtbar ist */
    public boolean spalteSichtbar(String schluessel) {
        return anzeige.isVisible(schluessel);
    }

    private List<I18nTranslation> translations;
    private I18nTranslation selected;
    private String filterLanguage;

    // Fields for new translation dialog
    private String newDefaultLabel;
    private String newLanguageCode;
    private String newTranslatedText;

    private boolean root;

    /**
     * preRenderView listener (session-scoped instead of @ViewScoped): sets the role, locks out non-ROOT
     * users and loads the translation list FRESH on every page call (GET). The isPostback guard prevents
     * a reload on every Ajax postback, so that the editing state is preserved.
     */
    public void onLoad() {
        root = security.ifGranted("ROLE_ROOT");
        if (!root) {
            try {
                FacesContext.getCurrentInstance().getExternalContext().redirect("/index.xhtml");
            } catch (Exception e) {
                log.error("Redirect failed", e);
            }
            return;
        }
        anzeige.init(tableStateStore, SPALTEN);
        FacesContext ctx = FacesContext.getCurrentInstance();
        if (ctx != null && ctx.isPostback()) {
            return;
        }
        loadData();
    }

    private void loadData() {
        try {
            if (filterLanguage != null && !filterLanguage.trim().isEmpty()) {
                translations = i18nService.getTranslationsByLanguage(filterLanguage);
            } else {
                translations = i18nService.getAllTranslations();
            }
        } catch (Exception e) {
            log.error("Error loading translations", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Daten konnten nicht geladen werden");
            translations = new ArrayList<>();
        }
    }

    public void filterByLanguage() {
        loadData();
    }

    public void clearFilter() {
        filterLanguage = null;
        loadData();
    }

    public void select() {
        // Selected in UI
    }

    /**
     * Karte 3173: Zwei-Tab-sichere Zeilenauswahl — die Übersetzungs-Id kommt als render-zeitfester
     * Request-Parameter (f:param in i18n-translations.xhtml). Der Eintrag wird nur in der
     * sichtbaren Liste gesucht ({@code translations}); nicht gefunden: {@code selected} bleibt
     * unverändert und eine Meldung erscheint (Sicherheitsbedingung Entscheid Daniel, 3173).
     */
    public void selectBySchluessel() {
        I18nTranslation treffer = sichtbareUebersetzung();
        if (treffer == null) {
            ZeilenSchluessel.fehltMeldung();
            return;
        }
        selected = treffer;
    }

    /** Karte 3173: Zwei-Tab-sichere Variante von {@link #delete}, Aufloesung wie {@link #selectBySchluessel}. */
    public void deleteBySchluessel() {
        I18nTranslation treffer = sichtbareUebersetzung();
        if (treffer == null) {
            ZeilenSchluessel.fehltMeldung();
            return;
        }
        selected = treffer;
        delete();
    }

    private I18nTranslation sichtbareUebersetzung() {
        Long id = ZeilenSchluessel.id();
        if (id == null || translations == null) {
            return null;
        }
        return translations.stream().filter(t -> id.equals(t.getId())).findFirst().orElse(null);
    }

    public void clearSelection() {
        selected = null;
    }

    public void prepareNew() {
        newDefaultLabel = "";
        newLanguageCode = "";
        newTranslatedText = "";
    }

    public void saveNew() {
        if (newDefaultLabel == null || newDefaultLabel.trim().isEmpty()) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Default Label ist erforderlich");
            return;
        }
        if (newLanguageCode == null || newLanguageCode.trim().isEmpty()) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Sprache ist erforderlich");
            return;
        }
        if (newTranslatedText == null || newTranslatedText.trim().isEmpty()) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Übersetzung ist erforderlich");
            return;
        }

        try {
            i18nService.saveTranslation(newDefaultLabel.trim(), newLanguageCode.trim(), newTranslatedText.trim());
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Übersetzung gespeichert");
            loadData();
        } catch (Exception e) {
            log.error("Error saving translation", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Speichern fehlgeschlagen");
        }
    }

    public void saveSelected() {
        if (selected == null) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Keine Übersetzung ausgewählt");
            return;
        }

        try {
            i18nService.saveTranslation(selected.getDefaultLabel(), selected.getLanguageCode(), selected.getTranslatedText());
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Übersetzung aktualisiert");
            loadData();
        } catch (Exception e) {
            log.error("Error updating translation", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Aktualisierung fehlgeschlagen");
        }
    }

    public void delete() {
        if (selected == null) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Keine Übersetzung ausgewählt");
            return;
        }

        try {
            i18nService.deleteTranslation(selected.getId());
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Übersetzung gelöscht");
            selected = null;
            loadData();
        } catch (Exception e) {
            log.error("Error deleting translation", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Löschen fehlgeschlagen");
        }
    }

    public void clearCache() {
        i18nService.clearCache();
        addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Cache geleert und neu geladen");
    }

    public List<String> getAvailableLanguages() {
        return i18nService.getAvailableLanguages();
    }

    public List<String> getAllMenuLabels() {
        if (menuRegistry != null) {
            return menuRegistry.getAllMenuTitles();
        }
        return new ArrayList<>();
    }

    /** Saves one line of the CSV file; {@code false} if a key is missing or saving fails. */
    private boolean importiereZeile(String[] parts, int lineNumber) {
        // Remove surrounding quotes if present
        String defaultLabel = unquoteCsv(parts[0].trim());
        String languageCode = unquoteCsv(parts[1].trim());
        String translatedText = unquoteCsv(parts[2].trim());
        if (defaultLabel.isEmpty() || languageCode.isEmpty()) {
            return false;
        }
        try {
            i18nService.saveTranslation(defaultLabel, languageCode, translatedText);
            return true;
        } catch (Exception e) {
            log.error("CSV import error at line {}: {}", lineNumber, e.getMessage());
            return false;
        }
    }

    /**
     * Handles CSV file upload from the PrimeFaces fileUpload component.
     * CSV format: defaultLabel;languageCode;translatedText (semicolon-separated)
     */
    public void handleCsvImport(FileUploadEvent event) {
        UploadedFile file = event.getFile();
        if (file == null || file.getSize() == 0) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Datei ist leer");
            return;
        }

        int imported = 0;
        int skipped = 0;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {

            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;

                // Skip empty lines, comments, and header
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                if (lineNumber == 1 && line.startsWith("defaultLabel")) {
                    continue;
                }

                String[] parts = line.split(";", 3);
                if (parts.length < 3) {
                    log.warn("CSV import: line {} has {} columns, expected 3", lineNumber, parts.length);
                    skipped++;
                    continue;
                }

                if (importiereZeile(parts, lineNumber)) {
                    imported++;
                } else {
                    skipped++;
                }
            }

            addMessage(FacesMessage.SEVERITY_INFO, "Import abgeschlossen",
                    imported + " importiert, " + skipped + " übersprungen");
            loadData();

        } catch (Exception e) {
            log.error("Error importing CSV file", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "CSV Import fehlgeschlagen: " + FacesMessages.grund(e));
        }
    }

    private String unquoteCsv(String value) {
        if (value != null && value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
            return value.substring(1, value.length() - 1).replace("\"\"", "\"");
        }
        return value;
    }

    private void addMessage(FacesMessage.Severity severity, String summary, String detail) {
        FacesMessages.meldung(severity, summary, detail);
    }
}
