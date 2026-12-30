/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.SerializationFeature;
import jakarta.annotation.PostConstruct;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.primefaces.event.FileUploadEvent;
import org.primefaces.model.file.UploadedFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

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
@Slf4j
@Component("oidcConfigBackingBean")
@Scope("session")
@Data
@SuppressWarnings("java:S6813") // begruendet im Klassenkommentar oben (Karte 1273) — nicht umbauen
public class OidcConfigBackingBean implements Serializable {
    private static final long serialVersionUID = 1L;

    // Keys of the JSON file, the same for download and upload
    private static final String JSON_ENABLED = "enabled";
    private static final String JSON_ISSUER_URL = "issuerUrl";
    private static final String JSON_CLIENT_ID = "clientId";
    private static final String JSON_CLIENT_SECRET = "clientSecret";
    private static final String JSON_SCOPES = "scopes";
    private static final String JSON_USERNAME_ATTRIBUTE = "usernameAttribute";
    private static final String JSON_BUTTON_LABEL = "buttonLabel";
    private static final String JSON_BUTTON_ICON = "buttonIcon";
    private static final String JSON_AUTO_CREATE_USERS = "autoCreateUsers";
    private static final String JSON_DEFAULT_ROLES = "defaultRoles";
    private static final String JSON_DEFAULT_MANDAT = "defaultMandat";

    @Autowired
    private transient OidcConfigService oidcConfigService;

    @Autowired
    private transient PlaintextSecurity plaintextSecurity;

    private List<OidcConfig> configs = new ArrayList<>();
    private OidcConfig selected;
    private String testResult;
    private transient UploadedFile uploadedFile;

    /** Karte 2608: Auswahl für «Login-Links erstellen» (leer = Parameter fehlt im Link). */
    @Autowired(required = false)
    private transient ch.plaintext.framework.EigeneAdresse eigeneAdresse;

    /** Karte 3388: the last active provider stays while OpenID Connect is the only way in; absent only in unit tests. */
    @Autowired(required = false)
    private transient AnmeldeWege anmeldeWege;

    private String linkModus = "";
    private String linkIdp = "";
    private String linkTheme = "";
    private String linkSprache = "";

    /** Karte 2608: der Login-Link dieser Instanz mit den gewählten Parametern. */
    public String getLoginLink() {
        // Karte 1068: die eigene Adresse nie aus dem Request; ohne app.ownhost bleibt der Link relativ.
        String basis = eigeneAdresse == null ? "" : eigeneAdresse.basis("");
        return LoginLink.link(basis, linkModus, linkIdp == null ? null : linkIdp.trim().toLowerCase(java.util.Locale.ROOT),
                linkTheme, linkSprache);
    }

    @PostConstruct
    public void init() {
        if (!isRoot()) {
            return;
        }
        loadData();
    }

    public void loadData() {
        configs = oidcConfigService.findAll();
        if (!configs.isEmpty() && selected == null) {
            selected = configs.getFirst();
        }
    }

    public boolean isRoot() {
        return plaintextSecurity != null && plaintextSecurity.ifGranted("ROLE_root");
    }

    public void checkAccess() {
        if (!isRoot()) {
            log.warn("SECURITY: User attempted to access OIDC config without ROLE_root");
            try {
                FacesContext.getCurrentInstance().getExternalContext().redirect("access-denied.xhtml");
            } catch (Exception e) {
                log.error("Error redirecting to access denied page", e);
            }
        }
    }

    public void newConfig() {
        log.info("OIDC: newConfig() called, creating new OidcConfig");
        selected = new OidcConfig();
        log.info("OIDC: selected is now: {}", selected);
    }

    public void select(OidcConfig config) {
        this.selected = config;
        this.testResult = null;
    }

