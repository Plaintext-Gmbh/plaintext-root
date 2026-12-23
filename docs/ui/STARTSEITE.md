# An instance's own start page (card 3005)

Decision: [ADR 0012](../adr/0012-home-folgt-der-startseite.md).

## In the form (card 3042)

*Root → Startseite* (`startseite-setup.html`, role `ROOT` only) takes effect at once and without a restart:

- **What «Home» opens:** as configured, the dashboard, the instance's own page or a page from the menu. A start page set
  in the user account still takes precedence. If the page disappears later or someone may not open it, the dashboard
  appears.
- **Show the dashboard** («Dashboard anzeigen», card 3087): off means no menu entry, and the address `index.html` leads to
  the start page, also for people who have the dashboard as their own start page. Saving requires a start page other than
  the dashboard. If someone may not open it or it disappears later, the dashboard still appears, so nobody is locked out.
- **Content of the own page** per language (de, en, fr, it), at most 5000 characters, with a preview. German is
  mandatory and applies to every language without a text of its own.
- What is saved here takes precedence over the files below, language by language. An unchanged file text is not saved, so
  the file stays authoritative. An emptied field hands that language back to the file.
- **Reset** («Zurücksetzen») deletes the choice and all texts; after that the configuration of the instance applies again.

The values are stored in the global settings (`startseite.seite`, `startseite.dashboard`, `startseite.inhalt.<language>`).

![Form, light](3042/hell-1440.png)

More pictures: [dark](3042/dunkel-1440.png), [phone](3042/handy-390.png).

The open page in the menu (card 3087): [side menu before/after](3087/seitlich.png), [slim and horizontal](3087/formen.png),
[phone](3087/handy.png).

## By file

1. In the instance's `application.yml`: `plaintext.security.startseite: home.html`.
2. Put `startseite.html` (mandatory) next to it, optionally one per language: `startseite.en.html`, `startseite.fr.html`
   and so on. Another place: `plaintext.startseite.verzeichnis`, default `PLAINTEXT_KONFIG_VERZEICHNIS` or `/data/config`.

Changes to the file take effect on the next request. If `startseite.html` is missing, «Home» shows the dashboard.

The file contains only the content, without `<html>` and `<body>`. Text, headings, lists, tables, images, links and
`class` are allowed; root removes scripts, `style`, forms and iframes, and also images with a foreign or full address
(`https://…`, `//…`): include images only as a path of this instance.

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
