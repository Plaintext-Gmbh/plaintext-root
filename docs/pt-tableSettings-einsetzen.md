# Using `pt:tableSettings`

`pt:tableSettings` is the control panel of a table: visible columns, order, widths, paginator and named profiles, saved
per person. The tag, its CSS and its JavaScript are in `plaintext-root-template`, the Java side (`TableSettings`,
package `ch.plaintext.boot.table`) in `plaintext-root-tablesettings`. The jar of that module also packs the tag, CSS and JavaScript, for
applications without the template.

This page explains how to add the panel to a table, how saving works and where the known pitfalls are.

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

Living example: `useradmin.xhtml` in `plaintext-root-webapp`.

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

## 4. How saving works, and why it is complicated

The state lives in `TableState` and is saved through `TableSettings#persist()` → `TableStateStore#save`. Three mechanisms
are worth knowing:

1. **Order before rendering.** A `preRenderComponent` event on the panel sorts the `p:column` children of the table into
   the saved order. PrimeFaces renders static columns in component order; without this step the saved order would be gone
   after every reload.
2. **Dragging in the header.** PrimeFaces reports `colReorder` only as from/to indices. The new order is therefore read
   from the hidden `_columnOrder` field of the request (`TableReihenfolgeRequest`).
3. **Dragging in the panel's list (`p:orderList`).** PrimeFaces 16 consumes the `reorder` event internally: neither
   `listener` nor `oncomplete` of the `p:ajax` runs. The browser does send the new order in the hidden `_values` field of
   the list, and it is read from there when the panel is rendered again. **The panel must therefore be part of the
   `update` of the reorder request.** The tag takes care of this through `binding="#{anzeige.reihenfolgeZiel}"`.

What does **not** work (tried and measured, card 1853):

- a `listener` on `<p:ajax event="reorder">`: it never fires;
- `oncomplete` with a `p:remoteCommand`: inside overlay panel and tabs its script does not reliably reach the page;
- a `p:toggleSwitch` per row of the `p:orderList`: the list is not an iterating component, so all switches get the same
  widget id. That is why it is a plain checkbox (`data-spalte`, `data-pt-remote`) with a listener in
  `js/table-settings.js`.

## 5. Tests that hold the contract

- `TableSettingsSpaltenauswahlTest` (`plaintext-root-tablesettings`): visibility and mandatory columns.
- `PlaintextRootTemplateDriftTest` (`plaintext-root-archtests`): sha256 of tag, CSS and JavaScript. **Every change to one
  of these files requires updating the hash** in the test's map. A copy of the template kept elsewhere has to take over the
  change separately.

## 6. Content security policy and messages

- No inline JavaScript and no `on…` attribute in the tag. New behaviour means a new `data-pt-*` attribute plus a delegated
  listener in `js/table-settings.js`.
- Successful changes are reported briefly through the template's one `globalGrowl`. The tag deliberately has no `p:growl`
  of its own (`EinGrowlProSeiteTest`); pages wire nothing.
