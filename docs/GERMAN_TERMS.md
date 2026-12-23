# German terms in the code

The framework is documented in English, but many names in the code are German: packages, classes, tables, properties, page
names and the user interface itself. This is the glossary. The names stay because other repositories depend on them.

## Domain and access

| Term | Meaning | Where |
|------|---------|-------|
| `Mandat`, `Mandant` | tenant | `mandat` column of tenant data, `PlaintextSecurity.getMandat()`, role property `PROPERTY_MANDAT_<name>` |
| `Rolle`, `RollenBedarf`, `RollenArt` | role, roles a module needs, kind of role | `ch.plaintext.rollen` |
| `Rollenzuteilung` | role assignment | `plaintext-modul-role-assignment`, page `rollenzuteilung` |
| `Modulrolle`, `ModulRolle` | role required for a whole module | `@modulRolle.darf(…)`, `plaintext.menu.module-roles` |
| `ohneUmgehung`, `strenge-module-roles` | no bypass for ROOT/ADMIN | role registry |
| `Freigabe` | release or share | `ch.plaintext.freigabe` (share links), `McpFreigabe` (MCP release) |
| `Widerruf` | revocation | `AnmeldungsWiderruf`, `AnmeldedatenWiderruf` |
| `Anmeldung` | sign-in | |
| `Loeschung`, `Frist`, `Bedenkzeit` | deletion, period, period for reconsideration | `plaintext-admin-loeschung` |
| `Anforderung` | requirement | `plaintext-modul-requirements` |

## Menu and user interface

| Term | Meaning | Where |
|------|---------|-------|
| `menuesteuerung` | menu visibility | package `ch.plaintext.menuesteuerung`, page `mandatemenu` |
| `Platzierung`, `Gruppe`, `sichtbar` | placement, group, visible | `plaintext.menu.platzierung` |
| `Startseite`, `Kachel` | start page, dashboard tile | `HomeSeite`, `ch.plaintext.boot.startseite` |
| `Einstellungen`, `Vorgabe` | settings, default | `ModulVorgaben` |
| `Oberflaeche` | user interface | `plaintext.oberflaeche.*` |
| `Seitenkopf`, `Knopfleiste`, `Hinweisbox` | page header, button bar, notice box | `pt:` tags, CSS classes `pt-…` |
| `Tabelle`, `Spalte`, `Breite`, `Reihenfolge` | table, column, width, order | `ch.plaintext.boot.table` |
| `Ablage`, `Datei`, `Ordner` | file store, file, folder | `ch.plaintext.ablagen`, `DateiSpeicher` |

## Modules and loader

| Term | Meaning |
|------|---------|
| `Lader`, `ModulLader` | loader that fetches the module jars before the start |
| `Auswahl` (`auswahl.yaml`) | selection of modules for an instance |
| `Quellen` (`module-quellen.txt`) | sources: trusted keys and registries |
| `NOTFALL-AUS` | emergency switch: start without modules |
| `TEILWEISE`, `LETZTER-GUTER-STAND`, `OHNE-MODULE`, `AUSWAHL-FEHLT` | partly, last good state, without modules, selection missing |
| `Huelle` | the shell, i.e. the application without runtime modules |
| `braucht`, `kompatibel-ab` | requires, compatible from |
| `Schnittstelle`, `Umsetzung` | interface, implementation |
| `Faehigkeit`, `Seiteneffekt` | capability, side effect ([sidecar protocol](SIDECAR_PROTOKOLL.md)) |

## Words in comments and commit messages

`Karte NNN` is a card on the maintainers' internal board. `Entscheid` is a decision, `Befund` a finding, `Bestand` what
already exists, `Nachtrag` an addendum.

## Why these names stay

Renaming a class or a property here renames it in every repository that consumes this one, and table names would need
migrations. The Maven modules were renamed once (for example `plaintext-root-menu-visibility`); packages, classes and tables
were not, because the cost falls on the consumers and the benefit is cosmetic. If a rename ever happens, it belongs in a
release of its own with a deprecation window.
