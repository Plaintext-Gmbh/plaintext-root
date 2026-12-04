# Watch UI Guide

**Audience: humans and AI agents writing watch pages in this repository.**
Read this before adding a page. It explains what the classes in `watch.css` do, why they are
shaped that way, and what does *not* work on a watch.

---

## 1. What a "watch page" actually is here

It is a normal JSF/Facelets page under `/watch/`, rendered inside `watch/frame.xhtml`. It is
**not** a native watchOS app.

It sits **behind the normal sign-in**, not under `/nosec/`. That was a deliberate choice: the
view is opened from a phone, which signs in once and keeps the session. A token in the URL
would buy nothing here and would leak into server logs, browser history and referrers.

**Know the limits before you design** (measured 18.09.2026, sources in card 1245):

| You may want | On an Apple Watch |
|---|---|
| Open the page | Only by tapping a link in Messages/Mail, or via a third-party watch browser. There is **no Safari** on watchOS — not even in watchOS 26. One tab, no address bar. |
| Send a notification / alarm | **Works** via Web Push — it surfaces on the paired watch. |
| Read GPS position | **Does not work.** `navigator.geolocation` returns "Access Denied" on watchOS. |
| Trigger haptics / vibration | **Does not work.** No web API for it. |

So: build for *tiny and reliable*. The same page is genuinely useful as an iPhone home-screen
web app, which is where most of the use will happen.

**Do not add geolocation or haptics to a watch page.** If you need to show that they exist,
put them on the element gallery page labelled as unavailable — do not wire them up.

---

## 2. The page contract

Contribute one Spring bean per page implementing `WatchPage`:

```java
@Component
public class ZeitWatchPage implements WatchPage {
    public String id()    { return "zeit"; }              // stable, persisted per user
    public String title() { return "Zeit"; }              // ~12 characters
    public String view()  { return "/watch/zeit.xhtml"; }
    public int order()    { return 10; }                  // home is 0
    public boolean available() { return true; }           // per-user switch goes here
}
```

`id()` is written into the database as "where the user was". **Never change it** once released;
add a new page instead.

`available()` is asked on every move, never cached — a page switched off mid-session disappears
at once instead of rendering empty.

### Loading the page's data

A page that shows data must hook into the `laden` insert. It is the **only** place where that
works:

```xml
<ui:composition xmlns:f="http://java.sun.com/jsf/core"
                template="/watch/frame.xhtml">

    <ui:define name="titel">Zeit</ui:define>

    <ui:define name="laden">
        <f:event type="preRenderView" listener="#{zeitWatchBean.seitenaufruf()}"/>
    </ui:define>
```

Do **not** write your own `<f:metadata>`: a page that uses a template contributes `ui:define`
blocks only, and JSF reads the metadata from the view root — which is `frame.xhtml`, not your
page. A second `f:metadata` is silently ignored, the listener never fires, and the page renders
perfectly well with empty lists. That is exactly how four pages shipped in card 1248; see card
1253. `WatchSeiteLaedtVertragTest` in plaintext-app now fails when a bean with `seitenaufruf()`
is not called from its page.

Remember `xmlns:f` in the `ui:composition` tag — two of those four pages did not declare it.

---

## 3. The classes, and when to use them

### Layout

| Class | Use for | Notes |
|---|---|---|
| `.w-wrap` | outermost element of every page | caps width at 420px, honours the safe area |
| `.w-card` | any grouping | the only container; do not nest cards |
| `.w-row` | exactly two fields side by side | the **only** horizontal layout; use it for from/to times |

Everything else is one column. On a 40mm screen two columns of text are unreadable.

### Showing a number

```html
<div class="w-widgets">
  <div class="w-widget"><div class="w-value">7</div><div class="w-label">Heute</div></div>
  <div class="w-widget"><div class="w-value">31</div><div class="w-label">Woche</div></div>
</div>
```

`.w-widgets` is two columns, `.w-widgets.w-3` is three; below 250px both collapse to one.
`.w-value` uses tabular figures so a counting number does not jiggle.

### Buttons

