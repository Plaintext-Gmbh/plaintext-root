# Eigene Startseite einer Instanz (Karte 3005)

Entscheid: [ADR 0012](../adr/0012-home-folgt-der-startseite.md).

1. In der `application.yml` der Instanz: `plaintext.security.startseite: home.html`.
2. Daneben `startseite.html` ablegen (Pflicht), je Sprache optional `startseite.en.html`, `startseite.fr.html` usw.
   Anderer Ort: `plaintext.startseite.verzeichnis`, Vorgabe `PLAINTEXT_KONFIG_VERZEICHNIS` oder `/data/config`.

Änderungen an der Datei wirken beim nächsten Aufruf. Fehlt `startseite.html`, zeigt «Home» das Dashboard.

Die Datei enthält nur den Inhalt, ohne `<html>` und `<body>`. Erlaubt sind Text, Titel, Listen, Tabellen, Bilder, Links und
`class`; Skripte, `style`, Formulare und iframes entfernt root. Bilder von derselben Adresse einbinden (CSP).

| Klasse | Wirkung |
|--------|---------|
| `pt-start-held` | Kopfbereich, Text neben Bild |
| `pt-start-karten`, darin `pt-start-karte` | Karten nebeneinander, am Handy untereinander |
| `pt-start-knoepfe`, darin `a.pt-start-knopf` | Knöpfe; mit `pt-start-zweit` nur umrandet |

```html
<section class="pt-start-held">
  <div>
    <h1>Was das Produkt tut</h1>
    <p>Ein Satz zum Nutzen.</p>
    <div class="pt-start-knoepfe"><a class="pt-start-knopf" href="liste.html">Loslegen</a></div>
  </div>
  <img src="/start/bild.webp" alt="Beschreibung">
</section>
```
