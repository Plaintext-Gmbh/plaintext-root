# Start page of an instance

An instance decides what «Home» opens: the dashboard, a page of its own or a page from the menu. Why:
[ADR 0012](../adr/0012-home-folgt-der-startseite.md).

```mermaid
graph LR
    HOME["Home"] --> U{"start page<br/>of the user?"}
    U -->|yes| P1["that page"]
    U -->|no| F{"chosen in<br/>the form?"}
    F -->|yes| P2["that page"]
    F -->|no| C{"set in<br/>application.yml?"}
    C -->|yes| P3["that page"]
    C -->|no| D["dashboard"]
```

If the page has disappeared or someone may not open it, the dashboard appears.

## In the form

*Root → Einstellungen* (role `ROOT`) takes effect at once:

- **Page and content.** The own page has one text per language (de, en, fr, it), at most 5000 characters, with a preview. German is mandatory
  and applies to every language without a text.
- **«Home anzeigen» off** removes the menu entry, and the logo and `home.html` lead to the start page.
- **«Dashboard anzeigen» off** removes the menu entry, and `index.html` leads to the start page.
- **The form wins over the files**, language by language. An emptied field hands the language back to the file, «Zurücksetzen» everything.

## By file

1. In the `application.yml` of the instance: `plaintext.security.startseite: home.html`.
2. Next to it `startseite.html`, optionally `startseite.en.html` and so on. Another place: `plaintext.startseite.verzeichnis`, default
   `PLAINTEXT_KONFIG_VERZEICHNIS` or `/data/config`. Changes take effect on the next request.

## What the content may contain

Only the content, without `<html>` and `<body>`. Text, headings, lists, tables, images, links and `class` are allowed. root removes scripts,
`style`, forms, iframes and images from other addresses: include images as a path of this instance.

| Class | Effect |
|--------|---------|
| `pt-start-held` | head area, text next to image |
| `pt-start-karten`, containing `pt-start-karte` | cards side by side, stacked on a phone |
| `pt-start-knoepfe`, containing `a.pt-start-knopf` | buttons; with `pt-start-zweit` outlined only |

```html
<section class="pt-start-held">
  <div>
    <h1>What the product does</h1>
    <p>One sentence on the benefit.</p>
    <div class="pt-start-knoepfe"><a class="pt-start-knopf" href="liste.html">Get started</a></div>
  </div>
  <img src="/start/bild.webp" alt="Description">
</section>
```
