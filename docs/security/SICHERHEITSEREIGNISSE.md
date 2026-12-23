# Security events (card 2965)

One log line per event, logger `plaintext.sicherheit`, level WARN. The format is a contract with whatever evaluates the
log (SIEM, fail2ban, log alerts): only add keys, never rename them.

```
SICHERHEIT ereignis=<type> ip=<client-ip> pfad=<uri> [key=value …]
```

| ereignis | Source | Additional keys |
|----------|--------|--------|
| `login_fehlgeschlagen` | every `AbstractAuthenticationFailureEvent` (form, OIDC return, magic link, remember-me) | `grund=<exception>` `benutzer=<masked>` |
| `konto_gesperrt` | `AccountLockoutService` reaches the threshold (default: 5 failed attempts in 15 min) | `benutzer=<masked>` |
| `rate_limit` | `RateLimitFilter` rejects with 429 | `bucket=login` at the login |
| `csrf_abgewiesen` | `JsfAjaxAwareAccessDeniedHandler`, Ajax and full page | `angemeldet=true` is mostly an old tab after a deployment |
| `mcp_aufruf` | `plaintext-modul-mcp-audit`, every MCP call, allowed ones included (card 2987) | `werkzeug` `gruppe` `art` `ergebnis` `uid` `benutzer=<masked>` `mandat` `token=<name>` `ms` |

- `ip` is the address that `ClientIpResolver` determines from the trusted proxy chain (not the freely chosen first
  element of `X-Forwarded-For`). If there is none, the peer address; `-` means «unknown».
- Characters outside `A-Za-z0-9._:/@*+-` become `_`, at most 200 characters: one line cannot fake a second one.
- User names are masked with `Log.mail` (`d***@example.ch`). Tokens, passwords and session ids never appear.
- Wrong passwords entered at an external identity provider never reach the application; they have to be watched there.
