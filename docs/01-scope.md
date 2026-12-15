# 1. Scope

**plaintext-root** ist das Framework der plaintext-Anwendungen und wird als Maven-Bibliothek eingebunden
(`plaintext-root-parent` als Parent-POM).

Was es tut:

- Anmeldung und Sicherheit (Spring Security, OIDC, TOTP, API-Token), Seitenschutz aus dem Menü (Page Access Guard).
- Mandantentrennung, JPA-Basisklassen, Audit-Log, Flyway.
- Menü, Startseite, UI-Template und die Admin-Seiten.
- Laden der Fach-Module vor dem Spring-Start (`plaintext-root-lader`).
- Architektur-Regeln als Tests für die Anwendungen (`plaintext-root-archtests`).

Was es nicht tut: Es enthält keine Fachlogik einer Anwendung und rollt selbst keine Anwendung aus. Ein Merge erzeugt
ein Release, die Anwendungen übernehmen es über ihren eigenen Parent-Bump.

Aufbau und Module: [ARCHITECTURE.md](ARCHITECTURE.md), [MODULE_REFERENCE.md](MODULE_REFERENCE.md). Entscheide:
[adr/](adr/0000-template.md).
