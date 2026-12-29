# Sign-in

Four ways lead into an instance. Which of them the login page offers is configuration.

```mermaid
graph LR
    FORM["Form<br/>name and password"] --> GATES
    OIDC["OIDC<br/>external provider"] --> GATES
    LINK["Magic link<br/>by mail"] --> GATES
    CODE["E-mail code<br/>/anmelden"] --> GATES
    GATES["Same gates for all<br/>account lockout, session fixation,<br/>second factor"] --> SESSION["Session"]
```

## Login links

Every instance understands these parameters on `/login.html`. *Root → OIDC → «Login-Links erstellen»* puts a link together.

| Parameter | Values | Effect |
|---|---|---|
| `modus` | `oidc`, `lokal`, `beide` | which ways in the page shows. `oidc` with exactly one active provider redirects at once. Without it `plaintext.login.modus` applies (default `beide`), or the redirect configured in the setup |
| `idp` | alias in Keycloak, e.g. `google` | goes straight to that provider (`kc_idp_hint`); implies `modus=oidc` |
| `theme` | `hell`, `dunkel` (also `light`, `dark`) | sets the cookie `plaintext-theme` and passes `pt_theme` to Keycloak |
| `lang` | `de`, `en`, `fr`, `it` | language of the page and of Keycloak (`ui_locales`) |

Example: `https://app.example.com/login.html?modus=oidc&lang=en&theme=dunkel`

- **A link cannot unlock anything.** It only hides ways in. Which exist is decided by `plaintext.login.form`, the setup and the
  OIDC configuration.
- Invalid values are dropped silently. After `?error` or `?logout` the page never redirects.
- The colour is no parameter: root passes the last choice from the cookie `plaintext-color` or
  `plaintext.oberflaeche.login-farbe` to Keycloak as `pt_farbe`, fixed names only.

## E-mail code

`plaintext.login.art: email-code` replaces the login page by `/anmelden`: enter the address, then the code or the button of the
mail. `/login.html` leads there; `?modus=` and `?idp=` still open the former page. The setting is read at startup; without it
these pages do not exist.

Keep the session timeout (30 min) above `gueltig`, otherwise the session ends before the code. A form sent after the session has
ended leads to the sign-in page with `pt-abgelaufen=1`; a public form of another page leads back to that page.

| Setting (`plaintext.email-anmeldung.`) | Default | Meaning |
|---|---|---|
| `gueltig` | `10m` | validity of code and link |
| `max-versuche` | `5` | tries per code |
| `max-mails`, `fenster` | `5`, `15m` | mails per address within the window |
| `max-mails-pro-tag` | `20` | mails per address in 24 hours |
| `mail-farbe` | `#2E7D32` | colour of the button in the mail |
| `adresse-merken` | `180d` | how long the browser remembers the proven address |
| `anbieter` | empty | providers shown as «Weiter mit …», as aliases in Keycloak: `google,microsoft` |

**Needed in the setup of the tenant.** Otherwise no mail leaves, and the page must not tell:

- a system mail account; without one the page says so to everybody
- magic link on: existing accounts receive the mail
- self-registration on: new addresses receive it too and get an account after the proof

**What it guarantees**

- Each mail carries two secrets, both single use: a six-digit code for the browser that asked, and a link with 256 random bits
  for any browser. A new mail ends the one before. Only hashes are stored.
- **At most 100 tries per address and day** (5 per code, 20 mails). On top comes the login limit per IP address.
- Tries are counted in the same database statement that checks the limit, so parallel requests gain nothing.
- Opening the link signs nobody in, because mail scanners open links. Only the button on the page redeems it.
- Page, status and limits are the same for every address, whether an account exists or not. The mail leaves in the background, and an account
  is created only after the proof.
- The secret that finds the running sign-in stays in the session on the server.
- In a session opened this way, the profile of that account may set a new password without the old one. Never while
  impersonating.

**Providers.** The buttons need an active OIDC configuration (*Root → OIDC*). An account is created or linked only after a code or link of ours
was used in the same browser within 20 minutes. What the provider says about the address (`email_verified`) does not count here, so the
provider needs no confirmation mail of its own. New addresses therefore need self-registration here too, and their roles come from
`plaintext.selfservice.standard-rollen`, not from the OIDC configuration. An account keeps one provider.

**Remembered address.** The cookie `plaintext-anmeldung-email` (HttpOnly, Secure, SameSite=Lax) holds the address only and signs
nobody in. «Andere E-Mail verwenden» deletes it.

**Appearance.** Mail text: template `auth.anmelde-code`. Colours: CSS variables `--anmeldung-akzent`, `--anmeldung-akzent-text`
and `--anmeldung-link`. A module that implements `AnmeldeRahmen` supplies the name of the business and a choice beside the form.

## Locked accounts

`ADMIN` (own tenant) and `ROOT` lock and unlock accounts in the user administration. The data stays.

- Every way in refuses a locked account and answers as for an unknown one: password, OIDC, magic link, e-mail code, second factor,
  password reset, remember-me and the test account. No mail leaves.
- Open sessions end, at the latest with the next request (`KontosperreFilter`). API tokens are refused, also through MCP. After
  unlocking they work again.
- `ADMIN` cannot lock accounts with the `ROOT` or an operator role or with additional tenants elsewhere. Nobody locks the own
  account, and the last open `ROOT` account stays open: it can neither be locked nor deleted nor lose the
  role, neither in the user administration nor through the root user switch in the setup.
- **Database without an answer:** the check on every request waits one second at most, also for a free connection. After that, whoever this
  instance has seen as locked stays out and everybody else gets through, with a warning in the log at most once a minute.
- `ROOT` can still impersonate a locked person to look at the data. That is recorded like every impersonation.
- Locking and unlocking is written to the audit log (`USER_LOCK`, `USER_UNLOCK`).
- A module with sign-ins of its own that belong to a person asks `PlaintextSecurity.isKontoGesperrt(username)`.

## No further special path

`GET /token-login?token=` (API token to session) and `GET /autologin?key=` (static key) existed once and were removed. In both, a
credential in the URL, issued for a narrow purpose, opened a full session without a password. Scripts use the form login.
Anyone with a similar need solves it inside the four ways above. The scope value `SESSION` of old tokens stays valid and behaves like
`READ`.
