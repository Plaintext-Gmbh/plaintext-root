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
