# Plaintext Root

[![Build Status](https://ci.plaintext.ch/api/badges/18/status.svg)](https://ci.plaintext.ch/repos/18)
[![License: MPL 2.0](https://img.shields.io/badge/License-MPL_2.0-brightgreen.svg)](https://opensource.org/licenses/MPL-2.0)

Plaintext Root is an open-source framework for multi-tenant web applications on Spring Boot, Jakarta Faces and PrimeFaces.
It brings the part that is the same every time: sign-in, roles, tenants, menu, admin pages and the page template. Your
application adds its own modules and starts with its own domain instead of a login form.

```mermaid
graph LR
    ROOT["Plaintext Root<br/>sign-in, roles, tenants,<br/>menu, admin pages, template"] --> APP["Your application"]
    MOD["Modules<br/>compiled in, or signed jars<br/>loaded at start"] --> APP
    APP --> DB[("PostgreSQL")]
```

## Start it in five minutes

You need Java 21 or newer (CI uses 25), Maven 3.9 or newer and Docker or Podman.

```bash
git clone https://github.com/Plaintext-Gmbh/plaintext-root.git
cd plaintext-root
mvn clean install -DskipTests                  # needs no database
docker compose up -d                           # PostgreSQL on port 5434
mvn spring-boot:run -pl plaintext-root-webapp  # http://localhost:8080
```

`compose.yaml` and `application.yml` use the same defaults, so nothing else has to be configured. For another PostgreSQL set
`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER` and `DB_PASSWORD`.

### First sign-in

A fresh installation has **no user**. The root user is only created when the setup of the tenant `default` allows it, and its
random password is shown nowhere. On a local development database:

1. Allow the root user, then restart the application. It creates `root@root.root`.

   ```bash
   docker compose exec postgres psql -U plaintext plaintext_root \
     -c "insert into setup_config (mandat, root_user_enabled) values ('default', true)"
   ```

2. Create a BCrypt hash of a password of your own, for example with `htpasswd -nBC 12 "" | tr -d ':\n'` (package `apache2-utils`), and store it. The
   application asks for a new password at the first sign-in.

   ```bash
   docker compose exec postgres psql -U plaintext plaintext_root \
     -c "update my_user_entity set password='<hash>' where username='root@root.root'"
   ```

## Documentation

**Understand it**

| Page | What it answers |
|------|-----------------|
| [Architecture](docs/ARCHITECTURE.md) | How it fits together, in diagrams |
| [Module reference](docs/MODULE_REFERENCE.md) | What each module is for |
| [Architecture decisions](docs/adr/README.md) | Why it is built this way |
| [Scope](docs/01-scope.md), [context](docs/02-kontext.md), [security](docs/05-security.md) | The short arc42 view |
| [German terms](docs/GERMAN_TERMS.md) | Glossary of the German names in the code |

**Build on it**

| Page | What it answers |
|------|-----------------|
| [New module](docs/NEW_MODULE.md) | From an empty folder to a page in the running shell |
| [Menu and pages](docs/MENU_SYSTEM.md) | Add a page and its menu entry |
| [Roles](docs/ROLE_REGISTRY.md) | Declare roles, grant them, find out why a page is missing |
| [Page access guard](docs/security/PAGE_ACCESS_GUARD.md) | Who may open which page |
| [UI foundation](docs/ui/UI_GRUNDLAGE.md) | Page header, tables, colours and spacing |
| [Pages with Thymeleaf and htmx](docs/ui/THYMELEAF_PAGES.md) | Pages of new modules, without JSF |
| [Translations](docs/TRANSLATIONS.md) | German as the key, the CSV for the other languages |
| [Adjustable table without JSF](docs/ui/ADJUSTABLE_TABLE.md) | The same for Thymeleaf pages, and how to convert a JSF table |
| [Table settings](docs/pt-tableSettings-einsetzen.md) | Columns, widths and profiles per user |
| [Search](docs/SEARCH.md), [deep links](docs/DEEPLINKS.md), [tours](docs/ui/TOUREN.md), [user menu](docs/ui/BENUTZERMENUE.md) | Hits for the global search, links to one record, guided tours, an entry in the user menu |
| [Flyway migrations](docs/FLYWAY_MIGRATIONS.md) | Name and write a migration |
| [Connections between modules](docs/CONNECTIONS.md) | Link modules by publish and subscribe; says what is built and what is planned |
| [Optional modules](docs/OPTIONAL_MODULES.md) | Which modules an instance can choose or leave out |
| [Sidecar protocol](docs/SIDECAR_PROTOKOLL.md) | Connect a standalone service |

**Run it**

| Page | What it answers |
|------|-----------------|
| [Sign-in](docs/security/LOGIN_PATHS.md), [two-factor](docs/security/TOTP_2FA.md) | Ways to sign in, login links, second factor |
| [Acting as somebody else](docs/security/PERSON_SWITCH.md) | Impersonation, invented people |
| [Logs](docs/security/LOGS.md) | Security events for monitoring, audit log |
| [Start page](docs/ui/STARTSEITE.md) | What «Home» opens |
| [Settings pages](docs/ui/SETTINGS_PAGES.md) | What ADMIN and ROOT set where |
| [Prometheus and Grafana](docs/operator/PROMETHEUS.md) | Metrics and a starter dashboard |

**Work on it**

| Page | What it answers |
|------|-----------------|
| [Contributing](CONTRIBUTING.md) | Tests, code style, pull requests |
| [CI pipeline](docs/CI.md) | What runs on a pull request and at a release |
| [Changelog](CHANGELOG.md), [requirements](docs/03-anforderungen.md), [changes per PR](docs/04-aenderungen.md) | What changed and why |

**Not written yet:** a guide for the first application on top of the framework, a table of all `plaintext.*` properties and an upgrade guide.
The minor version is not SemVer; whether a release breaks something is stated in the changelog.

Report security issues as described in [SECURITY.md](SECURITY.md), not in public issues.

## License

This project is licensed under the [Mozilla Public License 2.0](LICENSE). It applies to every source file, also to the few without a header.

Third-party files checked into this repository keep their own licenses. [NOTICE](NOTICE) lists them, together with the notable licenses
among the Maven dependencies.
