# Opting out of admin modules

`plaintext-root-webapp` is an aggregator: an app depends on this single artifact and gets all 22
internal modules — eleven of the twelve admin modules among them
(`plaintext-admin-requirements` is a module of this repository, but the aggregator
does not include it). Anyone who does not need a module throws it out with Maven `<exclusions>`.
Why exactly this way, and not through `optional`, a BOM or a property, is explained in
[ADR 0007](adr/0007-admin-module-abwaehlbar-per-exclusions.md).

**The default stays "everything on".** Without any action, nothing changes for an app.

## Which modules can be opted out of

| Module | Can be opted out | Rationale |
|---|---|---|
| `plaintext-admin-webhooks` | **yes** | No core code and no core XHTML touches the module. |
| `plaintext-admin-notifications` | **yes** | The only core reference is the bell in `includes/topbar.xhtml`, and it sits under `rendered="#{notificationTopbarBean != null}"`. It needs `plaintext-admin-mailtemplate` (mail delivery) — which stays anyway. |
| `plaintext-admin-secrets` | **yes** | `SecretResolver` lives in `-interfaces` and has no consumer inside the framework. |
| `plaintext-admin-sidecars` | **yes** | `SidecarRegister` lives in `-interfaces`; consumers bind it optionally. Without the module there is no *Root → Sidecars* page and no sidecar MCP tools. |
| `plaintext-admin-claude` | **yes** | `ClaudeClient` lives in `-interfaces`; consumers bind it optionally. Without the module there is no *Root → Claude API* page. |
| `plaintext-admin-modules` | **yes** | `MenuItemImpl` obtains the `ModuleEnablementProvider` through `beanFactory.getBean(…)` inside a try/catch; if it is missing, the menu hides nothing on a per-module basis. Dropping the module removes the "Module" page and the database-backed switch-off — the role variant `plaintext.menu.module-roles.<key>` remains (it lives in the `ModuleRoleService` of `plaintext-root-menu`). |
| `plaintext-root-role-assignment` | **yes** | No core code and no core XHTML touches the module; the core only names its URLs (`/rollenzuteilung.*`, `/modulrollen-anleitung.*`, `/api/root/rollen`) in `PlaintextSecurityConfig`. The table `rollenzuteilung` is not read at login. Without the module there is no *Rollenzuteilung* page, no `/api/root/rollen` and no MCP tool `list_roles` (card 2628). |
| `plaintext-root-freigabe` | **yes** | The core tag `pt:freigabeLinks` (`plaintext-root-template`) sits under `c:if test="#{freigabeLinkBean != null}"`; no core Java refers to `ch.plaintext.freigabe.link` (the address is covered by the general `/nosec/**`). The contracts (`FreigabeQuelle`, `FreigabeLinks`, `LinkTokenStore`) stay in `-interfaces`; only `ch.plaintext.freigabe.link` is opted out. **But:** drawio, praesentation, modul-files and root-files inject `LinkTokenStore` as a required bean, and only this module provides it (`JpaLinkTokenStore`). Whoever loads one of them must load freigabe too. Without the module there is no *Freigabe-Links* page, `/nosec/freigabe/{token}` answers 404, and there are no MCP tools `erstelle_freigabe_link`/`list_freigabe_links`/`widerrufe_freigabe_link` (card 2628). |
| `plaintext-admin-styleguide` | **yes** | Split out of `plaintext-root-webapp` (card 2628): `StyleguideBackingBean`, `StyleguideMenu`, `styleguide.xhtml`, `styleguide.css`. No core code and no core XHTML uses `styleguideBean`; the core only names `/styleguide.*` in `PlaintextSecurityConfig` and in comments. Without the module there is no *Admin → Styleguide* page. `UiGrundlagePlaywrightIT` (root-webapp) still tests the page, because the module stays in the aggregate. |
| `plaintext-admin-performance` | **yes** | Split out of `plaintext-root-webapp` (card 2628): `PerformanceService`, `PerformanceMenu`, `TimingAspect`, `SlowRequestFilter`/`-Config`/`-Properties`, `performance.xhtml`. No core code and no core XHTML uses `performanceService`. Without the module there is no *Performance* page, no method timing (`TimingAspect` around `ch.plaintext..*`) and no slow request log (`plaintext.performance.slow-request.*` is then ignored). `PlaywrightPageIT` (root-webapp) still opens `/performance.html`, because the module stays in the aggregate. |
| `plaintext-root-search` | **yes** | Split out of `plaintext-root-webapp` (card 2628): `SearchService`, `SearchRestController` (`/api/search`), `MenuSearchProvider`, `FuzzyText`. The contract (`SearchProvider`, `SearchHitDTO`) stays in `-interfaces`, `UserSearchProvider` stays in `plaintext-root-webapp` (it needs `MyUserRepository`); without the module it is an unused bean. Without the module `/api/search` answers 404 and the topbar search (`global-search.js`) shows no hits and closes its box; modules keep compiling against `SearchProvider`. |
| `plaintext-root-watch` | **yes** | No core code and no core XHTML uses `ch.plaintext.watch`; the core only names `/nosec/watch` in `RateLimitFilter` and in comments. The contract the business modules implement (`WatchPage`, `WatchWidget`, `MobilWatchPage`, `MobilSeite`, `MobilAntwort`) moved unchanged, same FQN, to `-interfaces` (card 2628), so their jars keep working without a rebuild. Without the module there are no watch/mobile pages (`/nosec/watch/**`, `/watch-einstellungen`), no watch token login (`WatchTokenSitzungFilter`) and no handy links. The Playwright ITs of root-webapp still test it, because the module stays in the aggregate. |
| `plaintext-admin-cron` | **no, deliberately** | The context does start without it — but `CronBeanPostProcessor` and `SuperCron` live in this module. Without them every `PlaintextCron` bean stays an ordinary bean and **never runs again**, with no error and no log line. A silent switch-off is worse than none. |
| `plaintext-admin-i18n` | **no** | The context does start without it, but `#{i18n.t('…')}` appears in practically every core XHTML (`login`, `myuser`, `useradmin`, `topbar`, …). Without the module no page renders any more. A case that starting the context alone would not have revealed. |
| `plaintext-admin-settings` | **no** | `LoginSetupBean` binds `SetupConfig`/`SetupConfigService` directly, and `#{brandingBean}` appears in `footer.xhtml` and `topbar.xhtml`. |
| `plaintext-admin-oidc` | **no** | `PlaintextOidcUserService`, `JdbcClientRegistrationRepository` and `LoginSetupBean` bind `OidcConfig`/`OidcConfigService` directly; `login.xhtml` queries `#{oidcConfigService.oidcEnabled}` unguarded. |
| `plaintext-admin-apitoken` | **no** | `JwksController` (core) imports `ch.plaintext.apitoken.JwtTokenService`. |
| `plaintext-admin-sessions` | **no** | `PasswordResetService` names `ch.plaintext.sessions.service.HttpSessionRegistry` in the type of an `ObjectProvider` — that loads the class even though the bean itself is optional. |
| `plaintext-admin-mailtemplate` | **no** | `RegistrationService`, `PasswordResetService` and `MagicLinkService` receive `IMailTemplateProvider` through the constructor, with no fallback path. It would only become optional together with a default rendering in the core — that is a behavioural change on three security-adjacent mail paths and belongs in a card of its own. |
| `plaintext-admin-requirements` | **not applicable** | It is not part of `plaintext-root-webapp` at all; whoever wants it declares it themselves (as `plaintext-app` does). |