`.w-btn` is full width and at least `--w-tap` tall. That variable is **56px** since card 1276,
not Apple's 44px: 44 is the floor for a tap that reliably hits, and on a watch the finger
covers the button it is aiming at. Do not hard-code either number — use `var(--w-tap)`.
`.w-btn-go` (green) and `.w-btn-stop` (red) carry meaning, but **always repeat that meaning in
the label**: colour alone fails for colour-blind users and in bright sunlight.

There is no `:hover` anywhere in this stylesheet, on purpose: a watch has no pointer, and
hover styles get stuck in the "on" state after a tap.

### Der handelnde Knopf — `w:aktion` (Karte 1312)

**Der Knopf trägt seinen Zustand selbst.** Nicht eine Beschriftung darüber, ein Wert darunter
und dann ein Knopf, der ein Wort trägt — das sind drei Angaben der Seite, von denen die dritte
zufällig ein Knopf ist. Der Knopf ist die größte Fläche der Uhr.

```xml
<ui:composition xmlns:w="jakarta.faces.composite/watch-ui" ...>
  <w:aktion oben="#{bean.laufendeKategorie}"
            gross="#{bean.laufendeDauer}"
            wort="Stop"
            aktionStil="w-aktion-stop"
            action="#{bean.knopf}"/>
```

| Attribut | Pflicht | Inhalt |
|---|---|---|
| `wort` | ja | die Handlung: Stop, Start, Erfassen. Größte Schrift der Seite |
| `action` | ja | die Methode, `#{bean.knopf}`. **Der Name muss `action` sein** — bei jedem anderen legt JSF die Methode nur als Attribut ab und der Knopf tut nichts |
| `oben` | nein | woran gearbeitet wird (Kategorie, Gericht) |
| `gross` | nein | die Zahl dazu (Dauer, Menge) |
| `hinweis` | nein | verborgene Bedienung, z.B. „lang drücken: Übersicht" |
| `aktionStil` | nein | `w-aktion-go` oder `w-aktion-stop` |

Leere Angaben fallen weg; ohne `oben` und `gross` bleibt ein Knopf mit einem Wort.

**Schreib das Markup nicht selbst nach.** `h:commandButton` rendert `<input type="submit">` —
ein leeres Element, das keine Kinder tragen kann. Der Text steht deshalb *neben* dem
Eingabefeld, `.w-aktion` ist optisch der Knopf, und das Eingabefeld liegt durchsichtig über dem
ganzen Kasten. Wer das von Hand nachbaut, vergisst eine der drei Bedingungen und hat einen
Knopf, dessen Trefferfläche kleiner ist als das, was man sieht. Der einzige Ort, an dem es von
Hand steht, ist `frame.xhtml` — dort trägt der Knopf zusätzlich das `data-`Attribut für den
langen Druck.

**Und es ist eine Composite Component, kein Tag-File wie bei `pt:`.** Ein Tag-File kann die
*Aktion* nicht durchreichen: es legt seine Attribute als ValueExpression in den VariableMapper,
beim Tippen wird `#{aktion}` ausgewertet statt aufgerufen, und der Knopf endet in einer
Fehlerseite (`MethodNotFoundException: Identity [aktion] was null`, am 20.09.2026 gemessen).
Die Seite **rendert** dabei tadellos — gefunden hat es nur, dass `WatchMusterPlaywrightIT`
wirklich tippt. Für `pt:` gilt weiter das Umgekehrte: dort muss `p:column` direktes Kind der
`p:dataTable` bleiben, und ein NamingContainer bräche das.

### Zwei Zeilen untereinander

`.w-row + .w-row` bekommt `--w-zeilenluft` von selbst. Setz **keinen** eigenen `margin-top` an
eine Zeile: bis Karte 1312 klebte die Zeile mit Betrag und `×` an der Zeile mit den Zeitfeldern
(bei 390px gemessen: 0 px), und die Korrektur gehört an genau eine Stelle.

### Inputs

Use native controls with `.w-field`. Do **not** build your own pickers: the system time picker
and `<select>` are large, familiar, and work with the Digital Crown.

`font-size` must stay at 16px or above. Below that, iOS zooms the page when the field takes
focus and the user has to pinch back out.

Since card 1276 no size is written as a number in the stylesheet. Everything hangs off four
variables, so "make it bigger" is one edit instead of fifteen:

