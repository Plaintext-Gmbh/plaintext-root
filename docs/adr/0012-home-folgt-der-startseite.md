# «Home» follows the start page, an instance designs its own

* **Status:** accepted
* **Date:** 2026-12-22
* **Deciders:** Daniel (option B, 22.12.2026; Karte 3005)
* **Informed:** operations, consumers of plaintext-root

## Context

The menu entry «Home» always opened the dashboard (`index.html`). The start page of a user (Karte 1331) or an
instance (`plaintext.security.startseite`, Karte 1517) only counted for `/` and after the login. Products such as
slides want a product page as their start, and it has to be editable without a release of root or a module.

## Decision

1. «Home» and the logo open `home.html`. It redirects to the start page of the user, then of the instance, then to
   `index.html`. Whoever does not land on the dashboard gets a separate menu entry «Dashboard».
2. With `startseite: home.html` root shows the file `startseite.html` (optionally `startseite.<language>.html`) from
   the configuration directory of the instance, inside the normal template. Without the file: the dashboard.
3. The file is HTML and passes a jsoup allowlist: no script, style, form, iframe or event handler. Layout comes from
   the classes `pt-start-*`. It is read on every call, a change needs no restart.

## Consequences

* Positive: a start page is a configuration file; root and modules stay unchanged.
* Positive: instances without `startseite` still open the dashboard with «Home».
* Negative: instances and users with another start page now reach it with «Home»; the dashboard moves one entry down.
* Neutral: the rendered menu entry links to the target directly (`MenuLinkZiel`); every menu link has to answer 200
  without a redirect, the smoke test before a rollout stopped 3.176.0 for that. Only the logo and old links use the
  redirect of `home.html`.
* Neutral: the start page never widens access, the page guard still checks the target.

## Alternatives considered

| Option | Why not? |
| ------ | -------- |
| A: a JSF page in the module of the application | Every text change needs a module release (Daniel chose B). |
| C: a presentation in the full-screen player as start page | Only for applications with the presentation module, no entry into the application. |
| Markdown as well | A second format and a new dependency; HTML covers it, jsoup is already there. |
| Resolved link as the registered link of the menu entry «Home» | The page guard reads menu links as permission: every start page would be open to its user. |

## References

* [ui/STARTSEITE.md](../ui/STARTSEITE.md)
