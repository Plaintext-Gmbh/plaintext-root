# Optional modules

There are two ways for an application to carry less, or more, than the default:

1. **Runtime modules** live in repositories of their own and are chosen per instance. An application that does not list
   one does not have it. This is the normal way.
2. **Maven `<exclusions>`** remove a module that is still part of the aggregator `plaintext-root-webapp`. Only one module
   can be removed that way today: `plaintext-admin-loeschung`.

Why exclusions, and not `optional`, a BOM or a property, is explained in
[ADR 0007](adr/0007-admin-module-abwaehlbar-per-exclusions.md).

## Runtime modules

Thirteen modules that used to be built in this repository moved out with card 2621. They are published as
`ch.plaintext:plaintext-modul-<name>` and are loaded at startup by `plaintext-root-lader`
(see [Architecture, Runtime modules](ARCHITECTURE.md)). Their contracts stay in
`plaintext-root-interfaces`, so other modules keep compiling whether or not the implementation is loaded.

| Module | What is missing without it |
|---|---|
| `plaintext-modul-claude` | page *Root → Claude API*; no implementation of `ClaudeClient` |
| `plaintext-modul-freigabe` | share links (`/nosec/freigabe/{token}`), the tag `pt:freigabeLinks` renders nothing; no `LinkTokenStore`, which modules with share links of their own require |
| `plaintext-modul-modules` | the module page with its switches, and the MCP release per module and role ([ADR 0011](adr/0011-mcp-freigabe-durchsetzung-in-root.md)). Module roles from the configuration keep working |
| `plaintext-modul-notifications` | the bell in the topbar and `notifications.html` |
| `plaintext-modul-performance` | the performance page, method timing and the log of slow requests |
| `plaintext-modul-requirements` | requirements and how-tos |
| `plaintext-modul-role-assignment` | page *Rollenzuteilung*, `/api/root/rollen` and the MCP tool `list_roles` |
| `plaintext-modul-search` | `/api/search`; the search in the topbar finds nothing |
| `plaintext-modul-secrets` | the secret store and its page |
| `plaintext-modul-sidecars` | page *Root → Sidecars*, the sidecar tools and the storage locations kept there |
| `plaintext-modul-styleguide` | page *Admin → Styleguide* |
| `plaintext-modul-watch` | the watch and phone pages |
| `plaintext-modul-webhooks` | outgoing webhooks |

In this repository the thirteen are dependencies of `plaintext-root-webapp` with scope `test` only: the tests of the shell
run with them, the published application does not contain them.

## Modules of the aggregator

| Module | Can be excluded | Reason |
|---|---|---|
| `plaintext-admin-loeschung` | **yes** | Nothing in the core refers to it. |
| `plaintext-admin-cron` | **no, deliberately** | The context does start without it, but `CronBeanPostProcessor` and `SuperCron` live here. Without them every `PlaintextCron` bean stays an ordinary bean and **never runs again**, with no error and no log line. |
| `plaintext-admin-i18n` | **no** | `#{i18n.t('…')}` appears in practically every page of the core. Without the module no page renders. |
| `plaintext-admin-settings` | **no** | `LoginSetupBean` uses the setup configuration, and `#{brandingBean}` appears in `footer.xhtml` and `topbar.xhtml`. |
| `plaintext-admin-oidc` | **no** | The OIDC sign-in of the core binds `OidcConfig`/`OidcConfigService` directly. |
| `plaintext-admin-apitoken` | **no** | `JwksController` (core) uses `JwtTokenService`. |
| `plaintext-admin-sessions` | **no** | The core uses `HttpSessionRegistry` when it ends sessions. |
| `plaintext-admin-mailtemplate` | **no** | `RegistrationService`, `PasswordResetService` and `MagicLinkService` need `IMailTemplateProvider`, with no fallback. |

`plaintext-root-files` is not part of the aggregator and is deprecated; its successor is `plaintext-modul-files`. If both
are on the classpath, the start aborts (`FilesNachfolgerPruefung`).

## Excluding a module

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

Then check two more things. They apply in the same way when a runtime module is taken out of the selection.

1. **Flyway.** The module's migrations live inside its jar under `classpath:db/migration` and are gone with it. On a fresh
   database that has no consequences. If the database has already applied them, Flyway reports "applied migration not
   resolved locally"; the remedy is `spring.flyway.validate-on-migrate: false` in the application's `application.yml`
   (root itself runs with that setting). The tables stay; dropping them is a separate, deliberate migration.
2. **Your own code.** If the application itself uses a class of the module, it fails with a `NoClassDefFoundError`.

The module's menu entries disappear by themselves: they sit in its own `@MenuAnnotation` classes.

## How this is safeguarded

Two tests in `plaintext-root-webapp`, both part of a normal `mvn test`:

- **`SchlankerKontextTest`** runs in a second Surefire execution, `kontext-ohne-abwaehlbare-module`. It takes thirteen
  jars off the test classpath via `classpathDependencyExcludes` (`plaintext-admin-loeschung` and every runtime module
  except `plaintext-modul-requirements`) and starts the Spring context against PostgreSQL. The absence is real, not
  simulated. A `spring.autoconfigure.exclude` would not prove it: the beans hang off `@ComponentScan("ch.plaintext")`, not
  off the auto-configuration.
- **`AbwaehlbareModuleXhtmlTest`** closes the gap from the other side. Starting the context renders no page. The test
  collects the bean names of these modules and requires a null guard for every mention in a page of
  `plaintext-root-webapp` or `plaintext-root-template`.

Whoever changes the list changes it in `plaintext-root-webapp/pom.xml` (`classpathDependencyExcludes` and the system
property next to it), in the two tests and in the tables above.
