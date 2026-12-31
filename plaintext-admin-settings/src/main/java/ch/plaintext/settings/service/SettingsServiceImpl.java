/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.service;

import ch.plaintext.security.Geheim;
import ch.plaintext.modules.ModulApiUmsetzung;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.framework.EigeneAdresse;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import ch.plaintext.settings.entity.Setting;
import ch.plaintext.settings.repository.SettingRepository;
import jakarta.inject.Named;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Named("settingsService")
@Slf4j
@ModulApiUmsetzung(beschreibung = "Reads settings with dotted keys per tenant, falling back to the global value.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.KEINE,
        hinweise = {"Without a tenant in the context the global value applies", "Unreadable numbers yield null and a warning in the log"},
        beispiele = {"getInt(\"mail.sync.minuten\", mandat)"})
public class SettingsServiceImpl implements ISettingsService {

    private final SettingRepository repository;
    private final PlaintextSecurity security;

    public SettingsServiceImpl(SettingRepository repository, PlaintextSecurity security) {
        this.repository = repository;
        this.security = security;
    }

    /** Karte 2390: Aenderungen melden ({@link EinstellungGeaendert}), z. B. fuer den Modul-Zugriff ohne Neustart. */
    private org.springframework.context.ApplicationEventPublisher ereignisse;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setEreignisse(org.springframework.context.ApplicationEventPublisher ereignisse) {
        this.ereignisse = ereignisse;
    }

