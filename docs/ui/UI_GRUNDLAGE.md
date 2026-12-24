# UI 2 — the foundation in root (card 1548)

Five principles for **new** pages in the applications (decision of 15 October 2026). root supplies the building blocks.
The living reference is `/styleguide.html` (Admin → Styleguide, from `plaintext-modul-styleguide`); screenshots
(light/dark, 1440/390) are in `docs/ui/1548/`.

| Principle | Building block |
|---|---|
| 1 One page header | `pt:seitenkopf titel untertitel mehr` with `ui:define name="aktion"` / `"mehr"` |
| 2 Tables | `pt:tabelle` (paginator from page 2 on, `leerText`/`leerWeg`), `pt:colAmount` with `tabular-nums`, row actions `styleClass="pt-zeilenaktionen"` |
| 3 One language, one place for messages | one `globalGrowl` and one `p:confirmDialog` in the template, German locale (card 1547); a lint forbids a `p:growl` of one's own |
| 4 Tokens | `plaintext-layout/css/layout.css`: surface, text, accent, status; `--pt-abstand-1..4`; `--pt-radius`; one font in three sizes; dark as a second set of variables; `pt:chip` |
| 5 Mobile | `pt:tabelle` as cards (`pt-mobil-aus`), `pt:filter`, `.pt-nur-gross`, page header with one action |

## A new page

New modules use Thymeleaf and htmx: [THYMELEAF_PAGES.md](THYMELEAF_PAGES.md). What follows applies to JSF pages.

```xml
<h:form id="fm">
    <input type="hidden" name="_csrf" value="#{_csrf.token}"/>
    <pt:seitenkopf titel="#{i18n.t('Verträge')}">
        <ui:define name="aktion">
            <p:commandButton value="#{i18n.t('Neu')}" icon="pi pi-plus" action="#{vertragBean.neu}"/>
        </ui:define>
    </pt:seitenkopf>
    <pt:filter>
        <p:inputText value="#{vertragBean.suche}" placeholder="#{i18n.t('Suche')}" a:aria-label="#{i18n.t('Suche')}"/>
    </pt:filter>
    <pt:tabelle value="#{vertragBean.liste}" leerText="#{i18n.t('Noch keine Verträge.')}"
                leerWeg="#{i18n.t('Mit «Neu» legen Sie den ersten an.')}">
        <pt:colText header="#{i18n.t('Nummer')}" value="#{row.nummer}"/>
        <pt:colText header="#{i18n.t('Kunde')}" value="#{row.kunde}"/>
        <pt:colText header="#{i18n.t('Ort')}" value="#{row.ort}" colClass="pt-mobil-aus"/>
        <p:column headerText="#{i18n.t('Status')}"><pt:chip text="#{row.status}" art="ok"/></p:column>
        <pt:colAmount header="#{i18n.t('Betrag')}" value="#{row.betrag}" currency="CHF" colClass="pt-mobil-aus"/>
    </pt:tabelle>
</h:form>
```

Rules the lint enforces (`PlaintextUiGrundlageLinterTest`): no `style="…"`, no `p:growl` of one's own, `_csrf` in every
`h:form`. What existed before is frozen per file in `plaintext-ui-bestand.txt` and may only shrink.

`p:inputText` and `p:selectOneMenu` know no `ariaLabel`. On `p:inputText` the label is the pass-through attribute
`a:aria-label` (`xmlns:a="jakarta.faces.passthrough"`), on `p:selectOneMenu` the plain `aria-label`: PrimeFaces puts that one
on the focusable field, a pass-through attribute would end up on the outer `div`.

## All rules, checked at build time (card 3151)

