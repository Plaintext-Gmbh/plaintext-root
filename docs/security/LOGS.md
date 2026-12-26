# Logs: security events and audit log

## Security events

One log line per event, logger `plaintext.sicherheit`, level WARN. The format is a contract with whatever evaluates the log (SIEM,
fail2ban, log alerts): only add keys, never rename them.

```
SICHERHEIT ereignis=<type> ip=<client-ip> pfad=<uri> [key=value …]
```

| ereignis | When | Additional keys |
|----------|--------|--------|
| `login_fehlgeschlagen` | every failed sign-in (form, OIDC return, magic link, remember-me) | `grund=<exception>` `benutzer=<masked>` |
| `konto_gesperrt` | too many failed attempts (default: 5 in 15 min) | `benutzer=<masked>` |
| `rate_limit` | `RateLimitFilter` rejects with 429 | `bucket=login` at the login |
| `csrf_abgewiesen` | request without a valid CSRF token | `angemeldet=true` is mostly an old tab after a deployment |
| `mcp_aufruf` | every MCP call, allowed ones included (`plaintext-modul-mcp-audit`) | `werkzeug` `gruppe` `art` `ergebnis` `uid` `benutzer=<masked>` `mandat` `token=<name>` `ms` |

- `ip` comes from the trusted proxy chain (`ClientIpResolver`), not from the freely chosen first element of `X-Forwarded-For`.
  Without one it is the peer address; `-` means unknown.
- Characters outside `A-Za-z0-9._:/@*+-` become `_`, at most 200 characters: one line cannot fake a second one.
- `pfad` has no query. A segment of 20 or more characters with a digit or three capitals, and the code after `/ticket/`,
  is shortened to four characters and `***` (`Log.pfad`), because links carry their key in the path.
- User names are masked (`d***@example.ch`). Tokens, passwords and session ids never appear.
- Wrong passwords at an external identity provider never reach the application; they have to be watched there.

## Audit log of destructive actions

The table `destructive_action_audit` records who did what and when for destructive operations. Code writes with
`DestructiveActionAuditService.logDestructiveAction`; every application has its own table. Only `ROOT` can
read it (`rootentities.html`).

**The application only adds entries.** Neither the UI nor a service changes or removes them, and the database rejects `UPDATE` and `DELETE`:

| Layer | Protection |
|---|---|
| Page | new, edit and delete are disabled for this entity, the actions reject on the server too |
| Service | `JpaEntityService.save` and `delete` throw, which also stops the JSON import |
| Database | trigger `trg_destructive_action_audit_anhaengend` rejects `UPDATE` and `DELETE` |

If entries have to go, for example for a legal erasure, a database operator drops the trigger and deletes by hand. That is
the conscious exception and shows in the logs of the database.