| Variable | Wert | wofür |
|---|---|---|
| `--w-schrift` | 26px | Grundschrift (war 17px, dann 21px — Karte 1285) |
| `--w-schrift-klein` | 1rem | Beschriftungen, Hinweise, Listen (war .85rem / 15px) |
| `--w-schrift-gross` | 1.2rem | Felder, Zustandszeilen, Auswahlknöpfe (war 1rem) |
| `--w-schrift-knopf` | 1.5rem | das Wort im handelnden Knopf (Karte 1312) |
| `--w-tap` | 56px | jede Trefferfläche (war 44px) |
| `--w-zeilenluft` | 10px | Abstand zwischen zwei gestapelten `.w-row` (Karte 1312) |

### Auswahlknöpfe

`.w-chooser` mit `.w-chip` je Eintrag — **eine Spalte über die ganze Breite**, nicht Pillen
nebeneinander. Bis Karte 1276 war es `flex-wrap`, und dabei hing die Knopfbreite an der
Textlänge: "Znüni" wurde ein Streifen, "Spaghetti Bolognese" ein Block, und welcher wo landet,
entschied der Umbruch neu, sobald ein Eintrag dazukam. Wer blind nach dem zweiten Knopf tippt,
traf am nächsten Tag den dritten.

### Confirmation

Deleting asks first — inline, never as a modal:

```html
<div class="w-confirm">
  <div class="w-confirm-text">Eintrag löschen?</div>
  <div class="w-nav">
    <button class="w-btn w-btn-stop">Löschen</button>
    <button class="w-btn">Abbrechen</button>
  </div>
</div>
```

A modal on a 40mm screen covers the whole display and is hard to dismiss — the user cannot see
what they are deleting while deciding.

---

## 4. Rules that are easy to get wrong

1. **One screen, one job.** If a page needs scrolling on a watch, split it into two pages.
2. **No web fonts.** The system stack is already loaded; a font download over a watch's link
   costs seconds.
3. **No `title` attributes, no tooltips.** There is nothing to hover with.
4. **Labels above fields, never beside them.** Beside costs half the width.
5. **State in words.** "Läuft seit 09:12" beats a green dot nobody can interpret.
6. **Keep the DOM small.** The link-tap view is a cut-down renderer; long lists (>20 rows) may
   simply not render. Paginate or cap.
7. **Test at 200px width**, not just in a desktop browser shrunk to phone size.
8. **Never bring your own `<f:metadata>`.** Load through the `laden` insert (section 2). Your
   own metadata block is ignored without a word and the page just stays empty.
9. **A home tile reads the service, never the page bean.** Tiles are singletons; a singleton
   depending on a session-scoped bean makes Spring refuse to build the context at all.
10. **Eine CSS-Änderung kommt erst mit dem nächsten Release an.** Die Adresse von `watch.css`
    trägt seit Karte 1311 die Projektversion (`…?ln=watch&rev=1.714.0`) und wird sieben Tage
    zwischengespeichert. Das ist Absicht — aber es heißt: ohne Release und Versionsbump sieht
    ein Browser mit warmem Zwischenspeicher deine Änderung **nicht**. Wer am ausgelieferten
    Stand zweifelt, ruft die Adresse ab und liest den Inhalt, statt ins Stylesheet zu schauen.

---

## 5. PrimeFaces or plain HTML?

Open question, deliberately not decided yet (card 1247). PrimeFaces components bring a lot of
JavaScript, and the cut-down renderer on the watch may not run it. The element gallery page
carries **both variants of the same controls** so the decision can be made from a measurement
on a real screen rather than from taste.

Until that is settled: **plain HTML plus these classes** for anything that must work on the
watch itself. PrimeFaces stays fine for the regular application pages.

---

## 6. Where things live

```
plaintext-root-watch/
  src/main/java/ch/plaintext/watch/
    page/WatchPage.java           the contract above
    page/WatchPageRegistry.java   ordering, next/previous, wrap-around
    service/WatchStateService.java per-user position and switches
    entity/WatchUserState.java    what is persisted
  src/main/resources/
    META-INF/resources/watch/watch.css
    META-INF/resources/watch/    the pages themselves
    META-INF/resources/watch-ui/aktion.xhtml   w:aktion — der handelnde Knopf (Karte 1312)
```