`PlaintextPrimeUnitTest` checks every page of this repository against the shared rules in
[plaintext-primeunit](https://github.com/Plaintext-Gmbh/plaintext-primeunit): structure, attributes that the PrimeFaces
version in use really has, Ajax targets, phone, styling, accessibility, wording and translations. That repository also
holds the guide with one sample page each for a list, a dialog and a form.

- A finding names file, line, reason and a correct example. All findings: `target/primeunit.json` in the webapp.
- What existed before is frozen in `primeunit-frozen.txt` and may only shrink. Never edit it by hand to make a build green.
- A deliberate exception goes into `primeunit-exceptions.txt` with its reason and card.
- One page without Maven, after the first test run:
  `java -cp "$(cat plaintext-root-webapp/target/primeunit-klassenpfad.txt)" ch.plaintext.primeunit.PlaintextPrimeUnit <page>`

## Pictures of the sample pages (card 3153)

`MusterBilderPlaywrightIT` compares the three sample pages of `plaintext-primeunit` (list, dialog, form) and the style guide
with the accepted pictures in `plaintext-root-webapp/src/test/resources/bilder`: light and dark, 1440 and 390 px wide. Only the
content is compared; menu, top bar and footer are left out because every new page or version changes them.

- **Red:** the message names page, number of differing pixels and their area. The picture and the difference in red are in
  `plaintext-root-webapp/target/bildvergleich` after a local run.
- **Run it locally:** `mvn install -DskipTests`, then `./bildvergleich.sh`. It needs Docker, because the pictures hold only with
  the fonts of the Playwright image. A plain Maven run on the host skips the test. After a change to the template build the
  webapp too: it carries a copy of the CSS.
- **The change is intended:** `./bildvergleich.sh abnehmen`, look at the pictures in the pull request, commit them with the
  change. A new version of Playwright, of `plaintext-primeunit` or of the style guide can need the same.

## Buttons and frames: spacing comes from the shell (card 3004)

- **Buttons never stick together.** Every `.ui-button` has a margin of `2px 4px` from `button-spacing.css`, i.e. 8 px
  between two buttons in a row and room when they wrap. Pages set no `margin` of their own on buttons. Exceptions are
  composite controls (button set, split button, input group, paginator, date picker, chips); they are listed centrally
  in the same file.
- **Button bar:** buttons, checkbox and label in one row belong in `<div class="pt-knopfleiste">` (flex, `gap: 8px`,
  wraps; the buttons inside have no margin of their own).
- **Frames keep their distance:** `.card` on application pages has a padding of `var(--pt-abstand-4)` (1.5rem) from
  `layout.css`, so that frames never stick to inner panels or text.
- Selectors of the shell begin with `body`; otherwise `theme.css` wins (`body .ui-button{margin:0}`).

## Classes for the content (card 3044)

| Class | What for |
|---|---|
| `pt-karte` | framed surface below the page header, replaces the outer `p:fieldset` |
| `pt-formular` | on `h:panelGrid columns="2"`: label left, field right, stacked on a phone |
| `pt-hinweisbox` | one sentence that should stand out; plus `-ok`, `-warnung` or `-fehler` |
| `pt-zeile-warnung`, `pt-zeile-fehler` | table row with a state, through `rowStyleClass` |
| `pt-text-ok`, `-warnung`, `-fehler` | coloured text; for a status prefer `pt:chip` |
| `pt-leise`, `pt-klein`, `pt-code`, `pt-umbruch`, `pt-lesebreite` | secondary text, small print, technical text, free text with line breaks, reading width |
| `pt-tabelle-breit` (next to `pt-tabelle`) | table with many columns: scrolls inside itself from tablet width down instead of cutting off buttons |

- **Column widths:** `pt-tabelle` sizes them by content. With `tableStyle="width: …"` (also through `pt:tableSettings`)
  they stay fixed. Two tables side by side in one `h:panelGrid` need a rule of their own in the page.
- **No message area of your own:** the template shows every message in the `globalGrowl`. `p:messages` only in a dialog.
- **No fixed colours:** use `--pt-…`. The old names (`--surface-*`, `--text-color`, `--primary-color`) are aliases for
  existing pages; new pages do not use them.
- **Dialogs:** every `p:dialog` carries `styleClass="mobile-safe"` and no fixed `width`. The class limits the width to
  the screen and keeps the buttons reachable on a phone (card 3151).

## Colour variants

Three: **green** (default for new users), **blue** (fallback for anything unknown) and **orange**. The former other
variants fall back to the nearest hue: turquoise/purple → blue, avocado/lime → green, red/crimson/yellow → orange.
Custom colours stay.

## For the applications when raising root

- Nothing has to change; existing pages look the same.
- To arm the lint, run once in the webapp module
  `mvn test -Dtest=PlaintextUiGrundlageLinterTest -Dsurefire.failIfNoSpecifiedTests=false -Dplaintext.arch.ui-grundlage=bestand-schreiben`,
  commit `plaintext-ui-bestand.txt`, then set `plaintext.arch.ui-grundlage=enforce` in the `systemPropertyVariables`
  (as in `plaintext-root-webapp/pom.xml`).
- An application with its own copy of the template gets `layout.css`, `ui-grundlage.js` and the new tags only once that
  copy is updated; until then just the new tags do not work there.

## Open

- Reduce `layout-light.css`/`layout-dark.css` to the tokens and merge them into one file (touches every existing page).
- Reduce the existing inline styles: 129 `style="` in 19 `.xhtml` files (as of 23 December 2026, card 3085). Most sit in
  the header, the colour picker, the login and the shared tags.
