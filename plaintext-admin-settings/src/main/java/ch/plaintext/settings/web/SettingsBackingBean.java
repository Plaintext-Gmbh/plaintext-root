/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.secrets.SecretWriter;
import ch.plaintext.settings.SettingsKeys;
import ch.plaintext.settings.entity.Setting;
import ch.plaintext.settings.service.ModulVorgaben;
import ch.plaintext.settings.service.SettingsServiceImpl;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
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
public class SettingsBackingBean implements Serializable {
    private static final String TYP_STRING = "STRING";

    // Feldinjektion, nicht Konstruktorinjektion (Karte 1269). Diese Bohne ist session-scoped und
    // serialisierbar: bei einer Deserialisierung laeuft KEIN Konstruktor. Als `final` gesetzte
    // Dienste blieben danach dauerhaft null, und final liesse sich auch nachtraeglich nicht mehr
    // setzen — aus einer NotSerializableException wuerde eine dauerhafte NullPointerException
    // (Karten 915/1246). Ueber @Autowired fuellt der Kontext die Felder nach dem Aufwachen wieder.
    // Das ist die Hausregel; java:S6813 gilt hier bewusst nicht.
    @Autowired
    private transient SettingsServiceImpl service;
    @Autowired
    private transient PlaintextSecurity security;
    @Autowired
    private transient ModulVorgaben vorgaben;
    /** Karte 2425 PR C: Geheimnisse eines Speichers nur schreiben (nie lesen); fehlt ohne Secret-Store. */
    @Autowired(required = false)
    private transient SecretWriter secretSchreiber;

    private List<Setting> settings;
    private Setting selected;
    private String searchFilter;
    /** Karte 2425 PR C: Speicher und Feld des Geheimnisses, z. B. files / passwort. */
    private String speicherName;
    private String speicherFeld = "passwort";
    /** Nur schreiben: nie angezeigt, nach jedem Versuch geleert, nie in toString (Lombok erzeugt hier keines). */
    @Getter(lombok.AccessLevel.NONE)
    private transient String speicherGeheimnis;
    /** Karte 2425: gewählte Gruppe («root» oder eine moduleId); {@code null} = alle. */
    private String gruppe;
    private boolean root;

    /**
     * preRenderView listener (session-scoped instead of @ViewScoped): sets the role, locks out non-ROOT
     * (redirect) and loads the data FRESH on every page call (GET). The isPostback guard prevents
     * the reload on every Ajax postback. Replaces the former @PostConstruct init() + checkAccess().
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
        FacesContext ctx = FacesContext.getCurrentInstance();
        if (ctx != null && ctx.isPostback()) {
            return;
        }
        loadData();
    }

    private void loadData() {
        try {
            if (root) {
                // Karte 1063: die globalen Eintraege gehoeren mit in die Liste. Sie wirken fuer
                // diesen Mandanten (der Lesepfad faellt auf sie zurueck) — eine Einstellung, die
                // wirkt, aber nicht auffindbar ist, waere schlimmer als gar keine.
                settings = new ArrayList<>(service.getAllSettings(security.getMandat()));
                if (!SettingsKeys.MANDAT_GLOBAL.equals(security.getMandat())) {
                    settings.addAll(service.getAllSettings(SettingsKeys.MANDAT_GLOBAL));
                }
            } else {
                settings = new ArrayList<>();
            }
        } catch (Exception e) {
            log.error("Error loading settings", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Daten konnten nicht geladen werden");
        }
    }

    public void select() {
        // Selected in UI
    }

    public void clearSelection() {
        selected = null;
    }

    public void newSetting() {
        selected = new Setting();
        selected.setKey("");
        selected.setMandat(security.getMandat());
        selected.setValue("");
        selected.setValueType(TYP_STRING);
        selected.setDescription("");
    }

    // Helper methods for type-specific values
    public Boolean getBooleanValue() {
        if (selected == null || selected.getValue() == null) {
            return false;
        }
        return Boolean.parseBoolean(selected.getValue());
    }

    public void setBooleanValue(Boolean value) {
        if (selected != null) {
            selected.setValue(value != null ? value.toString() : "false");
        }
    }

    public java.time.LocalDateTime getDateValue() {
        if (selected == null || selected.getValue() == null || selected.getValue().trim().isEmpty()) {
            return null;
        }
        try {
            return java.time.LocalDateTime.parse(selected.getValue(), java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (Exception e) {
            log.warn("Cannot parse date value: {}", selected.getValue());
            return null;
        }
    }

    public void setDateValue(java.time.LocalDateTime value) {
        if (selected != null) {
            selected.setValue(value != null ? value.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME) : "");
        }
    }

    /** Karte 3340: checked on the action itself, the bean lives in the session and outlasts a change of roles. */
    private boolean verweigert() {
        if (security.ifGranted("ROLE_ROOT")) {
            return false;
        }
        addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Nur ROOT darf das ändern");
        return true;
    }

