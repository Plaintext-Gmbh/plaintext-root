# 5. Security

## Roles and rights

- `USER`, `ADMIN` (own tenant) and `ROOT` (all tenants), plus module roles ([ROLE_REGISTRY.md](ROLE_REGISTRY.md)).
- Page access follows the menu; admin and root pages are additionally locked by fixed rules
  ([security/PAGE_ACCESS_GUARD.md](security/PAGE_ACCESS_GUARD.md)).
- Session list: `ADMIN` sees and ends only sessions of the own tenant, never those of `ROOT` accounts. The session id
  appears neither in pages nor in logs, the database holds only its SHA-256 (card 3050).
- MCP tools check scope, role and MCP release ([ADR 0011](adr/0011-mcp-freigabe-durchsetzung-in-root.md)). An API token
  can be limited to the MCP tools of chosen modules (card 3385): the list lives with the token row, root enforces it on
  listing and on every call, and outside MCP such a token is refused. The choice exists only where the bearer filter
  reads the token row (`validation: DATABASE`); elsewhere, and for browser credentials (`ui:`), a list is refused.

## Data

- Accounts, roles, sessions, settings and API token metadata. Tenant data carries a `mandat` column.
- `plaintext-admin-loeschung` deletes the account and the data of a customer tenant. This is destructive and is
  checked beforehand to apply to customer tenants only.
- Sign-in by e-mail code (card 3156): `email_anmeldung` holds the address, what the visitor had chosen and only hashes of code
  and link; rows are removed about a day after they expire, the limit per day needs them that long ([security/LOGIN_PATHS.md](security/LOGIN_PATHS.md)).
- With one address per tenant, the host decides the tenant by comparison with a table; unknown hosts get 404 ([security/TENANT_ADDRESSES.md](security/TENANT_ADDRESSES.md)).
- The audit log is append-only ([security/LOGS.md](security/LOGS.md#audit-log-of-destructive-actions)).
- Profile picture (card 3445): an upload is hostile. The kind is read from the content (JPEG, PNG, WebP), size and pixels are
  limited before decoding, and only a newly drawn 256 px JPEG is stored, so no metadata. `/api/profil/bild` takes no name or id
  and serves the signed-in account only. No change while impersonating.

## Trust boundaries

- Ways in (card 3388): a way that ROOT switched off is refused by `AnmeldeWegeFilter` before any sign-in filter, with the
  same gates as before for the ways that are on. The settings refuse a change that would leave nobody a usable way; the
  emergency access `plaintext.login.notzugang` is a start property, never a setting ([security/LOGIN_PATHS.md](security/LOGIN_PATHS.md)).
- Passkeys (card 3388, part 2): the browser proves a key the account registered; the server verifies challenge, origin
  (`plaintext.login.passkey.adresse`) and the user-verification flag with Spring Security WebAuthn, nothing of our own in
  the cryptography. Only after that proof no second factor is asked. Registration and deletion need a fresh sign-in of
  the account itself (`PasskeyVerwaltung`), never an impersonation; the same gate guards the server endpoints and the
  page. The cookie that remembers the way holds no secret ([security/LOGIN_PATHS.md](security/LOGIN_PATHS.md)).
- Browsers and MCP clients are not trusted: CSRF protection, role checks on the server.
- SQL: values always as bound parameters. Table names come only from the database catalogue and are quoted by
  PostgreSQL with `format('%I')` (card 2893).
- The loader takes module jars only from the configured sources, with a verified signature and sha256.
- Start page of the instance (`startseite.html`, card 3005): it comes from the operator and is nevertheless sanitised
  with a jsoup allowlist (no script, form, iframe, `style`). «Home» only redirects; the page guard checks the target as
  usual. The same applies to content saved in the form (card 3042), sanitised on saving and on every display. Only
  `ROOT` may write: page in `ROOT_ONLY_PAGES`, check in every action, and `startseite.*` in the global tenant is
  blocked for MCP.
- Traces of attacks: `SicherheitsEreignis` writes failed logins, account lockouts, rate-limit and CSRF rejections as
  one line with the real client IP and a masked user name (card 2965,
  [format](security/LOGS.md)). Values are reduced to a safe character set (no log injection); tokens
  and passwords never appear.

- Pages without JSF ([ui/THYMELEAF_PAGES.md](ui/THYMELEAF_PAGES.md), card 3159): the page guard checks page extensions and
  takes the roles from the menu, so a build rule demands `.html` and a menu entry with `moduleId` for every view of a
  page controller, and the frame refuses any other address. The guard compares the decoded address. Forms take
  only listed fields (`Formular.binde`). The actions of the header (`/api/kopfzeile/**`) need a login and the CSRF token
  and touch only the caller's own settings, session and notifications. The top bar and the colour of a tenant
  (cards 3282, 3340) are set on `admin-einstellungen.html` by ADMIN, the values of all tenants by ROOT. Hiding the bar is appearance,
  not access: the page guard decides about pages as before. Who may get in (ways, self-registration, password-reset link,
  the mail of the e-mail way) and whether sessions are recorded is set only by ROOT under `setup.html`, for the whole
  application (card 3388, 29.12.2026); an ADMIN has no switch of access any more.
- Browser rights (`Permissions-Policy`): camera, microphone, location and payment are off on every page. Only the pages
  named in `plaintext.security.mikrofon-seiten` (empty by default) get `microphone=(self)` (card 3413). The browser reads
  the header once per document: after a full load of such a page the right lasts until the next full load.

## Secrets

In the secret store or in the environment, never in settings, repository or log.

## Connections between modules

- The event bus delivers only to subscribers of the level an event was published with; personal events never reach
  tenant subscribers. Access rules for connections: [CONNECTIONS.md](CONNECTIONS.md).

## Risks

- A mistake here affects every application. Each application therefore takes over a release through its own
  verification build.
- Reporting vulnerabilities: [SECURITY.md](../SECURITY.md).
