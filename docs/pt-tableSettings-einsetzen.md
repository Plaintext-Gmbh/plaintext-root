# `pt:tableSettings` einsetzen — Anleitung für KIs

Stand: Karte 2333 (17.11.2026). Repo: `Plaintext-Gmbh/plaintext-root` (bis 06.12.2026 `plaintext-root-v2`)
(Tag + CSS + JS in `plaintext-root-template`, Java in `plaintext-root-tablesettings`).

Karte 2333 (17.11., gilt vor allem Älteren weiter unten): Die Griffe im Tabellenkopf hängen am
Modus: «Anpassen» keine, «Verschieben» nur Verschiebe-Griffe, «Vergrössern» nur der
Verbreitern-Griff. Der **feste Stand ist entfernt** (kein «Aktuellen Stand festhalten», kein
Doppelklick auf den Modus-Knopf); jede Änderung speichert sofort. Das Feld **«Feste Breite»**
steht nur im Modus «Vergrössern» neben dem Modus-Knopf und lebt nur in der Sitzung: Doppelklick
auf einen Verbreitern-Griff füllt das leere Feld mit der Breite dieser Spalte (das Panel geht
dabei am Regler-Symbol auf), mit einem Wert im Feld bekommt die Spalte genau diese Breite
(Wert < 44 px wird verworfen). Das Panel bleibt beim Anlegen eines Profils offen, die
Spaltenliste nutzt die ganze Breite und merkt sich ihre gezogene Höhe.

Karte 2160 (14.11.): Gesamtbreite und Zielspaltenbreite samt Java entfernt
(`getGesamtBreite`/`getZielSpaltenBreite`/Verteilen/«Breiten zurücksetzen» — alte Stände mit
diesen Feldern ignoriert die Ablage beim Laden). Neu: **exakte Breite eintragen** — Doppelklick
auf den Modus-Knopf im Modus «Vergrössern» (Resize) klappt im Ansicht-Reiter ein Feld auf
(Ziel = zuletzt gezogene Spalte, Vorschlag = ihre Breite; Wert < 44 px wird verworfen). Der
Wert landet über `persist()` im aktiven Profil. Im Modus «Verschieben»/«Anpassen» stellt der
Doppelklick weiterhin den festen Stand her (Runde 7).

Runde 7 (13.11.): Reiter «Breiten» entfernt — Breiten zieht man im Modus Resize. Neu im
Ansicht-Reiter: «Aktuellen Stand festhalten» merkt Breiten und Reihenfolge
(`TableState.festerStand`, wandert mit ins Profil); ein **Doppelklick auf den Modus-Knopf**
stellt die Tabelle genau darauf zurück (`anzeige.festerStandHerstellen(tabelle)`). Modus-Knopf
heisst «Anpassen»/«Adjust», in diesem Modus outline, sonst gefüllt; Reorder und Resize haben
eigene Symbole, die Spaltenköpfe zeigen im jeweiligen Modus ein Griff-Viereck (Reorder links
am Titel, Resize rechts). Skript und Stil lädt das Tag jetzt immer, auch ohne `mitBreiten`.

Runde 6 (13.11.): Widget mehrsprachig (de/en/fr/it, Bundle
`ch.plaintext.boot.table.tablesettings`, Basis = de), Meldungen als Growl (FacesMessages,
globalGrowl des Templates — kein Meldungs-Panel mehr), Dreifach-Modus-Schalter, Papierkorb
im Profil, Hoch/Runter-Buttons der Reihenfolge-Liste entfernt (nur Griff), Paginator- und
Breiten-Layout aufgeraeumt, Vorgabe-Spaltenbreiten x1.3 (gespeicherte Breiten unveraendert); seit Karte 3044 abzueglich 28 px Innenabstand, nie unter der Vorgabe.

Diese Datei erklärt zwei Dinge: wie man den Bedienbereich einer Tabelle einbaut und wie
das Speichern pro Person funktioniert (und wo die bekannten Fallstricke liegen).

## 1. Minimaler Einsatz

```xhtml
<h:form id="fm">
    <pt:tableSettings anzeige="#{meinBackingBean.anzeige}" tabelle=":fm:tbl"
                      legend="Anzeige einrichten"/>
    <p:dataTable id="tbl" value="#{meinBackingBean.zeilen}" var="z"
                 draggableColumns="#{meinBackingBean.anzeige.verschiebenAktiv}"
                 resizableColumns="#{meinBackingBean.anzeige.groesseAendernAktiv}">
        <p:ajax event="colReorder" listener="#{meinBackingBean.anzeige.onColReorder(event, ':fm:tbl')}"
                update="fm:anz-bereich :fm:tbl"/>
        <p:column headerText="Name">...</p:column>
    </p:dataTable>
</h:form>
```

Pflicht-Attribute: `anzeige` (das `TableSettings`-Objekt der Seite), `tabelle` (Suchausdruck
für Ajax-Updates, **mit führendem Doppelpunkt**, also `:fm:tbl`). Optional: `settingsId`
(nur bei zwei Bedienbereichen auf einer Seite), `legend`, `tabelleDomId`.

