/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.service;

import ch.plaintext.modules.ModulApiUmsetzung;

import ch.plaintext.I18nProvider;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.i18n.repository.I18nTranslationRepository;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import jakarta.annotation.PostConstruct;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * I18n translation service implementing the I18nProvider interface.
 * Provides caching, DB lookup, and fallback to the default label.
 */
@Service
@Slf4j
@ModulApiUmsetzung(beschreibung = "Translates UI texts from the translation table, cached in memory; missing entries fall back to the German default text.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.INTERN,
        hinweise = {"Texts from the seed files follow the files at startup, texts maintained by hand stay", "Whether texts are translated is a per-tenant setting"},
        beispiele = {"translate(\"Speichern\", \"en\") -> Save"})
public class I18nService implements I18nProvider {

    private final I18nTranslationRepository repository;

    @Autowired(required = false)
    private ISettingsService settingsService;

    private UserPrefsSimpleStorage userPreferences;

    /**
     * Cache: key = "defaultLabel::languageCode", value = what the user sees.
     */
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    private final I18nSeedImporter seedImporter;

    public I18nService(I18nTranslationRepository repository, I18nSeedImporter seedImporter) {
        this.repository = repository;
        this.seedImporter = seedImporter;
    }

    @PostConstruct
    public void init() {
        importSeedTranslations();
        loadCache();
    }

    private void loadCache() {
        cache.clear();
        List<I18nTranslation> all = repository.findAll();
        for (I18nTranslation t : all) {
            cache.put(cacheKey(t.getDefaultLabel(), t.getLanguageCode()), shown(t.getDefaultLabel(), t.getTranslatedText()));
        }
        log.info("I18n cache loaded with {} translations", all.size());
    }

    /** Search pattern of the seed importer — {@code PlaintextI18nSeedTest} (plaintext-root-archtests) checks the same files. */
    public static final String SEED_PATTERN = "classpath*:i18n/*.csv";

    /** Brings the seed files into the table, at startup before the cache is loaded ({@link I18nSeedImporter}). */
    public void importSeedTranslations() {
        try {
            importSeedsWithRetry();
        } catch (Exception e) {
            log.warn("Error importing i18n seed translations: {}", e.getMessage());
        }
    }

    private void importSeedsWithRetry() throws IOException {
        try {
            seedImporter.importAll();
        } catch (DataIntegrityViolationException e) {
            // During a switch the other slot wrote the same key at the same moment; now its row is visible.
            log.info("I18n seed import repeated after a simultaneous write");
            seedImporter.importAll();
        }
    }

    /** Prefix used for auto-generated placeholder translations. */
    public static final String UNTRANSLATED_PREFIX = "X_";

    @Override
    public String translate(String defaultLabel, String targetLanguage) {
        if (defaultLabel == null || targetLanguage == null) {
            return defaultLabel;
        }

        // "de" is the source language - no translation needed
        if ("de".equalsIgnoreCase(targetLanguage)) {
            return defaultLabel;
        }

        // Lookup in cache first
        String key = cacheKey(defaultLabel, targetLanguage);
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }

        // Fallback: lookup in DB
        Optional<I18nTranslation> found = repository.findByDefaultLabelAndLanguageCode(defaultLabel, targetLanguage);
        if (found.isPresent()) {
            String translated = shown(defaultLabel, found.get().getTranslatedText());
            cache.put(key, translated);
            return translated;
        }

        // No translation found: show German and note the gap for the administration ("X_" prefix)
        String placeholder = UNTRANSLATED_PREFIX + defaultLabel;
        try {
            autoCreatePlaceholder(defaultLabel, targetLanguage, placeholder);
        } catch (Exception e) {
            log.warn("Could not auto-create i18n placeholder for label='{}', lang='{}': {}",
                    defaultLabel, targetLanguage, e.getMessage());
        }

