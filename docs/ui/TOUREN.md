# Geführte Touren

Karte 2714 (Tour für alle Module), 2792 (aus je Person), 2924 (rein per Konfiguration).

Die Tour gehört dem Template: `plaintext-layout/js/tour.js` und `css/tour.css` laufen auf jeder Seite, die
`/includes/template.xhtml` nutzt. Ein Modul braucht dafür keinen Code, nur eine Konfigurationsdatei im Jar.

## Tour anlegen (Konfiguration, empfohlen)

Je Seite eine Datei `src/main/resources/META-INF/plaintext-tour/<name>.properties`, UTF-8:

```properties
# Seite = View-ID (Pfad der .xhtml im Jar)
seite=/shorts.xhtml
# ohne ziel: Schritt erscheint mittig (Willkommen)
schritt.0.text=Willkommen bei Plaintext Shorts! ...
# ziel = CSS-Selektor, das erste passende Element wird hervorgehoben
schritt.1.ziel=#wegKi
schritt.1.text=Der schnellste Weg: ...
# JSF-Ids mit Doppelpunkt als Attribut-Selektor, ohne Backslash
schritt.2.ziel=[id="fm:ablage"]
schritt.2.text=...
```

- Reihenfolge nach der Nummer `N` in `schritt.N.*`; Lücken sind erlaubt.
- `text` ist der deutsche Text; das Template übersetzt ihn mit `i18n.t`. Die Übersetzungen gehören wie jeder
  andere Text ins Sprach-CSV des Moduls (`src/main/resources/i18n/<modul>.csv`).
- Fehlt das Ziel auf der Seite (z. B. nicht gerendert) oder ist es unsichtbar, erscheint der Schritt mittig.
- Mehrere Dateien für dieselbe Seite werden zusammengeführt. Eine Datei ohne `seite=` oder ohne einen
  `schritt.N.text` wird mit einer Warnung im Log übersprungen.
- Gelesen wird einmal beim ersten Aufruf (`TourKonfiguration`, plaintext-root-common); eine Änderung wirkt mit
  dem nächsten Release des Moduls.

## Tour im XHTML (älterer Weg, bleibt gültig)

Ein Element mit `data-tour="#{i18n.t('…')}"`, optional `data-tour-nr` (Reihenfolge) und `data-tour-mitte`.
Beide Wege lassen sich auf derselben Seite mischen.

## Verhalten

```
Seite mit Schritten ──► Knopf «Tour» unten links ──► beim Besuch startet die Tour von selbst
                                                    │
                       Fertig / × / Escape ─────────┴──► «Touren aus» für die Person (Benutzer-Einstellungen,
                                                         POST /api/preferences/tour), Knopf weg, auch in
                                                         anderen Browsern; wieder einschalten unter
                                                         Mein Profil → «Geführte Touren anzeigen»
```

Steht beim ersten Anmelden die Farbauswahl offen (Karte 3086), wartet die Tour, bis sie geschlossen ist.

Ohne Anmeldung merkt sich der Browser das Ende je Pfad im `localStorage`. Texte gehen nur über `textContent`
in die Blase, nie als HTML.
