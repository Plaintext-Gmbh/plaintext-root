# Menu system

> **Links end in `.html`, never `.xhtml`.** The application rewrites `.html` to
> the Facelets view, and `MenuLinkInvariantTest` fails the build for a menu entry
> that points at `.xhtml` directly.

The menu is declared with annotations in Java, not in XHTML.

## Overview

Classes annotated with `@MenuAnnotation` are discovered at startup and become menu entries. The same entries decide who may open
a page: the [page access guard](security/PAGE_ACCESS_GUARD.md) asks the menu.

## Usage

### 1. Add Dependency

Add this module as a dependency in your `pom.xml` (the version is inherited
from the `plaintext-root-parent` BOM, so omit it when consuming the framework
that way):

```xml
<dependency>
    <groupId>ch.plaintext</groupId>
    <artifactId>plaintext-root-menu</artifactId>
</dependency>
```

### 2. Annotate Classes

Create classes and annotate them with `@MenuAnnotation`:

```java
@MenuAnnotation(
    title = "Dashboard",
    link = "dashboard.html",
    order = 10,
    icon = "pi pi-home"
)
public class DashboardMenu {
}

@MenuAnnotation(
    title = "Users",
    link = "users.html",
    parent = "Administration",
    order = 20,
    icon = "pi pi-users",
    roles = {"ADMIN", "USER_MANAGER"}
)
public class UsersMenu {
}

@MenuAnnotation(
    title = "Administration",
    order = 100,
    icon = "pi pi-cog"
)
public class AdministrationMenu {
}
```

The menu itself is rendered by the template: `MenuBean` (`plaintext-root-web`) asks `MenuModelBuilder` for the model. An
application has to do nothing for it.

## Configuration

### Package Scanning

By default, the module scans the `ch.plaintext` package for annotated classes. Another list of packages, comma-separated:

```properties
plaintext.menu.scan-package=ch.plaintext.myapp
```

### Security

Roles are answered by a `SecurityProvider` bean. `plaintext-root-web` supplies `SpringSecurityProvider`, which reads the Spring
`SecurityContext` and accepts role names with and without `ROLE_`. Only an application without `plaintext-root-web` needs an
implementation of its own.

### Placement from outside

*since root 3.59.0 (Karte 2377, ROOT-1/ROOT-2; ADR [0009](adr/0009-menueplatz-von-aussen.md))*

The `@MenuAnnotation` of a module is the **default**. An application moves an entry by its `menuId`
without touching the module:

```yaml
plaintext:
  menu:
    platzierung:              # key = menuId, every field optional
      terminal:
        parent: Werkzeuge     # title of the parent; "" = top level
        order: 10
        title: Terminal
        icon: pi pi-desktop
      drawio:
        parent: Werkzeuge
        order: 20
      drawio-bilder:
        sichtbar: false       # not in the menu, the page stays reachable by link
    gruppen:                  # parents that do not exist are created as pure groups (no link)
      Werkzeuge:
        order: 70
        icon: pi pi-wrench
```

* A group title with a space or a dot needs the bracket form as a map key: `"[Mein Bereich]": { order: 5 }`.
* Placement never changes the `menuId` (frozen before moving), so automatic roles `ROLE_MENU_<menuId>`, the
  page guard mapping and tenant visibility stay. The **full title** does change: tenant menu lists and tile
  `menuTitle` entries written with the old title no longer match (`TileVisibilityValidator` only warns).
* Unknown `menuId`, a missing parent that is no group, and a cycle are reported as WARN; the entry keeps its
  default. Startup log: `MenuPlatzierung : n Eintraege umgehaengt, m Gruppen angelegt`.
* `sichtbar: false` only hides the entry in the menu builder; it stays registered for the page guard (under
  `STRICT` the page would otherwise be locked, under `PERMISSIVE` unprotected).
* The page guard inherits from the **effective** parent: moving an entry under a protected branch protects it as
  well. Moving it under *Root* brings the root-branch rule (no tenant filter) — a conscious decision.
* Automatic roles `ROLE_MENU_<menuId>` only exist under `plaintext.menu.access-policy: STRICT`; the default is
  `PERMISSIVE`.
* An application that must compute placements registers its own `MenuPlatzierungProvider` bean (replaces the
  property default). It is created early inside a `BeanFactoryPostProcessor` and must not depend on beans that
  need post-processing.
* `/debug/menu-scan` and the menu diagnostics show default and effective place side by side.
* Every class with `@MenuAnnotation(moduleId = …)` needs a `menuId` (ArchUnit `menuIdPflichtBeiModuleId`, switch
  `plaintext.arch.menu-id`: `melden` by default, `enforce` in root; ROOT-4).

## Annotation Parameters

- `title`: The menu item label (default: "Dashboard")
- `link`: The page, ending in `.html` (default: "dashboard.html")
- `parent`: The parent menu item title for hierarchical menus (default: "")
- `order`: Sort order (lower numbers appear first, default: 0)
- `icon`: PrimeFaces icon class (default: "")
- `roles`: Array of roles that can see this menu item, without the `ROLE_` prefix (default: empty = visible to all)
- `roleStartsWith`: Array of role prefixes; a role that starts with one of them is enough (default: empty)
- `moduleId`: The module this entry belongs to; the entry disappears when the module is disabled (default: empty)
- `menuId`: Stable id of the entry, used as key for placement from outside (`plaintext.menu.platzierung.<menuId>`)
  and for the auto-role `ROLE_MENU_<MENUID>` under `plaintext.menu.access-policy=STRICT`. Empty = derived from
  `parent` + `title`. **Required whenever `moduleId` is set** (ArchUnit rule `menuIdPflichtBeiModuleId` in
  plaintext-root-archtests, Karte 2377 ROOT-4): the derived id would change when the entry is moved or renamed.
  Transition for consumer repos: `menu-id <Klasse>  # <Karte, Grund>` in `plaintext-arch-allowlist.txt`. During the
  transition release the rule only reports in consumer repos; `-Dplaintext.arch.menu-id=enforce` (root does this in
  Surefire) makes it fail.

## The entry of the open page

`MenuMarkierung` marks one entry per page view (Karte 3087): `aria-current="page"` on the link, `pt-menue-pfad` on the
submenus above it. A page with an alias in `plaintext.security.page-guard.aliases` counts as the alias target. The order
of the search:

1. the entry registered for the page; among several with a query (`x.html?typ=a`) the one that fits the request best
2. an entry that shows this link only now («Home» with the start page)
3. the most similar name: `mandatemenudetail` → `mandatemenu`, `mannschaft-details` → `mannschaft-liste`

If the wrong entry or none is marked, set an alias. The mark is display only and grants no access.

## How it works

1. `MenuRegistryPostProcessor` scans the configured packages for `@MenuAnnotation`, honouring `@Conditional…` on the class, and
   registers a `MenuItemImpl` per entry.
2. `MenuPlatzierungAnwender` applies the placement from outside.
3. `MenuItemImpl.isOn()` decides on visibility: role, module role, module enabled, tenant (see
   [the four filters](ROLE_REGISTRY.md#the-four-filters-at-a-glance)).
4. `MenuModelBuilder` builds the hierarchical PrimeFaces menu from the visible entries.

A page that may be switched off by configuration needs the same condition on its menu class, otherwise the entry leads nowhere.
