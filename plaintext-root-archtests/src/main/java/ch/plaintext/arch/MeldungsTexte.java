/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the texts of user messages in Java sources (Karte 3189): arguments of {@code FacesMessages.*} and
 * {@code Meldung.*}, and of the methods of the same file that pass them on. {@code "Mandat " + name + " erstellt."}
 * becomes {@code Mandat %1 erstellt.}, the key of the seed file.
 *
 * <p>Reads the source, not the types: a text that arrives through another class (exception, service) is not seen.
 * A line with {@code i18n-seed-ok} is skipped.
 */
final class MeldungsTexte {

    record Text(Path datei, int zeile, String schluessel) {
    }

    private static final String AUFRUF = "\\b(?:FacesMessages\\.(?:info|warn|error|meldung|feld)|new\\s+FacesMessage|Meldung\\.(?:info|fehler))";
    private static final Pattern METHODE = Pattern.compile("\\bvoid\\s+(\\w+)\\s*\\(([^)]*\\bString\\b[^)]*)\\)[^{;]*\\{");
    private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");

    /** Fixed titles of FacesMessages. */
    private static final Map<String, String> TITEL = Map.of("FacesMessages.TITEL_FEHLER", "Fehler",
            "FacesMessages.TITEL_ERFOLG", "Erfolg", "FacesMessages.TITEL_WARNUNG", "Warnung");

    private MeldungsTexte() {
    }

