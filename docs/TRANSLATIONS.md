# Translations

German is the source language: the German text is the key. A module brings its other languages along in
`src/main/resources/i18n/<module>.csv` (UTF-8, one line per language):

```
defaultLabel;languageCode;translatedText
Notiz speichern;en;Save note
Notiz speichern;fr;Enregistrer la note
Notiz speichern;it;Salva nota
```

- **Key:** exactly as in `#{i18n.t('Notiz speichern')}`, in the menu title or on the dashboard tile. At most 500 characters,
  no semicolon. German needs no line.
- **Every text of a page** goes through `i18n.t` and has a line for `en`, `fr` and `it`.
- **A sentence stays one key**, also with a value or markup inside. Write `%1`, `%2`, not `{0}` (the linter takes it for fixed text), and
  put the value in on the page: `#{i18n.t('Der Token «%1» wird gelöscht.').replace('%1', '' += t.tokenName)}`.
- **Complete:** the file holds every label the module uses, also those root already translates (`PlaintextI18nSeedTest`).
- **At every start** missing texts are created and corrected ones taken over. A text changed under *Root → Übersetzungen* stays;
  set it to `X_` to get the file text back.
- **A missing translation** shows the German text and is listed under *Root → Übersetzungen* as `X_…`.
- **One vocabulary for all modules.** If two files translate a label differently, `plaintext-root.csv` wins, then the file name in
  alphabetical order. The log names both, and the bus carries the list (`I18nSeedsRead`). A label with a meaning of its own needs
  a German text of its own («Neu beginnen» instead of «Neu»). `PlaintextI18nWiderspruchTest` is red in the pull request when a
  new or changed line has a wording no other released module uses. To improve a translation everywhere, the first module adds
  `i18n-widerspruch <Text_with_underscores>::<language>  # <reason>` to its `plaintext-arch-allowlist.txt`, the others follow.

**Messages from Java** (`FacesMessages`, `Meldung`) are translated when they are shown; the caller stays as it is. Values become
placeholders: `"Mandat '" + name + "' erstellt."` needs the line `Mandat '%1' erstellt.;en;Tenant '%1' created.` The entry with
the longest fixed text wins. An unknown message stays German and is not listed as a gap, because it may contain names.
`PlaintextMeldungenUebersetztTest` (in `plaintext-root-archtests`) is red in every repository that runs the shared rules when a message has
no line for en, fr or it. Lines from jars on the test classpath count, so root's own texts need no copy. It reads the source: a text that
arrives through another class is not seen. A choice inside the text (`"Angelegt" + (n > 0 ? ", " + n + " neu" : "")`) needs one line per branch. Exceptions: `// i18n-seed-ok` on the line of the call, or `i18n-meldung <path>  # <reason>` in
`plaintext-arch-allowlist.txt`.

**Reason of an exception:** use `FacesMessages.grund(e)`, never `e.getMessage()`. A sentence our own code wrote stays visible,
anything else becomes «Unerwarteter Fehler. …» and the details go to the log. The sentence needs its own line in the seed file;
after a colon (`"Fehler beim Speichern: " + grund(e)`) it is translated as well. `FacesMessages.uebersetzteMeldung` builds a
message for a `ConverterException`.

The language switch in the topbar is enabled per tenant with `branding.i18n.enabled`.
