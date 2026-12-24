# Module Reference

Plaintext Root is a multi-module Maven project with **23 modules**; the `<modules>` section of the root `pom.xml` is
authoritative. This page describes what each one is for and which classes matter. How they depend on each other is in
[Architecture](ARCHITECTURE.md). Thirteen further modules live in repositories of their own, see
[Modules in repositories of their own](#modules-in-repositories-of-their-own).

## Foundation

### plaintext-root-interfaces

The framework's public contracts and extension points. No implementations.

| Interface | Purpose |
|-----------|---------|
| `PlaintextSecurity` | Security context: current user, tenant, impersonation |
| `ISettingsService`, `ISetupConfigService` | Hierarchical settings per tenant; the setup configuration |
| `MenuRegistry`, `MenuAnnotation`, `MenuVisibilityProvider` | Menu entries and their visibility per tenant |
| `MenuPlatzierungProvider` | Placement of menu entries from outside ([ADR 0009](adr/0009-menueplatz-von-aussen.md)) |
| `ModuleRoleProperties` | `plaintext.menu.module-roles.*`, the role required per module |
| `PlaintextCron` | Scheduled work with an admin page, per tenant |
| `IApiTokenService` | JWT-based API tokens |
| `SearchProvider` | Hits for the global search (Cmd+K) |
| `DeepLinkTarget` / `DeepLinkService` | Opening one record through a link ([Deep links](DEEPLINKS.md)) |
| `MandantDaten` | Export and deletion of a module's tenant data |
| `McpFreigabe`, `McpWerkzeugVerzeichnis`, `McpAufruf` | MCP release per module and role ([ADR 0011](adr/0011-mcp-freigabe-durchsetzung-in-root.md)), event per MCP call |
| `RollenBedarf` | Roles a module needs, readable from outside ([ADR 0010](adr/0010-rollenbedarf-lesbar.md)) |
| `MailSender`, `IMailTemplateProvider` | Sending mail, mail texts |
| `ClaudeClient`, `SidecarRegister`, `DateiAblagenRegister`, `LinkTokenStore`, `FreigabeQuelle`, `NotificationService`, `SecretResolver` | Contracts whose implementation comes from a runtime module |

### plaintext-root-common

Shared building blocks.

| Class | Purpose |
|-------|---------|
| `SuperModel` | Base entity with `mandat`, `createdBy`, `createdDate`, `deleted`, `tags` |
| `PlaintextRepository` / `RepoMaster` | Repository base. It does **not** filter by tenant on its own; use the finders that take the tenant |
| `PlaintextRoleProvider`, `PlaintextRole`, `PlaintextRoleRegistry` | Roles declared by modules ([Role registry](ROLE_REGISTRY.md)) |
| `PrivilegedRoleRules` | Which roles an admin may grant |
| `DestructiveActionAuditService` | Append-only audit of destructive actions ([Audit log](security/AUDIT_LOG.md)) |
| `PlaintextEventBus` | Events between modules |
| `UserPreference` / `UserPreferencesBackingBean` | Theme, layout and table states per user |
| `UserPreferenceTableStateStore` | Default store for `pt:tableSettings` |
| `AblageAuswahl` / `AblageEinsatz` | Java side of `pt:dateiAblage`: choose a file store, browse, open, download, upload and save, with `ordnerVerwaltung="true"` also manage folders. Stores, roles, root folder, file types and size limit are configured per place of use, and every check runs here, not in the tag |
| `TourKonfiguration` | Guided tours by configuration ([Tours](ui/TOUREN.md)) |
| `VaultwardenPropertySource`, `OpenBaoClient`, `EnvKeyAesGcmCrypto` | Secrets from a vault as Spring properties; encryption at rest |
| `AusgehendesZiel` | Check of outgoing addresses |
| `SimpleStorableEntity`, `XstreamBaseJPAConverter` | Generic object storage and XStream-backed converters |

### plaintext-root-jpa

Generic entity administration: `EntityRegistryService`, `EntityMetadataService`, `JpaEntityService` and the backing beans of
the pages `rootentities` and `adminentities`.

### plaintext-root-flyway

The Flyway page for ROOT (`FlywayService`, `FlywaySchemaHistory`, `FlywayMenu`) and migrations of the framework. Each module
keeps its own migrations in `src/main/resources/db/migration/` ([Flyway migrations](FLYWAY_MIGRATIONS.md)).

### plaintext-root-katalog

Annotation processor, used at build time only. It writes `META-INF/plaintext-katalog/<module>.json` for every public
interface: its Javadoc as purpose, every method with types and Javadoc. An interface without Javadoc fails the build when
`-Aplaintext.katalog.streng=true` is set. `PlaintextKatalogSpracheTest` keeps these texts English.

### plaintext-root-tablesettings

`TableSettings`, `TableColumn`, `TableState` and `TableStateStore`: the Java side of the table panel, usable without the rest
of root ([Using `pt:tableSettings`](pt-tableSettings-einsetzen.md)).

## Menu and access

### plaintext-root-menu

| Class | Purpose |
|-------|---------|
| `MenuItemImpl` | One menu entry; `isOn()` decides on visibility |
| `MenuRegistryPostProcessor`, `MenuAnnotationScanner` | Find `@MenuAnnotation` classes and register them |
| `MenuPlatzierungAnwender` | Applies the placement from outside |
| `ModuleRoleService` | Required roles per module |
| `MenuModelBuilder` | Builds the PrimeFaces menu |
| `TileItemImpl`, `DashboardTileModelBuilder` | Dashboard tiles |

### plaintext-root-menu-visibility

Menu visibility per tenant (`MandateMenuVisibilityService`, `MandateMenuConfig`), a report of dead list entries at startup
(`MandateMenuStartupReport`) and the menu diagnostics (`MenuDiagnoseService`).

### plaintext-root-pageguard

Authorization per view, derived from the menu and enforced in a servlet filter before the `FacesServlet`. A module of its own
so that an application can take page protection without the whole web stack. It publishes a `test-jar` with
`PageAccessGuardTestFactory`.

| Class | Purpose |
|-------|---------|
| `PageAccessGuardService` | Decision "may this view be opened?" |
| `PageAccessGuardFilter` | Enforcement in the Spring Security chain |
| `PageGuardMode` / `PageGuardProperties` | `REPORT` (framework default) or `STRICT` (root application), prefix `plaintext.security.page-guard` |
| `PageAccessGuardStartupReport` | Lists views without an access rule at startup |

See [Page access guard](security/PAGE_ACCESS_GUARD.md) and [ADR 0004](adr/0004-page-guard-strict-als-default.md).

## Web and application

### plaintext-root-web

Reusable web infrastructure, registered via `WebAutoConfiguration` (ordered before `MenuAutoConfiguration`, so that the real
`SecurityProvider` beats the menu module's permissive default).

| Class | Purpose |
|-------|---------|
| `UrlRewriteConfig` | `.html`/`.htm` → `.xhtml` |
| `SpringSecurityProvider` | `SecurityProvider` backed by the Spring `SecurityContext` |
| `MenuBean` | View-scoped menu model for the template |
| `SessionTrackingConfig` | Session tracking by cookie only |
| `StandResourceHandler`, `RessourcenStand` | Resource addresses that change with a release |
| `MenuDebugController` / `XhtmlDebugController` | Diagnostic endpoints |

### plaintext-root-template

The UI template: layout CSS, JavaScript and the `pt:` tags. No Maven dependencies. Light and dark, two menu layouts
(horizontal, sidebar), three colour variants plus custom colours. Building blocks:
[UI foundation](ui/UI_GRUNDLAGE.md).

### plaintext-root-webapp

The runnable shell. It bundles the other modules and adds:

| Class | Purpose |
|-------|---------|
| `PlaintextSecurityConfig` | Spring Security configuration incl. the fixed `ROOT_ONLY_PAGES` / `ADMIN_PAGES` |
| `PlaintextInitLoader` | Creates the root user on the first start |
| `TotpAuthenticationService`, `AccountLockoutService`, `RateLimitFilter` | Second factor, lockout, rate limit |
| `SicherheitsEreignis` | One log line per security event ([format](security/SICHERHEITSEREIGNISSE.md)) |
| `McpWerkzeugKatalog` | Lists and guards MCP tools per user |
| `DeepLinkController` | `/deeplink` |
| `HomeSeite`, `DashboardBean` | Start page ([guide](ui/STARTSEITE.md)) and dashboard |
| `FlywayRepairCallback` | Repairs failed migrations at startup |
| `VersionController` | Public version endpoint |

### plaintext-root-lader

JDK-only `ModulLader`, runs before Spring. It resolves `auswahl.yaml` against the signed registries from
`module-quellen.txt`, checks signature and sha256, writes `status.txt` and then starts the shell with exactly these jars.
`auswahl.yaml` names versions or `latest`; `module.yaml` is the older way.

- **Results in `status.txt`:** `OK`, `TEILWEISE`, `LETZTER-GUTER-STAND`, `RUECKFALL-MODULE-YAML`, `OHNE-MODULE`,
  `AUSWAHL-FEHLT`.
- **`AUSWAHL-FEHLT`** (card 2981): a chosen or required version is in no registry although every registry answered. The
  loader aborts before Spring and Flyway instead of falling back, because an older state would fail at migrations that have
  already been applied. The next restart succeeds once the registry has the version. If a registry does not answer, the
  loader still falls back.
- **Emergency:** a file `NOTFALL-AUS` in the module directory, or `PLAINTEXT_MODULE=aus`, starts the shell without modules.
- **Checks on a jar** (`ModulPruefung`): it is rejected if it brings its own `application*.yml`/`.properties` or
  `bootstrap*`, or classes that exist twice or are already in the shell.
- **Manifest:** `ModulManifest` reads `META-INF/plaintext/modul.yaml` without Spring ([Role registry](ROLE_REGISTRY.md#manifest)).

## Admin modules

### plaintext-admin-settings

Settings per tenant, setup, branding (`SettingsServiceImpl`, `SetupConfigService`, `BrandingService`), the settings behind
module access and menu placement (`ModulZugriff`, `MenuePlatzierungSettingsService`), MCP tools for settings.

### plaintext-admin-sessions

Session list and session insights. `HttpSessionRegistry` ends the sessions of an account.

### plaintext-admin-cron

Runs and shows all `PlaintextCron` beans, with configuration per tenant. `CronBeanPostProcessor` and `SuperCron` live here:
without this module no cron runs.

### plaintext-admin-i18n

Translations with an admin page (`I18nService`, `I18nEL`, `I18nExportController`). The language switch in the topbar is
enabled per tenant via `branding.i18n.enabled` (falls back to the older global `i18n.enabled`).

**A module brings its translations along** in `src/main/resources/i18n/<module>.csv` (UTF-8, one line per language):

```
defaultLabel;languageCode;translatedText
Notiz speichern;en;Save note
Notiz speichern;fr;Enregistrer la note
Notiz speichern;it;Salva nota
```

- The key is the German text, exactly as in `#{i18n.t('Notiz speichern')}` or in the menu title. German needs no line. Label and
  text have at most 500 characters, a label contains no semicolon.
- At every start `I18nSeedImporter` creates missing texts and takes over corrected ones. A text changed under Root → Übersetzungen
  stays; set it to `X_` to get the file text back at the next start.
- Without a translation the German text appears; the gap is listed under Root → Übersetzungen as `X_…`.
- The file holds every label the module uses, also those root already translates (`PlaintextI18nSeedTest`), then with the same wording.
- All modules share one vocabulary. If two files translate the same label differently, the log names both; `plaintext-root.csv`
  wins, then the file name in alphabetical order. A label with a meaning of its own needs a German text of its own
  («Neu beginnen» instead of «Neu»).
- After the start `I18nSeedReporter` puts the contradictions on the bus (`I18nSeedsRead`: text, language, module, file and
  translation, the winner first), also an empty list; nothing if a file was not readable. A module can listen for it.
- Menu titles and dashboard tiles go the same way.
- **Messages from Java** (`FacesMessages`, `Meldung`) are translated when they are shown, title and text; the callers stay as
  they are. Values become placeholders in the key: `"Mandat '" + name + "' erstellt."` needs the line
  `Mandat '%1' erstellt.;en;Tenant '%1' created.` The entry with the longest fixed text wins. An unknown message stays German
  and is not listed as a gap, because it may contain names. `MeldungstexteUebersetztTest` checks the texts of root.

### plaintext-admin-oidc

OIDC client registrations in the database instead of in `application.yml` (`OidcConfig`, `OidcConfigService`), ROOT only, and
the page for [login links](LOGIN_LINKS.md).

### plaintext-admin-apitoken

JWT API tokens for REST and MCP (`JwtTokenService`, `ApiTokenService`, `McpBearerTokenFilter`), with pages for the user, for
ADMIN and for ROOT.

- The plaintext of a new or renewed token is shown exactly once; it lives only in the request map of the response that opens
  the dialog (card 2991).
- Each row stores its `scope` (card 2992). Renewing keeps scope and lifetime and checks the scope against the role cap
  (`ApiTokenScopeDeckel`). `scope = NULL` means unknown; renewing such a row yields a token that can only read.
- By default the bearer filter covers `/mcp/*` only (`plaintext.mcp.bearer-filter.url-patterns`).

### plaintext-admin-mailtemplate

Editable mail texts with overrides per tenant (`MailTemplateService`), for ADMIN and ROOT.

### plaintext-admin-loeschung

Deletion life cycle of self-registered customer tenants (card 2588). After `frist` a mail with an «extend» button
(`/nosec/konto-verlaengern`) is sent; without a click within `bedenkzeit` follows a mail with the export of every module
(`MandantDaten.exportiere`), and then account, data and tenant are deleted. Nothing is deleted unless the export was sent.
Settings `plaintext.loeschung.*`, default `aktiv: false` (dry run). ROOT page `loeschung.html`.

## Tests

### plaintext-root-archtests

Shared ArchUnit and lint rules published as a **main** jar, so that the applications run the same checks: architecture and
layering, CSRF and page protection, MCP scopes, Facelets and JavaScript lints, Flyway version numbers, UI foundation and
more. The class names are the documentation: see `plaintext-root-archtests/src/main/java/ch/plaintext/arch`.

### plaintext-root-testsupport

`EmbeddedPg` (PostgreSQL for tests, no Docker), `ModulManifestTest` (writes and checks a module manifest) and `Seitenliste`.

## Modules in repositories of their own

`plaintext-modul-claude`, `-freigabe`, `-modules`, `-notifications`, `-performance`, `-requirements`, `-role-assignment`,
`-search`, `-secrets`, `-sidecars`, `-styleguide`, `-watch` and `-webhooks` were moved out with card 2621. What an instance
lacks without each of them is listed in [Optional modules](OPTIONAL_MODULES.md). Their code is not described here.
