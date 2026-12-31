/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import ch.plaintext.secrets.SecretWriter;
import ch.plaintext.settings.SettingsKeys;
import ch.plaintext.settings.entity.Setting;
import ch.plaintext.settings.service.Geheim;
import ch.plaintext.settings.service.ModulVorgaben;
import ch.plaintext.settings.service.SettingsServiceImpl;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Section «Erweitert» of the page {@link SetupSeite}: every key of the active tenant and of «global» (Karte 1063: a value that
 * works must be findable). A value that is a secret ({@link Geheim}) never leaves this class.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class Schluessel {

    static final List<String> TYPEN = List.of("STRING", "INTEGER", "BOOLEAN", "DATE", "LIST");
    private static final String SUCHE = Schluessel.class.getName() + ".suche";
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9-]*");
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm").withResolverStyle(ResolverStyle.STRICT);
    private static final String NEU_LADEN = "Dieser Eintrag wurde inzwischen geändert oder gelöscht. Bitte neu öffnen.";

    /** A row as the page may see it: {@code wert} is empty for a secret, {@code gesetzt} says whether there is one. */
    record Zeile(String key, String mandat, String wert, boolean geheim, boolean gesetzt, String typ, int ebene, String gruppe, boolean vorgabe,
                 LocalDateTime geaendert, String beschreibung) {

        public boolean global() {
            return SettingsKeys.MANDAT_GLOBAL.equals(mandat);
        }

        public String id() {
            return mandat + "|" + key;
        }
    }

    /**
     * The dialog.
     *
     * @param id    entry that is edited ({@code mandat|key}), empty for a new one
     * @param stand its last change as the dialog showed it
     * @param an    value of a BOOLEAN, {@code datum} of a DATE, {@code zahl} of an INTEGER, {@code wert} of the others
     * @param leeren a secret is emptied on purpose; an empty field alone keeps it
     */
    record Eingabe(String id, String stand, String key, String mandat, String typ, String wert, String zahl, Boolean an, String datum,
                   String beschreibung, Boolean leeren) {

        /** A box without a tick is not sent at all, and a {@code boolean} would refuse that. */
        Eingabe {
            an = Boolean.TRUE.equals(an);
            leeren = Boolean.TRUE.equals(leeren);
        }

        public boolean neu() {
            return id == null || id.isEmpty();
        }

        public boolean geheim() {
            return Geheim.ist(key, null);
        }

        Eingabe ohneGeheimnis() {
            return geheim() ? new Eingabe(id, stand, key, mandat, typ, "", "", an, "", beschreibung, leeren) : this;
        }
    }

    private static final Tabelle<Zeile> TABELLE = new Tabelle<>("einstellungen", PagingVorgabe.unten(20),
            Spalte.wert(new TableColumn("schluessel", "Schlüssel", 280), Zeile::key).mitFilter(Filter.TEXT).eigeneZelle(),
            Spalte.wert(new TableColumn("wert", "Wert", 260), Zeile::wert).eigeneZelle(),
            Spalte.wert(new TableColumn("typ", "Typ", 100), Zeile::typ).mitFilter(Filter.AUSWAHL),
            Spalte.wert(new TableColumn("mandat", "Mandat", 140), Zeile::mandat).mitFilter(Filter.AUSWAHL).eigeneZelle(),
            Spalte.wert(new TableColumn("gruppe", "Gruppe", 120), Zeile::gruppe).mitFilter(Filter.AUSWAHL),
            Spalte.wert(new TableColumn("ebene", "Ebene", 90), Zeile::ebene).nichtAmTelefon(),
            Spalte.wert(new TableColumn("geaendert", "Letzte Änderung", 160), Zeile::geaendert).eigeneZelle(),
            Spalte.wert(new TableColumn("beschreibung", "Beschreibung", 240), Zeile::beschreibung).nichtAmTelefon());

    private final SettingsServiceImpl service;
    private final PlaintextSecurity security;
    private final ModulVorgaben vorgaben;
    /** Karte 2425 PR C: writes only; missing without a secret store. */
    private final ObjectProvider<SecretWriter> schreiber;
    private final Tabellen tabellen;
    private final HttpServletRequest anfrage;

    // ── Show ────────────────────────────────────────────────────────────────────────────────────────

    void zeige(String id, boolean neu, Model model) {
        String suche = suche();
        List<Setting> alle = eintraege();
        model.addAttribute("schluessel", tabellen.sicht(TABELLE, alle.stream().map(this::zeile).filter(z -> passt(z, suche)).toList()))
                .addAttribute("suche", suche).addAttribute("typen", TYPEN).addAttribute("mandate", mandate());
        if (!model.containsAttribute("eingabe")) {
            if (neu) {
                model.addAttribute("eingabe", new Eingabe("", "", "", security.getMandat(), "STRING", "", "", false, "", "", false));
            } else if (id != null) {
                alle.stream().filter(s -> id.equals(id(s))).findFirst().ifPresent(s -> model.addAttribute("eingabe", eingabe(s)));
            }
        }
        if (model.getAttribute("eingabe") instanceof Eingabe e) {
            model.addAttribute("verborgen", verborgen(e));
        }
    }

    private List<Setting> eintraege() {
        List<Setting> alle = new ArrayList<>(service.getAllSettings(security.getMandat()));
        if (!SettingsKeys.MANDAT_GLOBAL.equals(security.getMandat())) {
            alle.addAll(service.getAllSettings(SettingsKeys.MANDAT_GLOBAL));
        }
        return alle;
    }

    /** «global» first: who wants a value for everybody does not look for it at the end of a list of tenants. */
    private List<String> mandate() {
        return Stream.concat(Stream.of(SettingsKeys.MANDAT_GLOBAL),
                security.getAllMandate().stream().filter(m -> !SettingsKeys.MANDAT_GLOBAL.equals(m)).sorted()).toList();
    }

    private Zeile zeile(Setting s) {
        boolean geheim = Geheim.ist(s.getKey(), s.getValue());
        return new Zeile(s.getKey(), s.getMandat(), geheim ? "" : s.getValue(), geheim, geheim && !leer(s.getValue()), s.getValueType(), s.getLevel(),
                vorgaben.gruppe(s.getKey()), vorgaben.istVorgabe(s.getKey()), s.getLastModifiedDate(), s.getDescription());
    }

    private static boolean passt(Zeile z, String suche) {
        String t = suche.toLowerCase(Locale.ROOT);
        return Stream.of(z.key(), z.wert(), z.beschreibung()).anyMatch(w -> w != null && w.toLowerCase(Locale.ROOT).contains(t));
    }

    private static Eingabe eingabe(Setting s) {
        boolean geheim = Geheim.ist(s.getKey(), s.getValue());
        String wert = geheim || s.getValue() == null ? "" : s.getValue();
        return new Eingabe(id(s), stand(s), s.getKey(), s.getMandat(), s.getValueType(), wert, wert, Boolean.parseBoolean(wert), datum(wert),
                Objects.toString(s.getDescription(), ""), false);
    }

    /** Whether the dialog hides the value; {@code true} also for an entry somebody else deleted meanwhile. */
    private boolean verborgen(Eingabe e) {
        return !e.neu() && eintraege().stream().filter(s -> e.id().equals(id(s))).findFirst().map(s -> Geheim.ist(s.getKey(), s.getValue())).orElse(e.geheim());
    }

    private static String id(Setting s) {
        return s.getMandat() + "|" + s.getKey();
    }

    private static String stand(Setting s) {
        return String.valueOf(s.getLastModifiedDate());
    }

    private static String datum(String wert) {
        try {
            return DATUM.format(LocalDateTime.parse(wert));
        } catch (DateTimeParseException e) {
            return "";
        }
    }

    // ── Table and search: the session, never an address ─────────────────────────────────────────────

    void richteEin(MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(TABELLE, werte, ziel);
    }

    void suche(String text) {
        anfrage.getSession().setAttribute(SUCHE, text.strip());
    }

    private String suche() {
        return Objects.toString(anfrage.getSession().getAttribute(SUCHE), "");
    }

    // ── Change ──────────────────────────────────────────────────────────────────────────────────────

    void speichere(Eingabe e) {
        nurRoot();
        Setting alt = e.neu() ? null : eintraege().stream().filter(s -> e.id().equals(id(s))).findFirst()
                .filter(s -> stand(s).equals(e.stand())).orElseThrow(() -> new IllegalStateException(NEU_LADEN));
        String key = alt == null ? text(e.key()) : alt.getKey();
        String mandat = text(e.mandat());
        if (key.isEmpty()) {
            throw new IllegalStateException("Schlüssel ist erforderlich");
        }
        if (mandat.isEmpty()) {
            throw new IllegalStateException("Mandat ist erforderlich");
        }
        if (!TYPEN.contains(e.typ())) {
            throw new IllegalStateException("Diese Auswahl gibt es nicht.");
        }
        boolean dieselbe = alt != null && alt.getMandat().equals(mandat);
        if (!dieselbe && service.exists(key, mandat)) {
            throw new IllegalStateException("Diesen Schlüssel gibt es in diesem Mandat schon. Bitte den Eintrag bearbeiten.");
        }
        String wert = alt == null ? wert(e) : wert(e, alt);
        String beschreibung = zeilen(e.beschreibung());
        if (dieselbe && Objects.equals(wert, alt.getValue()) && e.typ().equals(alt.getValueType())
                && beschreibung.equals(Objects.toString(alt.getDescription(), ""))) {
            return;
        }
        service.setSetting(key, mandat, wert, e.typ(), beschreibung);
    }

    /** An untouched field keeps the stored value as it is, also one the field cannot show (a DATE that is none). */
    private static String wert(Eingabe e, Setting alt) {
        if (Geheim.ist(alt.getKey(), alt.getValue())) {
            return e.leeren() ? "" : leer(e.wert()) ? alt.getValue() : zeilen(e.wert());
        }
        Eingabe vorher = eingabe(alt);
        boolean gleich = e.typ().equals(alt.getValueType()) && switch (e.typ()) {
            case "INTEGER" -> text(e.zahl()).equals(vorher.zahl().strip());
            case "BOOLEAN" -> e.an().equals(vorher.an());
            case "DATE" -> text(e.datum()).equals(vorher.datum());
            default -> zeilen(e.wert()).equals(zeilen(vorher.wert()));
        };
        return gleich ? alt.getValue() : wert(e);
    }

    private static String wert(Eingabe e) {
        return switch (e.typ()) {
            case "INTEGER" -> text(e.zahl());
            case "BOOLEAN" -> String.valueOf(e.an());
            case "DATE" -> iso(text(e.datum()));
            default -> zeilen(e.wert());
        };
    }

    private static String iso(String datum) {
        try {
            return datum.isEmpty() ? "" : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(LocalDateTime.parse(datum, DATUM));
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("Bitte Datum und Zeit als TT.MM.JJJJ HH:MM eingeben.");
        }
    }

    void loesche(String key, String mandat) {
        nurRoot();
        if (eintraege().stream().noneMatch(s -> s.getKey().equals(key) && s.getMandat().equals(mandat))) {
            throw new IllegalStateException(NEU_LADEN);
        }
        service.deleteSetting(key, mandat);
    }

    /**
     * Karte 2425 PR C: puts a secret of a storage into the secret store as {@code speicher.<name>.<field>} and the reference
     * {@code …-secret} into the settings. A storage can use only secrets of that name, never a foreign one.
     *
     * @return the name of the secret
     */
    String setzeGeheimnis(String speicher, String feld, String geheimnis) {
        nurRoot();
        String n = text(speicher);
        String f = text(feld);
        if (!NAME.matcher(n).matches() || !NAME.matcher(f).matches()) {
            throw new IllegalStateException("Speicher und Feld: nur a-z, 0-9 und '-'");
        }
        if (geheimnis.isEmpty()) {
            throw new IllegalStateException("Kein Wert angegeben");
        }
        SecretWriter ablage = schreiber.getIfAvailable();
        if (ablage == null) {
            throw new IllegalStateException("Kein Secret-Store in dieser Anwendung");
        }
        String secret = "speicher." + n + "." + f;
        try {
            ablage.store(secret, geheimnis, "Karte 2425: Geheimnis des Speichers «" + n + "» (nur schreiben)");
            service.setSetting(secret + "-secret", SettingsKeys.MANDAT_GLOBAL, secret, "STRING", "Karte 2425: Verweis auf das Geheimnis im Secret-Store");
        } catch (RuntimeException e) {
            log.warn("Settings: Geheimnis {} nicht gesetzt: {}", secret, e.getClass().getSimpleName());
            throw new IllegalStateException("Geheimnis nicht gespeichert");
        }
        log.info("Settings: Geheimnis {} für Speicher {} gesetzt (Wert nicht protokolliert)", secret, n);
        return secret;
    }

    private void nurRoot() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new AccessDeniedException("Nur ROOT darf das ändern");
        }
    }

    private static boolean leer(String s) {
        return s == null || s.isEmpty();
    }

    private static String text(String s) {
        return s == null ? "" : s.strip();
    }

    /** A browser sends {@code \r\n}. */
    private static String zeilen(String s) {
        return s == null ? "" : s.replace("\r\n", "\n");
    }
}
