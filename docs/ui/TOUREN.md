# Guided tours

A tour explains a page step by step. It belongs to the template and runs on every page that uses `/includes/template.xhtml`. A module needs no
code, only one file per page in its jar.

## Creating a tour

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
- A file without `seite=` or without a `schritt.N.text` is skipped with a warning in the log.
- A change takes effect with the next release of the module.

Older pages use `data-tour="#{i18n.t('…')}"` on the element, optionally with `data-tour-nr` and `data-tour-mitte`. Both ways can be mixed.

## Behaviour

- The tour starts by itself on every visit until it was finished or closed. The button «Tour» bottom left starts it again.
- Finishing or closing it switches tours off for this person, in every browser. Switch on again: *Mein Profil → «Geführte Touren anzeigen»*.
- Texts are shown as text, never as HTML.
- Without a sign-in the browser remembers the end per page.
- If the colour choice of the first sign-in is open, the tour waits.
