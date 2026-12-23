/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.oidc.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Karte 2608: Parameter der Login-Links ({@code /login.html?modus=oidc&idp=google&theme=dunkel&lang=en}).
 *
 * <ul>
 *   <li>{@code modus} = {@code oidc} | {@code lokal} | {@code beide}: welche Wege die Login-Seite zeigt;</li>
 *   <li>{@code idp}: Keycloak-Alias des Anbieters (z. B. google) → {@code kc_idp_hint};</li>
 *   <li>{@code theme} = {@code hell}/{@code light} | {@code dunkel}/{@code dark} → Cookie und {@code pt_theme};</li>
 *   <li>{@code lang} = de|en|fr|it → Sprache der Seite und {@code ui_locales}.</li>
 * </ul>
 * Die Werte kommen aus der URL, also von aussen: alles, was nicht passt, fällt still weg (kein Echo).
 */
public final class LoginLink {

    public static final String MODUS_OIDC = "oidc";
    public static final String MODUS_LOKAL = "lokal";
    public static final String MODUS_BEIDE = "beide";

    private static final Set<String> MODI = Set.of(MODUS_OIDC, MODUS_LOKAL, MODUS_BEIDE);
    private static final Set<String> SPRACHEN = Set.of("de", "en", "fr", "it");
    /** Karte 3086: die Farben, die das Keycloak-Theme «plaintext» kennt (template.ftl); {@code plaintext} = Marke der Instanzen mit plaintext-modul-stil. */
    private static final Set<String> FARBEN = Set.of("green", "blue", "orange", "plaintext");
    private static final Pattern IDP = Pattern.compile("[a-z0-9][a-z0-9_-]{0,39}");

    private LoginLink() {
    }

    public static String modus(String wert) {
        return wert != null && MODI.contains(wert) ? wert : null;
    }

    /** {@code light}/{@code dark} (die Werte des Cookies {@code plaintext-theme}), sonst null. */
    public static String theme(String wert) {
        if ("hell".equals(wert) || "light".equals(wert)) {
            return "light";
        }
        if ("dunkel".equals(wert) || "dark".equals(wert)) {
            return "dark";
        }
        return null;
    }

    public static String sprache(String wert) {
        return wert != null && SPRACHEN.contains(wert) ? wert : null;
    }

    public static String idp(String wert) {
        return wert != null && IDP.matcher(wert).matches() ? wert : null;
    }

    /** Name einer erlaubten Knopffarbe, sonst null. Nur Namen, nie ein Farbwert: der Wert landet auf der Anmeldeseite in CSS. */
    public static String farbe(String wert) {
        return wert != null && FARBEN.contains(wert) ? wert : null;
    }

    /** Die an die OIDC-Anmeldung weiterzugebenden Parameter als Query ({@code ?idp=…&theme=…&lang=…}), sonst "". */
    public static String weiter(UnaryOperator<String> param) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("idp", idp(param.apply("idp")));
        p.put("theme", theme(param.apply("theme")));
        p.put("lang", sprache(param.apply("lang")));
        return query(p);
    }

    /** Zusätzliche Parameter der Autorisierungsanfrage an Keycloak; leer, wenn keiner gesetzt ist. */
    public static Map<String, Object> keycloak(UnaryOperator<String> param) {
        Map<String, Object> p = new LinkedHashMap<>();
        String idp = idp(param.apply("idp"));
        String theme = theme(param.apply("theme"));
        String sprache = sprache(param.apply("lang"));
        if (idp != null) {
            p.put("kc_idp_hint", idp);
        }
        if (sprache != null) {
            p.put("ui_locales", sprache);
        }
        if (theme != null) {
            p.put("pt_theme", theme); // liest das Keycloak-Theme «plaintext» (template.ftl)
        }
        return p;
    }

    /** Ein vollständiger Login-Link; leere Werte fallen weg. */
    public static String link(String basis, String modus, String idp, String theme, String sprache) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("modus", modus(modus));
        p.put("idp", idp(idp));
        p.put("theme", "light".equals(theme(theme)) ? "hell" : "dark".equals(theme(theme)) ? "dunkel" : null);
        p.put("lang", sprache(sprache));
        return basis + "/login.html" + query(p);
    }

    private static String query(Map<String, String> p) {
        StringBuilder sb = new StringBuilder();
        p.forEach((k, v) -> {
            if (v != null) {
                sb.append(sb.isEmpty() ? '?' : '&').append(k).append('=').append(URLEncoder.encode(v, StandardCharsets.UTF_8));
            }
        });
        return sb.toString();
    }
}
