# Sign-in

Four ways lead into an instance (card 3388). The login page shows one button per way and opens the chosen one; a single
way opens at once. ROOT switches every way on or off under *Root → Einstellungen → Anmeldung*.

```mermaid
graph LR
    PAGE["Login page<br/>one button per way"] --> KEY & FORM & CODE & OIDC
    KEY["Passkey<br/>Face ID, fingerprint, PIN"] --> GATES
    FORM["Name and password<br/>?weg=passwort"] --> GATES
    CODE["E-mail address<br/>/anmelden: code or link"] --> GATES
    OIDC["OpenID Connect<br/>one provider: straight there,<br/>several: ?weg=oidc"] --> GATES
    GATES["Same gates for all<br/>account lockout, session fixation,<br/>second factor (not after a passkey)"] --> SESSION["Session"]
```

## Switches

| Way | Switch | Needs | Off means |
|---|---|---|---|
| Passkey | `PASSKEY_LOGIN_ENABLED` (off after the update) | the address of the instance (see *Passkeys*); a passkey the user created under «Mein Profil» | no button, no section on the profile; `/login/webauthn` and `/webauthn/**` are refused |
| Name and password | `PASSWORD_MANAGEMENT_ENABLED` (and `plaintext.login.form`) | an account with a password | no form, and no way to set a password (see *Password off*); `POST /login` and `/password-reset` are refused |
| E-mail address | `EMAIL_LOGIN_ENABLED` | a system mail account; self-registration for new addresses. The one switch for the mail: every open account of every tenant receives it. Which way an «OpenID only» account may use besides OpenID stands in one place, `MyUserDetailsService.NUR_OPENID`: the passkey, not the e-mail. The switch lists these accounts (`AnmeldeWege.ausgenommen`), only for ROOT | `/anmelden` and `/ott/generate` are refused; links that were sent (`/login/ott`) still work |
| OpenID Connect | `OIDC_LOGIN_ENABLED` | an active provider | no button; `/oauth2/authorization/**` and `/login/oauth2/**` are refused |

- **What is off is refused by the server** (`AnmeldeWegeFilter`, before the sign-in filters of Spring Security), not only
  missing on the page. The browser lands on `/login.html?error=weg`. The filter compares the path the way Spring Security
  does: path parameters removed, percent-decoded (`RateLimitFilter.vergleichspfad`).
- **The switches count at once and show what works** (card 3425). They need no «Speichern». A way that lacks something is not
  switched on; the page asks for it at the switch: the address for passkeys, the system mail account for the e-mail way,
  an active provider for OpenID Connect (`AnmeldeWege.fehlt`). If the missing part goes away later, the switch shows «Aus»
  with the reason, although «Ein» is stored; the way works again as soon as the part is back. `gespeichert` is the stored
  value, `offen` what the filter lets through, `wirkt` what the switch shows.
- **Switches below a way.** «Passwort-Reset per Link» belongs to the password. «Selbst-Registrierung» belongs to the password or,
  while that is off, to the e-mail way. Without their way they are hidden and have no effect (`SetupConfigService`); the stored
  value stays and is shown again when the way is back. Links sent before then set no password and create no account;
  invitations by an administrator still work.
- **Nobody locks themselves out.** The page refuses to save when no way would stay usable (`AnmeldeWege.pruefeSchalter`), and a
  way can be switched off only by somebody signed in through another way: the session remembers how it came in
  (`AnmeldeWege.SESSION_WEG`). The same holds for the last active provider while OpenID Connect is the only or the own way.
  Passkeys never count as a usable way: to create one, the user has to be signed in another way first, so the switch
  may always go off.
- **Emergency access.** `plaintext.login.notzugang=true` at startup lets ROOT accounts sign in with their password although the
  way is off; everybody else is refused as before. The log warns at startup and at every such sign-in, the settings page shows
  it. Switch it off after the repair.
