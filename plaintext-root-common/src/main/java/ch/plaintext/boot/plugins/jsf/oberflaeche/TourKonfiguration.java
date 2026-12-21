/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.function.SingletonSupplier;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Karte 2924: geführte Touren rein per Konfiguration. Ein Modul legt je Seite eine Datei
 * {@code META-INF/plaintext-tour/<name>.properties} (UTF-8) ins Jar, sein XHTML bleibt unberührt:
 *
 * <pre>
 * seite=/shorts.xhtml
 * schritt.0.text=Willkommen ... (ohne ziel: Schritt erscheint mittig)
 * schritt.1.ziel=#wegKi
 * schritt.1.text=Der schnellste Weg ...
 * </pre>
 *
 * {@code ziel} ist ein CSS-Selektor (erstes Treffer-Element; fehlt es auf der Seite, erscheint der Schritt mittig),
 * {@code text} der deutsche Text, den das Template über {@code i18n.t} übersetzt (Seed im Sprach-CSV des Moduls).
 * Das Template gibt die Schritte als {@code <meta data-tour ...>} aus; tour.js (Karte 2714) zeigt sie zusammen mit
 * Elementen, die selbst {@code data-tour} tragen. «Aus» je Person bleibt wie in Karte 2792.
 */
@Slf4j
@Component("tourKonfiguration")
public class TourKonfiguration {

    static final String MUSTER = "classpath*:META-INF/plaintext-tour/*.properties";
    private static final Pattern SCHLUESSEL = Pattern.compile("schritt\\.(\\d+)\\.(ziel|text)");

    /** Ein Schritt: Reihenfolge, CSS-Selektor (leer = mittig) und deutscher Text. */
    public record Schritt(int nr, String ziel, String text) {
    }

    /** Erst beim ersten Aufruf geladen, genau einmal, auch wenn zwei Anfragen gleichzeitig kommen. */
    private final SingletonSupplier<Map<String, List<Schritt>>> jeSeite = SingletonSupplier.of(() -> lade(MUSTER));

    /** Die konfigurierten Schritte der Seite (View-ID wie {@code /shorts.xhtml}), sortiert; leer, wenn keine. */
    public List<Schritt> schritte(String seite) {
        return jeSeite.obtain().getOrDefault(seite, List.of());
    }

    static Map<String, List<Schritt>> lade(String muster) {
        Map<String, List<Schritt>> ergebnis = new HashMap<>();
        try {
            for (Resource r : new PathMatchingResourcePatternResolver().getResources(muster)) {
                Properties p = new Properties();
                try (Reader reader = new InputStreamReader(r.getInputStream(), StandardCharsets.UTF_8)) {
                    p.load(reader);
                }
                String seite = p.getProperty("seite", "").trim();
                List<Schritt> schritte = parse(p);
                if (seite.isEmpty() || schritte.isEmpty()) {
                    log.warn("Tour {}: ohne seite= oder ohne schritt.N.text, übersprungen", r.getFilename());
                    continue;
                }
                ergebnis.merge(seite, schritte, (a, b) -> {
                    List<Schritt> alle = new ArrayList<>(a);
                    alle.addAll(b);
                    alle.sort(Comparator.comparingInt(Schritt::nr));
                    return List.copyOf(alle);
                });
            }
        } catch (IOException e) {
            // Touren sind Beiwerk: lieber keine als eine kaputte Seite
            log.warn("Touren nicht lesbar: {}", e.getMessage());
        }
        log.info("Touren aus Konfiguration: {} Seite(n)", ergebnis.size());
        return Map.copyOf(ergebnis);
    }

    static List<Schritt> parse(Properties p) {
        Map<Integer, String[]> roh = new HashMap<>();
        for (String k : p.stringPropertyNames()) {
            Matcher m = SCHLUESSEL.matcher(k);
            if (m.matches()) {
                roh.computeIfAbsent(Integer.parseInt(m.group(1)), n -> new String[2])[m.group(2).equals("ziel") ? 0 : 1] =
                        p.getProperty(k).trim();
            }
        }
        return roh.entrySet().stream()
                .filter(e -> e.getValue()[1] != null && !e.getValue()[1].isEmpty())
                .map(e -> new Schritt(e.getKey(), e.getValue()[0] == null ? "" : e.getValue()[0], e.getValue()[1]))
                .sorted(Comparator.comparingInt(Schritt::nr))
                .toList();
    }
}
