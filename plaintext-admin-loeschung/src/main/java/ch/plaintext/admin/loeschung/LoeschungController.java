/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.boot.plugins.jsf.oberflaeche.Oberflaeche;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Karte 2571: der Knopf «Gratis-Konto verlängern» aus der Mail. GET zeigt nur eine Seite mit einem Knopf; erst der
 * POST verlängert. So verlängert kein Mail-Scanner, der Links vorab öffnet. Unter /nosec: ohne Anmeldung, der Link
 * selbst ist der Ausweis (24 Zufallsbytes, nur als Hash gespeichert, einmal gültig).
 */
@OhneAltesModul
@RestController
public class LoeschungController {

    public static final String PFAD = "/nosec/konto-verlaengern";
    private static final String OBERFLAECHE = "plaintext.oberflaeche.";

    private final LoeschungDienst dienst;
    private final Environment umgebung;

    public LoeschungController(LoeschungDienst dienst, Environment umgebung) {
        this.dienst = dienst;
        this.umgebung = umgebung;
    }

    /** Karte 2588: {@code l} = Sprache aus dem Link der Mail (nur gesetzt, wenn nicht deutsch). */
    @GetMapping(value = PFAD, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> frage(@RequestParam(value = "t", required = false) String t,
                                        @RequestParam(value = "l", required = false) String l) {
        LoeschungProperties p = dienst.einstellungen();
        String s = LoeschungTexte.sprache(l, p);
        LoeschungTexte.Seite x = LoeschungTexte.seite(s);
        Map<String, String> m = platzhalter(p, s);
        String frage = LoeschungTexte.ersetze(x.frage(), m);
        return seite(s, frage, """
                <h1>%s</h1>
                <p>%s</p>
                <form method="post" action="%s">
                  <input type="hidden" name="t" value="%s"/>
                  <input type="hidden" name="l" value="%s"/>
                  <button type="submit">%s</button>
                </form>
                """.formatted(frage, LoeschungTexte.ersetze(x.bleibt(), m), PFAD, HtmlUtils.htmlEscape(t == null ? "" : t), s,
                HtmlUtils.htmlEscape(x.knopf())));
    }

    @PostMapping(value = PFAD, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> verlaengere(@RequestParam(value = "t", required = false) String t,
                                              @RequestParam(value = "l", required = false) String l) {
        LoeschungProperties p = dienst.einstellungen();
        String s = LoeschungTexte.sprache(l, p);
        LoeschungTexte.Seite x = LoeschungTexte.seite(s);
        if (dienst.verlaengere(t, Instant.now())) {
            return seite(s, HtmlUtils.htmlEscape(x.danke()), """
                    <h1>%s</h1>
                    <p>%s <a href="/login.html">%s</a></p>
                    """.formatted(HtmlUtils.htmlEscape(x.danke()), LoeschungTexte.ersetze(x.verlaengertBleibt(), platzhalter(p, s)),
                    HtmlUtils.htmlEscape(x.zurAnmeldung())));
        }
        return seite(s, HtmlUtils.htmlEscape(x.ungueltig()), """
                <h1>%s</h1>
                <p>%s</p>
                """.formatted(HtmlUtils.htmlEscape(x.ungueltig()), HtmlUtils.htmlEscape(x.ungueltigText())));
    }

    /** Werte für die Seite, HTML-sicher (Konto und Produkt kommen aus der Konfiguration). */
    private static Map<String, String> platzhalter(LoeschungProperties p, String s) {
        Map<String, String> m = new LinkedHashMap<>();
        LoeschungTexte.platzhalter(s, p).forEach((k, v) -> m.put(k, HtmlUtils.htmlEscape(v == null ? "" : v)));
        return m;
    }

    /**
     * Karte 2578: Stil, Modus und Fusslinks (Datenschutz, AGB, Impressum) wie die übrigen öffentlichen Seiten, aus
     * {@code plaintext.oberflaeche.*} der Hülle; ohne Konfiguration wie bisher der Presenter-Stil ohne Links.
     */
    private ResponseEntity<String> seite(String sprache, String titel, String inhalt) {
        List<String> css = new ArrayList<>();
        for (int i = 0; umgebung.containsProperty(OBERFLAECHE + "stylesheets[" + i + "]"); i++) {
            css.add(Oberflaeche.mitStand(umgebung.getProperty(OBERFLAECHE + "stylesheets[" + i + "]")));
        }
        if (css.isEmpty()) {
            css.add(Oberflaeche.mitStand("/jakarta.faces.resource/stil/presenter.css.xhtml"));
        }
        List<String> links = new ArrayList<>();
        for (int i = 0; umgebung.containsProperty(linkSchluessel(i) + "url"); i++) {
            links.add("<a href=\"" + HtmlUtils.htmlEscape(umgebung.getProperty(linkSchluessel(i) + "url")) + "\">"
                    + HtmlUtils.htmlEscape(umgebung.getProperty(linkSchluessel(i) + "text", "")) + "</a>");
        }
        String modus = umgebung.getProperty(OBERFLAECHE + "standard-modus", "");
        return seite(sprache, titel, inhalt, css, String.join(" &middot; ", links),
                "dark".equals(modus) ? " class=\"pt-dunkel\"" : "light".equals(modus) ? " class=\"pt-hell\"" : "");
    }

    private static String linkSchluessel(int i) {
        return OBERFLAECHE + "links[" + i + "].";
    }

    private static ResponseEntity<String> seite(String sprache, String titel, String inhalt, List<String> css, String links, String htmlKlasse) {
        String stile = css.stream().map(c -> "<link rel=\"stylesheet\" href=\"" + HtmlUtils.htmlEscape(c) + "\"/>")
                .collect(Collectors.joining());
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noStore()).header("X-Frame-Options", "DENY")
                .header("Referrer-Policy", "no-referrer")
                .body("""
                        <!DOCTYPE html><html lang="%s"%s><head><meta charset="UTF-8"/>
                        <meta name="viewport" content="width=device-width, initial-scale=1.0"/><title>%s</title>
                        %s
                        <style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
                        font-family:system-ui,sans-serif}.card{max-width:28rem;width:90%%;padding:2rem;border:1px solid #888;
                        border-radius:.75rem}button{width:100%%;padding:.75rem;font-size:1rem;border-radius:.5rem;cursor:pointer}
                        .fuss{margin-top:1.5rem;font-size:.85rem;text-align:center}</style>
                        </head><body><div class="card">%s<p class="fuss">%s</p></div></body></html>
                        """.formatted(sprache, htmlKlasse, titel, stile, inhalt, links));
    }
}
