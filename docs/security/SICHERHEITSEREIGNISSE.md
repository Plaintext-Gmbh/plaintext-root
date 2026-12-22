# Sicherheitsereignisse (Karte 2965)

Eine Logzeile je Ereignis, Logger `plaintext.sicherheit`, Level WARN. Das Format ist der Vertrag mit Wazuh,
fail2ban und Graylog-Alarmen: Schlüssel nur ergänzen, nie umbenennen.

```
SICHERHEIT ereignis=<typ> ip=<client-ip> pfad=<uri> [schlüssel=wert …]
```

| ereignis | Quelle | Zusatz |
|----------|--------|--------|
| `login_fehlgeschlagen` | jedes `AbstractAuthenticationFailureEvent` (Formular, OIDC-Rückkehr, Magic-Link, Remember-Me) | `grund=<Exception>` `benutzer=<maskiert>` |
| `konto_gesperrt` | `AccountLockoutService` erreicht die Schwelle (Vorgabe 5 Fehlversuche in 15 min) | `benutzer=<maskiert>` |
| `rate_limit` | `RateLimitFilter` weist mit 429 ab | `bucket=login` beim Login |
| `csrf_abgewiesen` | `JsfAjaxAwareAccessDeniedHandler`, Ajax und ganze Seite | `angemeldet=true` meist alter Tab nach Deploy |
| `mcp_aufruf` | `plaintext-modul-mcp-audit`, jeder MCP-Aufruf (Karte 2987), Level INFO, Logger `ch.plaintext.mcpaudit` | `werkzeug` `gruppe` `art` `ergebnis` `uid` `benutzer=<maskiert>` `mandat` `token=<Name>` `ms` |

- `ip` ist die Adresse, die `ClientIpResolver` aus der vertrauten Proxy-Kette bestimmt (nicht das frei wählbare
  erste `X-Forwarded-For`-Element). Fehlt sie, die Peer-Adresse; `-` steht für «unbekannt».
- Werte ausserhalb von `A-Za-z0-9._:/@*+-` werden zu `_`, höchstens 200 Zeichen: eine Zeile kann keine zweite vortäuschen.
- Benutzernamen mit `Log.mail` maskiert (`d***@example.ch`). Tokens, Passwörter, Session-IDs nie.
- Falsche Passwörter, die bei Keycloak (login.plaintext.ch) eingegeben werden, erreichen die App nicht; dort greift die
  Brute-Force-Erkennung des Realms.

Alarm: Wazuh-Regel auf diese Zeilen, Push über das bestehende `build-pushover` (Karte 2961).
