/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.framework.EigeneAdresse;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import jakarta.servlet.http.HttpSession;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Karte 3448: {@code oidcconfig.html}, the sign-in providers and the login links of the instance. ROOT only.
 *
 * <p>The client secret is a parameter of its own and never part of the model, so no view can print it. While the dialog stays open
 * (error, test, import) it waits in the session of the caller, and the page only knows the random {@link Formular#vorgemerkt}.</p>
 */
@Controller
@RequestMapping("/oidcconfig.html")
@RequiredArgsConstructor
@Slf4j
public class OidcConfigSeite {

    private static final String ADRESSE = "/oidcconfig.html";
    private static final String ZUR_LISTE = "redirect:" + ADRESSE;
    private static final String MELDUNG = "meldung";
    private static final String FEHLT = "Eintrag nicht gefunden, die Liste hat sich geändert. Bitte neu laden.";
    static final String VORGEMERKT = "oidcconfig.vorgemerkt";
    private static final int JSON_MAX_BYTES = 100_000;

    // Keys of the JSON file, the same for download and upload
    private static final String JSON_NAME = "name";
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

    /** Row of the list, without the secret. */
    public record Zeile(Long id, String name, boolean aktiv, String issuer, String clientId, LocalDateTime geaendert) {
    }

    /** Fields of the dialog, without the secret. {@code vorgemerkt}: which secret waits in the session, {@code null} = none. */
    @Data
    public static class Formular {
        private Long id;
        private String name;
        private boolean enabled;
        private String issuerUrl;
        private String clientId;
        private String scopes;
        private String usernameAttribute;
        private String buttonLabel;
        private String buttonIcon;
        private boolean autoCreateUsers;
        private String defaultRoles;
        private String defaultMandat;
        private String vorgemerkt;
    }

    /** A secret that was typed or imported but is not saved yet. */
    record Vorgemerkt(String kennung, String secret) implements Serializable {
        @Override
        public String toString() {
            return "Vorgemerkt[***]";
        }
    }

    private final OidcConfigService service;
    private final PlaintextSecurity security;
    private final Tabellen tabellen;
    /** Karte 3388: the last active provider stays while OpenID Connect is the only way in. */
    private final ObjectProvider<AnmeldeWege> anmeldeWege;
    private final ObjectProvider<EigeneAdresse> eigeneAdresse;
    private final Tabelle<Zeile> tabelle = new Tabelle<>("oidcconfig", PagingVorgabe.aus(),
            Spalte.<Zeile>wert(new TableColumn("name", "Name", 160), Zeile::name),
            Spalte.<Zeile>wert(new TableColumn("aktiv", "Aktiv", 60), Zeile::aktiv).eigeneZelle(),
            Spalte.<Zeile>wert(new TableColumn("issuer", "Issuer URL", 320), Zeile::issuer),
            Spalte.<Zeile>wert(new TableColumn("client", "Client ID", 150), Zeile::clientId),
            Spalte.<Zeile>wert(new TableColumn("geaendert", "Letzte Änderung", 110), Zeile::geaendert).eigeneZelle(),
            Spalte.<Zeile>knopf(TableColumn.knopfSpalte("bearbeiten", 44, "Bearbeiten", true)));

    /** The parameters belong to «Login-Links erstellen» (Karte 2608); empty = not part of the link. */
    @GetMapping
    String liste(@RequestParam(defaultValue = "") String modus, @RequestParam(defaultValue = "") String idp,
                 @RequestParam(defaultValue = "") String theme, @RequestParam(defaultValue = "") String sprache, Model model, HttpSession sitzung) {
        zeige(model, modus, idp, theme, sprache);
        sitzung.removeAttribute(VORGEMERKT);
        return "oidc/oidcconfig";
    }

    @GetMapping(params = "aktion=neu")
    String neu(Model model, HttpSession sitzung) {
        pruefe();
        return dialog(formular(new OidcConfig()), null, null, model, sitzung);
    }

    @GetMapping(params = "aktion=bearbeiten")
    String bearbeiten(@RequestParam Long id, Model model, HttpSession sitzung, RedirectAttributes ziel) {
        Optional<OidcConfig> c = sichtbar(id);
        return c.isEmpty() ? zurueck(Meldung.fehler(FEHLT, null), ziel) : dialog(formular(c.get()), null, null, model, sitzung);
    }

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        pruefe();
        tabellen.aendere(tabelle, werte, ziel);
        return ZUR_LISTE;
    }

    /** An empty secret keeps the stored one (Karte 3393). */
    @PostMapping(params = "aktion=speichern")
    String speichern(@ModelAttribute("formular") Formular f, @RequestParam(defaultValue = "") String neuesSecret, Model model,
                     HttpSession sitzung, RedirectAttributes ziel) {
        Optional<OidcConfig> c = f.getId() == null ? neueConfig() : sichtbar(f.getId());
        if (c.isEmpty()) {
            return zurueck(Meldung.fehler(FEHLT, null), ziel);
        }
        String secret = secret(f, neuesSecret, sitzung);
        Meldung fehler = pflicht(f, neuesSecret, secret);
        if (fehler == null) {
            fehler = letzterAnbieter(f.getId(), f.isEnabled());
        }
        if (fehler != null) {
            return dialog(f, secret, fehler, model, sitzung);
        }
        try {
            service.save(uebertrage(f, secret, c.get()));
        } catch (RuntimeException e) {
            log.warn("OIDC config not saved: {}", e.getClass().getName()); // the message of the database may contain the row
            return dialog(f, secret, Meldung.fehler("Nicht gespeichert. Bitte die Eingaben prüfen.", null), model, sitzung);
        }
        return zurueck(Meldung.info("OIDC-Konfiguration gespeichert."), ziel);
    }

    /** Tests what stands in the form, saved or not. Only the address is needed for it. */
    @PostMapping(params = "aktion=testen")
    String testen(@ModelAttribute("formular") Formular f, @RequestParam(defaultValue = "") String neuesSecret, Model model, HttpSession sitzung) {
        pruefe();
        String secret = secret(f, neuesSecret, sitzung);
        Meldung meldung = pflicht(f, neuesSecret, secret);
        if (meldung == null) {
            OidcConfig probe = new OidcConfig();
            probe.setIssuerUrl(f.getIssuerUrl());
            String ergebnis = service.testConnection(probe);
            meldung = "OK".equals(ergebnis) ? Meldung.info("Verbindung erfolgreich", ergebnis) : Meldung.fehler("Verbindung fehlgeschlagen", ergebnis);
        }
        return dialog(f, secret, meldung, model, sitzung);
    }

    /** Fills the form from a file, nothing is saved yet. */
    @PostMapping(params = "aktion=import")
    String importieren(@ModelAttribute("formular") Formular f, @RequestParam(defaultValue = "") String neuesSecret,
                       @RequestParam(required = false) MultipartFile datei, Model model, HttpSession sitzung) {
        pruefe();
        String secret = secret(f, neuesSecret, sitzung);
        if (datei == null || datei.isEmpty()) {
            return dialog(f, secret, Meldung.fehler("Keine Datei ausgewählt.", null), model, sitzung);
        }
        String dateiname = datei.getOriginalFilename() == null ? "" : datei.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!dateiname.endsWith(".json") || datei.getSize() > JSON_MAX_BYTES) {
            return dialog(f, secret, Meldung.fehler("Nur JSON-Dateien bis 100 KB.", null), model, sitzung);
        }
        try {
            Map<?, ?> json = JsonMapper.builderWithJackson2Defaults().build().readValue(datei.getBytes(), Map.class);
            uebernimm(json, JSON_NAME, v -> f.setName((String) v));
            uebernimm(json, JSON_ENABLED, v -> f.setEnabled(Boolean.TRUE.equals(v)));
            uebernimm(json, JSON_ISSUER_URL, v -> f.setIssuerUrl((String) v));
            uebernimm(json, JSON_CLIENT_ID, v -> f.setClientId((String) v));
            uebernimm(json, JSON_SCOPES, v -> f.setScopes((String) v));
            uebernimm(json, JSON_USERNAME_ATTRIBUTE, v -> f.setUsernameAttribute((String) v));
            uebernimm(json, JSON_BUTTON_LABEL, v -> f.setButtonLabel((String) v));
            uebernimm(json, JSON_BUTTON_ICON, v -> f.setButtonIcon((String) v));
            uebernimm(json, JSON_AUTO_CREATE_USERS, v -> f.setAutoCreateUsers(Boolean.TRUE.equals(v)));
            uebernimm(json, JSON_DEFAULT_ROLES, v -> f.setDefaultRoles((String) v));
            uebernimm(json, JSON_DEFAULT_MANDAT, v -> f.setDefaultMandat((String) v));
            if (json.get(JSON_CLIENT_SECRET) instanceof String s) {
                secret = s; // an empty one makes it a public client
            }
        } catch (Exception e) {
            log.warn("OIDC import failed: {}", e.getClass().getName()); // the message of the parser may quote the file
            return dialog(f, secret, Meldung.fehler("Import fehlgeschlagen: Die Datei passt nicht.", null), model, sitzung);
        }
        return dialog(f, secret, Meldung.info("JSON importiert - bitte prüfen und speichern."), model, sitzung);
    }

    @PostMapping(params = "aktion=loeschen")
    String loeschen(@RequestParam Long id, RedirectAttributes ziel) {
        Optional<OidcConfig> c = sichtbar(id);
        Meldung meldung = c.isEmpty() ? Meldung.fehler(FEHLT, null) : letzterAnbieter(id, false);
        if (meldung == null) {
            service.delete(c.get());
            meldung = Meldung.info("OIDC-Konfiguration gelöscht.");
        }
        return zurueck(meldung, ziel);
    }

    @PostMapping(params = "aktion=download")
    ResponseEntity<byte[]> download(@RequestParam Long id) {
        OidcConfig c = sichtbar(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Map<String, Object> json = new LinkedHashMap<>();
        json.put(JSON_NAME, c.getName());
        json.put(JSON_ENABLED, c.isEnabled());
        json.put(JSON_ISSUER_URL, c.getIssuerUrl());
        json.put(JSON_CLIENT_ID, c.getClientId());
        json.put(JSON_CLIENT_SECRET, c.getClientSecret());
        json.put(JSON_SCOPES, c.getScopes());
        json.put(JSON_USERNAME_ATTRIBUTE, c.getUsernameAttribute());
        json.put(JSON_BUTTON_LABEL, c.getButtonLabel());
        json.put(JSON_BUTTON_ICON, c.getButtonIcon());
        json.put(JSON_AUTO_CREATE_USERS, c.isAutoCreateUsers());
        json.put(JSON_DEFAULT_ROLES, c.getDefaultRoles());
        json.put(JSON_DEFAULT_MANDAT, c.getDefaultMandat());
        String datei = "oidc-" + c.getName().replaceAll("[^a-zA-Z0-9-]", "_") + ".json";
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(datei).build().toString())
                .body(JsonMapper.builderWithJackson2Defaults().enable(SerializationFeature.INDENT_OUTPUT).build().writeValueAsBytes(json));
    }

    // ---------- helpers ----------

    private void zeige(Model model, String modus, String idp, String theme, String sprache) {
        EigeneAdresse eigene = eigeneAdresse.getIfAvailable();
        // Karte 1068: never the address of the request; without app.ownhost the link stays relative
        String link = LoginLink.link(eigene == null ? "" : eigene.basis(""), modus, idp.strip().toLowerCase(Locale.ROOT), theme, sprache);
        List<Zeile> zeilen = alle().stream().map(c -> new Zeile(c.getId(), c.getName(), c.isEnabled(), c.getIssuerUrl(), c.getClientId(),
                c.getLastModifiedDate())).toList();
        model.addAttribute("adresse", ADRESSE).addAttribute("leer", zeilen.isEmpty()).addAttribute("tabelle", tabellen.sicht(tabelle, zeilen))
                .addAttribute("modus", modus).addAttribute("idp", idp).addAttribute("theme", theme).addAttribute("sprache", sprache)
                .addAttribute("loginLink", link);
    }

    /** @param secret not saved yet, {@code null} = the stored one stays */
    private String dialog(Formular f, String secret, Meldung hinweis, Model model, HttpSession sitzung) {
        f.setVorgemerkt(secret == null ? null : UUID.randomUUID().toString());
        if (secret == null) {
            sitzung.removeAttribute(VORGEMERKT);
        } else {
            sitzung.setAttribute(VORGEMERKT, new Vorgemerkt(f.getVorgemerkt(), secret));
        }
        boolean gesetzt = secret == null
                ? f.getId() != null && sichtbar(f.getId()).map(c -> c.getClientSecret() != null && !c.getClientSecret().isEmpty()).orElse(false)
                : !secret.isEmpty();
        Set<String> attribute = new LinkedHashSet<>(List.of("email", "preferred_username", "sub"));
        if (f.getUsernameAttribute() != null && !f.getUsernameAttribute().isBlank()) {
            attribute.add(f.getUsernameAttribute()); // an imported one must survive saving
        }
        zeige(model, "", "", "", "");
        model.addAttribute("formular", f).addAttribute("hinweis", hinweis).addAttribute("secretGesetzt", gesetzt)
                .addAttribute("attribute", attribute);
        return "oidc/oidcconfig";
    }

    private static String zurueck(Meldung meldung, RedirectAttributes ziel) {
        ziel.addFlashAttribute(MELDUNG, meldung);
        return ZUR_LISTE;
    }

    /** The typed secret, else the one waiting in the session, else {@code null} for the stored one. */
    private static String secret(Formular f, String neu, HttpSession sitzung) {
        if (!neu.isBlank()) {
            return neu;
        }
        return sitzung.getAttribute(VORGEMERKT) instanceof Vorgemerkt v && v.kennung().equals(f.getVorgemerkt()) ? v.secret() : null;
    }

    private static Meldung pflicht(Formular f, String neu, String secret) {
        if (leer(f.getName())) {
            return Meldung.fehler("Name ist erforderlich", null);
        }
        if (leer(f.getIssuerUrl())) {
            return Meldung.fehler("Issuer-URL ist erforderlich", null);
        }
        if (leer(f.getClientId())) {
            return Meldung.fehler("Client-ID ist erforderlich", null);
        }
        // another tab or a new session took it away: say so instead of quietly keeping the old one
        return !leer(f.getVorgemerkt()) && neu.isBlank() && secret == null
                ? Meldung.fehler("Das neue Secret ist nicht mehr da. Bitte nochmals eingeben.", null) : null;
    }

    private static boolean leer(String s) {
        return s == null || s.isBlank();
    }

    /** Karte 3388. @param bleibt this one counts as active after the change */
    private Meldung letzterAnbieter(Long id, boolean bleibt) {
        AnmeldeWege wege = anmeldeWege.getIfAvailable();
        if (wege == null) {
            return null;
        }
        long andere = service.getActiveConfigs().stream().filter(c -> id == null || !id.equals(c.getId())).count();
        try {
            wege.pruefeAnbieter((int) andere + (bleibt ? 1 : 0));
            return null;
        } catch (IllegalStateException e) {
            return Meldung.fehler("Fehler", FacesMessages.grund(e));
        }
    }

    /** Hands a value of the JSON file over if the file contains the key, even when it is {@code null}. */
    private static void uebernimm(Map<?, ?> json, String key, Consumer<Object> setter) {
        if (json.containsKey(key)) {
            setter.accept(json.get(key));
        }
    }

    private static Formular formular(OidcConfig c) {
        Formular f = new Formular();
        f.setId(c.getId());
        f.setName(c.getName());
        f.setEnabled(c.isEnabled());
        f.setIssuerUrl(c.getIssuerUrl());
        f.setClientId(c.getClientId());
        f.setScopes(c.getScopes());
        f.setUsernameAttribute(c.getUsernameAttribute());
        f.setButtonLabel(c.getButtonLabel());
        f.setButtonIcon(c.getButtonIcon());
        f.setAutoCreateUsers(c.isAutoCreateUsers());
        f.setDefaultRoles(c.getDefaultRoles());
        f.setDefaultMandat(c.getDefaultMandat());
        return f;
    }

    private static OidcConfig uebertrage(Formular f, String secret, OidcConfig c) {
        c.setName(f.getName());
        c.setEnabled(f.isEnabled());
        c.setIssuerUrl(f.getIssuerUrl());
        c.setClientId(f.getClientId());
        if (secret != null) {
            c.setClientSecret(secret);
        }
        c.setScopes(f.getScopes() == null ? "" : Arrays.stream(f.getScopes().split("[,\\s]+")).filter(s -> !s.isEmpty()).collect(Collectors.joining(",")));
        c.setUsernameAttribute(f.getUsernameAttribute());
        c.setButtonLabel(f.getButtonLabel());
        c.setButtonIcon(f.getButtonIcon());
        c.setAutoCreateUsers(f.isAutoCreateUsers());
        c.setDefaultRoles(f.getDefaultRoles());
        c.setDefaultMandat(f.getDefaultMandat());
        return c;
    }

    private Optional<OidcConfig> neueConfig() {
        pruefe();
        return Optional.of(new OidcConfig());
    }

    private Optional<OidcConfig> sichtbar(Long id) {
        return alle().stream().filter(c -> id.equals(c.getId())).findFirst();
    }

    /** Checked here as well, not only by the rules for the address. */
    private List<OidcConfig> alle() {
        pruefe();
        return service.findAll();
    }

    private void pruefe() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