- **Password off** means nobody sets, changes or resets one, neither on the page nor by a request sent by hand: profile, «Passwort
  vergessen», links sent before, the user administration (a new account goes without), and the page behind the link of a
  registration or invitation, which then creates the account without asking for a password. The forced change waits: there is no
  form for it, so emergency access is not blocked. Stored passwords stay and work again when the way is back on. Switching it
  off on the page ends «angemeldet bleiben» for every account, whichever way it came from; open sessions stay.
- **Second factor.** It is asked after password, e-mail and OpenID Connect, so it stays in effect with the password off.
- **Existing instances keep their behaviour** after the update: password as before, OpenID on, e-mail on where a tenant has the
  magic link on, otherwise off (`EMAIL_LOGIN_ENABLED` is empty in old rows and follows the magic link until ROOT saves the switch
  once). An instance with `plaintext.login.art=email-code` has the e-mail way always on.
- **Whole application, not per tenant** (29.12.2026): self-registration (`SELF_REGISTRATION_ENABLED`), the password-reset link
  (`PASSWORD_RESET_LINK_ENABLED`), the mail of the e-mail way and the recording of sessions (`SESSION_TRACKING_ENABLED`) are set
  under *Root → Einstellungen* and count for every tenant; the block «Zugang» of the tenant page is gone, and the former
  magic-link switch per tenant is no condition any more. ROOT writes the same value into every row of `setup_config`; the
  readers (`ISetupConfigService`, tenant argument kept for the modules and ignored) take one row with the switch set. So that
  nothing opens with the update: a switch that is off by default is on when one row has it on, recording (on by default) is
  off when one row has it off. New accounts of the self-registration still belong to the tenant of the address or to
  `plaintext.selfservice.default-mandat`, as before.
- The login page still understands `?modus=`, `?idp=`, `?theme=` and `?lang=` (below); they hide, they do not unlock.

## Login links

Every instance understands these parameters on `/login.html`. *Root → OIDC → «Login-Links erstellen»* puts a link together.

| Parameter | Values | Effect |
|---|---|---|
| `modus` | `oidc`, `lokal`, `beide` | which ways in the page shows. `oidc` with exactly one active provider redirects at once. Without it `plaintext.login.modus` applies (default `beide`), or the redirect configured in the setup |
| `idp` | alias in Keycloak, e.g. `google` | goes straight to that provider (`kc_idp_hint`); implies `modus=oidc` |
| `theme` | `hell`, `dunkel` (also `light`, `dark`) | sets the cookie `plaintext-theme` and passes `pt_theme` to Keycloak |
| `lang` | `de`, `en`, `fr`, `it` | language of the page and of Keycloak (`ui_locales`) |

Example: `https://app.example.com/login.html?modus=oidc&lang=en&theme=dunkel`

- **A link cannot unlock anything.** It only hides ways in. Which exist is decided by the switches above, `plaintext.login.form`
  and the OIDC configuration. `?weg=passwort` and `?weg=oidc` open a page of the login directly.
- Invalid values are dropped silently. After `?error` or `?logout` the page never redirects.
- The colour is no parameter: root passes the last choice from the cookie `plaintext-color` or
  `plaintext.oberflaeche.login-farbe` to Keycloak as `pt_farbe`, fixed names only.

## Passkeys

Spring Security WebAuthn does the protocol (`spring-security-webauthn`); root adds the account binding, the gates and the
pages. What is ours and why:

- **One address.** A passkey belongs to a relying party id, the host of the address of the instance, and works only there; the
  allowed origin is that address. `plaintext.login.passkey.adresse`, else `plaintext.app.ownhost`, wins and is only shown.
  Without them ROOT enters it at the switch; it is stored as the global setting `login.passkey.adresse` and counts without
  a restart (`PasskeyOperationen`). `plaintext.baseurl` is only the suggestion in the field, and the address never comes from the
  request. It has to be https, a host without a path, no IP address and no internal name; `http://localhost` only for
  development. The same check holds for the general settings, REST and MCP, for ROOT alone. The page warns when it is open
  under another host. Changing the address invalidates every passkey, so it names their number and asks first. Under
  a tenant address (card 3280) the login page shows no passkey button.
