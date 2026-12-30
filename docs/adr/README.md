# Architecture decisions

One sentence per decision. The text of a decision stays; an outdated one gets a status and a pointer to what replaced it. New ones
start from the [template](0000-template.md).

| ADR | Decision | Status |
|---|---|---|
| [0001](0001-jsf-joinfaces-over-spring-mvc.md) | Use JoinFaces (Jakarta Faces + Spring Boot) instead of plain Spring MVC | accepted |
| [0002](0002-mandate-per-row-multitenancy.md) | Tenant isolation as a per-row `mandat` column instead of schema-per-tenant | accepted |
| [0003](0003-maven-multimodul-statt-spring-modulith.md) | Keep the Maven multi-module layout, buy into Spring Modulith selectively | proposed |
| [0004](0004-page-guard-strict-als-default.md) | Page Access Guard: `STRICT` for the root app, `REPORT` as the framework default | accepted |
| [0005](0005-root-web-und-pageguard-aus-webapp-herausgeloest.md) | `plaintext-root-web` and `plaintext-root-pageguard` extracted from `plaintext-root-webapp` | accepted |
| [0006](0006-releases-und-konsumenten-pins.md) | Releases of root and how the consumers follow (auto-bump, pins) | accepted |
| [0007](0007-admin-module-abwaehlbar-per-exclusions.md) | Opting out of admin modules: Maven `<exclusions>` instead of `optional`, a BOM or `@ConditionalOnProperty` | accepted |
| [0008](0008-vertragsbesitz-und-split-packages.md) | Contract ownership in `plaintext-root-interfaces` and how split packages are handled | accepted |
| [0009](0009-menueplatz-von-aussen.md) | Menu placement is set from outside, keyed by menuId | accepted |
| [0010](0010-rollenbedarf-lesbar.md) | The roles a module needs are readable from outside | accepted |
| [0011](0011-mcp-freigabe-durchsetzung-in-root.md) | MCP release per module and role: enforced in root, managed in a module | accepted |
| [0012](0012-home-folgt-der-startseite.md) | «Home» follows the start page, an instance designs its own | accepted |
| [0013](0013-thymeleaf-htmx-for-new-modules.md) | New modules use Thymeleaf and htmx, existing pages stay on PrimeFaces (addendum: existing pages are converted one by one) | accepted |
