# Menu and pages

A class with `@MenuAnnotation` next to a page puts the page in the menu **and** decides who may open it: the
[page access guard](security/PAGE_ACCESS_GUARD.md) asks the menu. Nothing else has to be registered.

```java
@MenuAnnotation(
    title = "Benutzer",
    link = "users.html",
    parent = "Admin",
    order = 20,
    icon = "pi pi-users",
    roles = {"ADMIN"},
    moduleId = "users",
    menuId = "users"
)
public class UsersMenu {
}
```

| Parameter | Meaning |
|---|---|
| `title` | label, and the name other entries use as `parent` |
| `link` | the page, always ending in `.html`, never `.xhtml` (`MenuLinkInvariantTest`) |
| `parent` | title of the parent entry; empty = top level |
| `order` | lower numbers first; for the top level see [order](#order-of-the-menu) |
| `icon` | PrimeFaces icon class |
| `roles` | who sees it, without `ROLE_`; empty = everybody who is signed in |
| `roleStartsWith` | a role that starts with one of these prefixes is enough |
| `moduleId` | module of the entry; the entry disappears when the module is disabled |
| `menuId` | stable id for placement from outside; required as soon as `moduleId` is set (ArchUnit rule) |

- Only packages below `ch.plaintext` are scanned. Others: `plaintext.menu.scan-package=com.example.myapp`, comma-separated.
- A page that can be switched off by configuration needs the same `@Conditional…` on its menu class, otherwise the entry leads nowhere.
- **Roles are answered by the `SecurityProvider`.** `plaintext-root-web` brings the one for Spring Security. An application without
  `plaintext-root-web` must supply its own. Without Spring Security on the classpath the default **allows everything**.
- Who sees an entry in the end: [the four filters](ROLE_REGISTRY.md#the-four-filters-at-a-glance).
- **Settings page of a module** (Karte 3396): its title is exactly `Einstellungen` (translated through the seed of root),
  browser tab and page header say the same, and the entry stands last in the module's menu with only `Skripte`
  (plaintext-modul-skripte) below it. `MenuModelBuilder` sorts it there whatever `order` says, decided on the
  untranslated title; the rule `einstellungsseiteHeisstEinstellungen` (archtests) refuses any other title that names
  settings. Root and Admin are framework menus and keep their plain order. One settings page per module: several
  become tabs of one page, old addresses lead on (alias in `PageGuardProperties` plus a redirecting view).

## Order of the menu

- **Home, Root, Admin** always stand on top, in this order, whatever `order` or a placement says (Karte 3435). Who may not see one of
  them simply sees the rest after Home.
- The rest goes by `order`. ROOT can switch to the alphabet under *Root → Einstellungen → Menü* (global setting `menue.alphabetisch`,
  default off). It holds from the next page on, without a restart.
- With the alphabet the title counts as the user sees it, in their language. `Einstellungen` and `Skripte` stay last. The entries below
  Root and Admin keep their `order`.
- Among duplicate titles the lowest `order` wins, with the alphabet too. Dashboard tiles, search and the start page do not depend on this
  order. If a page without an entry of its own fits several entries equally well, the first one in the shown menu is marked.

## A JSF page

New modules build their pages with [Thymeleaf and htmx](ui/THYMELEAF_PAGES.md). A page beside existing JSF pages is a file in
`src/main/resources/META-INF/resources/`, plus the menu class above:

```xml
<ui:composition template="/includes/template.xhtml"
    xmlns="http://www.w3.org/1999/xhtml"
    xmlns:ui="jakarta.faces.facelets"
    xmlns:h="jakarta.faces.html">

    <ui:define name="content">
        <h:form id="fm">
            <input type="hidden" name="_csrf" value="#{_csrf.token}"/>
            <h1>#{i18n.t('Meine neue Seite')}</h1>
        </h:form>
    </ui:define>
</ui:composition>
```

Every text goes through `i18n.t`, with a line per language in the CSV: [translations](TRANSLATIONS.md). Layout:
[UI foundation](ui/UI_GRUNDLAGE.md).

## Placement from outside

The annotation is the default. An application moves an entry by its `menuId`, without touching the module
([ADR 0009](adr/0009-menueplatz-von-aussen.md)):

```yaml
plaintext:
  menu:
    platzierung:              # key = menuId, every field optional
      terminal:
        parent: Werkzeuge     # "" = top level
        order: 10
        title: Terminal
        icon: pi pi-desktop
      drawio-bilder:
        sichtbar: false       # not in the menu, the page stays reachable by link
    gruppen:                  # parents that do not exist yet, without a link
      Werkzeuge:
        order: 70
        icon: pi pi-wrench
```

- A group title with a space or a dot needs brackets: `"[Mein Bereich]": { order: 5 }`.
- **Rights follow the new parent.** Under a protected branch the entry is protected as well. Moving it below *Root* also lifts the
  tenant filter for root.
- **The full title changes.** Tenant lists and tiles written with the old title no longer match.
- An unknown `menuId`, a missing parent and a cycle are reported as warnings; the entry keeps its default.
- `sichtbar: false` hides the entry, it does not lock the page. The page guard still applies its roles.
- An application that computes placements registers a `MenuPlatzierungProvider` bean. It is created very early and must not depend on beans
  that need post-processing.

## The entry of the open page

The menu marks the entry of the open page (`aria-current="page"`). It takes the entry registered for the page, otherwise the most similar
name (`mannschaft-details` → `mannschaft-liste`). If the wrong one or none is marked, set an alias in
`plaintext.security.page-guard.aliases`. The mark is display only and grants no access.
