# 5. Security

## Rollen und Rechte

- `USER`, `ADMIN` (eigener Mandant) und `ROOT` (alle); dazu Modulrollen ([ROLE_REGISTRY.md](ROLE_REGISTRY.md)).
- Seitenzugriff folgt dem Menü, Admin- und Root-Seiten sind zusätzlich fest gesperrt
  ([security/PAGE_ACCESS_GUARD.md](security/PAGE_ACCESS_GUARD.md)).
- Sitzungsliste: `ADMIN` sieht und beendet nur Sitzungen des eigenen Mandanten, nie die von `ROOT`-Konten. Die
  Sitzungs-ID erscheint weder in Seiten noch in Logs (Karte 3050).
- MCP-Werkzeuge prüfen Scope, Rolle und MCP-Freigabe ([ADR 0011](adr/0011-mcp-freigabe-durchsetzung-in-root.md)).

## Daten

- Konten, Rollen, Sitzungen, Einstellungen und API-Token-Metadaten. Jede Fachtabelle trägt `mandat`.
- `plaintext-admin-loeschung` löscht Konto und Daten eines Kundenmandanten. Das ist zerstörend und vorher auf
  Kundenmandanten geprüft.
- Das Audit-Log ist nur anhängend ([security/AUDIT_LOG.md](security/AUDIT_LOG.md)).

## Vertrauensgrenzen

- Browser und MCP-Clients sind nicht vertrauenswürdig: CSRF-Schutz, serverseitige Rollenprüfung.
- SQL: Werte immer als gebundene Parameter. Tabellennamen kommen nur aus dem Datenbankkatalog, PostgreSQL zitiert
  sie mit `format('%I')` (Karte 2893).
- Modul-Jars lädt der Lader nur aus festen Quellen, mit geprüfter Signatur und sha256.
- Startseite der Instanz (`startseite.html`, Karte 3005): kommt vom Betrieb, wird trotzdem mit einer jsoup-Positivliste
  bereinigt (kein Skript, Formular, iframe, `style`). «Home» leitet nur um; der Seitenschutz prüft das Ziel wie sonst.
  Dasselbe gilt für den in der Maske gespeicherten Inhalt (Karte 3042), bereinigt beim Speichern und bei jeder Anzeige. Schreiben darf
  nur `ROOT`: Seite in `ROOT_ONLY_PAGES`, Prüfung in jeder Aktion, über MCP Sperre für `startseite.*` im globalen Mandanten.
- Angriffsspuren: Login-Fehler, Kontosperren, Rate-Limit- und CSRF-Abweisungen schreibt `SicherheitsEreignis` als eine
  Zeile mit echter Client-IP und maskiertem Benutzernamen (Karte 2965, [Format](security/SICHERHEITSEREIGNISSE.md)).
  Werte sind auf einen sicheren Zeichensatz gekürzt (keine Log-Injection); Tokens und Passwörter erscheinen nie.

## Geheimnisse

Im Secret-Store oder in der Umgebung, nie in Einstellungen, Repo oder Log.

## Risiken

- Ein Fehler hier trifft alle Anwendungen. Darum übernimmt jede Anwendung ein Release bewusst mit eigenem Bau.
- Schwachstellen melden: [SECURITY.md](../SECURITY.md).