    /**
     * Karte 3425: every way of writing ends here (page, general settings, MCP, modules). The address decides for which host
     * passkeys sign in, so only ROOT sets it, for the whole application, and only a public one.
     */
    private void pruefePasskeyAdresse(String key, String mandat, String neu) {
        if (!SettingsKeys.LOGIN_PASSKEY_ADRESSE.equals(key)) {
            return;
        }
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new IllegalStateException("Nur ROOT darf das ändern");
        }
        if (neu != null && (!SettingsKeys.MANDAT_GLOBAL.equals(mandat) || !neu.equals(EigeneAdresse.oeffentlich(neu)))) {
            throw new IllegalStateException("Die Adresse für Passkeys gilt nur im Mandat «global» und als öffentliche Adresse mit https, ohne Pfad.");
        }
    }

    private void melden(String key, String mandat, String alt, String neu) {
        if (ereignisse != null) {
            ereignisse.publishEvent(new EinstellungGeaendert(key, mandat, alt, neu));
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p><b>Mit globalem Rueckfall (Karte 1063).</b> Findet sich zu diesem Mandanten nichts, gilt
     * der Eintrag unter {@link SettingsKeys#MANDAT_GLOBAL} — „ein scope global, gleich wie bei
     * Cron, welcher fuer alle mandate gelten kann" (Daniel, 05.09.2026). Der mandantenspezifische
     * Wert hat immer Vorrang; global ist die gemeinsame Vorgabe, nicht die Uebersteuerung.
     */
    @Override
    public String getString(String key, String mandat) {
        String wert = repository.findByKeyAndMandat(key, mandat)
                .map(Setting::getValue)
                .orElse(null);
        if (wert == null && !SettingsKeys.MANDAT_GLOBAL.equals(mandat)) {
            wert = repository.findByKeyAndMandat(key, SettingsKeys.MANDAT_GLOBAL)
                    .map(Setting::getValue)
                    .orElse(null);
        }
        return wert;
    }

    /**
     * {@inheritDoc}
     *
     * <p><b>Ohne Mandanten im Kontext wird global gelesen (Karte 1063)</b>, statt wie bisher zu
     * werfen. Genau dieser Fall ist der Grund fuer den globalen Geltungsbereich: Cron-Laeufe und
     * Mailversand haben keinen angemeldeten Benutzer, und {@code EigeneAdresse} rief hier bisher
     * ins Leere — der Aufruf endete in einer {@code IllegalStateException}, die dort stillschweigend
     * geschluckt wurde. Ein <b>ungueltiger</b> Mandant (etwa {@code ERROR}) bleibt ein Fehler.
     */
    @Override
    public String getString(String key) {
        String mandat = mandatOderGlobal();
        return getString(key, mandat);
    }

    @Override
    public Integer getInt(String key, String mandat) {
        String value = getString(key, mandat);
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            log.warn("Cannot parse int value for key={}, mandat={}, value={}", key, mandat, Geheim.ist(key, null) ? "(verborgen)" : value);
            return null;
        }
    }

    @Override
    public Integer getInt(String key) {
        return getInt(key, mandatOderGlobal());
    }

    @Override
    @SuppressWarnings("java:S2447") // null = not set, as getString and getInt; callers fall back to their default
    public Boolean getBoolean(String key, String mandat) {
        String value = getString(key, mandat);
        if (value == null) {
            return null;
        }
        return Boolean.parseBoolean(value);
    }

    @Override
    public Boolean getBoolean(String key) {
        return getBoolean(key, mandatOderGlobal());
    }

    @Override
    public LocalDateTime getDate(String key, String mandat) {
        String value = getString(key, mandat);
        if (value == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (Exception e) {
            log.warn("Cannot parse date value for key={}, mandat={}, value={}", key, mandat, Geheim.ist(key, null) ? "(verborgen)" : value);
            return null;
        }
    }

    @Override
    public LocalDateTime getDate(String key) {
        return getDate(key, mandatOderGlobal());
    }

    @Override
    public List<String> getList(String key, String mandat) {
        String value = getString(key, mandat);
        if (value == null || value.trim().isEmpty()) {
            return new ArrayList<>();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    @Override
    public List<String> getList(String key) {
        return getList(key, mandatOderGlobal());
    }

    @Override
    @Transactional
    public void setSetting(String key, String mandat, String value, String valueType, String description) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("Key cannot be null or empty");
        }
        if (mandat == null || mandat.trim().isEmpty()) {
            throw new IllegalArgumentException("Mandat cannot be null or empty");
        }

        pruefePasskeyAdresse(key, mandat, value);
        Setting setting = repository.findByKeyAndMandat(key, mandat)
                .orElse(new Setting());
        String alt = setting.getValue();

        setting.setKey(key);
        setting.setMandat(mandat);
        setting.setValue(value);
        setting.setValueType(valueType != null ? valueType : "STRING");
        setting.setDescription(description);

        repository.save(setting);
        log.info("Saved setting: key={}, mandat={}", key, mandat);
        melden(key, mandat, alt, value);
    }

    @Override
    @Transactional
    public void setSetting(String key, String value, String valueType, String description) {
        setSetting(key, getCurrentMandat(), value, valueType, description);
    }

    @Override
    @Transactional
    public void deleteSetting(String key, String mandat) {
        pruefePasskeyAdresse(key, mandat, null);
        String alt = repository.findByKeyAndMandat(key, mandat).map(Setting::getValue).orElse(null);
        repository.deleteByKeyAndMandat(key, mandat);
        log.info("Deleted setting: key={}, mandat={}", key, mandat);
        melden(key, mandat, alt, null);
    }

    @Override
    public boolean exists(String key, String mandat) {
        return repository.existsByKeyAndMandat(key, mandat);
    }

    @Override
    public List<String> getAllKeys(String mandat) {
        return repository.findAllKeysByMandat(mandat);
    }

    @Override
    public List<String> getChildKeys(String parentKey, String mandat) {
        String keyPrefix = parentKey + ".%";
        return repository.findByKeyPrefixAndMandat(keyPrefix, mandat)
                .stream()
                .map(Setting::getKey)
                .collect(Collectors.toList());
    }

    public List<Setting> getAllSettings(String mandat) {
        return repository.findByMandatOrderByKeyAsc(mandat);
    }

    public List<Setting> getAllSettingsForCurrentUser() {
        return getAllSettings(getCurrentMandat());
    }

    /**
     * Der Mandant des Kontextes, oder {@link SettingsKeys#MANDAT_GLOBAL}, wenn keiner angemeldet
     * ist. Nur fuer <b>Lese</b>-Zugriffe: Geschrieben wird nie ohne echten Mandanten.
     */
    private String mandatOderGlobal() {
        String mandat = security.getMandat();
        if (mandat == null || "NO_AUTH".equals(mandat) || "NO_USER".equals(mandat)) {
            return SettingsKeys.MANDAT_GLOBAL;
        }
        if ("ERROR".equals(mandat)) {
            throw new IllegalStateException("Cannot access settings - invalid mandat: " + mandat);
        }
        return mandat;
    }

    private String getCurrentMandat() {
        String mandat = security.getMandat();
        if (mandat == null || "NO_AUTH".equals(mandat) || "NO_USER".equals(mandat) || "ERROR".equals(mandat)) {
            throw new IllegalStateException("Cannot access settings - invalid mandat: " + mandat);
        }
        return mandat;
    }
}
