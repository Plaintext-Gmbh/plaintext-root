# Using `pt:tableSettings`

`pt:tableSettings` is the control panel of a table: visible columns, order, widths, paginator and named profiles, saved
per person. The tag, its CSS and its JavaScript are in `plaintext-root-template`, the Java side (`TableSettings`,
package `ch.plaintext.boot.table`) in `plaintext-root-tablesettings`.

## 1. Minimal use

```xhtml
<h:form id="fm">
    <input type="hidden" name="_csrf" value="#{_csrf.token}"/>
    <pt:tableSettings anzeige="#{myBackingBean.anzeige}" tabelle=":fm:tbl"/>
    <p:dataTable id="tbl" value="#{myBackingBean.rows}" var="z"
                 draggableColumns="#{myBackingBean.anzeige.verschiebenAktiv}"
                 resizableColumns="#{myBackingBean.anzeige.groesseAendernAktiv}">
        <p:ajax event="colReorder" listener="#{myBackingBean.anzeige.onColReorder(event, ':fm:tbl')}"
                update="fm:anz-bereich :fm:tbl"/>
        <p:column headerText="Name">...</p:column>
    </p:dataTable>
</h:form>
```

Mandatory attributes: `anzeige` (the page's `TableSettings` object) and `tabelle` (search expression for the Ajax
updates, **with a leading colon**, i.e. `:fm:tbl`). Optional: `settingsId` (prefix of the component ids, default `anz`;
only needed with two panels on one page), `legend` (title for accessibility) and `tabelleDomId`.

The three wiring lines on the table are mandatory. Without them the mode button in the panel has no effect, because the
tag can only offer this to a component that is not its own.

The page also has to bind what it wants to use:

| Wanted | Binding |
|---|---|
| column width | `width="#{x.anzeige.breite('key')}"` per column, `tableStyle="#{x.anzeige.tabellenBreite}"` on the table |
| paginator and page size | `paginator`, `paginatorPosition`, `rows`, `rowsPerPageTemplate` from `x.anzeige`, plus `<p:ajax event="page" listener="#{x.anzeige.onPage}"/>` |
| sorting | `sortBy="#{x.anzeige.sortMeta}"` and `<p:ajax event="sort" listener="#{x.anzeige.onSort}"/>` |

Living example: `nosec/tabellen-probe.xhtml` in the test resources of `plaintext-root-webapp`. For pages without JSF: [ui/ADJUSTABLE_TABLE.md](ui/ADJUSTABLE_TABLE.md).

## 2. How it behaves

- **Mode button** at the top of the panel, three states in turn: «Anpassen» (no handles in the table header),
  «Verschieben» (only the handles for moving), «Vergrössern» (only the handle for widening). The mode belongs to the
  session and is never saved.
- **Every change is saved at once.** There is no save button and no separate «fixed state».
- **«Feste Breite»** appears in the mode «Vergrössern». A double click on the handle of a column fills the empty field with
  the width of that column; if the field holds a value, the column gets exactly that width. Values below the minimum
  width are dropped. The field itself is never saved.
- **Default widths** are rendered 1.3 times as wide as configured, less 28 px of padding and never below the configured
  value. Saved widths are used unchanged.
- **Languages:** de, en, fr, it (bundle `ch.plaintext.boot.table.tablesettings`, base de).
- **On a phone** (below 768 px) saved widths do not apply; visibility and profiles do.

## 3. The `TableSettings` object

```java
private final TableSettings anzeige = new TableSettings("mypage", true, 20); // page key, with widths, rows per page

@PostConstruct
void init() {
    anzeige.init(store, List.of(                                   // store = the injected TableStateStore
            new TableColumn("name", "Name", 200, true, true),      // visible by default, mandatory
            new TableColumn("status", "Status", 120)));
}
```

`init` loads the saved state. A state that cannot be read is replaced by a fresh one instead of blocking the page. The
fifth value of `TableColumn` (`required`) makes a column mandatory: it stays visible even with «Alle aus».

**The key is part of the saved state.** Where PrimeFaces only reports the header text, `TableSettings#keyFromHeader`
resolves it to the key, so two columns must not share a header text.

**Replacing the store (card 2086).** root ships `UserPreferenceTableStateStore` (JSON per user and tenant in
`UserPreference`). It comes by auto-configuration (`TableStateStoreAutoConfiguration`) and only as long as the application
has **no `TableStateStore` bean of its own**. A store of your own is simply a bean of that type, without a property, an
exclude or `@Primary`. User and tenant come from the bean `TableStateOwner`; a store injects it instead of asking the
security layer itself.

**API for pages:**

| Need | API |
|---|---|
| default paginator top/bottom/both/off | `new TableSettings(page, withWidths, PagingVorgabe.oben(50))`, `unten(…)`, `beides(…)`, `aus()` |
| column order through `displayPriority` | `<p:column displayPriority="#{x.anzeige.displayPriority('key')}">`, block at the end: `#{x.anzeige.prioAmEnde}` |
| values of the page (filters, switches), also in the profile | `pageValue(key)`, `pageFlag(key)`, `setPageValue(key, value)` + `persist()` |
| a column counts only when rendered | `setSpaltenBedingung(key, () -> …)` (serialisable) |
| rebuild the page after a change of profile | `setNachProfilwechsel(() -> …)` (serialisable) |
| change page key and columns at runtime | `neuAufsetzen(page, store, columns)` |
| another name in the column list, not selectable, not movable | `TableColumn.listenLabel`, `waehlbar`, `verschiebbar`; `knopfSpalte(…)`, `ausBlock(…)`, `blockPlatzhalter(…)` |
| expanded rows (tree) | `anzeige.getState().expand(row)`, `collapse(row)`, `isExpanded(row)` (at most 2000) |

## 4. Pitfalls

- **Dragging in the list of the panel.** PrimeFaces consumes the `reorder` event of `p:orderList`: neither a `listener` nor `oncomplete` runs.
  The new order is read when the panel is rendered again, so **the panel must be part of the `update`**. The tag takes care of it.
- **No `p:toggleSwitch` per row** of the list: all switches would get the same widget id. The tag uses plain checkboxes.
- **No inline JavaScript** in the tag (content security policy). New behaviour is a `data-pt-*` attribute with a listener in
  `js/table-settings.js`.
- **Changed tag, CSS or JavaScript?** Update the sha256 in `PlaintextRootTemplateDriftTest`. A copy of the template kept elsewhere must take
  over the change itself.
- Messages come through the `globalGrowl` of the template; pages add no `p:growl`.
