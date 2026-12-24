# Architecture

How Plaintext Root is put together, and why. Every diagram below was drawn from
the `pom.xml` files and the classes they name — if a diagram and the code
disagree, the code is right and this page is a bug.

> Last checked against release **3.183.0** (24 modules, Spring Boot 4.1.2,
> Jakarta Faces 4.1.24, PrimeFaces 16.0.5, compiled for Java 21, built and run
> in CI on JDK 25).

## The idea in one paragraph

Plaintext Root is the part of a business application that is the same every
time: logging in, knowing who the user is, keeping one tenant's rows away from
the next, drawing a menu that only shows what the user may open, and the admin
screens that come with all of it. An application depends on
`plaintext-root-webapp`, adds its own modules, and inherits the rest. The
framework is a set of Maven modules, not a platform. Business modules can be
compiled in like any other dependency, or loaded as signed jars before the
application starts — see [Runtime modules](#runtime-modules).

## Modules

23 modules. The dependency graph in the [README](../README.md#architecture) is
the authoritative view; the short version is four layers:

| Layer | Modules | Depends on |
|-------|---------|-----------|
| **Contracts** | `plaintext-root-interfaces` | no other module at run time (`plaintext-root-katalog`, an annotation processor, is `provided`) |
| **Core** | `plaintext-root-menu`, `plaintext-root-common` | interfaces; common also on `plaintext-root-tablesettings` |
| **Infrastructure** | `plaintext-root-jpa`, `-flyway`, `-menu-visibility`, `-pageguard`, `-web` | interfaces and menu; jpa, flyway and menu-visibility also on common |
| **Admin** | `plaintext-admin-settings`, `-sessions`, `-cron`, `-i18n`, `-oidc`, `-apitoken`, `-mailtemplate`, `-loeschung` | interfaces and common; all but loeschung also on menu |
| **Shell** | `plaintext-root-webapp` | all of the above plus `plaintext-root-template` and `plaintext-root-lader` |

Outside the layers: `plaintext-root-archtests` and `plaintext-root-testsupport` (for
tests).

Two rules keep this from turning into a ball of mud:

1. **`plaintext-root-interfaces` depends on no framework implementation.** A
   module that implements `PlaintextCron`, `SearchProvider` or `DeepLinkTarget`
   needs the contracts, not the framework. This is what lets an application
   module register with the framework without the framework knowing the module
   exists.
2. **Admin modules do not depend on each other.** They see only interfaces,
   common and menu. The shell does use most of them, which is why only
   `plaintext-admin-loeschung` can be removed with a Maven `<exclusion>` — see
   [Optional modules](OPTIONAL_MODULES.md).

`plaintext-root-archtests` is the odd one out: it ships ArchUnit rules in
`src/main` so that consuming applications can run the framework's own
architecture rules against their code with `dependenciesToScan`.

## Runtime modules

Thirteen modules that used to be built here (requirements, secrets, sidecars,
modules, webhooks, notifications, claude, styleguide, performance, search,
role-assignment, freigabe, watch) now live in repositories of their own, named
`plaintext-modul-<name>`. An application chooses its modules per instance and
picks them up on restart, without a new build.

```mermaid
graph TD
    SEL["auswahl.yaml<br/>modules and versions of this instance"] --> LADER["ModulLader<br/>runs before Spring"]
    SRC["module-quellen.txt<br/>trusted keys and registries"] --> LADER
    REG["Registry<br/>signed index, module jars"] --> LADER
    LADER --> CHECK{"Ed25519 signature,<br/>sha256 and root-min ok?"}
    CHECK -->|yes| START["Spring Boot starts<br/>with exactly these jars"]
    CHECK -->|no| NOLOAD["the jar is not loaded"]
```

`ModulLader` (`plaintext-root-lader`) uses nothing but the JDK, and no module
class runs before the checks have passed. A file named `NOTFALL-AUS` in the
module directory starts the shell without modules after a plain restart.

## Multi-tenancy

One database, one schema, one row set — separated by a discriminator column.

```mermaid
graph LR
    REQ["HTTP request"] --> SEC["PlaintextSecurityImpl.getMandat()<br/>reads the tenant from the session's authorities"]
    SEC --> SVC["service or backing bean"]
    SVC -->|"passes the tenant"| REPO["PlaintextRepository<br/>findByMandat(...)"]
    REPO --> DB[("PostgreSQL<br/>shared tables, column mandat")]
    SEC -.->|"fills mandat on insert"| SM["SuperModel<br/>mandat, deleted, tags,<br/>created and modified by / date"]
    SM -.-> DB
```

`SuperModel` lives in `plaintext-root-common`
(`ch.plaintext.framework.SuperModel`, `@MappedSuperclass`). It carries the
tenant column `mandat`, a soft-delete flag, the auditing fields and a tag list.
Repositories extend `PlaintextRepository`, which offers finders that take the
tenant as a parameter (`findByMandat`, `findByMandatAndDeleted`);
`PlaintextSecurityImpl.getMandat()` is the single source for "which tenant is
this request". **Nothing filters automatically:** `findAll()` and your own
queries return the rows of every tenant unless you pass the tenant yourself.

The trade-off is written down in
[ADR 0002](adr/0002-mandate-per-row-multitenancy.md): a discriminator column is
cheap to operate and easy to get wrong in a query, which is why the finders live
in a shared base interface instead of in each repository.

## Connections between modules

Modules are linked by publish and subscribe, never directly. The contract belongs to root, see
[Connections between modules](CONNECTIONS.md).

## Request flow

```mermaid
sequenceDiagram
    participant B as Browser
    participant R as UrlRewriteFilter
    participant F as Spring Security filter chain
    participant G as PageAccessGuardFilter
    participant J as FacesServlet
    participant BB as Backing bean
    participant S as Service
    participant DB as PostgreSQL

    B->>R: GET /settings.html
    R->>F: forward to /settings.xhtml
    alt not signed in
        F-->>B: 302 to /login.html
    else role missing for ROOT_ONLY_PAGES or ADMIN_PAGES
        F-->>B: 403
    else allowed
        F->>G: pass
        G->>G: may this user open the view, according to the menu?
        alt denied
            G-->>B: GET: 302 to /access-denied.html, POST and Ajax: 403
        else allowed
            G->>J: pass
            J->>BB: restore view, invoke action
            BB->>S: business call
            S->>DB: query with the tenant
            DB-->>S: rows
            S-->>BB: result
            BB-->>J: render
            J-->>B: HTML
        end
    end
```

Two gates, not one, and they answer different questions:

- **Spring Security** (`PlaintextSecurityConfig`) answers *may this user be on
  this URL at all* — including two hard-wired lists, `ROOT_ONLY_PAGES` and
  `ADMIN_PAGES`.
- **The page guard** (`plaintext-root-pageguard`) answers *is this view
  reachable from the menu this user sees*. It exists because the menu already
  encodes the answer, and repeating it in URL patterns is how the two drift
  apart.

A new admin page therefore needs **both**: a menu entry *and*, if it is not
covered by the patterns, an entry in the security config. Forgetting the second
leaves the page protected by the menu alone. A page whose menu entry the user
may not see is always denied. The mode only decides about views **without** a
menu entry: `REPORT`, the framework default, allows and logs them, so that
adding the guard to an existing application does not lock anyone out; `STRICT`
denies them. The application in this repository runs with `STRICT` — see
[ADR 0004](adr/0004-page-guard-strict-als-default.md) and
[Page Access Guard](security/PAGE_ACCESS_GUARD.md).

## Menu system

```mermaid
graph TD
    ANN["@MenuAnnotation on a class<br/>title, icon, roles, link, order"] --> REG["MenuRegistry<br/>filled by a scan at startup"]
    REG --> ON{"MenuItemImpl.isOn()"}
    ROLES["roles of the user"] --> ON
    MODROLE["module role<br/>plaintext.menu.module-roles"] --> ON
    MODULE["module switched on?"] --> ON
    TENANT["menu configuration of the tenant<br/>plaintext-root-menu-visibility"] --> ON
    ON --> BEAN["MenuModelBuilder and MenuBean<br/>rendered navigation"]
    ON --> GUARD["PageAccessGuardService<br/>page authorization"]
```

The menu is declared where the page is implemented — an annotation in the
module, not a central XML file. That single declaration drives three
things: what the user sees, what a tenant may switch off
(`MandateMenuConfig`), and what the page guard allows.

**Links end in `.html`, never `.xhtml`.** The application rewrites `.html` to
the Facelets view; `MenuLinkInvariantTest` fails the build if a menu entry
points at `.xhtml` directly.

## Data model

The framework owns few tables — it owns the *shape* of them.

```mermaid
erDiagram
    MY_USER_ENTITY {
        bigint id PK
        varchar username
        varchar password
        varchar roles "includes the home tenant"
        varchar oidc_subject
        boolean totp_enabled
    }
    USER_MANDATE {
        bigint id PK
        varchar username "login name, no foreign key"
        varchar mandat
        boolean active
    }
    MANDATE_MENU_CONFIG {
        bigint id PK
        varchar mandate_name
        boolean is_whitelist_mode
    }
    MANDATE_HIDDEN_MENUS {
        bigint config_id PK
        varchar menu_title PK
    }
    MY_USER_ENTITY ||--o{ USER_MANDATE : "may also switch to"
    MANDATE_MENU_CONFIG ||--o{ MANDATE_HIDDEN_MENUS : "lists"
```

The diagram shows the tables behind sign-in and menu. The user has no tenant
column: the home tenant is stored among the roles (`PROPERTY_MANDAT_<tenant>`),
and a tenant's menu configuration is found by its name.

Application entities usually extend `SuperModel` and inherit its columns. Every
module ships its own migrations in its jar under `db/migration`; they are
PostgreSQL-only, and `FlywayMigrationenTest` rejects H2/HSQLDB idioms — see
[Flyway migrations](FLYWAY_MIGRATIONS.md).

## Template system

```mermaid
graph LR
    TPL["plaintext-root-template<br/>no Maven dependencies"] --> INC["/includes/template.xhtml"]
    TPL --> CSS["plaintext-layout<br/>CSS, JS, PrimeIcons, light and dark"]
    TPL --> TAGS["pt: tags<br/>page header, table, filter, ..."]
    INC --> PAGES["every page<br/>template = /includes/template.xhtml"]
    CSS --> PAGES
    TAGS --> PAGES
    APP["your application"] -.->|"can replace the jar"| TPL
```

The template module has **no Maven dependencies**, which is the point: an
application that wants a different shell replaces one jar instead of forking the
webapp. The pages reference the template by resource path, so a replacement has
to provide the same paths and the `pt:` tags the pages use
(`META-INF/plaintext.taglib.xml`).

## Build, test and CI

```mermaid
graph LR
    PR["pull request"] --> BUILD["build.yml<br/>checks, mvn install with unit tests,<br/>module loader smoke test"]
    PR --> PW["playwright.yml<br/>browser tests"]
    NIGHT["cron: nightly"] --> BUILD
    MASTER["push to master"] --> DEPLOY["deploy.yml<br/>tag, build, publish, next SNAPSHOT"]
    WEEK["cron: wochenanalyse"] --> SONAR["sonar.yml<br/>SonarQube, OWASP CVE,<br/>SpotBugs, quality gate"]
    DEPLOY --> REPOS["Reposilite and GitHub Packages"]
    REPOS --> APPS["applications raise<br/>their parent version"]
```

The four files live in `.woodpecker/`. Three things about this repository
specifically:

- **It is release-only.** A push to `master` releases the artifacts and deploys
  no container; there is no `verify-dev`/`verify-prod` here. Commits marked
  `[skip ci]`, such as the version bump after a release, start no run.
- **Tests need PostgreSQL, but no Docker socket.** Locally `EmbeddedPg` starts an
  embedded server (`io.zonky.test:embedded-postgres`); in CI the same class uses
  the pipeline's PostgreSQL service. The `*IT` classes run only in
  `playwright.yml`, and only the browser tests among them; the build itself runs
  with `-DskipITs`.
- **The CI engine is Woodpecker.** See [CI pipeline](CI.md), and
  [Setting up Woodpecker](ci/WOODPECKER_SETUP.md) if you need to wire up a new
  repository.

## Where to read on

- [Module reference](MODULE_REFERENCE.md) — what each module contains
- [Architecture decisions](adr/) — why it is built this way, with the
  alternatives that were rejected
- [Role registry](ROLE_REGISTRY.md) — how a module declares its roles
- [Deep links](DEEPLINKS.md) — opening one record straight from an e-mail