Die drei Verdrahtungszeilen an der Tabelle sind Pflicht — ohne sie bleibt der Modus-Schalter
im Panel wirkungslos (das Tag kann fremde Komponenten nur anbieten). Seit Runde 6 (13.11.)
ist der Schalter ein Dreifach-Umschalter: «Spalten anpassen» (beide aus) -> «Verschieben»
(draggableColumns an) -> «Vergroessern» (resizableColumns an) -> zurueck. Er setzt genau die
beiden Eigenschaften, die hier gebunden werden. Breiten wirken, wenn die Seite zusätzlich bindet:
`width="#{anzeige.breite('key')}"` je Spalte und `tableStyle="#{anzeige.tabellenBreite}"`
(siehe JavaDoc `TableSettings`), Paginierung wie im Tag-Kopfkommentar beschrieben.

## 2. Das TableSettings-Objekt

```java
@Inject /* oder Spring @Autowired */ TableStateStore store;

public TableSettings anzeige() {
    return new TableSettings("seite", true, 200); // Seitenname, mitBreiten, Vorgabe Zeilen/Seite
}
```

Der Konstruktor lädt den gespeicherten Stand über `TableStateStore`. root bringt
`UserPreferenceTableStateStore` mit (JSON je Benutzer und Mandant in `UserPreference`) —
eigene Apps können das `TableStateStore`-Interface implementieren und injizieren.

**Ablage austauschen (Karte 2086).** `ch.plaintext.boot.table` liegt nur noch im Artefakt
`plaintext-root-tablesettings`; root-common hängt davon ab. Der Default-Store kommt per
AutoConfiguration (`ch.plaintext.boot.tablestore.TableStateStoreAutoConfiguration`) und nur,
solange die App **keine eigene `TableStateStore`-Bean** hat (`@ConditionalOnMissingBean`). Eine
eigene Ablage ist also einfach eine Bean dieses Typs, ohne Property, Exclude oder `@Primary`.
Benutzer und Mandant liefert die Bean `TableStateOwner` (aus `PlaintextSecurity`); ein eigener
Store injiziert sie, statt selbst die Security zu fragen. `TableState` ist tolerant gegenüber
unbekannten Feldern (`@JsonIgnoreProperties(ignoreUnknown = true)`).

**Seiten-API aus dem Inventar (Karte 2086):**

| Bedarf | API |
|---|---|
| Paginator-Vorgabe oben/unten/beides/aus | `new TableSettings(seite, mitBreiten, PagingVorgabe.oben(50))`, `PagingVorgabe.aus()` |
| Spaltenreihenfolge per `displayPriority` | `<p:column displayPriority="#{x.anzeige.displayPriority('key')}">`, Block am Ende: `#{x.anzeige.prioAmEnde}` |
| Seitenspezifische Werte (Filter, Schalter), auch im Profil | `pageValue(key)`, `pageFlag(key)`, `setPageValue(key, wert)` + `persist()` |
| Spalte zählt nur, wenn gerendert | `setSpaltenBedingung(key, () -> bean.isSucheGelaufen())` (serialisierbar) |
| Seite nach Profilwechsel neu aufbauen | `setNachProfilwechsel(() -> bean.zeilenNeu())` (serialisierbar) |
| Seitenschlüssel/Spalten zur Laufzeit wechseln | `neuAufsetzen(seite, store, spalten)` |
| Anderer Name in der Spaltenliste, nicht abwählbar, nicht verschiebbar | `TableColumn.listenLabel`, `waehlbar`, `verschiebbar`; `knopfSpalte(...)`, `ausBlock(...)`, `blockPlatzhalter(...)` |
| Aufgeklappte Zeilen (Baum) | `anzeige.getState().expand(zeile)`, `collapse(zeile)`, `isExpanded(zeile)` (max. 2000) |

Pflichtspalten (nie ausblendbar, immer sichtbar) deklariert die Seite:

```java
anzeige.markPflicht("name"); // Spalten-Key, siehe TableColumn#getKey
```

Spalten-Keys entstehen aus dem Kopftext (`TableSettings#keyFromHeader`) — der `headerText`
einer Spalte ist damit Teil des gespeicherten Zustands. Kopftexte nicht leichtfertig ändern;
bei Änderungen migriert `gemergt`-Logik unbekannte Keys an den Schluss statt sie zu verlieren.

## 3. Wie das Speichern funktioniert (und warum es so kompliziert ist)

Stand lebt in `TableState` (columnOrder, sichtbare Spalten, Breiten, Paginator, Profil).
Persistiert wird über `TableSettings#persist()` → `TableStateStore#save`, aufgerufen von den
Listener-Methoden (`onVerschiebenChange`, `onColReorder`, `onSichtbarkeitGeaendert`, …).

Drei Mechanismen muss man kennen:

1. **Reihenfolge vor dem Rendern** (`<f:event preRenderComponent>` am Wrap): sortiert die
   `p:column`-Kinder der Tabelle an den gespeicherten Stand. PrimeFaces rendert statische
   Spalten in Komponenten-Reihenfolge — ohne diesen Schritt wäre der gespeicherte Stand nach
   jedem Neuladen wieder weg.