    /**
     * Karte 3173: Zwei-Tab-sichere Variante von {@link #select} — die Konfigurations-Id kommt als
     * render-zeitfester Request-Parameter (pt:zeilenAktion). Der Eintrag wird nur in der Liste
     * gesucht, die der Benutzer sehen darf ({@code configs}); nicht gefunden: nichts tun und
     * Meldung zeigen (Sicherheitsbedingung Entscheid Daniel, 3173).
     */
    public void selectBySchluessel() {
        Long id = ZeilenSchluessel.id();
        if (id == null || configs == null) {
            ZeilenSchluessel.fehltMeldung();
            return;
        }
        configs.stream().filter(c -> id.equals(c.getId())).findFirst()
                .ifPresentOrElse(this::select, ZeilenSchluessel::fehltMeldung);
    }

    /**
     * Guard for interactions that require a selected entry. {@code selected} is {@code null} when
     * the session has expired or is new (session scope gone) — the user should then see a clear
     * message instead of a silent no-op (or even an NPE on save).
     *
     * @return true if an entry is selected; false if it was aborted (message set)
     */
    private boolean requireSelected() {
        if (selected != null) {
            return true;
        }
        FacesContext context = FacesContext.getCurrentInstance();
        FacesMessages.warn("Sitzung abgelaufen", "Sitzung abgelaufen — bitte Eintrag erneut auswählen.");
        context.validationFailed();
        return false;
    }

    public void save() {
        log.info("OIDC: save() called, selected={}", selected);
        if (!requireSelected()) {
            return;
        }
        FacesContext context = FacesContext.getCurrentInstance();

        if (selected.getIssuerUrl() == null || selected.getIssuerUrl().isBlank()) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Issuer-URL darf nicht leer sein.");
            context.validationFailed();
            return;
        }

