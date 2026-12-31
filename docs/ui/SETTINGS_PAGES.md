# The two settings pages

What counts for one tenant is under Admin, what counts for the whole application under Root (Karten 3340, 3334).

```mermaid
graph LR
    ADMIN["ADMIN"] --> A["Admin → Einstellungen<br/>admin-einstellungen.html"]
    ROOT["ROOT"] --> A
    ROOT --> R["Root → Einstellungen<br/>setup.html"]
    A --> M["active tenant<br/>top bar, colour"]
    A -->|ROOT only| N["active tenant<br/>logo, footer, language switch,<br/>registration, links, sessions"]
    R --> G["whole application<br/>Home, dashboard, sign-in,<br/>all keys"]
```

- **Rights** are checked in the controllers, not only by hiding: `AdminEinstellungenSeite` (`TopbarJeMandat.isSetzbar`: ADMIN or ROOT, tenant
  `global` only ROOT; logo, footer and language switch only ROOT) and `SetupSeite` (ROOT at every display and every action).
- **Only changes are written.** The page sends what it showed (`war_…`) next to what was entered; an untouched field keeps following its default.
- **Secrets:** `Geheim` recognises them by the end of the key (password, token, secret, API key, private key, credentials). Such a value reaches
  no page, message or log. An empty field keeps it, «Wert leeren» empties it.
- **Colour:** own colour of the user, then the tenant (`oberflaeche.farbe`), then the instance. `oberflaeche.eigene-farbe` = `false` skips the first
  step; the choice of the user stays stored and counts again once it is allowed.
- **Sign-in values** are one row per tenant in `setup_config`, but one row is enough to switch them on for everybody. The page shows the
  effective value and writes all rows.
- **Old addresses** `settings.html` and `startseite-setup.html` lead to `setup.html`, for ROOT only.
