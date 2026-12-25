# plaintext-root — Claude orientation

The framework of the Plaintext applications, consumed as a **Maven library** (`plaintext-root-parent` is their parent POM). This repository
releases and deploys nothing.

- Structure in diagrams: `docs/ARCHITECTURE.md`. What each module is for: `docs/MODULE_REFERENCE.md`. Modules in repositories of their own:
  `docs/OPTIONAL_MODULES.md`. All pages: `README.md`.
- Never record versions in documents, they live in `pom.xml`.
- The groupId is `ch.plaintext`. The retired `ch.plaintext.v2` is refused by `.woodpecker/build.yml` and `scripts/release.sh`. Tags have no
  prefix, e.g. `3.154.0`.

## Conventions

- **Flyway in PostgreSQL syntax**, numbered with `date +%s`, expand first and contract later, never change a released migration:
  `docs/FLYWAY_MIGRATIONS.md`.
- JSF forms: `<h:form id="fm">` + `<input type="hidden" name="_csrf" value="#{_csrf.token}"/>`
  — `CsrfFormInvariantTest` enforces this repository-wide.
- No `@Lob` on strings → `@Column(columnDefinition = "text")`.
- Domain terms are German (`Mandat`, `Anforderung`, `Rollenzuteilung`), glossary in
  `docs/GERMAN_TERMS.md`. Code comments may be English or German — what matters is that they explain
  the **why**.
- Commit subject in German, body with the why; no Conventional-Commits tags, no generated
  release notes. `CHANGELOG.md` is maintained by hand, once per release.
- "Karte NNN" in comments means card NNN on the internal kanban board; there is no URL, and it
  is not a GitHub issue. Keep writing it as `Karte NNN`.
- Architecture decisions as ADRs in `docs/adr/` (pattern `0003-…`). The text of an ADR stays; an outdated one gets a status
  and a pointer to what replaced it.
- **Documentation is short:** answer first, one topic per page, a diagram where it saves text, nothing the code says itself. Facts have one
  place, other pages link to it (Karte 3198).
- **Documents are written in English** (Karte 3085): every `.md` under `docs/`, the README files, `CHANGELOG.md` and all new
  entries in `docs/03-anforderungen.md` and `docs/04-aenderungen.md`. The repository is public: `03-anforderungen.md`
  summarises a request instead of quoting it, and no document names internal addresses, ports, accounts, instance data or open
  vulnerabilities.
- Mermaid labels: never write HTML entities such as `&quot;` or `&lt;` into a diagram; GitHub decodes them before parsing and
  the diagram fails. `<br/>` is fine.

## Build and local start

- Start by hand: `README.md`. Port 5434 and the other defaults are in `plaintext-root-webapp/src/main/resources/application.yml`.
- `./build 0` does the same in one command (the wrapper sources `~/codeplain/plaintext-scripts`).
- `./build 1` = Maven snapshot build. Releases run **only** through CI (see below); do not use
  the local release commands (`./build 3/5/56`) here.
- The dev profile is active (`spring.profiles.active: dev`): cookie `secure=false`, so that
  `http://localhost:8080` works. Swagger only with `SPRINGDOC_ENABLED=true`.

## Tests

- Commands and the Chromium for the Playwright ITs: `CONTRIBUTING.md`. All tests use an embedded PostgreSQL, no Docker and no Testcontainers.
- JaCoCo gate: `mvn verify` fails when a module drops below 40 % line coverage. The remedy is tests, or a minimum of its own with reason and date,
  never 0. Tests belong in the module of the class under test, otherwise they do not count there.
- CI runs only the Playwright ITs listed under `-Dit.test=` in `.woodpecker/playwright.yml`; add a new class there. The image tag in that file
  must match the Playwright version in `plaintext-root-webapp/pom.xml`.
- Invariant tests that like to go red: `CsrfFormInvariantTest`, `MenuLinkInvariantTest` (every
  link ends in `.html`, every view has a rule), `SeitenrechteInvariantTest` (menu roles against
  `ROOT_ONLY_PAGES`/`ADMIN_PAGES`), `PlaintextMobileFormLinterTest` (`p:dialog` without a fixed
  px width) and the rest of the ArchUnit and linter suite in `plaintext-root-archtests`.

