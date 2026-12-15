# 2. Systemkontext

![Systemkontext](kontext.drawio.svg)

| Nachbar | Richtung | Was |
|---------|----------|-----|
| Benutzer, Admin, Root (Browser) | ein | JSF-Seiten der Anwendung, geschützt durch Menürollen und Page Access Guard |
| MCP-Clients | ein | MCP-Werkzeuge mit API-Token (Scopes, Rollen, MCP-Freigabe) |
| Anwendungen | bindet ein | Parent-POM und Bibliotheken |
| Fach-Module (Jars) | Laufzeit | der Lader prüft Signatur und sha256 und lädt sie vor dem Start |
| PostgreSQL | liest/schreibt | JPA, Migrationen mit Flyway |
| OIDC-Anbieter | aus | Anmeldung ([security/LOGIN_PATHS.md](security/LOGIN_PATHS.md)) |
| Secret-Store | liest | Geheimnisse, nie in den Einstellungen |
| Maven-/Modul-Registry | aus/ein | Releases hinaus, Modul-Jars herein |

Das Diagramm trägt sein Modell und lässt sich in draw.io bearbeiten.