    public void save() {
        if (verweigert()) {
            return;
        }
        if (selected == null) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Keine Einstellung ausgewählt");
            return;
        }

        if (selected.getKey() == null || selected.getKey().trim().isEmpty()) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Schlüssel ist erforderlich");
            return;
        }

        if (selected.getMandat() == null || selected.getMandat().trim().isEmpty()) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Mandat ist erforderlich");
            return;
        }

        try {
            service.setSetting(selected.getKey(), selected.getMandat(), selected.getValue(),
                             selected.getValueType(), selected.getDescription());
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Einstellung gespeichert");
            loadData();
        } catch (IllegalStateException e) { // Karte 3425: refused with a sentence
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
        } catch (Exception e) {
            log.error("Error saving setting", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Speichern fehlgeschlagen");
        }
    }

    public void delete() {
        if (verweigert()) {
            return;
        }
        if (selected == null) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Keine Einstellung ausgewählt");
            return;
        }

        try {
            service.deleteSetting(selected.getKey(), selected.getMandat());
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Einstellung gelöscht");
            selected = null;
            loadData();
        } catch (Exception e) {
            log.error("Error deleting setting", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Löschen fehlgeschlagen");
        }
    }

    /** Karte 3173: Löscht nur, was dieser Tab anzeigt. Die Auswahl der Sitzung kann ein zweiter Tab geändert haben. */
    public void deleteBySchluessel() {
        if (!ZeilenSchluessel.ist(getLoeschSchluessel())) {
            ZeilenSchluessel.fehltMeldung();
            return;
        }
        delete();
    }

    public String getLoeschSchluessel() {
        return selected == null ? null : selected.getMandat() + "|" + selected.getKey();
    }

    public List<Setting> getFilteredSettings() {
        List<Setting> inGruppe = gruppe == null || gruppe.isBlank() || settings == null ? settings
                : settings.stream().filter(s -> gruppe.equals(vorgaben.gruppe(s.getKey()))).toList();
        if (inGruppe == null || searchFilter == null || searchFilter.trim().isEmpty()) {
            return inGruppe;
        }
        String filter = searchFilter.toLowerCase();
        return inGruppe.stream()
                .filter(s -> s.getKey().toLowerCase().contains(filter) ||
                           (s.getValue() != null && s.getValue().toLowerCase().contains(filter)) ||
                           (s.getDescription() != null && s.getDescription().toLowerCase().contains(filter)))
                .toList();
    }

    private void addMessage(FacesMessage.Severity severity, String summary, String detail) {
        FacesMessages.meldung(severity, summary, detail);
    }

    /**
     * Die waehlbaren Mandanten — plus {@link SettingsKeys#MANDAT_GLOBAL} (Karte 1063, Auftrag
     * Daniel 05.09.2026: „gleich wie bei Cron, welcher fuer alle mandate gelten kann").
     *
     * <p>Genau so macht es {@code CronController.createCronsMap()}: die Mandantenliste, ergaenzt um
     * den reservierten Wert. Er steht bewusst <b>vorn</b> — wer eine Einstellung fuer alle anlegen
     * will, sucht sie nicht am Ende einer Mandantenliste.
     */
    public List<String> getAllMandate() {
        List<String> mandate = new ArrayList<>();
        mandate.add(SettingsKeys.MANDAT_GLOBAL);
        security.getAllMandate().stream()
                .filter(m -> !SettingsKeys.MANDAT_GLOBAL.equals(m))
                .sorted()
                .forEach(mandate::add);
        return mandate;
    }

    /**
     * Ob diese Zeile ein globaler Eintrag ist — fuer die Kennzeichnung in der Liste.
     *
     * @param setting die Zeile
     * @return {@code true} bei einem Eintrag, der fuer alle Mandanten gilt
     */
    public boolean istGlobal(Setting setting) {
        return setting != null && SettingsKeys.MANDAT_GLOBAL.equals(setting.getMandat());
    }

    /** Karte 2425: «root» und je registriertes Modul seine moduleId, für die Auswahl über der Tabelle. */
    public List<String> getGruppen() {
        return vorgaben.gruppen();
    }

    /** Karte 2425: ob die Zeile eine Vorgabe eines Moduls ist (Markierung; persönliche Werte wie files.ablauf.* nicht). */
    public boolean istVorgabe(Setting setting) {
        return setting != null && vorgaben.istVorgabe(setting.getKey());
    }

    /** Für das Eingabefeld: der Wert wird nie zurückgegeben (nur schreiben, Entscheid chef (299)). */
    public String getSpeicherGeheimnis() {
        return null;
    }

    /**
     * Karte 2425 PR C (Fund claude2, Entscheid chef (299)): legt ein Geheimnis des Speichers im Secret-Store unter
     * {@code speicher.<name>.<feld>} ab und setzt in settings den Verweis {@code speicher.<name>.<feld>-secret}.
     * Ein Speicher darf nur so benannte Secrets nutzen; vorhandene fremde Secrets kann er nicht referenzieren.
     */
    public void speicherGeheimnisSetzen() {
        String wert = speicherGeheimnis;
        speicherGeheimnis = null;
        if (!security.ifGranted("ROLE_ROOT")) {
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Nur ROOT");
            return;
        }
        String n = speicherName == null ? "" : speicherName.strip();
        String f = speicherFeld == null ? "" : speicherFeld.strip();
        if (!NAME.matcher(n).matches() || !NAME.matcher(f).matches()) {
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Speicher und Feld: nur a-z, 0-9 und '-'");
            return;
        }
        if (wert == null || wert.isEmpty()) {
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Kein Wert angegeben");
            return;
        }
        if (secretSchreiber == null) {
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Kein Secret-Store in dieser Anwendung");
            return;
        }
        String secret = "speicher." + n + "." + f;
        try {
            secretSchreiber.store(secret, wert, "Karte 2425: Geheimnis des Speichers «" + n + "» (nur schreiben)");
            service.setSetting(secret + "-secret", SettingsKeys.MANDAT_GLOBAL, secret, TYP_STRING,
                    "Karte 2425: Verweis auf das Geheimnis im Secret-Store");
            log.info("Settings: Geheimnis {} für Speicher {} gesetzt (Wert nicht protokolliert)", secret, n);
            addMessage(FacesMessage.SEVERITY_INFO, "Gespeichert", secret + " im Secret-Store, Verweis " + secret + "-secret in settings");
            loadData();
        } catch (RuntimeException e) {
            log.warn("Settings: Geheimnis {} nicht gesetzt: {}", secret, e.getClass().getSimpleName());
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Geheimnis nicht gespeichert");
        }
    }

    private static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("[a-z0-9][a-z0-9-]*");

    public List<String> getValueTypes() {
        return List.of(TYP_STRING, "INTEGER", "BOOLEAN", "DATE", "LIST");
    }
}
