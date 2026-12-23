# Guided tours

Cards 2714 (tour for all modules), 2792 (switched off per person), 2924 (purely by configuration).

The tour belongs to the template: `plaintext-layout/js/tour.js` and `css/tour.css` run on every page that uses
`/includes/template.xhtml`. A module needs no code for it, only a configuration file in its jar.

## Creating a tour (configuration, recommended)

One file per page, `src/main/resources/META-INF/plaintext-tour/<name>.properties`, UTF-8:

```properties
# seite = view id (path of the .xhtml in the jar)
seite=/shorts.xhtml
# without ziel: the step appears in the centre (welcome)
schritt.0.text=Willkommen bei Plaintext Shorts! ...
# ziel = CSS selector, the first matching element is highlighted
schritt.1.ziel=#wegKi
schritt.1.text=Der schnellste Weg: ...
# JSF ids with a colon as an attribute selector, without a backslash
schritt.2.ziel=[id="fm:ablage"]
schritt.2.text=...
```

- The order follows the number `N` in `schritt.N.*`; gaps are allowed.
- `text` is the German text; the template translates it with `i18n.t`. Like any other text, the translations belong in
  the module's language CSV (`src/main/resources/i18n/<module>.csv`).
- If the target is missing on the page (e.g. not rendered) or invisible, the step appears in the centre.
- Several files for the same page are merged. A file without `seite=` or without a `schritt.N.text` is skipped with a
  warning in the log.
- The files are read once, on the first request (`TourKonfiguration`, `plaintext-root-common`); a change takes effect
  with the next release of the module.

## A tour in the XHTML (older way, still valid)

An element with `data-tour="#{i18n.t('…')}"`, optionally `data-tour-nr` (order) and `data-tour-mitte`.
Both ways can be mixed on the same page.

## Behaviour

```
page with steps ──► button «Tour» bottom left ──► the tour starts by itself on the visit
                                                 │
                    done / × / Escape ───────────┴──► «tours off» for this person (user preferences,
                                                      POST /api/preferences/tour), button gone, in other
                                                      browsers too; switch on again under
                                                      Mein Profil → «Geführte Touren anzeigen»
```

If the colour choice of the first sign-in is open (card 3086), the tour waits until it is closed.

Without a sign-in the browser remembers the end per path in `localStorage`. Texts only reach the bubble through
`textContent`, never as HTML.
