# Login links (card 2608)

Every instance understands these parameters on `/login.html`. A link can be put together and copied under
**Root > OIDC > «Login-Links erstellen»**.

| Parameter | Values | Effect |
|---|---|---|
| `modus` | `oidc`, `lokal`, `beide` | which ways in the page shows. `oidc` with exactly one active OIDC provider redirects at once. Without `modus` the instance's `plaintext.login.modus` applies (default `beide`), or the redirect configured in the setup. |
| `idp` | Keycloak alias, e.g. `google`, `microsoft`, `github` | → `kc_idp_hint`: Keycloak goes straight to that provider. On its own it means `modus=oidc`. |
| `theme` | `hell`, `dunkel` (also `light`, `dark`) | sets the instance's cookie `plaintext-theme` and passes `pt_theme=light\|dark` to Keycloak, for a login theme that supports it. |
| `lang` | `de`, `en`, `fr`, `it` | language of the login page and → `ui_locales` for Keycloak. |

Examples:

- `https://app.example.com/login.html?modus=lokal` – only the form, no redirect.
- `https://app.example.com/login.html?modus=oidc&lang=en&theme=dunkel` – straight to Keycloak, English, dark.
- `https://app.example.com/login.html?idp=github` – straight to the GitHub sign-in.

Notes:

- Colour (card 3086): not a link parameter. root passes `pt_farbe` to Keycloak: the last choice from the cookie
  `plaintext-color`, otherwise `plaintext.oberflaeche.login-farbe`. Fixed names only (`LoginLink.farbe`), custom colours are not passed.
- The mode only hides things. Which ways in exist is still decided by `plaintext.login.form`, the setup (password
  management, magic link) and the OIDC configurations. A link cannot unlock anything.
- Invalid values are dropped silently (the parameters come from the URL).
- After `?error` or `?logout` the page never redirects (no loop).
- Switching light/dark on the Keycloak page applies only there (cookie of the login domain).

## Sign-in by e-mail code (card 3156)

`plaintext.login.art: email-code` replaces the login page of the instance by `/anmelden`: address, then code or button of the mail.
`/login.html` leads there; `?modus=` and `?idp=` still open the former page, so every link above keeps working. Read at startup.

| Setting (`plaintext.email-anmeldung.`) | Default | Meaning |
|---|---|---|
| `gueltig` | `10m` | validity of code and link |
| `max-versuche` | `5` | tries per code |
| `max-mails`, `fenster` | `5`, `15m` | mails per address within the window |
| `max-mails-pro-tag` | `20` | mails per address in 24 hours |
| `mail-farbe` | `#2E7D32` | colour of the button in the mail |
| `adresse-merken` | `180d` | how long the browser remembers the proven address |
| `anbieter` | empty | providers shown as «Weiter mit …», as aliases in Keycloak: `google,microsoft` |

What has to be in place in the setup of the tenant, otherwise no mail leaves although the page looks the same (it must not tell):

- a system mail account; without one the page says so to everybody;
- magic link on: existing accounts receive the mail;
- self-registration on: new addresses receive it too and get an account after the proof.

After a sign-in by code or link the browser keeps the address in the cookie `plaintext-anmeldung-email` (HttpOnly, Secure, SameSite=Lax,
path `/anmelden`) and the field is filled in next time. It contains the address only and signs nobody in. «Andere E-Mail verwenden»
deletes it.

The provider buttons need an active OIDC configuration (Root > OIDC). An account is created or linked only if the provider reports the
address as verified (`email_verified=true`); otherwise the visitor returns to `/anmelden` with a message and can use the code.
If an account with the address exists already, it is linked only after a code or link of ours was used in the same browser within 20
minutes. An account keeps one provider: changing to the other one asks for a code again.

The mail text is the template `auth.anmelde-code`. Colours of the pages: CSS variables `--anmeldung-akzent`,
`--anmeldung-akzent-text` and `--anmeldung-link` in a stylesheet of the instance, otherwise the login colour. A module that implements
`AnmeldeRahmen` supplies the name of the business and the choice shown beside the form, and gets the visitor back to it.
