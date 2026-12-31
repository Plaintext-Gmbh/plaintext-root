# Module reference

What each of the 23 modules is for and where to start reading. The `<modules>` section of the root `pom.xml` is authoritative.
How they depend on each other: [Architecture](ARCHITECTURE.md).

## Core

| Module | Purpose | Start with |
|---|---|---|
| `plaintext-root-interfaces` | Contracts and extension points, no implementation. Some are implemented by runtime modules | `PlaintextSecurity`, `PlaintextCron`, `SearchProvider`, `DeepLinkTarget`, `MandantDaten`, `PlaintextBusSubscriber` |
| `plaintext-root-common` | Base entity and repositories, roles, audit log, event bus, file stores, user preferences, secrets from a vault | `SuperModel`, `PlaintextRepository`, `PlaintextRoleProvider`, `PlaintextEventBus`, `AblageAuswahl` (all checks of `pt:dateiAblage` run here, not in the tag) |
| `plaintext-root-jpa` | Generic entity administration for ADMIN and ROOT | `JpaEntityService` |
| `plaintext-root-flyway` | Flyway page for ROOT and migrations of the framework ([guide](FLYWAY_MIGRATIONS.md)) | `FlywayService` |
| `plaintext-root-katalog` | Annotation processor: writes a catalogue of the public interfaces from their Javadoc. Used at build time only. With `-Aplaintext.katalog.streng=true` an interface without Javadoc fails the build | |
| `plaintext-root-tablesettings` | Table panel `pt:tableSettings` ([guide](pt-tableSettings-einsetzen.md)). Its jar also packs tag, CSS and JavaScript for applications without the template; do not combine the two | `TableSettings` |

## Menu and access

| Module | Purpose | Start with |
|---|---|---|
| `plaintext-root-menu` | Menu and dashboard tiles from annotations ([guide](MENU_SYSTEM.md)) | `MenuItemImpl.isOn()`, `ModuleRoleService` |
| `plaintext-root-menu-visibility` | Menu per tenant, menu diagnostics ([roles](ROLE_REGISTRY.md)) | `MandateMenuVisibilityService`, `MenuDiagnoseService` |
| `plaintext-root-pageguard` | Decides per page from the menu who may open it ([guide](security/PAGE_ACCESS_GUARD.md)). Usable without the shell | `PageAccessGuardService` |

## Web and shell

| Module | Purpose | Start with |
|---|---|---|
| `plaintext-root-web` | Reusable web parts: `.html` to `.xhtml`, `SecurityProvider`, menu model, session cookie, number format, [adjustable table](ui/ADJUSTABLE_TABLE.md) without JSF | `UrlRewriteConfig`, `SpringSecurityProvider` |
| `plaintext-root-template` | Layout, CSS, JavaScript and the `pt:` tags, light and dark ([UI foundation](ui/UI_GRUNDLAGE.md)). No Maven dependencies | `/includes/template.xhtml` |
| `plaintext-root-webapp` | The runnable shell: security, sign-in, second factor, deep links, start page, MCP tool catalogue | `PlaintextSecurityConfig` |
| `plaintext-root-lader` | Checks and loads runtime modules before Spring starts ([guide](OPTIONAL_MODULES.md#the-loader)) | `ModulLader` |

## Admin modules

| Module | Purpose | Start with |
|---|---|---|
| `plaintext-admin-settings` | Settings per tenant, setup, branding | `SettingsServiceImpl`, `SetupConfigService` |
| `plaintext-admin-sessions` | Session list, ends the sessions of an account | `HttpSessionRegistry` |
| `plaintext-admin-cron` | Runs and shows all `PlaintextCron` beans. Without it no cron runs | `SuperCron` |
| `plaintext-admin-i18n` | Translations with an admin page ([guide](TRANSLATIONS.md)) | `I18nService` |
| `plaintext-admin-oidc` | OIDC providers in the database, page for [login links](security/LOGIN_PATHS.md#login-links) | `OidcConfigService` |
| `plaintext-admin-apitoken` | API tokens for REST and MCP, see below | `ApiTokenService`, `McpBearerTokenFilter` |
| `plaintext-admin-mailtemplate` | Editable mail texts with overrides per tenant | `MailTemplateService` |
| `plaintext-admin-loeschung` | **Destructive:** deletes account, data and tenant of self-registered customers after a period and a warning by mail. Nothing is deleted unless the export was sent. Off by default (`plaintext.loeschung.aktiv: false`, dry run) | |

**API tokens.** The plaintext of a token is shown exactly once. Renewing keeps scope and lifetime and checks the scope against
the roles; a row without a known scope yields a token that can only read. By default the bearer filter covers `/mcp/*` only
(`plaintext.mcp.bearer-filter.url-patterns`).

## Tests

| Module | Purpose |
|---|---|
| `plaintext-root-archtests` | ArchUnit and lint rules as a normal jar, so that applications run the same checks. The class names in `ch.plaintext.arch` are the documentation. Messages from Java need a translation, see [TRANSLATIONS.md](TRANSLATIONS.md) |
| `plaintext-root-testsupport` | `EmbeddedPg` (PostgreSQL for tests, no Docker), `ModulManifestTest` |

Further modules live in repositories of their own, see [Optional modules](OPTIONAL_MODULES.md).
