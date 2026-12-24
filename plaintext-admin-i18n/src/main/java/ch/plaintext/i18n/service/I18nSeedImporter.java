/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.service;

import ch.plaintext.boot.utils.I18nSeedLinter;
import ch.plaintext.i18n.entity.I18nTranslation;
import ch.plaintext.i18n.repository.I18nTranslationRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Brings the translations of the seed files ({@value I18nService#SEED_PATTERN}) into the table (Karte 3155): the rows
 * are loaded once, compared and written in one transaction. Format and parsing rules: {@link I18nSeedLinter}.
 *
 * <p><b>Whose text is it?</b> {@link I18nTranslation#getSeedText()} remembers what the file said. As long as it equals
 * the translated text, the entry belongs to the file and follows its corrections. Any other text was maintained by
 * hand and is never touched. Rows from before that column: equal to a file text = from the file, otherwise by hand.
 * {@value #FORMER_SEED} holds the file texts that were corrected before the column existed.
 *
 * <p>A class of its own, because {@code @Transactional} has no effect on a call within the same bean.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class I18nSeedImporter {

    /** Shared vocabulary of all modules: its text wins over that of a module, whatever the classpath order. */
    private static final String ROOT_SEED = "plaintext-root.csv";

    /** Not matched by {@link I18nService#SEED_PATTERN}: only recognised, never written. */
    private static final String FORMER_SEED = "i18n/former/plaintext-root.csv";

    /** Column widths of {@code i18n_translation}; one longer row would roll back the whole import. */
    private static final int MAX_TEXT = 500;
    private static final int MAX_LANGUAGE = 10;

    private final I18nTranslationRepository repository;

    private record Key(String label, String language) {
    }

    /** Text and file that win for a key, plus every text any file has for it. */
    private record SeedText(String text, String file, Set<String> allTexts) {
    }

    @Transactional
    public void importAll() throws IOException {
        Map<Key, SeedText> seeds = readSeeds();
        if (seeds.isEmpty()) {
            return;
        }
        Map<Key, I18nTranslation> existing = new HashMap<>();
        repository.findAll().forEach(t -> existing.put(new Key(t.getDefaultLabel(), t.getLanguageCode()), t));

        List<I18nTranslation> changed = new ArrayList<>();
        int created = 0;
        int updated = 0;
        int byHand = 0;
        for (Map.Entry<Key, SeedText> e : seeds.entrySet()) {
            SeedText seed = e.getValue();
            I18nTranslation t = existing.get(e.getKey());
            if (t == null) {
                t = new I18nTranslation();
                t.setDefaultLabel(e.getKey().label());
                t.setLanguageCode(e.getKey().language());
                created++;
            } else if (!belongsToFile(t, seed)) {
                byHand++;
                if (t.getSeedText() == null) {
                    t.setSeedText(seed.text());
                    changed.add(t);
                }
                continue;
            } else if (seed.text().equals(t.getTranslatedText()) && seed.text().equals(t.getSeedText())) {
                continue;
            } else if (!seed.text().equals(t.getTranslatedText())) {
                updated++;
            }
            t.setTranslatedText(seed.text());
            t.setSeedText(seed.text());
            changed.add(t);
        }
        repository.saveAll(changed);
        log.info("I18n seed import: {} texts from files, {} created, {} updated, {} maintained by hand and left alone",
                seeds.size(), created, updated, byHand);
    }

    private static boolean belongsToFile(I18nTranslation t, SeedText seed) {
        String text = t.getTranslatedText();
        return text.startsWith(I18nService.UNTRANSLATED_PREFIX)
                || (t.getSeedText() == null ? seed.allTexts().contains(text) : text.equals(t.getSeedText()));
    }

    private static Map<Key, SeedText> readSeeds() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources(I18nService.SEED_PATTERN);
        // Fixed order: otherwise the winner of a contradiction, and with it the text, could change with every start.
        Arrays.sort(files, Comparator.comparing((Resource r) -> !ROOT_SEED.equals(r.getFilename()))
                .thenComparing(Resource::getFilename).thenComparing(Resource::getDescription));
        Map<Key, SeedText> seeds = new LinkedHashMap<>();
        for (Resource file : files) {
            readSeed(file, seeds);
        }
        for (I18nSeedLinter.SeedRow row : parse(new ClassPathResource(FORMER_SEED)).rows()) {
            SeedText current = seeds.get(new Key(row.defaultLabel(), row.languageCode()));
            if (current != null) {
                current.allTexts().add(row.translatedText());
            }
        }
        return seeds;
    }

    private static void readSeed(Resource file, Map<Key, SeedText> seeds) {
        String name = file.getFilename();
        I18nSeedLinter.Seed seed;
        try {
            seed = parse(file);
        } catch (IOException e) {
            log.warn("Seed CSV {} not readable: {}", name, e.getMessage());
            return;
        }
        seed.problems().forEach(p -> log.warn("Seed CSV {}: {}", name, p));
        for (I18nSeedLinter.SeedRow row : seed.rows()) {
            String text = row.translatedText();
            if (row.defaultLabel().length() > MAX_TEXT || text.length() > MAX_TEXT || row.languageCode().length() > MAX_LANGUAGE) {
                log.warn("Seed CSV {}: line {} is too long for the table and was skipped", name, row.line());
                continue;
            }
            SeedText winner = seeds.computeIfAbsent(new Key(row.defaultLabel(), row.languageCode()),
                    k -> new SeedText(text, name, new HashSet<>()));
            if (winner.allTexts().add(text) && !winner.text().equals(text)) {
                log.warn("I18n contradiction for '{}' ({}): {} says '{}', {} says '{}'; the first one applies",
                        row.defaultLabel(), row.languageCode(), winner.file(), winner.text(), name, text);
            }
        }
    }

    private static I18nSeedLinter.Seed parse(Resource file) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            return I18nSeedLinter.parse(reader);
        }
    }
}
