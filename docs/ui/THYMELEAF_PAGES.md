# Pages with Thymeleaf and htmx (Karte 3159)

New modules build their pages with Thymeleaf and htmx, existing pages stay on JSF and PrimeFaces. Both live side by side in
one application, share menu, header, colours and rights, and look the same. This page tells how a new page comes about.
The complete example is the test page of root: `plaintext-root-webapp/src/test/java/beispiel/BeispielSeite.java` with
`src/test/resources/templates/beispiel/beispiel.html`.

## A new page in five steps

**1. Controller.** One address per page, ending in `.html`; every action goes through this address (`params = "aktion=…"`).

```java
@Controller
@RequestMapping("/vertraege.html")
@RequiredArgsConstructor
@MenuAnnotation(title = "Verträge", link = "vertraege.html", icon = "pi pi-file", moduleId = "vertraege",
        menuId = "vertraege", roles = {"USER"})
public class VertragSeite {

    @InitBinder("vertrag")
    void felder(WebDataBinder binder) {
        Formular.binde(binder, "bezeichnung", "kontaktId", "beginn");   // never id, tenant or computed values
    }

    @ModelAttribute("vertrag")                                          // the only way from an id to an object
    Vertrag vertrag(@RequestParam(required = false) Long id) {
        return id == null ? new Vertrag()
                : service.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping
    String liste(@RequestParam(defaultValue = "1") int seite, @RequestParam(defaultValue = "20") int zeilen, Model model) { … }

    @PostMapping(params = "aktion=speichern")
    String speichern(@ModelAttribute("vertrag") Vertrag vertrag, BindingResult fehler, RedirectAttributes ziel, …) { … }
}
```

`service.findById` must know the tenant of the caller. Another tenant's id answers 404, as if it did not exist.
It hands out a copy or a detached object, never the managed entity: Spring fills in the form before it is checked, and with open-in-view
(the Spring default) a later transaction of the same request would store the rejected values.
After writing: `redirect:` to the page with the flash attribute `meldung` (`Meldung.info(…)`, `Meldung.fehler(…)`). The frame
translates title and text; values become placeholders in the CSV of the module ([translations](../TRANSLATIONS.md)).

A secret that is shown once (a new API token) is the exception: answer the POST with the page and `Cache-Control: no-store`. A flash
attribute would store it in the session (`ApiTokenSeite`).

**2. Template** under `src/main/resources/templates/<module>/`. `huelle/seite` brings menu, header, settings and footer.

```html
<html xmlns:th="http://www.thymeleaf.org" th:replace="~{huelle/seite :: seite(${i18n.text('Verträge')}, ~{::inhalt})}">
<th:block th:fragment="inhalt"> … </th:block>
</html>
```

**3. Building blocks** from `huelle/bausteine`, styles from `pt-seite.css` and the tokens of [UI_GRUNDLAGE.md](UI_GRUNDLAGE.md):

| Block | Use |
|---|---|
| `kopf(titel, untertitel, aktion)` | page header with one main action; without one pass `~{}`, never `null` |
| `leer(text, weg)`, `blaettern(blatt, adresse)` | empty list, pages of a list (`Blatt.von(list, seite, zeilen)`); parameters in `adresse` stay, their values already encoded |
| `dialog(titel, zurueck, inhalt)` | dialog with ✕ at the top right; `zurueck` is the address without the dialog. On the phone the title and the closing `.pt-reihe` stay visible: put the buttons last, directly in the dialog, its form or its one wrapping element |
| `datum(feld)` | date as TT.MM.JJJJ on every device, with the calendar of the browser; needs `Formular.binde` |
| `fehler(feld)` | error below a field |
| `<select data-pt-suche>` | selection with a search field; all entries come with the page, meant for up to a few thousand |
| `th:hx-confirm="${i18n.text('…')}"` on a form | question before an action |
| `class="pt-kasten"` with `<details>` and `<summary class="pt-eintrag">` | list whose entries unfold, details as `<dl class="pt-daten">` |
| `<fieldset class="pt-wahl">`, `class="pt-eingabe"` | choice as cards, field with label above and hint below |
| `data-pt-kopie="<id>"`, `data-pt-kopiert="…"` on a button | copies the text of that element, then shows the second text |
| `data-pt-auge="<id>"` on a button, `data-pt-staerke="<id>"` | shows a password; bar with its strength (`profil/mein-profil.html`) |
| `data-pt-max-mb="<n>"`, `data-pt-zu-gross="…"` on a file field | refuses a larger file before it is sent, with that text (`profil/mein-profil.html`) |
| `<input type="checkbox" class="pt-schalter">` in a form with `hx-trigger="change"` | switch that saves at once |
| `<input type="search" data-pt-filter>` before `label.pt-haken` | search in a list of checkboxes |
| `class="pt-tabelle"`, `th:data-titel`, `pt-mobil-aus` | table that turns into cards on a phone |
| `huelle/tabelle :: tabelle(sicht, zelle)` | table everyone can adjust, sort and filter: [ADJUSTABLE_TABLE.md](ADJUSTABLE_TABLE.md) |

**4. Texts** in German through `${i18n.text('…')}`; en, fr and it in `src/main/resources/i18n/<module>.csv`.
Write `i18n.text`, not `@i18n.t`: in
`th:replace`, `th:insert` and `th:attr` Thymeleaf refuses bean references (`@bean`), `t(` and the word `new` followed by a space, also
inside a text. Put such a value into a variable with `th:with` first.
`PlaintextI18nSeedTest` reads `.html` templates as well and turns red when the English line is missing.

**5. Tests**: without the role, without the CSRF token, with the id of another tenant, and the page in the browser.
`ThymeleafSeitePlaywrightIT` shows all four.

## What root takes care of

- **Links and forms** inside the page run through htmx (`hx-boost`); the server always answers with the whole page and the
  browser exchanges `#inhalt`. A link to another page loads it completely. No fragments and no JavaScript in the module.
- **CSRF**: `th:action` on a form adds the token. Never write a changing `@GetMapping`.
- **Page protection**: the guard checks addresses with page extensions only and takes the roles from the menu entry.
  Therefore the rule `PlaintextControllerSeiteTest` demands `.html` and a menu entry with `moduleId` for every view of a
  controller that has a menu entry, a `.html` address or uses `Blatt`, `Formular` or `Meldung`. Whatever slips through fails when it is
  opened: the frame refuses to render under another address. Exceptions with a reason:
  `controller-seite <class>.<method>  # why` in `plaintext-arch-allowlist.txt`.
- **`*.html` and JSF**: `UrlRewriteConfig` forwards `.html` to `.xhtml` unless a controller serves the address (a JSF page of the same name wins), and takes
  `*.html` away from the FacesServlet. An entry `"*.html"` under `joinfaces.faces-servlet.url-mappings` in the
  `application.yml` of an instance has no effect any more and can be removed at leisure.
- **Old addresses**: once a page has moved here from JSF and its `.xhtml` file is gone, `UrlRewriteConfig` leads `x.xhtml` to `x.html`.
- **Tour**: [TOUREN.md](TOUREN.md) applies, with `seite=/vertraege.html`.
- **htmx** is served from the template module, version in `NOTICE`; no CDN, no `eval` (`allowEval: false`).

Whoever changes `includes/topbar.xhtml`, `config.xhtml` or `farbwahl.xhtml` changes `templates/huelle/kopfzeile.html` as well.
