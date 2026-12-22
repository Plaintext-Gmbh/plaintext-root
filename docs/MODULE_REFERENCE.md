# Module Reference

Plaintext Root is a multi-module Maven project with **24 modules** (the `<modules>` section of the root `pom.xml` is authoritative). This page describes each module, its purpose, and key classes.

## Infrastructure Modules

### plaintext-root-interfaces

Shared interfaces that define the framework's public API and extension points. No implementation code — only contracts.

| Interface | Purpose |
|-----------|---------|
| `PlaintextSecurity` | Security context: current user, mandate, impersonation |
| `ISettingsService` | Hierarchical key-value settings per mandate |
| `MenuRegistry` | Access registered menu items and their metadata |
| `MenuVisibilityProvider` | Control menu visibility per mandate |
| `PlaintextCron` | Implement scheduled cron jobs |
| `IApiTokenService` | JWT-based API token management |
| `SearchProvider` | Contribute hits to the global search (Cmd+K) |
| `ModuleRoleProperties` | `plaintext.menu.module-roles.*` — role required per module |
| `SearchProvider` | Contributing results to the global search |
| `DeepLinkTarget` / `DeepLinkService` | Resolving a deep link to one record |
| `PlaintextCron` | Scheduled work with an admin UI, per tenant |
| `ClaudeClient` | Ask Claude (Anthropic API) with the installation's key; implemented by `plaintext-admin-claude` |

### plaintext-root-common

Shared utilities used across modules.

| Class | Purpose |
|-------|---------|
| `XstreamBaseJPAConverter` / `SimpleStorableConverter` | XStream-backed JPA converters for `XstreamStorable` fields |
| `SimpleStorableEntity` | Generic key-value object storage (JPA) |
| `GenericEntityService` / `SimpleStorableEntityRepository` | CRUD for storable entities |
| `PlaintextRoleProvider` | Module contribution interface for declaring roles (see [Role Registry](ROLE_REGISTRY.md)) |
| `PlaintextRole` | Declared role: technical name plus human-readable description |
| `PlaintextRoleRegistry` | Collects all declared roles (union, deduplicated) for selection UIs |
| `TableSettings` / `TableColumn` (`ch.plaintext.boot.table`) | Java side of `pt:tableSettings`: column visibility, widths and named profiles of one table (Karte 1077; until 1.668.0 in `plaintext-root-web`) |
| `AblageAuswahl` / `AblageEinsatz` (`ch.plaintext.boot.ablage`) | Java side of `pt:dateiAblage`: choose a file store, browse folders, open, download, upload and save, with `ordnerVerwaltung="true"` also create, rename/move and delete folders (Karte 1475), configured per place of use (stores with read/write roles, root folder, file types, size limit); every check runs here, not in the tag (Karte 1440) |
| `TableState` / `TableColumnProfile` | What a user set up on a table — plain data, stored as JSON |
| `TableStateStore` / `UserPreferenceTableStateStore` | Storage seam (in `plaintext-root-tablesettings`, card 2086) and the shipped implementation (`ch.plaintext.boot.tablestore`, AutoConfiguration, only without an app-own `TableStateStore` bean): per user and tenant in `UserPreference.tabellenStaende` |

### plaintext-root-jpa

Base JPA entities with audit fields and soft-delete support.

| Class | Purpose |
|-------|---------|
| `SuperModel` | Base entity with `mandat`, `createdBy`, `createdDate`, `deleted`, `tags` |
| `PlaintextRepository` / `RepoMaster` | JPA repository base with tenant-aware finders |

### plaintext-root-flyway

Database migration management. Migrations are located in each module's `src/main/resources/db/migration/` directory.

| Class | Purpose |
|-------|---------|
| `FlywayRepairCallback` | Auto-repairs failed migrations on startup |

### plaintext-root-lader

JDK-only `ModulLader`, runs before Spring: resolves `auswahl.yaml` against the signed registries
(`module-quellen.txt`), checks sha256/signature, writes `status.txt` and the per-slot `stand.txt`
("last good state"), then starts the shell with `loader.path`. Results in `status.txt`: `OK`,
`TEILWEISE`, `LETZTER-GUTER-STAND`, `RUECKFALL-MODULE-YAML`, `OHNE-MODULE`, `AUSWAHL-FEHLT`.

- **`AUSWAHL-FEHLT` (Karte 2981):** a chosen or `braucht` version is in no registry although every
  registry answered (release/selection race). The loader aborts before Spring and Flyway (exit 1)
  instead of falling back: an older state always fails at the migrations the other slot already
  applied (shared DB, Karte 2343), which only produced a restart loop. The next restart succeeds by
  itself once the registry has the version. Still falling back: registry not reachable, a named UI
  source not yet preloaded, or the version is the one the deployed app jar brings (`module.yaml`).