        cache.put(key, defaultLabel);
        return defaultLabel;
    }

    @Autowired(required = false)
    void setUserPreferences(UserPrefsSimpleStorage userPreferences) {
        this.userPreferences = userPreferences;
    }

    @Override
    public String languageOf(String username) {
        try {
            UserPreference p = userPreferences == null || username == null ? null : userPreferences.findByUniqueId(username);
            return p == null || p.getLanguage() == null || p.getLanguage().isBlank() ? "de" : p.getLanguage();
        } catch (RuntimeException e) {
            log.warn("Language of a user not readable: {}", e.toString());
            return "de";
        }
    }

    @Override
    public String translateMessage(String message, String targetLanguage) {
        if (message == null || targetLanguage == null || "de".equalsIgnoreCase(targetLanguage)) {
            return message;
        }
        String exact = cache.get(cacheKey(message, targetLanguage));
        if (exact != null) {
            return exact;
        }
        String suffix = cacheKey("", targetLanguage);
        String best = message;
        int bestLength = 0;
        for (Map.Entry<String, String> entry : cache.entrySet()) { // a message per click, so no index
            String key = entry.getKey();
            int first = key.indexOf('%');
            if (first < 0 || !key.endsWith(suffix) || !message.regionMatches(0, key, 0, first)) {
                continue;
            }
            String label = key.substring(0, key.length() - suffix.length());
            int length = PLACEHOLDER.matcher(label).replaceAll("").length();
            if (length > bestLength && length >= 3) {
                String filled = fill(label, entry.getValue(), message, targetLanguage);
                if (filled != null) {
                    best = filled;
                    bestLength = length;
                }
            }
        }
        return best;
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("%[1-9]");

    /** Puts the values of {@code message} into {@code translated}, or {@code null} if {@code label} does not fit. */
    private String fill(String label, String translated, String message, String targetLanguage) {
        String[] parts = PLACEHOLDER.split(label, -1);
        List<String> numbers = PLACEHOLDER.matcher(label).results().map(MatchResult::group).toList();
        if (numbers.isEmpty()) {
            return null;
        }
        Map<String, String> values = new HashMap<>();
        int from = parts[0].length();
        for (int i = 1; i < parts.length; i++) {
            boolean last = i == parts.length - 1;
            int to = last ? message.length() - parts[i].length() : message.indexOf(parts[i], from);
            if (to < from || !message.startsWith(parts[i], to)) {
                return null;
            }
            String value = message.substring(from, to);
            // "Saving failed: <sentence of our own exception>". Only a sentence after a colon: a single word may be user data.
            boolean reason = parts[i - 1].endsWith(": ") && value.indexOf(' ') > 0;
            values.put(numbers.get(i - 1), reason ? translateMessage(value, targetLanguage) : value);
            from = to + parts[i].length();
        }
        return PLACEHOLDER.matcher(translated)
                .replaceAll(m -> Matcher.quoteReplacement(values.getOrDefault(m.group(), m.group())));
    }

    /** What the user sees: German instead of a placeholder, which only the administration shows. */
    private String shown(String defaultLabel, String translatedText) {
        return isPlaceholder(translatedText) ? defaultLabel : translatedText;
    }

    /**
     * Auto-inserts a placeholder translation record so untranslated items
     * become visible in the admin UI (prefixed with "X_").
     */
    @Transactional
    public void autoCreatePlaceholder(String defaultLabel, String languageCode, String placeholder) {
        // Double-check to avoid unique constraint violations in concurrent scenarios
        Optional<I18nTranslation> existing = repository.findByDefaultLabelAndLanguageCode(defaultLabel, languageCode);
        if (existing.isPresent()) {
            return;
        }
        I18nTranslation translation = new I18nTranslation();
        translation.setDefaultLabel(defaultLabel);
        translation.setLanguageCode(languageCode);
        translation.setTranslatedText(placeholder);
        repository.save(translation);
        log.info("Auto-created i18n placeholder: label='{}', lang='{}', text='{}'", defaultLabel, languageCode, placeholder);
    }

    /**
     * Whether i18n (language switch in the topbar, translated menu titles, {@code i18n.t()}) is on
     * for the session's tenant.
     *
     * <p>Assignment from Daniel, 29.08.2026: the setup stores the switch as
     * {@code branding.i18n.enabled} per tenant (BrandingService), but this method only read the
     * old key {@code i18n.enabled} — two keys that never saw each other (since R2 of the
     * status report both are declared once in {@link SettingsKeys}). Result: the
     * language switch stayed in the topbar although it was switched off in the setup. The order is
     * now: tenant switch from the setup, then the old key, otherwise on.</p>
     *
     * <p>Read once per request and tenant (Karte 3021): every label and menu entry asks, which cost
     * up to four queries each time, 94 per page.</p>
     */
    @Override
    public boolean isI18nEnabled() {
        if (settingsService == null) {
            return true;
        }
        String mandat;
        try {
            mandat = PlaintextSecurityHolder.getMandat();
        } catch (Exception e) {
            log.debug("Could not read i18n setting, defaulting to true: {}", e.toString());
            return true;
        }
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) {
            return readI18nEnabled(mandat);
        }
        String key = I18nService.class.getName() + ".enabled." + mandat;
        if (request.getAttribute(key, RequestAttributes.SCOPE_REQUEST) instanceof Boolean known) {
            return known;
        }
        boolean enabled = readI18nEnabled(mandat);
        request.setAttribute(key, enabled, RequestAttributes.SCOPE_REQUEST);
        return enabled;
    }

    private boolean readI18nEnabled(String mandat) {
        try {
            if (mandat != null && !mandat.isBlank()) {
                Boolean setup = settingsService.getBoolean(SettingsKeys.I18N_ENABLED, mandat);
                if (setup != null) {
                    return setup;
                }
            }
            Boolean enabled = settingsService.getBoolean(SettingsKeys.I18N_ENABLED_LEGACY);
            if (enabled != null) {
                return enabled;
            }
        } catch (Exception e) {
            log.debug("Could not read i18n setting, defaulting to true: {}", e.toString());
        }
        return true;
    }

    @Override
    public List<String> getAvailableLanguages() {
        if (settingsService != null) {
            try {
                List<String> langs = settingsService.getList("i18n.languages");
                if (langs != null && !langs.isEmpty()) {
                    return langs;
                }
            } catch (Exception e) {
                log.debug("Could not read i18n.languages setting, using defaults");
            }
        }
        return Arrays.asList("de", "en", "fr", "it");
    }

    @Transactional
    public I18nTranslation saveTranslation(String defaultLabel, String languageCode, String translatedText) {
        I18nTranslation translation = repository
                .findByDefaultLabelAndLanguageCode(defaultLabel, languageCode)
                .orElse(new I18nTranslation());

        translation.setDefaultLabel(defaultLabel);
        translation.setLanguageCode(languageCode);
        translation.setTranslatedText(translatedText);

        I18nTranslation saved = repository.save(translation);
        cache.put(cacheKey(defaultLabel, languageCode), shown(defaultLabel, translatedText));
        log.info("Saved i18n translation: label='{}', lang='{}', text='{}'", defaultLabel, languageCode, translatedText);
        return saved;
    }

    @Transactional
    public void deleteTranslation(Long id) {
        repository.findById(id).ifPresent(t -> {
            cache.remove(cacheKey(t.getDefaultLabel(), t.getLanguageCode()));
            repository.delete(t);
            log.info("Deleted i18n translation: id={}, label='{}', lang='{}'", id, t.getDefaultLabel(), t.getLanguageCode());
        });
    }

    public List<I18nTranslation> getAllTranslations() {
        return repository.findAllByOrderByDefaultLabelAscLanguageCodeAsc();
    }

    public List<I18nTranslation> getTranslationsByLanguage(String languageCode) {
        return repository.findByLanguageCode(languageCode);
    }

    public void clearCache() {
        cache.clear();
        loadCache();
        log.info("I18n cache cleared and reloaded");
    }

    /**
     * Returns true if the given translated text is still an auto-generated placeholder.
     */
    public boolean isPlaceholder(String translatedText) {
        return translatedText != null && translatedText.startsWith(UNTRANSLATED_PREFIX);
    }

    /**
     * Returns all translations that are still placeholders (starting with "X_").
     */
    public List<I18nTranslation> getUntranslatedEntries() {
        return getAllTranslations().stream()
                .filter(t -> isPlaceholder(t.getTranslatedText()))
                .toList();
    }

    /**
     * Returns all translations for a given language that are still placeholders.
     */
    public List<I18nTranslation> getUntranslatedEntries(String languageCode) {
        return getTranslationsByLanguage(languageCode).stream()
                .filter(t -> isPlaceholder(t.getTranslatedText()))
                .toList();
    }

    private String cacheKey(String defaultLabel, String languageCode) {
        return defaultLabel + "::" + languageCode;
    }
}