2. **Kopf-Zug (Spalten per Ziehen im Kopf)**: PrimeFaces schickt `colReorder` nur als
   from/to-Indizes. `TableSettings#reihenfolgeAnwenden` liest beim erneuten Rendern das
   `_columnOrder`-Feld des Requests und übernimmt es (Fix-Runde 2, Karte 1853).

3. **Panel-Griff (`p:orderList` im Spalten-Reiter)**: PF 16 **consumt das `reorder`-Event
   intern** (`OrderList.queueEvent` legt es in `customEvents`, überschreibt `validate`) —
   weder `listener` noch `oncomplete`/`onstart` am `<p:ajax>` laufen jemals. Der Browser
   sendet die neue Ordnung aber mit dem reorder-Request im versteckten `_values`-Feld der
   Liste. `TableSettings#neueReihenfolgeAusRequestUebernehmen` liest beim erneuten Rendern
   (derselbe `preRenderComponent`-Weg) alle Request-Parameter, deren Werte ausschließlich
   bekannte Spalten-Keys sind, und persistiert bei Abweichung. **Der Wrap muss dazu im
   `update` des reorder-Ajax stehen** — sonst rendert er beim reorder-Request gar nicht
   und der Feldweg läuft nie (live auf PROD gemessen, 12.11.2026). Das Ziel kommt per
   `binding="#{anzeige.reihenfolgeZiel}"` in das Update: aus der Liste heraus ist keine
   relative Id möglich, weil `p:orderList` ein NamingContainer ist, und die Form-Id kennt
   das Tag nicht. Beweis: `SpaltenReihenfolgeDragPlaywrightIT` in plaintext-guild (Drag →
   Reload → Reihenfolge steht).

**Für KIs: was NICHT funktioniert** (alle messbar erprobt, Karte 1853 Runde 3):
- `listener` am `<p:ajax event="reorder">` — feuert nie.
- `oncomplete` + `p:remoteCommand` — das remoteCommand-Skript kommt im PF-16-Lebenszyklus
  innerhalb von OverlayPanel/Tabs nicht zuverlässig ins DOM (gemessen: `typeof fn ===
  "undefined"`); und PF ruft das Behavior-Callback beim OrderList-Sortable nicht auf.
- `p:toggleSwitch` pro Zeile in `p:orderList` — orderList ist keine Iterationskomponente,
  alle Schalter bekommen dieselbe Widget-Id. Seit Runde 3/4 ist es eine schlichte Checkbox
  (`data-spalte`, `data-pt-remote`), Listener in `js/table-settings.js`.

## 4. Tests, die den Vertrag sichern

- `TableSettingsSpaltenauswahlTest` (root-common): Sichtbarkeit/Pflichtspalten.
- `SpaltenReihenfolgeDragPlaywrightIT` (plaintext-guild-webapp): Drag-Regression, beide
  Wege (Kopf-Zug + Panel-Griff). Läuft gegen die lokal installierte root-Version:
  `mvn verify -pl plaintext-guild-webapp
  -Dit.test=SpaltenReihenfolgeDragPlaywrightIT -Dplaintext-root.version=3.9.0-SNAPSHOT`
  (die Version, die lokal installiert ist — sonst misst der Test einen fremden Stand).
- `PlaintextRootTemplateDriftTest` (root-archtests): sha256 über Tag/CSS/JS. **Jede Änderung
  an einer der drei Dateien erfordert den Hash-Nachzug** (`sha256sum <datei>`, in der Map
  ersetzen). Die Kopie im `plaintext-oblique-theme`-Repo (Karte 1088) muss Änderungen
  separat übernehmen, sonst wird dessen Build beim nächsten root-Bump rot.

## 5. CSP

Kein Inline-JS/kein `on…`-Attribut im Tag (Welle 4, `script-src` ohne `'unsafe-inline'`).
JS-Verdrahtung läuft über `data-pt-*`-Attribute und delegierte Listener in
`js/table-settings.js`. Beim Erweitern des Tags gilt: neues Verhalten = neues `data-`
Attribut + Listener in dieser Datei.

## 6. Growl-Feedback (Runde 4)

Gelungene Änderungen meldet das Tag kurz oben rechts: Spaltenbreite geändert (freies Ziehen
und Setzen-Knopf) sowie Spaltenreihenfolge geändert (Kopf-Zug). `TableSettings#growl` legt
eine globale FacesMessage ab; zeigt tut sie das eine `globalGrowl` des Templates (Karte 1547,
aktualisiert sich per `p:autoUpdate` bei jedem Ajax-Response) — das Tag trägt bewusst KEIN
eigenes `p:growl` (Regel: ein Growl pro Seite, `EinGrowlProSeiteTest`). Seiten verdrahten
nichts. Der Panel-Griff und die Sichtbarkeit melden bewusst nur die Textzeile: Ihre Requests
rendern oft, ein Growl pro Render waere Laerm.

