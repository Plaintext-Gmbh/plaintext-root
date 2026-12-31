# Adjustable table without JSF (Karte 3446)

The counterpart of `pt:tableSettings` for [pages with Thymeleaf and htmx](THYMELEAF_PAGES.md): sort, filter, page, and per person
and tenant order, width and visibility of the columns, rows per page and named profiles. Complete example:
`plaintext-root-webapp/src/test/java/beispiel/TabellenSeite.java` with `src/test/resources/templates/beispiel/tabelle.html`.

```mermaid
flowchart LR
  P[Page describes the columns<br/>Tabelle] --> T[Tabellen<br/>filter, sort, one page]
  S[(TableStateStore<br/>person and tenant)] <--> T
  H[Session<br/>filter, page number] <--> T
  T -->|Sicht| V[huelle/tabelle.html]
  V -->|POST aktion=tabelle| T
```

## Use it

**Controller.** The description is the closed list of what may be shown, sorted and filtered.

```java
private final Tabellen tabellen;

private final Tabelle<Person> tabelle = new Tabelle<>("personen", PagingVorgabe.unten(20),
        Spalte.<Person>wert(new TableColumn("name", "Name", 200, true, true), Person::name).mitFilter(Filter.TEXT).eigeneZelle(),
        Spalte.<Person>wert(new TableColumn("ort", "Ort", 120), Person::ort).mitFilter(Filter.AUSWAHL),
        Spalte.<Person>wert(new TableColumn("lohn", "Lohn", 120), Person::lohn).nur(() -> darfLohnSehen()),
        Spalte.knopf(TableColumn.knopfSpalte("aktion", 60, "Aktion", true)));

@GetMapping
String liste(Model model) {
    model.addAttribute("tabelle", tabellen.sicht(tabelle, service.alleDieIchSehenDarf()));
    return "personen/liste";
}

@PostMapping(params = "aktion=tabelle")
String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
    tabellen.aendere(tabelle, werte, ziel);
    return "redirect:/personen.html";
}
```

**Template.** One cell per column with `eigeneZelle()` or `knopf()`, all others show their value.

```html
<div th:replace="~{huelle/tabelle :: tabelle(${tabelle}, ~{::zelle})}">
    <th:block th:fragment="zelle" th:switch="${spalte.schluessel}">
        <a th:case="'name'" th:href="@{/personen.html(id=${zeile.id})}" th:text="${zeile.name}"></a>
    </th:block>
</div>
```

## What to know

- `sicht` gets only rows the caller may see. The table restricts columns, not rows.
- A column with `nur(…)` that says no is neither rendered, nor offered, nor filterable, nor sortable, also not by a request built by hand.
- Filter and page number are in the session, per person and tenant. The address carries at most `tabelle` and the page number.
- The rows are a loaded list; only one page of them is rendered. Too many rows to load: page in the database with `Blatt` instead.
- A page may hold several tables: give each its own key and call `aendere` for every one of them.
- On the phone rows become cards; sorting and filtering are in the opened panel. `nichtAmTelefon()` leaves a column out there, a value
  without content disappears by itself.

## Convert a JSF table

1. Take over the **key** of `new TableSettings("<key>", …)` and the keys of all columns unchanged. Both kinds of table read the same saved
   state, so order, widths, sorting and profiles stay, and the way back to the JSF page loses nothing.
2. Turn `new TableColumn(…)` into `Spalte.wert(…)` or `Spalte.knopf(…)`, `filterBy` into `mitFilter`, `rendered` with a right into `nur`.
3. Move the cell contents of `p:column` into `zelle`, the row buttons into forms with `th:action`.
4. Values kept with `setPageValue` remain reachable through `tabellen.anzeige(tabelle)`.
5. Different from JSF: there is no three-state button; while the panel is open, headers can be dragged and resized. A click on a row does
   nothing.
