# Architecture

Plaintext Root is a set of Maven modules around one runnable shell, `plaintext-root-webapp`. An application takes the shell,
adds its own modules and inherits the rest. If a diagram and the code disagree, the code is right and this page is a bug.

## Modules and shell

```mermaid
graph TD
    APP["your application"] --> WEBAPP["Shell: plaintext-root-webapp<br/>security, sign-in, REST"]
    WEBAPP --> TEMPLATE["plaintext-root-template<br/>layout, CSS, JS, pt: tags"]
    WEBAPP --> LADER["plaintext-root-lader<br/>loads runtime modules"]
    WEBAPP --> ADMIN["plaintext-admin-*<br/>8 admin modules"]
    WEBAPP --> INFRA["Infrastructure<br/>jpa, flyway, menu-visibility,<br/>pageguard, web"]
    ADMIN --> CORE["Core<br/>common, menu, tablesettings"]
    INFRA --> CORE
    CORE --> IFACE["plaintext-root-interfaces<br/>contracts only"]
    LADER -.->|"at start"| MODS["plaintext-modul-*<br/>signed jars, own repositories"]
```

Solid arrows are Maven dependencies. What each module does: [module reference](MODULE_REFERENCE.md). Three rules hold it
together:

1. **`plaintext-root-interfaces` holds contracts only.** A module implements `SearchProvider`, `PlaintextCron` or
   `DeepLinkTarget` without depending on the framework, and the framework never needs to know the module.
2. **Admin modules do not depend on each other.** They see interfaces, common and menu.
3. **`plaintext-root-template` has no Maven dependencies.** Another look means replacing one jar that offers the same paths
   and `pt:` tags.

`plaintext-root-archtests` ships the architecture rules as a normal jar, so that applications run them against their own code.

## Runtime modules

Modules can be compiled in, or chosen per instance and loaded at start, without a new build.

```mermaid
graph TD
    SEL["auswahl.yaml<br/>modules of this instance"] --> LADER["ModulLader<br/>JDK only, runs before Spring"]
    SRC["module-quellen.txt<br/>trusted keys and registries"] --> LADER
    REG["Registry<br/>signed index, module jars"] --> LADER
    LADER --> CHECK{"signature, sha256<br/>and root-min ok?"}
    CHECK -->|yes| START["Spring Boot starts<br/>with exactly these jars"]
    CHECK -->|no| NOLOAD["the jar is not loaded"]
```

No class of a module runs before the checks have passed. Results and the emergency switch:
[optional modules](OPTIONAL_MODULES.md#the-loader).

## Sign-in and tenants

```mermaid
graph TD
    WAY["Sign-in<br/>password, OIDC, magic link, e-mail code"] --> GATE{"account locked?<br/>second factor?"}
    GATE -->|passed| SES["Session<br/>user, roles, home tenant"]
    SES --> SWITCH["Switch tenant<br/>only to an allowed one"]
    SES --> MANDAT["PlaintextSecurity.getMandat()"]
    SWITCH --> MANDAT
    MANDAT -->|"passed as a parameter"| REPO["findByMandat(...)"]
    REPO --> DB[("shared tables,<br/>column mandat")]
```

- **One database, one schema.** The column `mandat` separates the tenants ([ADR 0002](adr/0002-mandate-per-row-multitenancy.md)).
  Entities inherit it from `SuperModel`, together with soft delete, audit fields and tags.
- **Nothing filters by itself.** `findAll()` and your own queries return the rows of every tenant. Always use a finder that
  takes the tenant, and take the tenant from `PlaintextSecurity.getMandat()`.
- **A user has no tenant column.** The home tenant is a role property (`PROPERTY_MANDAT_<tenant>`), further tenants are rows
  in `user_mandate`.
- Ways to sign in: [Sign-in](security/LOGIN_PATHS.md).

## Connections between modules

Modules are linked by publish and subscribe, never directly. The contract belongs to root, see
[Connections between modules](CONNECTIONS.md).

## From request to page

```mermaid
sequenceDiagram
    participant B as Browser
    participant S as Spring Security
    participant G as Page access guard
    participant P as Page and service
    participant DB as PostgreSQL

    B->>S: GET /settings.html (served as .xhtml)
    alt not signed in
        S-->>B: to /login.html
    else fixed rule for admin and root pages fails
        S-->>B: 403
    else
        S->>G: may this user open the view, according to the menu?
        alt denied
            G-->>B: to /access-denied.html
        else allowed
            G->>P: render
            P->>DB: query with the tenant
            P-->>B: HTML
        end
    end
```

Two gates answer different questions. **Spring Security** (`PlaintextSecurityConfig`) asks whether the user may be on this URL
at all, with two fixed lists, `ROOT_ONLY_PAGES` and `ADMIN_PAGES`. The **page access guard** asks whether the menu this user
sees leads to the page. A new admin page therefore needs a menu entry **and** an entry in the fixed list. Details:
[page access guard](security/PAGE_ACCESS_GUARD.md).

## One menu entry, three effects

```mermaid
graph LR
    ANN["@MenuAnnotation<br/>next to the page"] --> ON{"role, module role,<br/>module on, tenant?"}
    ON --> MENU["shown in the menu"]
    ON --> GUARD["page may be opened"]
    ON --> TILE["dashboard tile visible"]
```

The four conditions are combined with AND. See [menu and pages](MENU_SYSTEM.md) and [roles](ROLE_REGISTRY.md).

## From merge to running application

```mermaid
graph LR
    PR["pull request<br/>build, tests, browser tests"] --> M["merge to master"]
    M --> REL["release<br/>tag, artifacts"]
    REL --> BUMP["application raises<br/>its parent version"]
    BUMP --> ROLL["application is rolled out"]
    MODREL["module release<br/>signed registry"] --> SEL["instance selects<br/>the version"]
    SEL --> RESTART["restart loads it"]
```

This repository releases libraries and rolls out nothing itself. Every merge to `master` is a release. During a rollout the old
and the new version share one database, so migrations [expand first and contract later](FLYWAY_MIGRATIONS.md#rules). More:
[CI pipeline](CI.md), [ADR 0006](adr/0006-releases-und-konsumenten-pins.md).