## How an app opts out of a module

```xml
<dependency>
    <groupId>ch.plaintext</groupId>
    <artifactId>plaintext-root-webapp</artifactId>
    <exclusions>
        <exclusion>
            <groupId>ch.plaintext</groupId>
            <artifactId>plaintext-admin-webhooks</artifactId>
        </exclusion>
    </exclusions>
</dependency>
```

Then check two more things:

1. **Flyway.** The module's migrations live inside its jar under `classpath:db/migration` and are
   gone with it. On a fresh database that has no consequences. If the database has already
   applied them, Flyway reports them as "applied migration not resolved locally" — the remedy is
   `spring.flyway.validate-on-migrate: false` in the app's `application.yml` (root and
   plaintext-app run with that setting anyway). The module's tables stay; dropping them is a
   separate, deliberate migration.
2. **Your own code.** If the app itself accesses the module (its own backing bean, its own
   service), it falls over with a `NoClassDefFoundError` — the exclusion applies to the whole
   classpath, not only to root.

The module's menu items disappear by themselves: they sit in its own `@MenuAnnotation` classes.

## How this is safeguarded

Two tests in `plaintext-root-webapp`, both part of a normal `mvn test`:

* **`SchlankerKontextTest`** runs in the second Surefire execution
  `kontext-ohne-abwaehlbare-module`. That execution takes the four jars off the test classpath
  via `classpathDependencyExcludes` — the absence is real, not simulated — and starts the Spring
  context against an embedded PostgreSQL. What is checked: context up, menu registry and user
  repository present, not a single bean from the four packages, Flyway with no pending migration.
  A `spring.autoconfigure.exclude` would **not** have proven that: in root, as in all four apps,
  the beans hang off `@ComponentScan("ch.plaintext")`, not off the auto-configuration.
* **`AbwaehlbareModuleXhtmlTest`** closes the gap from the other side. Starting the context
  renders no page; a core XHTML containing `#{webhookBean.x}` would go unnoticed. The test
  collects the bean names of the four modules and requires, for every mention in an XHTML from
  `plaintext-root-webapp` or `plaintext-root-template`, a null guard in the same document.

**Whoever changes the list changes it in four places:** `plaintext-root-webapp/pom.xml`
(`classpathDependencyExcludes` and the system property), `SchlankerKontextTest`,
`AbwaehlbareModuleXhtmlTest` — and this table. The test compares the count against the pom and
speaks up when the two drift apart.
