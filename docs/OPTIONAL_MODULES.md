# Optional modules

How to write one: [Create a new module](NEW_MODULE.md). Two ways to carry more or less than the default:

1. **Runtime modules** are chosen per instance and loaded at start. This is the normal way.
2. **A Maven `<exclusion>`** removes a module that is part of the shell. Today that works for `plaintext-admin-loeschung` only.

## Runtime modules

They live in repositories of their own and are published as `ch.plaintext:plaintext-modul-<name>`. Their contracts stay in
`plaintext-root-interfaces`, so other modules compile whether or not the implementation is loaded.

| `plaintext-modul-…` | What is missing without it |
|---|---|
| `claude` | page *Root → Claude API*; no implementation of `ClaudeClient` |
| `freigabe` | share links (`/nosec/freigabe/{token}`); `pt:freigabeLinks` renders nothing; no `LinkTokenStore`, which modules with share links of their own require |
| `modules` | the module page with its switches, and the MCP release per module and role ([ADR 0011](adr/0011-mcp-freigabe-durchsetzung-in-root.md)). Module roles from the configuration keep working |
| `notifications` | the bell in the topbar and `notifications.html` |
| `performance` | the performance page, method timing and the log of slow requests |
| `requirements` | requirements and how-tos |
| `role-assignment` | page *Rollenzuteilung*, `/api/root/rollen` and the MCP tool `list_roles` |
| `search` | `/api/search`; the search in the topbar finds nothing |
| `secrets` | the secret store and its page |
| `sidecars` | page *Root → Sidecars*, the sidecar tools and the storage locations kept there |
| `styleguide` | page *Admin → Styleguide* |
| `watch` | the watch and phone pages |
| `webhooks` | outgoing webhooks |

In this repository they are test dependencies of `plaintext-root-webapp`; the published shell does not contain them.

## The loader

`plaintext-root-lader` runs before Spring. It reads `auswahl.yaml` (modules with a version or `latest`), looks them up in the
registries of `module-quellen.txt`, checks signature and sha256 and starts the shell with exactly these jars.

- **Result** in `status.txt`: `OK`, `TEILWEISE`, `LETZTER-GUTER-STAND`, `RUECKFALL-MODULE-YAML`, `OHNE-MODULE` or
  `AUSWAHL-FEHLT`.
- **`AUSWAHL-FEHLT`:** every registry answered, but none has the version. The loader stops before Spring and Flyway, because an
  older state would fail at migrations that have already run. If a registry does not answer, the loader falls back instead.
- **Emergency:** the file `NOTFALL-AUS` in the module directory, or `PLAINTEXT_MODULE=aus`, starts the shell without modules.
- **Rejected** is a jar with its own `application*.yml`, `.properties` or `bootstrap*`, or with classes that exist twice.

## Modules of the shell

| Module | Can be excluded | Reason |
|---|---|---|
| `plaintext-admin-loeschung` | **yes** | Nothing in the core refers to it |
| `plaintext-admin-cron` | **no, deliberately** | The context starts without it, but every `PlaintextCron` bean then **never runs again**, with no error and no log line |
| `plaintext-admin-i18n` | **no** | Practically every page uses `#{i18n.t('…')}` |
| `plaintext-admin-settings` | **no** | The login, `footer.xhtml` and `topbar.xhtml` use it |
| `plaintext-admin-oidc` | **no** | The OIDC sign-in binds `OidcConfigService` directly |
| `plaintext-admin-apitoken` | **no** | `JwksController` uses `JwtTokenService` |
| `plaintext-admin-sessions` | **no** | The core uses `HttpSessionRegistry` to end sessions |
| `plaintext-admin-mailtemplate` | **no** | Registration, password reset and magic link need `IMailTemplateProvider` |

```xml
<dependency>
    <groupId>ch.plaintext</groupId>
    <artifactId>plaintext-root-webapp</artifactId>
    <exclusions>
        <exclusion>
            <groupId>ch.plaintext</groupId>
            <artifactId>plaintext-admin-loeschung</artifactId>
        </exclusion>
    </exclusions>
</dependency>
```

Why exclusions and not `optional`, a BOM or a property: [ADR 0007](adr/0007-admin-module-abwaehlbar-per-exclusions.md).

## When a module goes

- **Menu entries** disappear by themselves.
- **Migrations** go with the jar. If the database has already applied them, set `spring.flyway.validate-on-migrate: false`, as root
  does. The tables stay; dropping them is a migration of its own.
- **Your own code** that uses a class of the module fails with `NoClassDefFoundError`.

`SchlankerKontextTest` starts the shell without the optional modules, `AbwaehlbareModuleXhtmlTest` requires a null guard in every
page that mentions one of their beans. Whoever changes the list changes `plaintext-root-webapp/pom.xml`, both tests and the
tables above.