        if (selected.getClientId() == null || selected.getClientId().isBlank()) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Client-ID darf nicht leer sein.");
            context.validationFailed();
            return;
        }
        if (!letzterAnbieterBleibt(selected.isEnabled())) {
            return;
        }

        selected = oidcConfigService.save(selected);
        loadData();
        FacesMessages.info(FacesMessages.TITEL_ERFOLG, "OIDC-Konfiguration gespeichert.");
    }

    public void delete() {
        if (!requireSelected() || !letzterAnbieterBleibt(false)) {
            return;
        }
        oidcConfigService.delete(selected);
        selected = null;
        loadData();
        FacesMessages.info(FacesMessages.TITEL_ERFOLG, "OIDC-Konfiguration gelöscht.");
    }

    /** Karte 3388: {@code bleibt} = the selected one counts as active after the change. */
    private boolean letzterAnbieterBleibt(boolean bleibt) {
        if (anmeldeWege == null) {
            return true;
        }
        long andere = oidcConfigService.getActiveConfigs().stream()
                .filter(c -> selected.getId() == null || !selected.getId().equals(c.getId())).count();
        try {
            anmeldeWege.pruefeAnbieter((int) andere + (bleibt ? 1 : 0));
            return true;
        } catch (IllegalStateException e) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
            FacesContext.getCurrentInstance().validationFailed();
            return false;
        }
    }

    public void testConnection() {
        if (selected == null) {
            testResult = "Keine Konfiguration ausgewählt";
            return;
        }
        testResult = oidcConfigService.testConnection(selected);

        FacesMessage.Severity severity = "OK".equals(testResult)
                ? FacesMessage.SEVERITY_INFO
                : FacesMessage.SEVERITY_ERROR;
        String summary = "OK".equals(testResult) ? "Verbindung erfolgreich" : "Verbindung fehlgeschlagen";
        FacesMessages.meldung(severity, summary, testResult);
    }

    public void downloadJson() {
        if (selected == null) return;
        try {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("name", selected.getName());
            json.put(JSON_ENABLED, selected.isEnabled());
            json.put(JSON_ISSUER_URL, selected.getIssuerUrl());
            json.put(JSON_CLIENT_ID, selected.getClientId());
            json.put(JSON_CLIENT_SECRET, selected.getClientSecret());
            json.put(JSON_SCOPES, selected.getScopes());
            json.put(JSON_USERNAME_ATTRIBUTE, selected.getUsernameAttribute());
            json.put(JSON_BUTTON_LABEL, selected.getButtonLabel());
            json.put(JSON_BUTTON_ICON, selected.getButtonIcon());
            json.put(JSON_AUTO_CREATE_USERS, selected.isAutoCreateUsers());
            json.put(JSON_DEFAULT_ROLES, selected.getDefaultRoles());
            json.put(JSON_DEFAULT_MANDAT, selected.getDefaultMandat());

            ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().enable(SerializationFeature.INDENT_OUTPUT).build();
            byte[] content = mapper.writeValueAsBytes(json);

            FacesContext fc = FacesContext.getCurrentInstance();
            ExternalContext ec = fc.getExternalContext();
            ec.responseReset();
            ec.setResponseContentType("application/json");
            ec.setResponseContentLength(content.length);
            String filename = "oidc-" + selected.getName().replaceAll("[^a-zA-Z0-9-]", "_") + ".json";
            ec.setResponseHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
            OutputStream out = ec.getResponseOutputStream();
            out.write(content);
            out.flush();
            fc.responseComplete();
        } catch (Exception e) {
            log.error("Error downloading OIDC config as JSON", e);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Download fehlgeschlagen: " + FacesMessages.grund(e));
        }
    }

    /** Hands a value of the JSON file over if the file contains the key, even when it is {@code null}. */
    private static void uebernimm(Map<String, Object> json, String key, Consumer<Object> setter) {
        if (json.containsKey(key)) {
            setter.accept(json.get(key));
        }
    }

    @SuppressWarnings("unchecked")
    public void uploadJson(FileUploadEvent event) {
        uploadedFile = event.getFile();
        if (uploadedFile == null || uploadedFile.getSize() == 0) {
            FacesMessages.warn("Hinweis", "Keine Datei ausgewählt.");
            return;
        }
        try (InputStream is = uploadedFile.getInputStream()) {
            String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();
            Map<String, Object> json = mapper.readValue(content, Map.class);

            if (selected == null) {
                selected = new OidcConfig();
            }
            uebernimm(json, "name", v -> selected.setName((String) v));
            uebernimm(json, JSON_ENABLED, v -> selected.setEnabled(Boolean.TRUE.equals(v)));
            uebernimm(json, JSON_ISSUER_URL, v -> selected.setIssuerUrl((String) v));
            uebernimm(json, JSON_CLIENT_ID, v -> selected.setClientId((String) v));
            uebernimm(json, JSON_CLIENT_SECRET, v -> selected.setClientSecret((String) v));
            uebernimm(json, JSON_SCOPES, v -> selected.setScopes((String) v));
            uebernimm(json, JSON_USERNAME_ATTRIBUTE, v -> selected.setUsernameAttribute((String) v));
            uebernimm(json, JSON_BUTTON_LABEL, v -> selected.setButtonLabel((String) v));
            uebernimm(json, JSON_BUTTON_ICON, v -> selected.setButtonIcon((String) v));
            uebernimm(json, JSON_AUTO_CREATE_USERS, v -> selected.setAutoCreateUsers(Boolean.TRUE.equals(v)));
            uebernimm(json, JSON_DEFAULT_ROLES, v -> selected.setDefaultRoles((String) v));
            uebernimm(json, JSON_DEFAULT_MANDAT, v -> selected.setDefaultMandat((String) v));

            FacesMessages.info(FacesMessages.TITEL_ERFOLG, "JSON importiert - bitte prüfen und speichern.");
        } catch (Exception e) {
            log.error("Error uploading OIDC config JSON", e);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Import fehlgeschlagen: " + FacesMessages.grund(e));
        }
    }

    /** The password field never shows the stored secret. */
    public String getNeuesSecret() {
        return "";
    }

    /** Karte 3393: an empty field keeps the stored secret. */
    public void setNeuesSecret(String secret) {
        if (selected != null && secret != null && !secret.isBlank()) {
            selected.setClientSecret(secret);
        }
    }

    public List<String> getScopesList() {
        if (selected == null || selected.getScopes() == null || selected.getScopes().isBlank()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.asList(selected.getScopes().split(",")));
    }

    public void setScopesList(List<String> scopes) {
        if (selected != null) {
            selected.setScopes(scopes != null ? String.join(",", scopes) : "");
        }
    }
}