## Business Modules

### plaintext-root-menu

Annotation-driven menu system with hierarchical support.

| Class | Purpose |
|-------|---------|
| `MenuItemImpl` | Base class for defining menu items as Spring beans |
| `MenuModelBuilder` | Builds PrimeFaces MenuModel from registered items |
| `MenuAnnotation` | Annotation to mark classes as menu items |

### plaintext-root-menu-visibility

Mandate-based menu visibility control. Allows hiding menus for specific tenants.

### plaintext-root-role-assignment

User role assignment and management UI (ROLE_USER, ROLE_ADMIN, ROLE_ROOT).

### plaintext-root-pageguard

Page Access Guard — per-view authorization derived from menu visibility (roles and
mandate), enforced in a servlet filter before the `FacesServlet`. Own module so an
application consuming single modules gets page-level authorization without the whole web
stack. Registered via `PageGuardAutoConfiguration` (`AutoConfiguration.imports`), publishes
a `test-jar` with `PageAccessGuardTestFactory`.

| Class | Purpose |
|-------|---------|
| `PageAccessGuardService` | Decision "may this view be opened?" — menu lookup, allowlist, aliases, mode |
| `PageAccessGuardFilter` | Enforcement in the Spring Security chain |
| `PageGuardMode` / `PageGuardProperties` | `REPORT` (framework default) vs `STRICT` (fail-closed, root app), prefix `plaintext.security.page-guard` |
| `PageAccessGuardStartupReport` | Lists views without an access rule at boot |

See [security/PAGE_ACCESS_GUARD.md](security/PAGE_ACCESS_GUARD.md) and ADR 0004.

### plaintext-root-web

