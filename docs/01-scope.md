# 1. Scope

**plaintext-root** is the framework of the plaintext applications. They consume it as a Maven library
(`plaintext-root-parent` as their parent POM).

What it does:

- Sign-in and security (Spring Security, OIDC, TOTP, API tokens), page protection derived from the menu (Page Access Guard).
- Tenant separation, JPA base classes, audit log, Flyway.
- Menu, start page, UI template and the admin pages.
- Loading the runtime modules before Spring starts (`plaintext-root-lader`).
- Architecture rules as tests for the applications (`plaintext-root-archtests`).

What it does not do: it contains no business logic of an application and rolls out no application itself. A merge
produces a release; the applications take it over by raising their own parent version.

Structure and modules: [ARCHITECTURE.md](ARCHITECTURE.md), [MODULE_REFERENCE.md](MODULE_REFERENCE.md). Decisions:
[adr/](adr/).