    static List<Text> suche(Path javaRoot) {
        List<Text> texte = new ArrayList<>();
        try (Stream<Path> dateien = Files.walk(javaRoot)) {
            for (Path d : dateien.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                texte.addAll(suche(d, Files.readString(d)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return texte;
    }

    static List<Text> suche(Path datei, String quelle) {
        String s = ohneKommentare(quelle);
        List<Text> texte = new ArrayList<>();
        if (!Pattern.compile(AUFRUF).matcher(s).find() || datei.endsWith("FacesMessages.java") || datei.endsWith("Meldung.java")) {
            return texte;
        }
        StringBuilder aufrufe = new StringBuilder(AUFRUF);
        weiterreichende(s).forEach(m -> aufrufe.append("|(?<![\\w.])(?:this\\.)?").append(m));
        Matcher m = Pattern.compile("(?<!void )(?:" + aufrufe + ")\\s*(?=\\()").matcher(s);
        while (m.find()) {
            int zeile = (int) s.substring(0, m.start()).chars().filter(c -> c == '\n').count() + 1;
            if (quelle.lines().skip(zeile - 1L).findFirst().orElse("").contains("i18n-seed-ok")) {
                continue;
            }
            List<String> argumente = teile(s, m.end() + 1, ",");
            boolean feld = m.group().endsWith("feld");
            Set<String> schluessel = new LinkedHashSet<>();
            argumente.stream().skip(feld ? 1 : 0).forEach(a -> sammle(a, s, schluessel, 0));
            schluessel.forEach(k -> texte.add(new Text(datei, zeile, k)));
        }
        return texte;
    }

    /** Methods of the file that hand a String parameter to a message, e.g. {@code addMessage(severity, text)}. */
    private static Set<String> weiterreichende(String s) {
        Set<String> namen = new LinkedHashSet<>();
        boolean neu = true;
        while (neu) {
            neu = false;
            Pattern ziel = Pattern.compile("(?:" + AUFRUF + (namen.isEmpty() ? "" : "|\\b(?:" + String.join("|", namen) + ")") + ")\\s*\\(");
            Matcher m = METHODE.matcher(s);
            while (m.find()) {
                String rumpf = s.substring(m.end(), ende(s, m.end()));
                Matcher z = ziel.matcher(rumpf);
                while (z.find() && !namen.contains(m.group(1))) {
                    List<String> argumente = teile(rumpf, z.end(), ",");
                    Matcher p = Pattern.compile("\\bString\\s+(\\w+)").matcher(m.group(2));
                    while (p.find()) {
                        if (argumente.contains(p.group(1))) {
                            neu |= namen.add(m.group(1));
                        }
                    }
                }
            }
        }
        return namen;
    }

    private static void sammle(String ausdruck, String s, Set<String> schluessel, int tiefe) {
        String a = ausdruck.strip();
        while (a.startsWith("(") && ende(a, 1) == a.length() - 1) {
            a = a.substring(1, a.length() - 1).strip();
        }
        List<String> wahl = teile(a, 0, "?");
        if (wahl.size() > 1) {
            teile(a.substring(wahl.get(0).length() + 1), 0, ":").forEach(z -> sammle(z, s, schluessel, tiefe));
            return;
        }
        if (NAME.matcher(a).matches() && tiefe < 3) { // constant or local variable of the file
            Matcher z = Pattern.compile("(?<![\\w.])" + a + "\\s*=(?!=)").matcher(s);
            while (z.find()) {
                sammle(teile(s, z.end(), ";").get(0), s, schluessel, tiefe + 1);
            }
            return;
        }
        StringBuilder text = new StringBuilder();
        int nummer = 0;
        boolean wert = false;
        for (String t : teile(a, 0, "+")) {
            String teil = t.strip();
            Matcher l = LITERAL.matcher(teil);
            String fest = TITEL.get(teil);
            if (l.matches()) {
                fest = l.group(1).translateEscapes();
            }
            if (fest != null) {
                text.append(fest);
            } else if (!wert) { // two values side by side are one placeholder
                text.append('%').append(++nummer);
            }
            wert = fest == null;
        }
        if (text.toString().replaceAll("%[1-9]", "").chars().filter(Character::isLetter).count() >= 2) {
            schluessel.add(text.toString().strip());
        }
    }

    /** Parts of {@code s} from {@code von} to the closing bracket of the level, cut at {@code trenner}. */
    private static List<String> teile(String s, int von, String trenner) {
        List<String> teile = new ArrayList<>();
        int tiefe = 0;
        int start = von;
        int i = von;
        for (; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = literalEnde(s, i);
            } else if ("([{".indexOf(c) >= 0) {
                tiefe++;
            } else if (")]}".indexOf(c) >= 0) {
                if (tiefe-- == 0) {
                    break;
                }
            } else if (tiefe == 0 && c == trenner.charAt(0)) {
                teile.add(s.substring(start, i).strip());
                start = i + 1;
                if (c == ';') {
                    return teile;
                }
            }
        }
        teile.add(s.substring(start, Math.min(i, s.length())).strip());
        return teile;
    }

    /** Position of the bracket that closes the level at {@code von}. */
    private static int ende(String s, int von) {
        int tiefe = 0;
        for (int i = von; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = literalEnde(s, i);
            } else if ("([{".indexOf(c) >= 0) {
                tiefe++;
            } else if (")]}".indexOf(c) >= 0 && tiefe-- == 0) {
                return i;
            }
        }
        return s.length();
    }

    private static int literalEnde(String s, int i) {
        if (s.startsWith("\"\"\"", i)) {
            int e = s.indexOf("\"\"\"", i + 3);
            return e < 0 ? s.length() : e + 2;
        }
        char q = s.charAt(i);
        for (i++; i < s.length() && s.charAt(i) != q; i++) {
            if (s.charAt(i) == '\\') {
                i++;
            }
        }
        return i;
    }

    /** Comments become spaces, so that positions and line numbers stay. */
    private static String ohneKommentare(String s) {
        StringBuilder b = new StringBuilder(s);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = literalEnde(s, i);
            } else if (s.startsWith("//", i) || s.startsWith("/*", i)) {
                int e = s.charAt(i + 1) == '/' ? s.indexOf('\n', i) : s.indexOf("*/", i) + 2;
                for (; i < e; i++) {
                    if (s.charAt(i) != '\n') {
                        b.setCharAt(i, ' ');
                    }
                }
                i--;
            }
        }
        return b.toString();
    }
}