Reusable JSF/web infrastructure carved out of `plaintext-root-webapp` so that an
application can take URL rewriting and the security provider without the application
module. Registered via `WebAutoConfiguration` (ordered before `MenuAutoConfiguration`
so the real `SecurityProvider` beats the menu module's permissive default).

| Class | Purpose |
|-------|---------|
| `UrlRewriteConfig` | `.html`/`.htm` -> `.xhtml` rewrite filter |
| `SpringSecurityProvider` | `SecurityProvider` backed by the Spring `SecurityContext` |
| `MenuBean` | View-scoped menu model for the template |
| `SessionTrackingConfig` | Cookie-only session tracking for every consuming app |
| `MenuDebugController` / `XhtmlDebugController` | Debug endpoints |

## Admin Modules

### plaintext-admin-settings

UI for managing application settings (key-value pairs, hierarchical, per mandate).

### plaintext-admin-sessions

Active session monitoring with user agent parsing, login timestamps, and session invalidation.

### plaintext-admin-cron

Cron job monitoring and management. Shows all registered `PlaintextCron` implementations with execution history.

### 
Requirements management with AI integration (Claude automation). Includes REST API with full OpenAPI documentation.

### plaintext-admin-i18n

Translatable resource bundles with an admin UI (`I18nService`, `I18nTranslationsMenu`,
`I18nExportController`). The topbar language switch is enabled per mandate via
`branding.i18n.enabled` (falls back to the legacy global `i18n.enabled`).

### plaintext-admin-oidc

OIDC/OAuth2 client registrations stored in the database (`OidcConfig`,
`OidcConfigService`, `JdbcClientRegistrationRepository`) instead of `application.yml`.
ROOT-only page.

### plaintext-admin-apitoken

JWT API tokens for REST/MCP access (`JwtTokenService`, `ApiTokenValidatorServiceImpl`,
`McpBearerTokenFilterConfig`). Separate ROOT and ADMIN pages (`RootApiTokenMenu`,
`AdminApiTokenMenu`).
The plaintext JWT of a new or renewed token is shown exactly once: it lives only in the JSF request
map of the response that opens the dialog, never in the session bean (Karte 2991,
`ApiTokenEinmalAnzeigeTest`).
Each row stores its `scope` (Karte 2992); renewing keeps scope and lifetime of the old row and checks
the scope against the role cap again. `scope = NULL` means unknown (row older than the column, the JWT may carry any
scope) or issued without a claim; renewing such a row yields a token without a claim (READ only).

### plaintext-admin-secrets

Secret store with pluggable backends (`SecretService`, `SecretBackendConfig`), ROOT-only.
Secret values are encrypted at rest with `SecretCrypto` (module `plaintext-admin-secrets`); `EncString` carries an encrypted value through the entity layer. The former `ConfigEncryptionService` and its `ENCv2` format were removed together with the legacy e-mail tables — the migration `V1782929880__drop_legacy_email_tables.sql` is the last trace.

### plaintext-admin-sidecars

Registry of **sidecars** — standalone containers offering services to the application (messenger,
image recognition, image conversion …), Karte 1400. Each sidecar answers the
[Plaintext-Sidecar-Protokoll](SIDECAR_PROTOKOLL.md) (`GET /.well-known/plaintext-sidecar`, `…/auth`).
`SidecarService` knows them from `plaintext.sidecars` (`name=url,…`) or from manual entries (hosts
limited by `plaintext.sidecars.erlaubte-hosts`), polls them every five minutes (`SidecarAbfrageCron`)
and implements `SidecarRegister` (in `-interfaces`): modules ask for a **capability** such as
`bild.vorschau`, not for a container. Tokens are stored with `SidecarCrypto` (same
`PLAINTEXT_SECRET_KEY` as `SecretCrypto`; not the secret store, because that one is tenant-bound and
only readable inside a request). ROOT page *Root → Sidecars*, MCP tools `list_sidecars`,
`get_sidecar`, `find_sidecar_faehigkeit`, `pruefe_sidecar`, `registriere_sidecar`,
`set_sidecar_token`, `rufe_sidecar_faehigkeit` (only capabilities with `mcp: true` and no external
side effect).

Second section of the same page (Karte 1406): **storage locations** (`SpeicherAblage`, today Nextcloud
via WebDAV) with URL, user, app password (encrypted with `SidecarCrypto`, write-only) and a folder path.
Modules store files through `DateiAblagenRegister`/`DateiAblage` (in `-interfaces`, package
`ch.plaintext.ablagen`) without knowing credentials; paths stay below the configured folder. URLs are
checked with `ch.plaintext.boot.plugins.netz.AusgehendesZiel` (moved up from plaintext-app, Karte 1362):
public hosts or those in `plaintext.ausgehend.erlaubte-hosts`. MCP: `list_speicher_ablagen`,
`pruefe_speicher_ablage`, `set_speicher_ablage`.

Second kind `GIT` (Karte 1471, `GitAblage`, JGit): repo URL, branch, subfolder, token (encrypted like the
app password). Every write or delete is a commit authored by the signed-in user, then a push without
force; a rejected push is reported as a conflict. The local working clones live under
`plaintext.ablagen.git.verzeichnis` (default `${java.io.tmpdir}/plaintext-git-ablagen`); `.git` path
segments are rejected and symlinks are checked out as plain files.

Folders (Karte 1475): `legeOrdnerAn`, `verschiebe` and `loescheOrdner` for both kinds. Git keeps an
otherwise empty folder with a `.gitkeep` that `liste` hides; one commit per operation.

### plaintext-admin-modules

Module registry and activation per application (`ModuleService`, `ModuleConfig`,
`ModuleDataService`, `ModuleDangerZoneService`). The `moduleId` shown here is the key for
`plaintext.menu.module-roles.<moduleId>`.


**Interface catalog (Karte 1405).** `SchnittstellenKatalog` reads every
`META-INF/plaintext-katalog/<module>.json` on the classpath and links each interface to the Spring beans
that implement it (bean, class, module jar). The JSON is written at compile time by the annotation
processor `plaintext-root-katalog` in every `*-interfaces` module: all public interfaces with their
Javadoc as purpose and every method with return type, parameters and Javadoc. An interface without
Javadoc fails the build (`-Aplaintext.katalog.streng=true`). MCP (read-only, role ADMIN/ROOT):
`list_modul_schnittstellen`, `get_modul_schnittstelle`, `suche_modul_schnittstellen` — meant for an LLM
planning new features from the building blocks that are already there.
Every interface, implementation and user carries an `ebene` (card 1438): `root` for jars named
`plaintext-root-*` or `plaintext-admin-*`, `modul` for everything else; list and search take an optional
`ebene` filter, and the module page expands each module into "offers / implements / uses". All catalog
texts are English: `PlaintextKatalogSpracheTest` (archtests, run in each webapp) fails on German purpose
or `@ModulApiUmsetzung` texts.
### plaintext-admin-mailtemplate

Editable mail templates with per-mandate overrides (`MailTemplateService`,
`MailTemplateConfig`). ADMIN and ROOT (menu **Admin**).

### plaintext-admin-webhooks

Outgoing webhook configuration and dispatch (`WebhookConfig`, `WebhookEndpointService`,
`WebhookDispatchService`). ROOT-only.

### plaintext-admin-notifications

In-app notifications behind the topbar bell (`NotificationServiceImpl`,
`NotificationMenu`); `notifications.html` is reachable for every user.

### plaintext-admin-claude

Access to the Anthropic Claude API for every module (Karte 1560). Contract `ClaudeClient` in `-interfaces`
(package `ch.plaintext.claude`, records `ClaudeAnfrage`/`ClaudeAntwort`, `ClaudeException` with `Art`);
implementation `AnthropicClaudeClient` (JDK `HttpClient`, retries 429/529 twice with `retry-after`, capped at
30 s). Properties: `plaintext.claude.api-key` (in the apps `vault:anthropic.api-key`), `plaintext.claude.admin-key`
(optional Admin API key, only for the cost report), `plaintext.claude.default-model` (default
`claude-sonnet-5-5`), `plaintext.claude.base-url`. Every call is counted in `claude_nutzung` per day, calling
module (`quelle`) and model — without a tenant, because the key belongs to the installation. ROOT page
*Root → Claude API* (`claude-api.html`): connection check (`/v1/models`, `/v1/organizations/me`), rate-limit
headers of the last call, consumption today/7/30 days per module and model with error rate and mean latency,
a test question (max_tokens 20) and, with an admin key, the costs of the last 30 days. **The remaining credit is
not available through the API** (only in the Anthropic Console). The key is never shown.

### plaintext-admin-loeschung

Deletion life cycle of self-registered customer tenants (Karte 2588; successor of `ch.plaintext:plaintext-modul-loeschung`,
Karte 2571/2587). After `frist` (inactivity, free without payment, cancellation) a mail with an «extend» button
(`/nosec/konto-verlaengern`); without a click after `bedenkzeit` an offboarding mail with the export of every module
(`MandantDaten.exportiere`), then account, data and tenant are deleted (`MandantDaten.loesche`, every table with a
`mandat` column). Nothing is deleted unless the export was sent. ROOT page `loeschung.html`, cron 04:15, settings
`plaintext.loeschung.*`, default `aktiv: false` (dry run). Exceptions: `nie-loeschen` (configuration) and «Ausnehmen» on
the page. Mails in the recipient's language (de/en/fr/it) when `plaintext.loeschung.sprachen.<lang>.*` is set; overridable
under Admin | Mail texts (`loeschung.anfrage.<lang>`, `loeschung.offboarding.<lang>`). Steps back while the old module
is loaded (`@OhneAltesModul`).

## Template & Application

### plaintext-root-template

Open-source UI template providing layout CSS, navigation JavaScript, and XHTML templates. Supports light/dark mode, three menu layouts, and eight color themes.

### plaintext-root-webapp

Main web application module. Bundles all other modules and provides:

| Class | Purpose |
|-------|---------|
| `PlaintextSecurityConfig` | Spring Security configuration incl. the hard-wired `ROOT_ONLY_PAGES` / `ADMIN_PAGES` |
| `UserPreferencesRestController` | REST API for saving UI preferences |
| `VersionController` | Public version endpoint |

### plaintext-root-archtests

Shared ArchUnit rules published as a **main** jar so the consuming applications run the
same checks: `PlaintextArchitectureTest`, `PlaintextViewScopedBanTest`,
`PlaintextPrivateKeyBanTest`, `PlaintextAjaxAntwortLesbarTest`, `PlaintextMcpScopeVertragTest`,
`PlaintextOwaspSuppressionsTest`, `PlaintextMobileFormLinterTest`.

## Module Dependencies

```
plaintext-root-webapp
├── plaintext-root-template
├── plaintext-root-web
│   └── plaintext-root-menu
├── plaintext-root-pageguard
│   └── plaintext-root-menu
├── plaintext-root-katalog   (annotation processor, build time only)
├── plaintext-root-interfaces
├── plaintext-root-jpa
│   └── plaintext-root-common
├── plaintext-root-menu
│   └── plaintext-root-interfaces
├── plaintext-root-menu-visibility
│   └── plaintext-root-interfaces
├── plaintext-root-role-assignment
│   └── plaintext-root-interfaces
├── plaintext-root-flyway
├── plaintext-admin-settings
├── plaintext-admin-sessions
├── plaintext-admin-cron
├── ├── plaintext-admin-i18n
├── plaintext-admin-oidc
├── plaintext-admin-apitoken
├── plaintext-admin-secrets
├── plaintext-admin-sidecars
├── plaintext-admin-modules
├── plaintext-admin-mailtemplate
├── plaintext-admin-webhooks
├── plaintext-admin-notifications
└── plaintext-admin-claude

plaintext-root-archtests   (test rules, consumed by the applications; not on the webapp's path)
```

The exact dependency edges are in the module `pom.xml` files; the tree above is the
consumer's view.