- **User verification is required**, when a passkey is created and when it is used (`PlaintextSecurityConfig.passkeyOperations`).
  An assertion without the UV flag is refused by the library. That is the condition under which **no second factor** is
  asked after a passkey (`PlaintextAuthenticationSuccessHandler`, way `PASSKEY`); password, e-mail code and OpenID keep
  asking for the TOTP code as before.
- **The session is built like for the form login.** Spring's filter keeps nothing of its own; `PasskeyAnmeldung` loads
  the account through `MyUserDetailsService` (locked accounts are refused as unknown) and hands over
  to `SessionLoginFinalizer`: account status, new session id, saved context, login event. A refusal invalidates the
  session and answers 401.
- **Passkeys die with the account.** The user handle is a random id in `my_user_entity.passkey_kennung`
  (`PasskeyKonten`); `user_credentials.user_entity_user_id` references it with `ON DELETE CASCADE`, so a new account
  with the same name never inherits old passkeys. The authenticator sees the random id and the display name, never a
  password.
- **Who manages passkeys.** Only the account itself, signed in at most 15 minutes ago (`SESSION_ZEIT`), never while
  impersonating (`PasskeyVerwaltung`). «OpenID only» accounts may have passkeys too (card 3425): when somebody leaves, lock the
  account here, blocking it at the provider is not enough. The user administration says so and shows how many passkeys an account has. The same check hides the buttons on the profile
  and refuses `/webauthn/register/**` on the server with 403. Creating runs in the browser (`js/passkey.js`, no inline
  script) against Spring's endpoints, deleting is an action of the page with an ownership check; the name is given
  when the passkey is created.
- **Rate limit.** `POST /webauthn/authenticate/options` and `POST /login/webauthn` count on the login limiter per IP
  without refund; a guesser gains nothing from either.
- **Remembered way.** After a successful passkey sign-in the cookie `plaintext-anmeldung=passkey` (HttpOnly, Secure,
  SameSite=Lax, one year) makes the login page open with one button, «Willkommen zurück», and start the sign-in where the
  browser allows it; «Andere Anmeldung» (`?weg=wahl`) leads to the choice. Never after `?error` or `?logout`. The cookie
  holds no secret and signs nobody in.
- **Everything else stays**: CSRF (token in the header of every fetch), CSP without inline scripts, account lockout, the
  same answer for known and unknown accounts, and the emergency access of part 1.

## E-mail code

`/anmelden` is the way «Per E-Mail-Adresse anmelden» of the login page: enter the address, then the code or the button of the
mail. It appears in the look of the login card, with «Andere Anmeldung» leading back; the former form and button «Link senden»
of the login page are gone, the magic link lives on here. The button «Link senden» of the user administration
sends this mail too and is hidden while the way is off (Karte 3393).

`plaintext.login.art: email-code` instead replaces the whole login page by `/anmelden` with pages of its own: `/login.html`
leads there, `?modus=` and `?idp=` still open the former page. The setting is read at startup.

With `admin-link: true` these pages carry a small link «Admin» in the footer to the usual login card, with every way that is
switched on but without «Konto anlegen»; «Mit Passwort anmelden» then goes from the first page, the page `/anmelden/passwort` stays. The cookie
`plaintext-anmeldung-admin` (HttpOnly, Secure, SameSite=Lax, until the browser closes) keeps the browser on the card after an
error, a logout or an expired session. Opening any page under `/anmelden` deletes it, so choosing the e-mail way on the card
leads back to the own pages. **The link is convenience, no protection:** the cookie proves nothing, both sides post to the same
addresses with the same switches, locks and counters. The session stays the same, and with it the remembered target.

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
| `name` | `spring.application.name` | name of the application on the pages and in the mail, when no `AnmeldeRahmen` names one |
| `admin-link` | `false` | link «Admin» to the login card, only with `plaintext.login.art: email-code` |
| `anbieter` | empty | providers shown as «Weiter mit …», as aliases in Keycloak: `google,microsoft` |

**Needed under *Root → Einstellungen → Anmeldung*, for the whole application.** Otherwise no mail leaves, and the page must not tell:

- a system mail account; without one the page says so to everybody
- the way «E-Mail-Adresse» on: existing accounts of every tenant receive the mail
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