## CI and release flow

Woodpecker (`https://ci.plaintext.ch`), files in `.woodpecker/`, explained in `docs/CI.md`. In short:

1. Feature branch → PR → merge into `master`. **Every push to `master` is a release**; a merge that must not release needs `[skip ci]`.
2. The applications raise their parent version themselves (`docs/adr/0006-releases-und-konsumenten-pins.md`).
3. `CHANGELOG.md`: humans only write entries under `[Unreleased]`, before the merge. `scripts/release.sh` renames the block.
4. A green pipeline alone is no proof that something ran: with `github` in `.ci-engine` every step ends at once.

## Security rules

- Access to a page is derived from the menu: `@MenuAnnotation(link = "x.html", roles = {…})`.
  Roles there **without** the `ROLE_` prefix (`"ADMIN"`, `"ROOT"`); the `SpringSecurityProvider`
  accepts both spellings.
- Hard, menu-independent gates in `PlaintextSecurityConfig`: `ROOT_ONLY_PAGES` (setup, settings,
  secrets, OIDC, Flyway, modules, tenants, menu diagnostics, …) and `ADMIN_PAGES` (user admin,
  mail texts, `Rollenzuteilung`, sessions, …). A new admin/root page goes in there, not only into
  the menu.
- Page Access Guard: the root application runs in `STRICT` (fail-closed), the framework default stays `REPORT` so that applications do not lock
  themselves out on an update. A detail page without a menu entry → `aliases`, a genuinely public page → `allowlist`:
  `docs/security/PAGE_ACCESS_GUARD.md`.
- Roles for whole modules: `docs/ROLE_REGISTRY.md`.
- CSRF applies to `.xhtml`/`.html` as well — ViewState is not CSRF protection.
- Session by cookie only (`tracking-modes: cookie`, `SessionTrackingConfig` in root-web),
  `same-site: lax` deliberately (OIDC returns), `secure` on by default.
- Swagger/OpenAPI off by default; `/actuator/health` open, the rest behind ADMIN.

## Typical pitfalls

- **Records in EL:** the `RecordELResolver` resolves `#{z.foo}` only through the record method
  `foo()` — do **not** write `getFoo()` bean getters on records, or the page stays empty with a
  `PropertyNotFoundException` (`MenuDiagnoseZeile`, `MenuDiagnoseZeileElTest`).
- **`f:metadata`** (`f:viewParam`, `preRenderView`) belongs directly under `ui:composition`, not
  inside a `ui:define` — otherwise it is silently ignored.
- **No `onchange="submit()"` on `p:` components** — it triggers no request. Use `p:ajax` with a
  listener (`rootentities`/`adminentities`, CHANGELOG 1.635.0).
- **Test users:** roles in the database or via `addRole(...)` **with** the `ROLE_` prefix
  (`ROLE_ADMIN`, `ROLE_ROOT`, plus `PROPERTY_MANDAT_<mandat>`). Spring Security's `hasRole`
  behind `ROOT_ONLY_PAGES`/`ADMIN_PAGES` does not guess prefixes — a test user with `"ADMIN"`
  sees the menu but gets a 403.
- **`@MenuAnnotation` on `@Conditional` classes:** the scanner evaluates the condition
  (`@ConditionalOnProperty`); whoever disables the page must make the menu
  entry conditional too, otherwise 404 → dashboard.
- **AutoConfiguration instead of component scan:** root modules register themselves through
  `AutoConfiguration.imports`. An application that does not scan `ch.plaintext` still gets the
  guard, the URL rewrite and the menu — a `@Component` class inside a root module, however, it
  does not.
- **`@Transactional`/`@Async` on crons:** the cron key is resolved via `ClassUtils.getUserClass`;
  proxies used to be called `MyCron$$SpringCGLIB$$0` and lost their configuration.
- **Locale in tests:** format with `Locale.ROOT`, otherwise the test fails on machines with a
  decimal comma.
- Changes to root's `application.yml` take effect **only** in the root application — every
  application brings its own and shadows this one.