The signed-in user always comes from `PlaintextSecurityHolder`, never from a request
parameter. An earlier module in this house took it from a parameter and thereby let anyone read
anyone else's data (card 1195).

---

## 7. Mobil-Framework: eine Seite ohne Facelet (Karten 1355 und 1387)

Seit Karte 1355 kann eine Watch-Seite statt einer `.xhtml` eine **Beschreibung** liefern. Das
Framework zeichnet daraus schlankes HTML mit denselben `w-`Klassen und fuehrt jede Aktion per
`fetch` aus, ohne die Seite neu zu laden. Gemessen am 01.10.2026 (Karte 1355, Messprotokoll
`MobilMessungPlaywrightIT` in plaintext-app): eine Anfrage fuer das HTML und zwei Dateien, die
nach dem ersten Besuch ein Jahr im Cache liegen.

```java
@Component
public class AlkoholWatchPage implements MobilWatchPage {
    public String id()    { return "alkohol"; }       // stabil, wie bei jeder WatchPage
    public String title() { return "Getränk"; }
    public int order()    { return 20; }
    public boolean available() { return guard.hasAccessToView("/alkoholErfassen.xhtml"); }

    public MobilSeite beschreibe() {                    // was die Seite zeigt, fuer den Angemeldeten
        return MobilSeite.neu()
                .wert("Heute", "14 g", "2 Getränke")
                .knoepfe("Erfassen", List.of(new MobilSeite.Knopf("erfassen", "BIER", "Bier")))
                .liste("Heute erfasst", "Noch nichts erfasst.", eintraege)
                .bauen();
    }

    public MobilAntwort handle(String aktion, String wert) {   // was ein Knopf tut
        ...
        return MobilAntwort.ok("Bier erfasst");
    }
}
```

`view()` braucht niemand zu schreiben: es ist `/watch/m/<id>`. Weil Weiter, Start, Handy-Link
und Uebersicht nur `view()` lesen, laeuft die Seite ohne weiteres im Umlauf mit — neben den
Facelet-Seiten.

**Was das Framework zusichert** (`MobilSeitenController`, `MobilHtml`):

| Frage | Antwort |
|---|---|
| Wer sieht die Seite? | `available()` (Rollen, fail-closed), fuer Anzeigen und fuer Aktionen. Sonst 404. Der eigene Schalter nimmt die Seite nur aus dem Umlauf (Nachbesserung 1355). |
| Anmeldung? | Alles liegt unter `/watch/`: ohne Anmeldung die Anmeldeseite, mit Handy-Link durch `WatchTokenSitzungFilter` (Token bei JEDER Anfrage geprueft). |
| CSRF? | Jede Aktion ist ein POST mit dem `_csrf`-Feld der Sitzung; Spring Security prueft es. |
| CSP? | Kein Inline-Skript, kein `on…`, kein `style`-Attribut (`MobilHtmlTest`). |
| Escaping? | Jeder Text aus der Beschreibung, an einer Stelle (`MobilHtml.e`). |
| Ohne JavaScript? | Echte Formulare: POST, 303 zurueck, Meldung beim naechsten Aufruf. |

**Was beim Modul bleibt**, wie bisher: der Benutzer kommt aus `PlaintextSecurityHolder`, nie
aus der Anfrage, und ein `wert`, der eine Id ist, wird im Dienst gegen den Benutzer geprueft
(Karte 1195).

### Seit Karte 1387: alle Watch-Seiten, die Bausteine

Daniel, 01.10.2026: «Das neue design für die watch passt gut bitte alles umstellen». Seither sind
home, elemente (root) und zeit, kalorien, challenge, kalender, alkohol (app) Seiten dieses
Frameworks. Was sie brauchten, steht einmal in `MobilSeite`:

| Baustein | Builder | Wofuer | Beispiel |
|---|---|---|---|
| `Wert` | `.wert(label, wert, hinweis)` | eine Zahl mit Beschriftung | Gramm heute |
| `Kacheln` | `.kacheln(liste, leerText)` | Kachelreihe, ab drei Kacheln drei Spalten | home (WatchWidget) |
| `Aktion` | `.aktion(new Aktion(knopf, oben, gross, farbe, laeuftSekunden, neben))` | der grosse Knopf: oben, Zahl und Wort IM Knopf; `laeuftSekunden` zaehlt im Browser weiter (H:mm); kleine Nebenknoepfe darunter | zeit Start/Stop, challenge +1/−1 |
| `Knoepfe` | `.knoepfe(label, knoepfe)` | Chipreihe; `Knopf(..., gewaehlt)` markiert die Auswahl | Label der Zeit, Schnellgerichte |
| `Liste` | `.liste(label, leerText, eintraege)` | Eintraege; `Eintrag` mit `vorne`, `unter`, Loeschen mit Rueckfrage und `Aenderung` (Felder) | zeit von–bis, kalender, kalorien |
| `Schalter` | `.schalter(label, zeilen, hinweis)` | an/aus je Zeile, ein Tipp schreibt | Seiten-Schalter der Uebersicht |
| `Hinweis` | `.hinweis(text)` | eine Zeile Erklaerung | |

**Felder** (`Aenderung` mit `Feld(name, ZEIT|DATUM|TEXT, wert, beschriftung)`): ein POST-Formular
je Eintrag, das `mobil.js` bei jeder Aenderung schickt (ohne JavaScript mit OK-Knopf). Die Seite
bekommt sie in `handle(aktion, wert, felder)` — nur Parameter `f-<name>`, hoechstens 10, je
hoechstens 200 Zeichen, unvertraut wie `wert`. Wer keine Felder hat, schreibt nur
`handle(aktion, wert)`.

**Alte Adressen:** `MobilAltadressenFilter` leitet `/watch/<id>.html` und `.xhtml` einer
umgestellten Seite auf `/watch/m/<id>` um (302, ein POST 303), vor dem `.html`-Rewrite. Das Ziel
kommt aus der Registry, nie aus der Anfrage; Anmeldung und Handy-Link-Pruefung laufen auf dem
Ziel. Welche Adresse frueher galt, sagt `MobilWatchPage.frueheresView()` (Vorgabe
`/watch/<id>.xhtml`).

**Der Facelet-Rahmen bleibt vorerst** (`frame.xhtml`, `WatchFrameBean`, `watch.js`, `w:aktion`):
nur fuer Module, die noch eine Facelet-Watch-Seite tragen — guild bindet `plaintext-z-kalenderhost`
einer app-Version vor Karte 1387 ein. Neue Seiten schreibt niemand mehr als Facelet. Entfernt wird
der Rahmen, wenn kein Abnehmer mehr eine Facelet-Watch-Seite hat.

**Sofort-Anzeige (Karte 2635):** `mobil.js` zeigt die Wirkung eines Drucks, bevor der Server
antwortet: der gedrueckte Chip erscheint gewaehlt, die Statuszeile sagt `<Knopf> …`, nach
«Loeschen → Ja» verschwindet die Zeile. Die Antwort ersetzt den Inhalt wie bisher, auch bei
`ok:false` — der Stand des Servers gilt. Ohne Verbindung kommt der alte Inhalt zurueck, mit
«Keine Verbindung. Nochmals tippen.»; das Skript wiederholt nie selbst (Doppelbuchung). Zahl und
neue Listenzeile nimmt es **nicht** vorweg: Betrag und Art der Aktion kennt nur das Modul.

**Offline-Seite und Installation (Karte 2636):** `mobil.js` meldet `_/sw.js` fuer den Bereich
`/watch/m/` an (Header `Service-Worker-Allowed`), der Kopf nennt `_/manifest.webmanifest`
(mit `crossorigin="use-credentials"`, sonst kaeme die Anmeldung). Damit laesst sich die Uhr als
App auf den Startbildschirm legen. Der Worker haelt **nur** `watch.css`, `mobil.js` und `_/offline`
im Cache, nie eine Seite mit Benutzerdaten (Widerruf des Handy-Links, geteilte Geraete) und nie
eine umgeleitete Antwort. Seitenaufrufe gehen immer ans Netz; nur ohne Netz kommt die
Offline-Seite. Aktionen (POST) laufen nie durch den Worker.

**Was es nicht gibt:** Offline-Puffer fuer Aktionen (braucht eine Client-Id je Aktion gegen
Doppelbuchung und Verwerfen nach Widerruf; nur auf Daniels Wunsch).
