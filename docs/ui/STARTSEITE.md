# Eigene Startseite einer Instanz (Karte 3005)

Entscheid: [ADR 0012](../adr/0012-home-folgt-der-startseite.md).

## In der Maske (Karte 3042)

*Root → Startseite* (`startseite-setup.html`, nur Rolle `ROOT`), wirkt sofort und ohne Neustart:

- **«Home» öffnet:** wie konfiguriert, Dashboard, eigene Seite oder eine Seite aus dem Menü. Eine eigene Startseite im
  Benutzerkonto hat weiter Vorrang. Fehlt die Seite später oder darf jemand sie nicht öffnen, erscheint das Dashboard.
- **Dashboard anzeigen** (Karte 3087): aus heisst kein Menüpunkt, und die Adresse `index.html` führt zur Startseite, auch für
  Personen mit dem Dashboard als eigener Startseite. Speichern geht nur mit einer anderen Startseite. Darf jemand sie nicht
  öffnen oder fehlt sie später, erscheint weiter das Dashboard, damit niemand ausgesperrt ist.
- **Inhalt der eigenen Seite** je Sprache (de, en, fr, it), höchstens 5000 Zeichen, mit Vorschau. Deutsch ist Pflicht und
  gilt für jede Sprache ohne eigenen Text.
- Gespeichertes geht den Dateien unten vor, je Sprache einzeln. Ein unveränderter Dateitext wird nicht gespeichert, die
  Datei bleibt dann massgebend. Ein geleertes Feld gibt die Datei dieser Sprache wieder frei.
- **Zurücksetzen** löscht Auswahl und alle Texte, danach gilt wieder die Konfiguration der Instanz.

Gespeichert wird in den globalen Settings (`startseite.seite`, `startseite.dashboard`, `startseite.inhalt.<sprache>`).

![Maske, hell](3042/hell-1440.png)

Weitere Bilder: [dunkel](3042/dunkel-1440.png), [Handy](3042/handy-390.png).

Offene Seite im Menü (Karte 3087): [seitlich vorher/nachher](3087/seitlich.png), [schmal und waagrecht](3087/formen.png),
[Handy](3087/handy.png).

## Per Datei

1. In der `application.yml` der Instanz: `plaintext.security.startseite: home.html`.
2. Daneben `startseite.html` ablegen (Pflicht), je Sprache optional `startseite.en.html`, `startseite.fr.html` usw.
   Anderer Ort: `plaintext.startseite.verzeichnis`, Vorgabe `PLAINTEXT_KONFIG_VERZEICHNIS` oder `/data/config`.

Änderungen an der Datei wirken beim nächsten Aufruf. Fehlt `startseite.html`, zeigt «Home» das Dashboard.

Die Datei enthält nur den Inhalt, ohne `<html>` und `<body>`. Erlaubt sind Text, Titel, Listen, Tabellen, Bilder, Links und
`class`; Skripte, `style`, Formulare und iframes entfernt root,
ebenso Bilder mit fremder oder voller Adresse (`https://…`, `//…`): Bilder nur als Pfad dieser Instanz einbinden.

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
