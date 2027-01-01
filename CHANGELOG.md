# Changelog

All notable changes to this project will be documented here. The format
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). The version
number is **not** SemVer: the minor number counts releases (every merge to
`master` is one), and whether a release breaks a consumer is stated in the
entry text, not in the number.

Entries are written by hand per release; nothing is generated from commit
messages. Earlier minor versions are summarised from `git log` and may not be
exhaustive.

## [Unreleased]

## [3.262.0] - 2027-01-01

### Added
- Karte 3456: a module can give and take the role it declares itself on a page of its own (`RollenVergabe`,
  [guide](docs/ROLE_REGISTRY.md)). Only for ROOT; lock and log are those of the user administration.

## [3.261.0] - 2027-01-01

### Added
- Karte 3453: an instance with `plaintext.login.art: email-code` can show a small link «Admin» on its sign-in pages that leads to the
  usual login card (`plaintext.email-anmeldung.admin-link`, default off, [guide](docs/security/LOGIN_PATHS.md)). Without the setting
  nothing changes.

## [3.259.0] - 2027-01-01

### Added
- Karte 3451: a module can add an entry to the user menu of every page, with and without JSF, together with its script
  (`BenutzermenuBeitrag`, [guide](docs/ui/BENUTZERMENUE.md)). The script learns page, module and version. Without such a bean
  nothing changes.

## [3.258.0] - 2027-01-01

## [3.257.0] - 2027-01-01

### Changed
- Karte 3450: `PageGuardZuordnungTest` (`plaintext-root-archtests`) counts pages with a controller (`.html`) together with the XHTML views and
  checks their access rule in the same way. The minimum numbers stay. Both kinds must be found, otherwise the test is red.
  Pages whose menu entry is registered only at start can be listed one by one in `page-guard-vertrag.properties`
  (`laufzeit.<page> = <class> | <reason>`); entries nobody needs turn the test red, and without the file nothing changes.
- Karte 3450: `AjaxZielAufloesbarTest` and `XhtmlWohlgeformtVertragTest` can compare the XHTML files they read with those in the module jars,
  path by path, instead of a fixed minimum number. An application that unpacks its modules switches this on with `xhtml-bestand.properties`
  on the test class path (`XhtmlBestand`); all others keep their number.

### Fixed
- Karte 3450: light or dark, the colour and the language of a new account, chosen before the login, also hold when the first page
  after it does not use JSF. The cookies were read and written by JSF pages only.

## [3.256.0] - 2027-01-01

### Fixed
- Karte 3449: user settings (theme, language, table states, start page) survive when several requests of one session save at the same time.
  Before, such a save could fail, lose the change or empty the stored settings.
- Karte 3449: a custom colour added to the palette, and a colour removed from it, stay after the next change of a setting.
- Karte 3449: `/api/preferences/save` and the colour calls answer 500 when the settings could not be saved, no longer «OK».
- Karte 3449: if stored objects (`SimpleStorable`) cannot be written or read, the log contains the exception with its stack trace, without values.
  A failed write now fails the transaction instead of emptying the column.

## [3.255.0] - 2027-01-01

### Fixed
- Karte 3450: «Alle anzeigen» below the bell and the link to the user administration in the top bar of JSF pages use the `.html` address. A test
  reports links of the shell that end in `.xhtml`.
- Karte 3450: number fields of the data administration accept only plain numbers.

## [3.254.0] - 2027-01-01

### Fixed
- Karte 3448: the shell provides `primefaces-extensions` again, pages of modules use `pe:clipboard`.

## [3.253.0] - 2026-12-31

### Changed
- Karte 3448: the pages under Admin and Root run without JSF, in the design of «API Token»: addresses, deep links, debug, tenants, both
  settings pages, tokens, sessions, Flyway, deletion life cycle, mail texts, OIDC providers, menu diagnosis, menu control, cron,
  translations and data management. Addresses, menu entries, roles and everybody's table settings stay; no function is lost.
- Karte 3448: settings, tenants and data management refuse a form that was open while somebody else changed the entry, so that
  the change is kept.
- Karte 3448: the settings pages write only what changed; an untouched field is no longer written into the tenant. Creating a key that
  already exists in the tenant is refused. A logo is uploaded with «Speichern», no longer right after choosing the file.
- Karte 3448: the settings pages hide the value of a setting whose key names a password, token, API key or other secret; an empty field
  keeps it, emptying it is an action of its own.
- Karte 3448: the JSON download of an OIDC provider contains the saved state, not what is still unsaved in the dialog.
- Karte 3448: the converted pages share spacing, buttons and headings. On the phone the main action fills the width, «Speichern» of a long
  dialog stays in view and a value without content is left out. German pages say «Vorlage überschreiben», «Standardtext» and
  «Sitzungs-Auswertung» instead of English terms; menu entries and keys are unchanged.

### Fixed
- Karte 3448: the first requests of a new session may arrive at the same time without ending it.
- Karte 3448: an invalid cron expression is no longer stored, menu control keeps entries that have no counterpart in the menu, and a
  failed deletion of a Flyway history entry is reported.

## [3.252.0] - 2026-12-31

## [3.251.0] - 2026-12-31

## [3.250.0] - 2026-12-31

## [3.249.0] - 2026-12-31

## [3.248.0] - 2026-12-31

### Added
- Karte 3445: own picture as icon. «Mein Profil» has a row «Profilbild» to store, replace and remove it; the profile and the top bar of
  every page then show it instead of initials and icon. Only the person sees it. Nothing changes without a picture. New table
  `benutzer_bild`, new dependency `imageio-webp` (TwelveMonkeys, BSD).
- Karte 3446: adjustable table for pages without JSF (`Tabelle`, `Tabellen`, `huelle/tabelle.html`), the counterpart of
  `pt:tableSettings` with the same saved state per person and tenant. Guide with the steps to convert a JSF table:
  `docs/ui/ADJUSTABLE_TABLE.md`.

### Changed
- Karte 3446: the user administration (`useradmin.html`) runs without JSF, in the design of «Mein Profil» and with the adjustable table.
  The old address, bookmarks with `?id=` and everybody's table settings keep working. A form that was open while somebody else changed the
  account is refused instead of overwriting the change.

### Fixed
- Karte 3446: saving an account no longer switches on additional tenants that were switched off, and they follow a renamed account.
- Karte 3446: a password entered by an administrator is always encoded, even if it looks like a hash.

### Removed
- Karte 3446: `useradmin.xhtml`. Of `myUserBackingBean` only `stopImpersonation()` is left, for top bars copied into applications.

## [3.247.0] - 2026-12-31

### Changed
- Karte 3442: while acting as somebody else every page says so at the bottom, with «Zurück zu mir», instead of a dot in the top bar.
- Karte 3442: impersonation starts only when it is recorded, and never from within another one. This holds for ROOT too: return to
  yourself first, then switch again. The attempt says so.

### Added
- Karte 3442: accounts named in `plaintext.personenwechsel` may act as invented people of one tenant, through the existing
  impersonation with its record and way back (`docs/security/PERSON_SWITCH.md`). Empty by default, nothing changes then.
  `PlaintextSecurity.getWechselziele()` gives a module the people for the signed-in account, `getAnzeigename()` its name.
- Karte 3442: `PlaintextSecurity.isErfundenesMandat(mandat)` tells a module whether a tenant holds only invented people and data. Accounts
  there are created and unlocked by ROOT only and are locked from the start, and whoever acts as such a person changes none elsewhere.
  Always `false` without the setting.
- Karte 3443: a module can show its menus in another tenant through the contract `ch.plaintext.MenueListe`, without inner classes of
  `plaintext-root-menu-visibility`. Only ROOT may; every other entry of the tenant's list stays.

### Fixed
- Karte 3443: on an instance without the login form (`plaintext.login.form=false`) the password no longer counts as a usable way in, so
  the last way that works cannot be switched off.
- Karte 3443: when several modules bring a parent menu with the same title, an entry follows the one of its own module. Before, the first
  one counted for all of them, so the role of one module also hid the entries of another. An entry whose module brings no such parent
  menu keeps the keys of all of them. The tenant lists use the same keys (`docs/ROLE_REGISTRY.md`).

## [3.246.0] - 2026-12-31

### Changed
- Karte 3435: Home, Root and Admin always stand on top of the menu, in this order. Until now `order` decided, usually Root, Admin, Home.

### Added
- Karte 3435: ROOT can sort the menus alphabetically under *Root → Einstellungen → Menü*, by the title in the language of the user
  (global setting `menue.alphabetisch`, default off, no restart). See `docs/MENU_SYSTEM.md`.

## [3.245.0] - 2026-12-31

### Changed
- Karte 3426: a link can open the settings with a system mail account preselected (`setup.html?mailkonto=<id>`). It is stored only with
  «Speichern».

### Added
- Karte 3422: `PlaintextSecurity.getNamenMitMandatAccess(tenant)` gives a module the first and last names of the people with
  access to a tenant, only for tenants the signed-in user may use. Everything else is missing without a reason given.
- Karte 3397: `FreigabeLinks.linksVon(type, objectId)` and `widerrufe(type, objectId, linkId)` let a module page list and revoke its
  share links, without the token (`FreigabeLinkInfo`). Until the freigabe module implements them they throw
  `UnsupportedOperationException`.

### Fixed
- Karte 3422: an entry `modul:<key>` in the menu list of a tenant now takes effect, for menu, page access and dashboard tiles, in both
  modes. **Before the update, look through the lists under *Root → Menüsteuerung*:** in a blacklist such an entry now hides the
  module, in a whitelist it shows it.
- Karte 3422: `MandateMenuVisibilityService.getOrCreateConfig` passes a database error on instead of answering with an empty
  list. The page *Menüsteuerung* names the tenant whose list it could not read and does not offer it for saving.

## [3.244.0] - 2026-12-31

### Changed
- Karte 3393: hardening of the OpenID Connect settings. With `plaintext.oidc.secret-verschluesseln=true` (default `false`) the client
  secret is encrypted on the next save, with the key of the TOTP secrets (`docs/security/TOTP_2FA.md`). An empty password field keeps
  the stored secret; to remove one, create the provider anew.
- Karte 3403: «Mein Profil» is a page without JSF: rows for password, passkeys, two-factor authentication, sign-in by
  e-mail, API tokens and tours, each opening its dialog. Every function and check stays; what `Ctrl+Shift+D` showed is now
  under «Technische Angaben». The address is `myuser.html`; `myuser.xhtml` leads there. An application that overrides
  `myuser.xhtml` must drop that. `MyUserInfoBackingBean` keeps only `navigateToStartpage()`.
- Karte 3425: the switches of the sign-in ways (*Root → Einstellungen → Anmeldung*) count at once and show what works, not what
  is stored. What a way lacks is asked for at its switch: the address for passkeys, the system mail account, an active
  provider. **After the update a passkey switch that was on shows «Aus» where only `plaintext.baseurl` is set, until ROOT
  confirms the address**; it had no effect there before either.
- Karte 3425: «Passwort-Reset per Link» and «Selbst-Registrierung» stand below their way and have no effect without it, also on the
  server and for links already sent. With the password way off nobody can set a password any more: profile, reset, user
  administration, registration. New accounts need none then. Stored passwords and the emergency access stay.
- Karte 3425: accounts with the tick «Nur über OpenID anmelden» (was «Ohne Passwort (nur OIDC)») may create and use passkeys. **When somebody leaves, lock the account in the user
  administration as well**; it now shows how many passkeys an account has. A locked account stays out.
- Karte 3425: sending and redeeming a sign-in mail follow one rule, `MyUserDetailsService.darf(account, way)`. Such an
  account got the mail, but its code and link always failed with the advice to try again; now it gets none, the user
  administration says so at «Link senden», and whoever holds a right code of an account that may not use it reads that it never will.
- Karte 3425: the switch of a way names the accounts it does not count for because of that tick, with a link to each (only ROOT).
  `useradmin.html?id=<id>` opens an account of the visible list.
- Karte 3425: `ISetupConfigService.isPasswordManagementEnabled` ignores the tenant, like the other switches.
- Karte 3393: switching the password way off (*Root → Einstellungen → Anmeldung*) ends «angemeldet bleiben» for every account,
  also where it came from another way. Open sessions stay.

### Removed
- Karte 3425: «Anmelden per E-Mail-Adresse» on the profile. The login page and the user administration keep it.

### Fixed
- Karte 3403: `PlaintextSecurity.ifGranted` answers `false` when nobody is signed in, for example after a sign-out during a
  long request, instead of a `NullPointerException`. `getId` answers `-1` there without an error in the log.
- Karte 3403: the building block `blaettern` keeps the page's own parameters in `adresse` (`/page.html?filter=x`) when the
  number of rows changes. Pages need no change.
- Karte 3427: user administration: after a rejected save every further save of the same user failed in that session with
  «Passwort ist bei einem neuen Benutzer erforderlich», and the list showed the rejected values. The dialog now works on
  its own copy from the database. What is rejected stays rejected.
- Karte 3427: user administration: the button «Delete RememberMe» has a clear label in all four languages.

## [3.242.0] - 2026-12-30

### Changed
- Karte 3403: «API-Tokens» is a page without JSF: list first, the token's rights in words, creating in a dialog,
  renewing and revoking as labelled buttons with a question. Every function, limit and check stays. The address is
  `api-token.html`; `api-token.xhtml` leads there. `ApiTokenBackingBean` and the view `api-token.xhtml` are gone: an
  application that overrides or includes them must drop that. The module no longer brings `primefaces-extensions`.
- Karte 3403: `UrlRewriteConfig` leads the `.xhtml` address of any page that a controller serves under `.html` to its new
  address, query included. Such a page is also valid as a start page.

## [3.241.0] - 2026-12-30

### Fixed
- Karte 3401: dialog of pages without JSF (`.pt-dialog`) on the phone: title and the last button row stay visible, the
  content scrolls between them, also with the keyboard open. Fields in it use 16px there, so iOS no longer zooms in.
  On the desktop nothing changes; pages need no change.

## [3.240.0] - 2026-12-30

### Fixed
- Karte 3419: with a remembered language (cookie `plaintext-lang`) and no session the login page broke off before its
  form. The CSRF token, and with it the session, now exists before a JSF page is sent (`CsrfVorRendern`).

## [3.239.0] - 2026-12-30

### Added
- Karte 3413: messages to the AI service can carry images: `ClaudeAnfrage.Bild` (JPEG, PNG, GIF, WebP) and
  `Nachricht.benutzer(text, bild)`. `ClaudeClient.kannBilder()` says whether the implementation sends them; the default is
  `false`, so an older `plaintext-modul-claude` keeps working. Callers without images are unchanged.
- Karte 3413: `plaintext.security.mikrofon-seiten` names the pages that may ask for the microphone
  (`Permissions-Policy: microphone=(self)`), for the speech recognition of the browser. Empty by default, so nothing
  changes: every page keeps `microphone=()`.

## [3.238.0] - 2026-12-30

### Changed
- Karte 3396: within a module menu the entry «Einstellungen» stands last and «Skripte» after it, whatever `order` the
  module or a placement gives them; decided on the untranslated title, so it holds in every language. Top level, Root
  and Admin keep their order. New shared ArchUnit rule `einstellungsseiteHeisstEinstellungen`: a menu title that names
  settings in any other way («Abo-Einstellungen», «Währung-Einst», «Konfiguration») fails the build of the module or
  application; exceptions go into `plaintext-arch-allowlist.txt` under `einstellungen-titel`
  ([MENU_SYSTEM.md](docs/MENU_SYSTEM.md)).

## [3.236.0] - 2026-12-29

### Changed
- Karte 3393: the tenant logo (`/api/branding/logo`) is cached by the browser only (`Cache-Control: private`): the
  address is the same for every tenant, the picture is not. The buttons «Link senden» of the user administration and of
  «Mein Benutzer» send the mail of `/anmelden` (code and link) and disappear while the way «E-Mail-Adresse» is off; the
  link they sent before led to a page that no longer exists. A sign-in link with an unknown provider
  (`/oauth2/authorization/<id>`) answers 400 instead of 500. A registration link is refused when self-registration has
  been switched off since the mail; invitations are not affected. `connect-src` of the Content-Security-Policy names
  `https://s3.amazonaws.com` alone (terrain tiles of the running module); the wildcard for every bucket host is gone.
- Karte 3388: the block «Zugang» (self-registration, password-reset link, login link, recording of sessions) left the
  settings page of the tenant and stands under *Root → Einstellungen* (sections «Anmeldung» and «Sitzungen»), counting
  for the whole application instead of per tenant. The sign-in by e-mail has one switch, the way «E-Mail-Adresse»: on,
  every open account of every tenant receives code and link, the former switch «Login-Link (Magic-Link)» per tenant is no
  condition any more; «Mein Benutzer» and the user administration use the same word. `ISetupConfigService` keeps its
  signatures and answers for the whole application. Existing instances keep what they had: a switch that was off by
  default is on where one tenant had it on, recording is off where one tenant had switched it off; new accounts still
  belong to the tenant as before. No migration ([security/LOGIN_PATHS.md](docs/security/LOGIN_PATHS.md)).

## [3.235.0] - 2026-12-29

### Fixed
- Karte 3388: the page of the sign-in by e-mail (`/anmelden`) carries the colour chosen in the application like the login
  page, and its name can be set with `plaintext.email-anmeldung.name` (default as before: `spring.application.name`).

## [3.234.0] - 2026-12-29

## [3.233.0] - 2026-12-29

### Added
- Karte 3388 (part 2): sign-in with a passkey (WebAuthn through Spring Security). The login page shows «Mit Passkey
  anmelden» on top once ROOT switches the way on under *Einstellungen → Anmeldung* (off after the update); every user
  creates, names and deletes their passkeys under «Mein Benutzer», only freshly signed in and never while
  impersonating. The server insists on user verification (Face ID, fingerprint, PIN) and asks for no second factor after
  a passkey; every other way keeps asking. Passkeys never count as a usable way for the lockout protection, and the
  emergency access stays. A browser that signed in with a passkey is offered that way first (cookie
  `plaintext-anmeldung`, no secret). Passkeys are bound to `plaintext.login.passkey.adresse` (default
  `plaintext.app.ownhost`) and are not offered under tenant addresses. New column `PASSKEY_LOGIN_ENABLED` in
  `setup_config`, `PASSKEY_KENNUNG` in `my_user_entity`, new table `user_credentials` (migration `V1798549713`, no
  data change); `AnmeldeWege.Weg.PASSKEY` and `AnmeldeWege.passkeyAdresse()` in root-interfaces
  ([security/LOGIN_PATHS.md](docs/security/LOGIN_PATHS.md)).

## [3.232.0] - 2026-12-29

### Added
- API tokens can be limited to the MCP tools of chosen modules, selected when the token is created on «API Tokens» and
  kept on renewal. Such a token sees and calls only those tools, is refused at REST addresses and cannot issue tokens;
  existing tokens are unchanged. Offered where the application checks tokens against the database
  (`plaintext.mcp.bearer-filter.validation: DATABASE`) (Karte 3385).

### Changed
- Karte 3388: the login page shows one button per way in (e-mail address, name and password, OpenID Connect) and opens the
  chosen one; `/anmelden` is the e-mail way on every instance. ROOT switches every way under *Einstellungen → Anmeldung*; what
  is off is refused by the server (`/login.html?error=weg`). The last usable way cannot be switched off, the session remembers
  its way, `plaintext.login.notzugang=true` opens the password for ROOT accounts. Two new columns in `setup_config`
  (`EMAIL_LOGIN_ENABLED`, `OIDC_LOGIN_ENABLED`); existing instances keep their behaviour (an empty e-mail switch follows the
  magic link of the tenant until ROOT saves it once). The magic-link form of the login page
  is gone, sent links (`/login/ott`) still work. New contract `ch.plaintext.anmeldung.AnmeldeWege` and
  `ISetupConfigService.isEmailLoginEnabledAnywhere/isOidcLoginDisabledAnywhere` (consumers that implement it must add them).

## [3.231.0] - 2026-12-29

### Changed
- Sign-in by e-mail code with a provider («Weiter mit …»): our code is the only proof of the address, for new and for existing
  accounts; `email_verified` from the provider is not required there any more, so the provider needs no confirmation mail of its own.
  Instances without `plaintext.login.art: email-code` are unchanged (Karte 3156).

## [3.230.0] - 2026-12-29

### Fixed
- The Vaultwarden client sends `Bitwarden-Client-Version`. Vaultwarden 1.38 and later reject every login without it, so an application
  that resolves properties from the vault did not start.

## [3.229.0] - 2026-12-28

## [3.228.0] - 2026-12-28

## [3.227.0] - 2026-12-28

## [3.226.0] - 2026-12-28

## [3.225.0] - 2026-12-28

## [3.224.0] - 2026-12-27

### Added
- Shared rule `modul-daten` (`PlaintextModulDatenTest`): every entity of a module is listed in `ModuleDescriptor.entities()` or excepted
  with a reason in `plaintext-arch-allowlist.txt`. **Consumers on the bump:** add a missing entity, or a line
  `modul-daten <entity>  # <reason>` if its table is meant to stay out of export and clearing. The line can be added before the bump
  (Karte 3259).
- root checks its own tables: `TabellenSichernUndLeerenTest` turns red when a migration adds a table that is neither registered nor listed
  there with a reason. `mandat_adresse` stays out on purpose (Karte 3346).
- Page «Einstellungen» under Admin (`admin-einstellungen.html`) for the own tenant: top bar, colour of the tenant and whether users may choose
  their own. Without a setting everything looks as before (Karte 3340).
- «Home» can be switched off like the dashboard; the logo and the address then lead to the start page (Karte 3334).

### Changed
- With the sign-in by e-mail code, the first sign-in with a provider asks for one code for new addresses as well. New addresses therefore need
  self-registration and get the roles of `plaintext.selfservice.standard-rollen`. Applications with the ordinary login page are unchanged (Karte 3156).
- User list: the buttons of a row follow user name and tenant and are visible at 1280 px without scrolling sideways. Columns arranged by a person
  stay as they are.
- The CI signs in through `login.html` with a wrong and with the right password (`PasswortAnmeldungPlaywrightIT`). It replaces
  `PlaywrightPageIT`, which never ran in the CI and whose pages `AllPagesSmokePlaywrightIT` already loads. Tests only, nothing changes
  for consumers (Karte 3360).
- «Setup», «Settings» and «Startseite» under Root are one page «Einstellungen» (`setup.html`) for the whole application. The old addresses lead
  there. Logo, footer, language switch, registration and sessions belong to the tenant and moved to the page under Admin, visible to ROOT only.
  All stored values stay valid (Karten 3340, 3334).
- Root user, password management, two-factor, OIDC redirect and system mail account show what is in effect for the application, whichever tenant
  is active, and are saved for all (Karte 3340).
- PrimeFaces 16.0.6 and springdoc-openapi 3.3.1 (Karte 3367).

### Removed
- The switch «Obere Leiste» in the gear menu and `POST /api/kopfzeile/topbar`; it is on the page under Admin (Karte 3340).

### Fixed
- Deleting a tenant no longer frees its addresses: a name that was ever active stays reserved, without tenant and person, and only `ROOT`
  releases it (Karte 3280).

### Security
- The save and delete actions of the former pages «Setup» and «Settings» check the role ROOT themselves, not only the page (Karte 3340).
- Spring Boot 4.1.4 instead of 4.1.2. It closes CVE-2026-59414: access rules built with `EndpointRequest` or `PathRequest` missed addresses
  with a trailing slash. None of our repositories uses these classes, every consumer gets the version through this parent (Karte 3367).

## [3.223.0] - 2026-12-27

### Fixed
- The calendar no longer warns about tokens of AI connections that renew themselves. If the right to renew ends first, the entry asks to
  sign in again (Karte 3338).
- The colour choice after the first sign-in no longer covers dialogs: it lies below them, above the page (Karte 3354).

## [3.222.0] - 2026-12-27

### Added
- One address per tenant on a shared instance, off without `plaintext.adressen.endung`. The address decides the tenant before and after the
  sign-in; a plain customer uses one account with several tenants, anybody else only the own one. Administrators enter addresses on the page
  «Adressen» or through MCP, they count after an automatic check ([docs/security/TENANT_ADDRESSES.md](docs/security/TENANT_ADDRESSES.md)).
  New for modules: `ch.plaintext.adresse.MandatAdressen` (Karte 3280).
- `PlaintextMeldungenUebersetztTest` in the shared rules: a message from Java without a line for en, fr or it turns the build red, in every
  repository that runs `plaintext-root-archtests`. A repository without messages stays green (Karte 3286).

### Changed
- Rule `PlaintextI18nWiderspruchTest` also compares with the released `plaintext-guild-…` modules (Karte 3277).
- The question before locking an account says that CalDAV and CardDAV access ends too. This needs `plaintext-modul-kalenderhost` 3.3.2 and
  `plaintext-modul-kontakte` 3.2.14 or newer; with older modules that access keeps working (Karte 3243).
- Every confirmation dialog opens with "No" focused, so the Enter key no longer confirms by accident. Applies to all applications and to
  dialogs of modules (Karte 3243).

### Fixed
- «Light-Logo hochgeladen» and «Dark-Logo hochgeladen» are translated completely (Karte 3286).

## [3.221.0] - 2026-12-26

### Added
- The top bar can be hidden per tenant (setting `oberflaeche.topbar`, default shown). ADMIN and ROOT switch it in the settings panel or with the
  MCP tool `set_setting`; the value for all tenants only ROOT. The menu goes with the bar; profile, language and sign-out move to the footer.
  ADMIN, ROOT, people with several tenants, people signed in as somebody else and the roles in `plaintext.oberflaeche.topbar-rollen` keep the
  bar. Modules ask `ch.plaintext.TopbarAnzeige` and offer their own links between pages (Karte 3282).

### Fixed
- Refused actions of the page header answer with 403, 404 or 400 instead of 500 (Karte 3282).
- `PlaintextI18nWiderspruchTest` no longer counts modules unpacked to `externe-module/` as part of the reactor. Applications that check their
  pinned modules this way failed on a missing `pom.xml`, or were blamed for a wording only the module itself can change (Karte 3145).

## [3.220.0] - 2026-12-26

### Changed
- Sign-in by e-mail: the link in the mail signs in without a second click in the browser that asked for it. Opening it alone still does not use it
  up; the button stays in any other browser and without JavaScript. The code field accepts a code pasted with spaces around it (Karte 3276).

## [3.219.0] - 2026-12-26

## [3.218.0] - 2026-12-26

### Fixed
- Two simultaneous first sign-ins of the same person through an OIDC provider: the second one no longer asks for an e-mail code. Any other
  existing account still requires it (Karte 3269).

## [3.217.0] - 2026-12-26

### Security
- Log lines with a request path shorten segments that look like an access key to four characters and `***`, and no longer contain the
  query. New: `Log.pfad(…)`, also for modules. The format of the security events is unchanged (Karte 3264).

### Changed
- Data administration: user accounts are read-only there, they are maintained in the user administration. The JSON export contains the
  same fields as the page, so types with fields the page does not show can be exported but not imported again. Types that
  have an administration of their own (sessions, tokens, tenants of a user) are not imported either (Karte 3255).

### Fixed
- A request of a signed-in person no longer waits for a database connection to read the switch for session recording. The switch is now
  read where the recording is written, beside the request, and still takes effect at once (Karte 3258).
- Data administration (`rootentities`): the JSON import reads the chosen file again. Import and download apply to the type the page
  shows, also when another tab has chosen a different one. A file whose fields do not match that type exactly is refused as a whole,
  and if one entry cannot be saved, none is. User accounts cannot be imported, their export stays
  (Karte 3252).

## [3.216.0] - 2026-12-26

### Added
- User administration: an account can be locked and unlocked. A locked person cannot sign in on any way, open sessions end and API
  tokens are refused; the data stays. `ADMIN` within the own tenant, `ROOT` everywhere, never the own account and never the last open
  `ROOT` account. Adds a column to `my_user_entity` by migration (Karte 3243).
- `PlaintextSecurity.isKontoGesperrt(username)` for modules with sign-ins of their own that belong to a person (Karte 3243).

### Changed
- The last open `ROOT` account can neither be deleted nor lose the `ROOT` role. This also covers the switch for the root user in the
  setup (Karte 3243).

## [3.215.0] - 2026-12-25

### Changed
- `pt:formularEintrag` now also protects the dialogs and forms of OIDC, settings, translations, cron, menu configuration and the
  generic data administration (Karte 3173).
- `pt:freigabeLinks` uses `pt:formularEintrag` itself. Nothing to change in the modules that use the tag (Karte 3173).

### Fixed
- Forms with `pt:formularEintrag`: input kept after a failed validation is dropped when the same tab opens another entry (Karte 3173).
- The key of `pt:formularEintrag` includes the tenant. Menu configuration, settings and users also include the switch that decides which
  fields exist (Karte 3173).
- Generic data administration: the key of a row consists of all id fields, and the export delivers the chosen data on the first click
  (Karte 3173).

## [3.214.0] - 2026-12-25

### Security
- Two contract migrations replace plain session ids left in `user_session` and `impersonation_audit` by their SHA-256 (Karte 3050).
  Roll out only where the release that stores the hash is already running.

## [3.213.0] - 2026-12-25

### Added
- Rule `PlaintextI18nWiderspruchTest`: a module whose new or changed translation differs from the one every other released
  module uses is red in its own pull request, instead of only being logged when an application starts (Karte 3238). It reads the
  latest jars from maven.plaintext.ch; exceptions with a reason: `i18n-widerspruch` in `plaintext-arch-allowlist.txt`.
- `VerbindungsAngebot.gehoertZu`: a source can say that an offer is part of another one, such as a column of a board. The page
  then lists parts only after the whole has been chosen. Existing sources need no change (Karte 3197).
- `pt:zeilenFeld key=…` for checkboxes and select fields in a table row that save at once: a value sent for another entry than the
  one now in that row is refused with a message. First use: the tenant of a user on `mandate.xhtml` (Karte 3173).
- `pt:formularEintrag key=…` for a dialog or detail form whose entry is held once per session: if a second tab has opened another
  entry, nothing is written, no action runs and the user sees a message. First use: `useradmin.xhtml` (Karte 3173).

### Changed
- Registration and password reset say why the form is empty again after the page was open too long (Karte 3236).

### Fixed
- `pt:zeilenAktion` and `pt:deleteButton key=…` also report a row that no longer exists because the list became shorter. Until now
  nothing happened, and `nachErfolg` opened the dialog with the previous entry (Karte 3173).
- Row actions of `pt:dateiAblage`, `pt:freigabeLinks` and the notification bell hit the entry that was clicked, even when a second
  tab changed the list in the meantime. The rule `ZeilenklickAufloesungRegelTest` now also covers `pt:tabelle` without `var`,
  `ui:repeat`, `c:forEach`, the row index and custom tags (Karte 3173).
- The delete buttons above the list (tenants, settings, translations, data administration) only delete the entry their own page
  shows, even when a second tab changed the selection in the meantime (Karte 3173).
- A rejected click in a dialog or toolbar no longer redraws it with the entry the other tab selected, so a second click cannot
  hit that entry. Rejected clicks in a table, tree or repeated list still reload the list (Karte 3173).

## [3.212.0] - 2026-12-25

### Fixed
- A form sent from a page that was open longer than the session lived ended on «Whitelabel Error Page 403». The browser now gets
  the page it came from, otherwise the sign-in page, with a sentence why. The rejected request is not repeated; API, MCP and
  Ajax answers are unchanged (Karte 3236).
- Browsers get a neutral error page in their language instead of the whitelabel page (Karte 3236).

## [3.211.0] - 2026-12-25

### Added
- Rule `PlaintextVerbindungenTest`: a module that newly implements `ExternalCalendarProvider` is red and is pointed to
  `VerbindungsQuelle`; time tracking, appointment booking and the calendar itself stay as they are (Karte 3197).

### Changed
- `p:inputNumber` on German pages reads 1'250.00 instead of 1.250,00, a typed comma counts as the decimal point (Karte 3208).
  Only fields with `decimalPlaces="2"` separate thousands; years, ports, percentages and quantities no longer do (2026, not
  2.026). Separators set on the field itself win; a quantity with two decimals sets `thousandSeparator=""`.

### Fixed
- Pasting into a `p:inputNumber` with a decimal point: «1250,50» became 125050 and «1.250,50» became 1.25 (Karte 3208).
- The message for an ambiguous or unreadable number appeared twice and only in German (Karte 3208).

## [3.210.0] - 2026-12-25

### Added
- The expiry dates of the own API tokens can go into a calendar: `plaintext-admin-apitoken` publishes them as a
  connection, personal only, with an entry 30, 14 or 7 days ahead and one on the day (Karte 3194).
- Way back for connections: `VerbindungsQuelle.aendere` and `Verbindungen.aendere` with `ElementAenderung` and
  `AenderungAbgelehnt` (Karte 3195). Default: not allowed, existing modules stay read-only.
- New elements through connections: `VerbindungsQuelle.orteFuerNeue`/`anlegen` and `Verbindungen.anlegbar`/`anlegen`
  (Karte 3196). Default: not allowed.
- `McpUserRoles.rolesForUsername(username)`: roles of a person of whom only the login name is known. Default: none.

### Fixed
- `plaintext-root-archtests`: a module repository with HTML pages (Thymeleaf) and no JSF page no longer fails in
  `AjaxZielAufloesbarTest`, `PlaintextMobileFormLinterTest` and `XhtmlWohlgeformtVertragTest`; they are skipped there.
  A single `.xhtml` brings the rules back, and nothing changes for apps. Modules can drop their excludes (Karte 3219).

## [3.209.0] - 2026-12-25

### Added
- `SystemMailSender.sendSystemMail(accountId, SystemMail)`: system mail with attachments, sender name and reply address
  (Karte 3222). Default `false`, the mailbox module implements it.

## [3.208.0] - 2026-12-25

### Changed
- `FacesMessages.grund(exception)`: own sentences in `UncheckedIOException` and `NoSuchElementException` stay visible as well.
  The reasons for a refused outgoing address are translated (Karte 3189).

## [3.207.0] - 2026-12-25

### Added
- `I18nProvider.languageOf(username)`: the language of a person who is not signed in, for notifications (Karte 3197).
- `VerbindungsQuelle.rollen()`: roles the publishing person needs, checked on every read (Karte 3197). Default: none.
- `FacesMessages.uebersetzteMeldung(…)`: translated message for a `ConverterException` (Karte 3189).

### Changed
- `FacesMessages.grund(exception)`: the reason shown to the user is translated when our own code wrote it. Texts of
  libraries and the database only go to the log, the user reads a neutral sentence (Karte 3189).

## [3.206.0] - 2026-12-25

## [3.205.0] - 2026-12-25

## [3.204.0] - 2026-12-25

### Fixed
- A click in a table row hit the wrong entry when a second tab changed the list in between — including deletes
  (Karte 3173). Row actions now send the entry key with the button (`pt:zeilenAktion`, `pt:deleteButton key=…`,
  `ZeilenSchluessel`); the bean resolves it against the visible list only and does nothing with a message when the
  entry is gone. A guard rule (`ZeilenklickAufloesungRegelTest`) keeps new pages from reintroducing the pattern.

## [3.203.0] - 2026-12-25

### Changed
- Documentation shortened and rearranged: login links and login paths are one page, audit log and security events are
  `docs/security/LOGS.md`, translations and search have pages of their own, `docs/v2` and `docs/GETTING_STARTED.md` are gone (Karte 3198).

## [3.202.0] - 2026-12-24

### Changed
- Mandate selection in user and data administration unified (Karte 3207).

### Fixed
- File list of the storage page is readable on phones (Karte 3152).

## [3.201.0] - 2026-12-24

### Changed
- All pages are translated into English, French and Italian (Karte 3154). New texts need `i18n.t('…')` and a line per language in
  `i18n/<module>.csv`. Values and markup inside a sentence are written as `%1`, `%2`.
- Buttons follow the word list of Karte 3151: «Herunterladen» instead of «Export», «Aktualisieren» instead of «Neu laden».

## [3.200.0] - 2026-12-24

### Added
- Contract for connections between modules by publish and subscribe: package `ch.plaintext.verbindung`, concept and guide
  in `docs/CONNECTIONS.md` (Karte 3197). Nothing uses it yet.

### Changed
- `PlaintextBusDispatcher` delivers an event only to subscribers of the same level. Subscribers with `MANDAT` no longer
  receive `PERSOENLICH` events; no module of ours publishes any (Karte 3197).

## [3.199.0] - 2026-12-24

### Changed
- Displayed numbers (`f:convertNumber`, `pt:colAmount`) on German pages read 1'250.00 instead of 1.250,00. A
  place with its own `locale` and pages in other languages stay as they were (Karte 3205).
- Input fields with `f:convertNumber` on German pages show and read the same notation (Karte 3208). They still accept
  1.250,00 and 1250,50. «1.250» or «1,250» alone is refused with a message, because it can mean two numbers.

### Fixed
- Input fields with `f:convertNumber` on German pages read a point as the decimal separator: 8.1 was stored as 81, 1250.50 as
  125050 and 1'250.00 as 1, without a message (Karte 3208).
- Forms with `pt-formular`: the calendar button of `p:datePicker` stands beside the field, no longer below it, and touches it
  on every page, without the general spacing between buttons (Karte 3205).

## [3.198.0] - 2026-12-24

### Added
- Messages from Java (`FacesMessages`, `Meldung`) appear in the language of the user, with values as `%1`, `%2` in the seed file
  (Karte 3189). Without a translation they stay German. New: `I18nProvider.translateMessage` (default method),
  `FacesMessages.setUebersetzer`.
- After the start root publishes contradictions between the translation files of the modules on the bus (`I18nSeedsRead`,
  Karte 3190), for a module that turns them into a task.
- Sign-in by e-mail code (Karte 3156): the browser remembers the proven address and fills it in, «Andere E-Mail verwenden» forgets it.
  `plaintext.email-anmeldung.anbieter` shows «Weiter mit Google» and «Weiter mit Microsoft»; empty by default. Guide: `docs/LOGIN_LINKS.md`.

### Changed
- With `plaintext.login.art=email-code` an existing account is linked to a provider only after the visitor proved the mailbox with a
  code or link in the same browser (Karte 3156). Other instances link as before.
- A new account through OIDC needs `email_verified=true`, now also without a tenant of its own (Karte 3156). Accounts already linked
  are not affected; `plaintext.security.oidc-require-verified-email=false` switches the check off as before.
- Library updated: `plaintext-root-common` and `plaintext-admin-cron` no longer declare the unused optional dependency `selenium-java` (Karte 3204).

### Fixed
- Two slots that start at the same time with a new cron job store its configuration once instead of twice; with two rows
  the next start failed (Karte 3186). `cron_config` gets a unique index on job and tenant. The migration deletes nothing and
  aborts on duplicates, see `docs/FLYWAY_MIGRATIONS.md`.

## [3.193.0] - 2026-12-24

### Fixed
- Two simultaneous first sign-ins of a new address (e-mail link or code, registration, OIDC) create one account instead of
  two; with two the account could no longer sign in (Karte 3184). `my_user_entity` gets unique indexes on `username` and
  `oidc_subject`. The migrations delete nothing and abort on duplicates: count before the rollout, see
  `docs/FLYWAY_MIGRATIONS.md`.

## [3.191.0] - 2026-12-24

## [3.190.0] - 2026-12-24

### Fixed
- Pages without JSF show the title of a message (`Meldung`, e.g. `Gespeichert`) in the language of the user (Karte 3159).

## [3.189.0] - 2026-12-24

### Added
- **Sign-in by e-mail code, per instance** (Karte 3156): with `plaintext.login.art=email-code` a visitor enters only the address and
  proves it with a six-digit code or the button of the mail; an account is created on the way if the tenant allows
  self-registration. `/login.html` leads there, the password stays as second way. Without the setting nothing changes. A module
  gives the pages the name of the business and what the visitor is about to do through the new contract
  `ch.plaintext.anmeldung.AnmeldeRahmen`. Guide: `docs/LOGIN_LINKS.md`. One additive migration (`email_anmeldung`).

## [3.188.0] - 2026-12-24

### Added
- **Pages with Thymeleaf and htmx** (Karte 3159) next to JSF, guide `docs/ui/THYMELEAF_PAGES.md`: frame `templates/huelle/seite.html` with
  menu, header, settings and tour, building blocks (`dialog`, `datum`, `blaettern`, selection with search), `Formular`, `Blatt` and
  `Meldung` in `plaintext-root-web`. htmx 2.0.11 is included.
- Rule `PlaintextControllerSeiteTest`: a controller page needs an address ending in `.html` and a menu entry with `moduleId`. Older
  controllers that only redirect are not affected. Exceptions: `controller-seite` in `plaintext-arch-allowlist.txt`.

### Changed
- `*.html` never reaches the FacesServlet any more, whatever the `application.yml` of the instance maps; JSF pages are forwarded to
  `.xhtml` as before and win against a controller of the same name. Applications need no change (Karte 3159).
- `DashboardController` is gone (Karte 3159): its redirect from `/dashboard.html` to `/index.html` never took effect.
- `PlaintextI18nSeedTest` also reads `.html` templates (`i18n.text('…')`) (Karte 3159).

## [3.187.0] - 2026-12-24

### Changed
- **Translations from module files follow the file** (Karte 3155). A corrected line in `i18n/<module>.csv` now reaches existing
  instances with the next start; texts maintained by hand stay. New nullable column `i18n_translation.seed_text`. The mail
  texts corrected by Karte 2720 arrive with it. The start compares the whole table at once instead of asking per line.
- **A missing translation shows the German text** instead of `X_…` (Karte 3155). The placeholder remains visible under
  Root → Übersetzungen and in the export «Nur X_». `I18nProvider.translate` no longer returns `X_…`; checks for it can go.
- **Two files that contradict each other** are named in the log (Karte 3155). `plaintext-root.csv` wins, then the file name decides.

## [3.186.0] - 2026-12-24

### Added
- **All pages are checked against the shared rules at build time** (Karte 3151): `PlaintextPrimeUnitTest` with
  `ch.plaintext:plaintext-primeunit`. What existed before is frozen in `primeunit-frozen.txt`. Test scope only, nothing
  changes for applications.

## [3.185.0] - 2026-12-24

### Changed
- **Registration, password reset and login link answer the same for every address** (Karte 3083). Registering with an address that
  already has an account sends its owner a mail with the way to sign in (template `auth.registration-konto`). Mails for password
  reset and login link are sent in the background. Applications need no change.
- **Session ids are stored as SHA-256 only** (Karte 3050): `user_session` and `impersonation_audit` receive the hash, and
  `HttpSessionRegistry` finds a session by it (`getSession`, `invalidateSession` and `getAllSessionIdHashes`, formerly
  `getAllSessionIds`, work with `HttpSessionRegistry.hash(id)`). Rows written before stay as they are until the contract migration of
  the following release; their sessions have ended with the restart.

### Removed
- **`plaintext-root-files`** (Karte 3117), deprecated since Karte 2377. No instance loads it and no repository depends on it.
  Successor: `ch.plaintext:plaintext-modul-files`. Earlier releases of the module stay in the Maven repository.
- **`DateiSpeicher` and `DateiEintrag`** (package `ch.plaintext.files`) from `plaintext-root-interfaces` (Karte 3117). Only
  `plaintext-root-files` used them; neither a repository nor a loaded module jar refers to them.

## [3.184.0] - 2026-12-23

### Added
- **The dashboard can be hidden per instance** (Karte 3087): switch «Dashboard anzeigen» under *Root → Startseite*, on by default.
  Off means no menu entry, and `index.html` leads to the configured start page. This needs a start page other than the
  dashboard. Whoever may not open it still sees the dashboard. No change to access rights.
- **The open page is marked in the menu** (Karte 3087): its entry carries `aria-current="page"` and the main colour, its parent
  menu is open after loading and highlighted in the slim and horizontal forms. Detail pages without an entry are resolved through
  `plaintext.security.page-guard.aliases`, otherwise through the most similar name. Applications need no change.
- **Colour choice at the first sign-in** (Karte 3086): once per user, with a preview, can be skipped. Whoever has already saved a
  colour other than the default green is not asked. A tour starts only afterwards. Switch it off with
  `plaintext.oberflaeche.farbwahl: false`; **browser tests with fresh users need that**, the box intercepts clicks.
- `plaintext.oberflaeche.login-farbe` (`green`, `blue`, `orange`, `plaintext`): colour of the instance on the Keycloak page.
  Keycloak receives `pt_farbe` with the last choice made in the browser, otherwise with this value (Karte 3086).

### Changed
- **Documentation in English and compared with today's code** (Karte 3085). All `.md` files; broken Mermaid diagram in
  `docs/ARCHITECTURE.md` repaired; `docs/OPTIONAL_MODULES.md` describes the runtime modules; first sign-in on a fresh
  database and access to `/actuator/prometheus` corrected. No change in behaviour.
- Library updated: springdoc without the browser interface. The menu entry «Swagger» and its button on the debug page are gone,
  `SPRINGDOC_ENABLED=true` still serves `/v3/api-docs` (Karte 3091).
- **Access rules brought up to date** (Karte 3050): the pages answer only under their own address, the second address `/faces/…` is
  closed. The data administration leaves out more fields by the ending of their name and no longer lists `SetupConfig` and
  `UserSession` (`SetupConfig` stays on the ROOT page `/setup`).
- **Deleting an account** also ends its sessions, remember-me tokens and additional tenants. The role selection shows an ADMIN
  the roles of the own tenant (Karte 3050).

### Fixed
- Simultaneous first requests created the menu configuration of a tenant or the preferences of a user twice, after which every
  page ended with HTTP 500 (Karten 3054, 3097). Two migrations each add a unique index. They delete nothing and abort if
  duplicates exist. Count before updating, see `docs/FLYWAY_MIGRATIONS.md`.
- **The slim menu shows its submenus** (Karte 3087): the bar cut off the flyout, no child entry could be reached.
- **A chosen colour stays** (Karte 3086): it takes precedence over the colour of the tenant (plaintext-modul-stil) and of the
  instance (`plaintext.oberflaeche.stylesheets`), which now apply only to users without a choice of their own. Where an instance
  sets its own stylesheet, the colour used to jump back after a reload. At sign-in the saved colour applies, no longer an old cookie.
- Login: all buttons in the same colour with AA contrast, including «SSO», «Link senden» and the self-service pages.
- **Data administration for admins** (`adminentities.html`, Karte 3112): the selection offers only types whose repository has
  `findByMandat(String)`. The others never could be loaded and ended in an error. The protection from Karte 307 stays. To
  maintain a type there, add `findByMandat` to its repository. Nothing changes for ROOT.
- Additional tenants could no longer be removed in the user administration (Karte 3050).
- Footer, logo details and application name apply per tenant (Karte 3118).
- `pt:deleteButton`: without a `header` of its own the dialog shows «Löschen» again, and the action runs exactly once, without an
  error message afterwards. Pages with their own `header` stay as they are. `pt:colText`, `pt:colDate` and `pt:colAmount` show an
  empty heading without `header`. Whoever maintains a copy of the template takes over the four files (Karte 3126).
- Messages are opaque instead of showing the page through (Karte 3074); week numbers in calendars and the grey split button reach a
  contrast of 4.5 (Karte 3110).

## [3.183.0] - 2026-12-23

### Added
- Nach einem Passwortwechsel (selbst, durch einen Admin oder über den Link) veröffentlicht root das Ereignis
  `benutzer.passwort-geaendert`. «Mein Konto» zeigt danach die aktiven API-Tokens und bietet je Token «Widerrufen» an.
  Automatisch widerrufen wird keines (Karte 3059).

### Changed
- **Sitzungsliste** (Karte 3050): «Abmelden» beendet die Sitzungen und die Remember-me-Tokens des Benutzers. Die Sitzungs-ID
  wird nicht mehr angezeigt. ADMIN sieht die Sitzungen seines Mandanten ohne die von ROOT-Konten,
  unabhängig von der Schreibweise des Mandats.

## [3.182.0] - 2026-12-23

### Added
- **Neue Klassen in `layout.css`** (Karte 3044): `pt-karte`, `pt-formular`, `pt-hinweisbox` (`-ok`, `-warnung`, `-fehler`),
  `pt-zeile-warnung`/`-fehler`, `pt-umbruch`, `pt-code`, `pt-leise`, `pt-klein`, `pt-lesebreite`, `pt-tabelle-breit`; Anleitung in
  `docs/ui/UI_GRUNDLAGE.md`. Die Module aus derselben Karte brauchen eine Hülle ab dieser Version, sonst fehlt ihnen das Aussehen.

### Changed
- **Admin-Seiten auf der UI-Grundlage** (Karte 3044): Seitenkopf, eine Meldungsstelle, Tabellen am Handy als Karten. Keine
  Fachlogik, keine Rechte, kein Flyway.
- **Vorgabegrün dunkler** (Entscheid Daniel, Karte 3044): `#2E7D32` statt `#4CAF50`. Eigene Farben bleiben unverändert. Die Schrift
  auf Farbflächen wird schwarz, sobald Weiss den Kontrast 4.5:1 nicht erreicht (auch bei Blau, Orange und im Dunkelmodus). Der Knopf
  auf der Anmeldeseite und beim zweiten Faktor übernimmt die eingestellte Farbe. Knöpfe werden beim Überfahren und Drücken nicht mehr
  fest blau, sondern dunkeln die eingestellte Farbe ab.
- **Grüne Knöpfe «Speichern», «Erstellen»** (`ui-button-success`, Entscheid Daniel, Karte 3044): ebenfalls `#2E7D32` mit weisser
  Schrift (Kontrast 5.13, vorher 3.2). Sie bleiben grün, auch wenn eine andere Farbe eingestellt ist.
- Farbwahl in der Seitenleiste und Bestätigungsdialog sind übersetzt (vorher englisch bzw. fest deutsch, Karte 3044).

### Fixed
- **`pt:seitenkopf`: Untertitel und «⋯»-Menü fehlten ohne Meldung**, wenn die Daten erst in `preRenderView` oder nach einem
  Ajax-Klick kamen (Karte 3044).
- **Seiten am Handy breiter als der Bildschirm** (Karte 3044): `fieldset` durfte nicht schmaler als sein Inhalt werden.
  Wirkt auf alle Seiten mit `layout.css`, auch in den Anwendungen.
- **Helle Kästen im Dunkelmodus** (Karte 3044): `--surface-*`, `--text-color`, `--primary-color`, `--info-bg`, `--success-bg`, `--warning-bg` waren nirgends definiert, es
  galt die helle Ersatzfarbe. Sie zeigen jetzt auf die Tokens; Seiten, die sie benutzen, ändern dadurch ihre Farben.
- **Abmelden und Profil am Handy nicht erreichbar** (Karte 3044): mit Mandantenwahl war die Kopfzeile breiter als der
  Bildschirm. Die Wahl ist dort jetzt schmal, die Knöpfe rücken zusammen.
- **Blättern oben ging mit der Maus nicht** (Karte 3044): die Leiste von `pt:tableSettings` lag über dem oberen Paginator.
- **`pt:tableSettings`: Vorgabebreiten ohne Innenabstand** (Karte 3044): Tabellen waren je Spalte 28 px zu breit, Aktionen
  lagen ausserhalb. Gespeicherte Breiten bleiben unverändert.
- **Kontrast nach WCAG AA** (Karte 3044): Nebentext, graue, rote und blaue Knöpfe, Umriss-Knöpfe mit Bedeutung und `p:tag`,
  vor allem dunkel.
- **Abgeschnittene Spalten in `pt-tabelle`** (Karte 3044): Spalten richten sich nach dem Inhalt, zu breite Tabellen scrollen in
  sich. Tabellen mit eigener oder gespeicherter Breite bleiben fest. Stehen zwei Tabellen in einem `h:panelGrid` nebeneinander,
  braucht die Seite eine eigene Regel.

## [3.181.0] - 2026-12-22

### Fixed
- `PlaintextSecurity.getId()` liest die Benutzer-Id nur noch aus dem Präfix `PROPERTY_MYUSERID_` (Karte 3050).
- Nach einer Anmeldung über OIDC ist der Sitzungsname der Benutzername des lokalen Kontos. Die Adresse vom Anbieter
  bleibt als Claim erhalten (Karte 3050).

### Changed
- `herdr`, `support-betreiber`, `shortsrenderer`, `modul-ablage-admin` und `modul-ablage-publizieren` vergibt nur noch
  `ROOT`. Bestehende Zuteilungen bleiben (Karte 3052).

## [3.180.0] - 2026-12-22

### Added
- **Startseite in der Anwendung auswählen und gestalten** (Karte 3042): neue Seite *Root → Startseite* (nur `ROOT`) mit
  Auswahl, Inhalt je Sprache (de, en, fr, it) und Vorschau. Gespeichertes geht `application.yml` und `startseite*.html`
  vor und wirkt sofort, «Zurücksetzen» löscht es. Instanzen ohne Eingabe verhalten sich wie bisher. Kein Flyway.

### Changed
- `/` und die Anmeldung führen bei einer für den Benutzer gesperrten Startseite aufs Dashboard statt auf «Zugriff verweigert»,
  gleich wie «Home» (Karte 3042). `PlaintextAuthenticationSuccessHandler` und `Index` verlangen `HomeSeite` im Konstruktor.
- Eigene Startseite: Bilder mit fremder oder voller Adresse werden entfernt, nur Pfade der Instanz bleiben (Karte 3042).

## [3.179.0] - 2026-12-22

## [3.178.0] - 2026-12-22

### Changed
- **Modul-Lader: Index bis 8 MB** (Karte 3029), vorher 1 MB; die Meldung nennt neu Datei, Grenze und Abhilfe. Wirkt
  erst mit einer Hülle ab dieser Version. Kein Bruch.
- **Dashboard schneller** (Karte 3029): die Seite kommt sofort mit Titel und Link je Kachel, die Inhalte folgen per Ajax;
  Bearbeiten, Speichern und Abbrechen fragen geladene Kacheln nicht erneut ab. Die Menükonfiguration je Mandat wird
  einmal je Anfrage gelesen statt je Menüpunkt mehrmals (in plaintext-app 356 Abfragen je Dashboard-Aufruf). Kein Bruch.

## [3.177.0] - 2026-12-22

### Fixed
- **Menüpunkt «Home» ohne Umleitung** (Karte 3005): «Home» verlinkte in 3.176.0 `home.html`, das ohne eigene Startseite mit
  302 auf das Dashboard leitet; der Rauchtest vor dem Umschalten verlangt je Menülink 200 und stoppte den Rollout. Der
  Link zeigt jetzt direkt auf das Ziel (ohne Startseite wieder `index.html`), eine gesperrte Startseite führt aufs Dashboard.

## [3.176.0] - 2026-12-22

### Added
- **Eigene Startseite je Instanz** (Karte 3005, ADR 0012): «Home» und das Logo öffnen die Startseite des Benutzers oder der
  Instanz statt immer das Dashboard; wer dadurch nicht mehr dort landet, hat neu den Menüpunkt «Dashboard». Mit
  `plaintext.security.startseite: home.html` zeigt root `startseite.html` (je Sprache `startseite.<sprache>.html`) aus dem
  Konfig-Verzeichnis der Instanz, bereinigt und ohne Neustart änderbar (`docs/ui/STARTSEITE.md`). Instanzen ohne
  `startseite` öffnen weiter das Dashboard.
- **MCP-Audit** (Karte 2987): `McpWerkzeugKatalog` veröffentlicht nach jedem MCP-Aufruf, auch einem abgewiesenen, das
  Spring-Ereignis `ch.plaintext.mcpaudit.McpAufruf` (Benutzer, Token-Name, Mandat, Werkzeug, Gruppe, lesend, Ergebnis
  ok/Fehler/abgewiesen, Dauer; nie Argumente oder Ergebnisse). Protokolliert wird es von `plaintext-modul-mcp-audit`;
  ohne das Modul ändert sich nichts. Verhalten und Texte der Aufrufe bleiben gleich.

### Fixed
- **i18n-Schalter nur einmal je Anfrage gelesen** (Karte 3021, `plaintext-admin-i18n`): `I18nService.isI18nEnabled()`
  fragte `setting` für jede Beschriftung und jeden Menüeintrag, bis zu vier Abfragen je Aufruf, 94 von 105 je Seite.
  Jetzt je Anfrage und Mandat einmal; ein geänderter Schalter gilt ab der nächsten Anfrage. Kein Flyway.
- **API-Token-Liste: Scope alter Tokens heisst «unbekannt» statt «READ»** (Karte 2992, `plaintext-admin-apitoken`):
  Zeilen von vor der Spalte `scope` haben NULL, ihr JWT kann aber WRITE oder ADMIN tragen. Die Liste und
  `list_api_tokens` zeigten dafür READ und stellten die Rechte damit zu klein dar.

### Changed

- «Personen einladen» (`einladen.html`): Karte mit Symbol, drei Schritten und breitem Feld (Karte 3002).

## [3.174.0] - 2026-12-22

### Fixed

- **API-Token: Erneuern behält Scope und Laufzeit, Scope sichtbar** (Karte 2992, `plaintext-admin-apitoken`): «Token
  erneuern» stellte das neue Token ohne Scope-Claim aus (Filter gibt dann nur READ, 403) und nahm ohne Angabe immer
  90 Tage. Neue Spalte `api_token.scope` (Flyway `V1797874161`, nullable; Bestandszeilen unberührt, ihr Erneuern
  bleibt ohne Claim). Erneuern übernimmt Scope und Laufzeit der alten Zeile und prüft den Scope gegen den
  Rollen-Deckel (Karten 1363/1365): wer ADMIN verloren hat, erhält per Erneuern kein ADMIN-Token zurück. Spalte
  «Zugriff» in `api-token.html`, `scope=` in `list_api_tokens`.
- Selbstbedienungs-Seiten (`/register`, Bestätigen, Passwort): Abstand zwischen Beschriftung und Feld (`label > input`), «E-Mail-Adresse» klebte am Feld (Karte 2994).

## [3.172.0] - 2026-12-22

### Added
- Karte 2965: security events as one machine-readable WARN line on logger `plaintext.sicherheit`
  (`SICHERHEIT ereignis=login_fehlgeschlagen|konto_gesperrt|rate_limit|csrf_abgewiesen ip=… pfad=…`),
  with the spoof-safe client IP. Basis for Wazuh/fail2ban alerts; see `docs/security/SICHERHEITSEREIGNISSE.md`.

## [3.171.0] - 2026-12-22

### Changed
- Hülle: Knöpfe halten 8 px Abstand (`button-spacing.css` mit `body`-Präfix; vorher schlug `theme.css` die Regel aus Karte 478, 0 px), neue Klasse `pt-knopfleiste`, `.layout-content .card` mit Innenabstand `--pt-abstand-4`; Regel im Style Guide `docs/ui/UI_GRUNDLAGE.md`. Wirkt in allen Apps beim Bump (Karte 3004).

## [3.169.0] - 2026-12-21

### Fixed

- **API-Token: Klartext nur einmal sichtbar** (Karte 2991, `plaintext-admin-apitoken`): Nach dem Erstellen oder
  Erneuern zeigte jedes Neuladen (F5) der Seite `api-token.html` den Dialog «Token erstellt – jetzt kopieren» samt
  Klartext erneut, weil die Session-Bean `ApiTokenBackingBean` das JWT als Feld hielt. Der Klartext liegt jetzt nur in
  der JSF-Request-Map der Ajax-Antwort, die den Dialog zeigt; nach Neuladen ist er weg, in der Session steht er nie.
  EL-Namen (`newlyCreatedToken`, `newlyCreatedTokenName`) unverändert — kein Umbau in den Anwendungen nötig.

## [3.168.0] - 2026-12-21

### Fixed

- **Löschungs-Mails en/fr/it gegengelesen** (Karte 2983, `plaintext-admin-loeschung`): fr «Prolongez-le alors de un
  mois de plus» → «en un clic pour un mois de plus», «sur» statt «chez», Apostroph ’; it Höflichkeitsform «Suo»/«Le»
  wie 2720; en «another month» statt «another one month»; Seitentitel mit «your/votre/il Suo»; nicht geschlechtsgebunden («Vous pouvez revenir», «Può tornare»). Deutsch unverändert.

## [3.167.0] - 2026-12-21

### Fixed

- **Lader: kein Rückfall bei fehlender Version** (Karte 2981): nennt die Auswahl eine Version (oder ein `braucht`-Ziel),
  die in keiner antwortenden Registry steht, bricht der Lader vor Spring/Flyway ab (`status.txt` `AUSWAHL-FEHLT`,
  Log `START ABGEBROCHEN`). Bisher fiel er auf den letzten guten Stand bzw. `module.yaml` zurück, der an den schon
  angewandten Migrationen des anderen Slots scheiterte: Neustartschleife (18./19.12.2026, 5× «Application run failed»).
  Rückfall bleibt bei nicht erreichbarer Registry, nicht vorgeladener UI-Quelle und der Version des App-Jars.

## [3.166.0] - 2026-12-21

### Fixed

- **Sonar KW52** (Karte 2972): drei neue Befunde im neuen Code behoben, ohne Verhaltensänderung. `RateLimitFilter`:
  Konstante für `/nosec/api/claude` (S1192), Prüfung «/nosec ausser Claude» als Methode (S3776).
  `TourKonfiguration`: Touren über `SingletonSupplier` statt `volatile`-Feld, einmal geladen auch bei gleichzeitigen
  Anfragen (S3077). Die 15 Befunde der Wochenkarte hatte schon Karte 2893 behoben (Analyse vom 21.12.: FIXED).

## [3.165.0] - 2026-12-21

### Fixed
- Karte 2720: Übersetzungen der Bestätigungs- und Passwort-Mails (it «Lei» statt «tu», fr/en idiomatischer); bestehende Instanzen über Root → Übersetzungen bzw. `/api/i18n/import`.

## [3.164.0] - 2026-12-21

### Fixed

- **Instanz-Stylesheets mit Startmarke** (Karte 2971): `plaintext.oberflaeche.stylesheets` erscheinen in App-Vorlage,
  Login, Self-Service- und Löschseiten jetzt als `…?rev=<Startzeit>` (`Oberflaeche.getStylesheetAdressen()` /
  `mitStand`). Bisher liefen sie am `StandResourceHandler` vorbei, der Browser hielt Modul-CSS sieben Tage
  (`max-age=604800`): auf slides blieb nach Hell die alte, nur dunkle presenter.css (vor stil 1.1.3) aktiv. Adressen mit
  `rev=` oder `v=` bleiben unverändert.

## [3.163.0] - 2026-12-18

- **Touren per Konfiguration** (Karte 2924): ein Modul legt je Seite `META-INF/plaintext-tour/<name>.properties`
  (`seite=`, `schritt.N.ziel=<CSS-Selektor>`, `schritt.N.text=`) ins Jar, ohne sein XHTML anzufassen. Neue Bean
  `tourKonfiguration` (plaintext-root-common, auch über `UserProfileAutoConfiguration`), das Template gibt die
  Schritte als `<meta name="pt-tour-schritt">` aus, `tour.js` zeigt auf das erste passende Element (sonst mittig).
  `data-tour` im XHTML bleibt gültig. Anleitung: `docs/ui/TOUREN.md`.

## [3.162.0] - 2026-12-18

- **Limit je gültigem Modul-Token** (Karte 2933): neue Schnittstelle `NosecTokenSchluessel` in
  `plaintext-root-interfaces`. Ein Modul nennt für eine `/nosec`-Anfrage mit einem **gültigen** eigenen Token
  einen Topf; der `RateLimitFilter` zählt sie dann im Topf `nosec-saal` je Token
  (`plaintext.rate-limit.nosec-saal.max-requests`, Vorgabe 1200/60 s) statt im IP-Topf `nosec-public` (60/min).
  Grund: ein Saal hängt hinter einer IP, 30 Handys mit Reaktionen sprengten die 60/min. Erfundene oder
  abgelaufene Tokens liefern keinen Schlüssel und bleiben im IP-Topf; ein Modul, das wirft, ebenso. Ohne
  Umsetzer verhält sich der Filter wie bisher. Nebenbei räumt `cleanupExpiredBuckets` auch den DAV-Topf auf
  (fehlte). Kein Bruch für Konsumenten.

## [3.161.0] - 2026-12-15

- **Sonar KW51** (Karte 2893): dynamische SQL-Texte entfernt (java:S2077). `AenderungenMcpTools` zählt über die
  Criteria-API statt über zusammengesetztes JPQL, `MandantLoescher` lässt den Tabellennamen von PostgreSQL zitieren
  (`format` mit `%I`). Dazu Konstanten (java:S1192, S1845) und aufgeteilte Methoden (java:S3776) in Lader, Menü,
  Settings und Löschung. Kein geändertes Verhalten, kein Bruch für Konsumenten.

## [3.160.0] - 2026-12-15

- **Remember-me: paralleles Löschen ohne HTTP 500** (Karte 2898): `MyRememberMeRepository.deleteAllByUsername` löscht per Bulk-JPQL statt Laden-und-einzeln-Löschen. Zwei gleichzeitige Anfragen mit demselben veralteten Cookie liefen beide in den Diebstahl-Zweig; die zweite scheiterte mit `StaleStateException` (PROD 14.12.2026, `/nosec/watch` → 500 statt 403). Regressionstest `RememberMeParallelLoeschenIT`.

## [3.159.0] - 2026-12-14

## [3.158.0] - 2026-12-14

- **Die Hülle liefert freemarker mit** (Karte 2899): `plaintext-root-webapp` hängt an `org.freemarker:freemarker`
  (Version vom Spring-Boot-BOM, 2.3.35). `plaintext-modul-kontakte` nimmt es `provided`; ez-vcard braucht es schon beim
  Parsen einer vCard, darum warf CardDAV-PUT auf app-PROD `NoClassDefFoundError`. Kein Bruch für Konsumenten.

## [3.157.0] - 2026-12-14

## [3.156.0] - 2026-12-13

- **MCP-Freigabe pro Modul und Rolle** (Karte 2876): neuer Vertrag `ch.plaintext.mcpfreigabe.McpFreigabe`
  (darf der Aufrufer die MCP-Werkzeuge einer Gruppe nutzen?) und `McpWerkzeugVerzeichnis` (alle Werkzeuge je
  Gruppe, umgesetzt von `McpWerkzeugKatalog`). Ist eine `McpFreigabe` geladen (Modulverwaltung
  `plaintext-modul-modules`), listet `tools/list` nur freigegebene Werkzeuge, ein direkter Aufruf eines
  gesperrten wird abgelehnt und als `SECURITY:` protokolliert. Ohne Umsetzung ändert sich nichts.
  Werkzeuge ohne `@McpTool` gehören zur Gruppe `ohne-gruppe`. Kein Bruch für Konsumenten.

## [3.155.0] - 2026-12-13

## [3.154.0] - 2026-12-10

- **Abbau `ch.plaintext.v2`** (Karte 2787, Folge von 2750): `v2-uebergang/` (Ersatz-Parent und
  Relocation-POMs für die GROUPID-UMSTELLUNG) samt Moduleintrag in der Wurzel-POM entfernt; der
  Guard im CI-Schritt `koordinaten` und in `scripts/release.sh` verweigert seither jedes
  Reaktor-POM mit `ch.plaintext.v2`. Das Release veröffentlicht nur noch unter `ch.plaintext`:
  Spiegelung nach `plaintext-mvn` und Nextcloud-Ablage laufen ohne den v2-Zweig. Doku-Reste
  aufgeräumt (Badge im README zeigt wieder auf Woodpecker-Repo 18, `deploy.yml`-Kopf,
  `docs/v2/README.md` als Historie mit korrigierten Koordinaten, `docs/CI.md`).

## [3.153.0] - 2026-12-10

## [3.152.0] - 2026-12-07

## [3.151.0] - 2026-12-07

## [3.150.0] - 2026-12-07

## [3.149.0] - 2026-12-07

## [3.148.0] - 2026-12-07

- **Sonar KW50** (Karte 2799, ohne Verhaltensänderung): doppelte Literale als Konstanten (`ModulManifest`,
  `SelfServiceController`, `UserPreferencesBackingBean`), `MyUserBackingBean.tabellenAuswahl` transient (java:S1948),
  zu komplexe Methoden aufgeteilt (`ModulManifest.Leser.lesen`, `ModulLader.main`, `PlaintextOidcUserService.loadUser`,
  `PlaintextAuthenticationSuccessHandler.onAuthenticationSuccess`, `McpWerkzeugKatalog.eintraege`).

## [3.147.0] - 2026-12-07

- **module.yaml nimmt Maven-Namen mit Grossbuchstaben für Bibliotheken** (Karte 2772): Der Rückfall auf die module.yaml
  scheiterte an `com.googlecode.javaewah:JavaEWAH` (jgit) mit «ungueltige Bibliothek». Bibliotheksnamen prüft jetzt das
  Muster der Maven-artifactId, Modulnamen bleiben klein.

## [3.146.0] - 2026-12-07

## [3.145.0] - 2026-12-07

- **Cron-Start-Anstösse blockieren die Readiness nicht mehr** (Karte 2784): `CronController.init()` plant weiter synchron,
  stösst die Start-Crons aber in einem eigenen Thread an. `trigger()` wartet je Anstoss 500 ms; im `ApplicationReadyEvent`
  hielt das health UP der app um 48 s auf (94 Anstösse). Ein fehlerhafter Anstoss hält die übrigen nicht mehr auf.

## [3.144.0] - 2026-12-07

## [3.143.0] - 2026-12-06

- **Hülle liefert den Lader wieder** (Karte 2621): `plaintext-root-lader` ist direkte Abhängigkeit von root-webapp. In 3.142.0
  fehlte er im Exec-Jar, weil er nur über das herausgelöste `plaintext-admin-modules` kam; `plaintext-modul-modules` bezieht
  ihn provided und lief auf 3.142.0 nicht. Bricht nichts.

## [3.142.0] - 2026-12-06

- **root schlank, Welle 1: 13 Teile entfernt** (Karte 2621, Entscheid Daniel 06.12.2026): `plaintext-admin-requirements`,
  `-secrets`, `-sidecars`, `-modules`, `-webhooks`, `-notifications`, `-claude`, `-styleguide`, `-performance`, `-search`,
  `-freigabe`, `-watch` und `plaintext-root-role-assignment` sind nicht mehr Teil von root. Sie sind eigene Laufzeit-Module
  `ch.plaintext:plaintext-modul-<x>` (Releases 4.0.0, claude und modules 4.0.1) in der Gruppe root auf modules.plaintext.ch.
  **Bricht Consumer**, die die Teile über `plaintext-root-webapp` bezogen: eine Anwendung lädt sie ab dieser Version nur
  noch über ihre Modul-Auswahl (`registry root`). root-webapp bezieht alle 13 nur als test-Abhängigkeit für die
  Hüllen-Tests (Option 1, Entscheid im Auftrag Daniels 03:16). Unverändert: Java-Pakete, Flyway-Dateien.

## [3.141.0] - 2026-12-06

## [3.140.0] - 2026-12-06

- **Lader: unpassende oder doppelte Wahl wird laut übersprungen** (Karte 2621, Entscheid Daniel 06.12.2026): Bei einer
  Auswahl aus den Registries verwirft eine Wahl, die nicht zur Hülle passt (root-min höher, `latest` ohne passende
  Version), oder ein Modul mit Klassen der Hülle nicht mehr die ganze Auswahl (Rückfall auf den letzten guten Stand),
  sondern fällt allein raus, samt den Modulen, die es per `braucht` voraussetzen; Status TEILWEISE (Deploy rot), Log
  `!!! MODUL AUSGELASSEN`. Damit lassen sich die aus root herausgelösten Module vorab in die Auswahl aller Instanzen
  setzen, bevor die Hülle die Teile verliert. Festes Image und eingebettete Module bleiben streng. Bricht nichts.

## [3.138.0] - 2026-12-06

- **Vorbereitung root schlank, Welle 1** (Karte 2621, Entscheid Daniel 06.12.2026): Der Lader lässt die 13 aus root
  herausgelösten Framework-Module (`plaintext-modul-requirements`, `-secrets`, `-sidecars`, `-modules`, `-webhooks`,
  `-notifications`, `-claude`, `-styleguide`, `-performance`, `-search`, `-role-assignment`, `-freigabe`, `-watch`) ihre
  AutoConfiguration mitbringen wie bisher unter `plaintext-admin-*`/`plaintext-root-*` (feste Liste, kein Muster).
  `PlaintextFlywayVersionSchemaTest` kennt die 18 alten Migrationsdateien auch unter dem neuen Repo-Pfad. Bricht nichts.

## [3.137.0] - 2026-12-06

## [3.136.0] - 2026-12-05

- **MCP-Fähigkeiten per Verbindungs-URL** (Karte 2697, Idee 1467/24): `/mcp?faehigkeiten=kalender,mail` zeigt und
  erlaubt nur die Werkzeuge dieser Gruppen (Gruppe = Jar des Werkzeugs, z. B. `modul-kalender`), neues Werkzeug
  `list_faehigkeiten` listet sie. Ohne Parameter unverändert; nur Sicht, die Rechte bleiben wie sie sind.

## [3.135.0] - 2026-12-05

- **MCP-Werkzeug `was_hat_sich_geaendert`** (Karte 2693, Idee 1467/3): zählt im Mandanten des Aufrufers je
  Entitätstyp, was in den letzten N Tagen (Standard 7) neu, geändert und gelöscht wurde — über alle geladenen
  Module, aus den `SuperModel`-Spalten, ohne neues Log. Nur Zahlen. `SCOPE_READ` und Rolle ADMIN/ROOT.

## [3.134.0] - 2026-12-05

- **Lösch-Lebenszyklus in der Hülle** (Karte 2588, Entscheid Daniel 05.12.2026): neues Modul
  `plaintext-admin-loeschung` (im Webapp-Aggregat, abwählbar), Nachfolger von `ch.plaintext:plaintext-modul-loeschung`.
  Gleiche Tabelle `loeschung_mandant`, gleiche Einstellungen `plaintext.loeschung.*`, gleiche Root-Seite
  `loeschung.html` (jetzt in `ROOT_ONLY_PAGES`) und gleicher Link `/nosec/konto-verlaengern`. Ohne Konfiguration
  Probelauf (`aktiv: false`): rechnet und zeigt, verschickt und löscht nichts. Solange eine Instanz das alte Modul
  noch lädt, tritt die Hülle zurück (`@OhneAltesModul`); Umstieg = Modul aus `auswahl.yaml` nehmen, Stand bleibt.
  Neu: Mails in der Sprache des Empfängers (de, en, fr, it), sobald die Instanz `plaintext.loeschung.sprachen.<sprache>.*`
  setzt; Betreff und Text je Sprache unter Admin | Mailtexte überschreibbar (`loeschung.anfrage.<sprache>`,
  `loeschung.offboarding.<sprache>`). Keine Bruchänderung für Konsumenten.

## [3.133.0] - 2026-12-05

- **`@ModulApi(art = EREIGNIS)`** (Karte 2690): neue Art fuer Bus-Records, die ein Modul per
  `PlaintextEventBus` veroeffentlicht. Flow bietet jeden so markierten Record als Prozess-Ausloeser an;
  die Modul-Ansicht zeigt «Ereignis», die Analyse fuehrt ihn nicht unter «ohne Umsetzer».
- Karte 2714: gefuehrte Tour fuer alle Module (`plaintext-layout` `js/tour.js`, `css/tour.css`, im Template geladen). Module markieren Elemente mit `pt:data-tour="<Text>"` und `pt:data-tour-nr`; ohne sichtbares Element oder mit `data-tour-mitte` erscheint der Schritt mittig. Start beim ersten Besuch je Pfad, Knopf «Tour» unten links, Esc/Pfeiltasten, Knopftexte de/en/fr/it nach `html lang`.

## [3.131.0] - 2026-12-05

## [3.130.0] - 2026-12-05

## [3.129.0] - 2026-12-05

## [3.128.0] - 2026-12-04

## [3.127.0] - 2026-12-04

## [3.125.0] - 2026-12-04

### Fixed
- **Growl showed messages twice** (Karte 2666). `FacesMessages.info/warn/error(text)` and `meldung(…, null)` left the
  detail `null`, and `FacesMessage.getDetail()` then returns the summary, so the global growl (`showDetail="true"`)
  printed the text twice in every application. The helper now sets an empty detail; calls with a real detail are
  unchanged.

## [3.124.0] - 2026-12-04

### Fixed
- **Lader: Rueckfall auf den letzten guten Stand auch bei nicht ladbarer module.yaml** (Karte 2648). Ist die Auswahl
  kaputt und weicht `stand.txt` von `module.yaml` ab, ging der Lader auf `module.yaml`; scheiterte deren Download
  (kein Netz im Container, veraltete `module.yaml` in modules), meldete er `OHNE-MODULE … letzter guter Stand
  ungueltig: null`. Jetzt laedt er dann den geprueften letzten guten Stand (`LETZTER-GUTER-STAND`, Grund nennt
  Abweichung und Fehler), und Ausnahmen ohne Meldung erscheinen mit ihrem Typ statt `null`.

### Changed
- **Flyway-Lint prueft auch die Vertraeglichkeit** (Karte 2641). Der Pin von plaintext-scripts im Schritt
  `flyway-dubletten` (`.woodpecker/build.yml`) steht auf b638567 (Karte 2632): neben doppelten Nummern werden
  zerstoerende Migrationen ohne contract-Kopfzeile rot. Bestand: 84 Migrationen sauber.

## [3.123.0] - 2026-12-04

### Added
- **Mobil-Framework: Offline-Seite und als App installierbar** (Karte 2636). `/watch/m/_/sw.js` (Bereich `/watch/m/`),
  `_/manifest.webmanifest` und `_/offline`. The worker caches only `watch.css`, `mobil.js` and the offline page, never a
  page with user data and never a redirected response; actions are never cached or queued. `MobilHtml.Rahmen` gets
  `manifestAdresse` (only root builds it). Raw size limit of `mobil.js` 5 KB -> 5.5 KB, gzip limit unchanged.

## [3.122.0] - 2026-12-04

### Changed
- **`plaintext-root-watch` can be opted out of** (Karte 2628). The watch contract (`WatchPage`, `WatchWidget`,
  `MobilWatchPage`, `MobilSeite`, `MobilAntwort`) moves unchanged, same FQN, to `plaintext-root-interfaces`, so business
  modules built against 3.x keep working. Javadoc links to classes that stay in the watch module became `{@code}`.
  `WatchVertragTest` (interfaces) pins the behaviour.

## [3.121.0] - 2026-12-04

### Changed
- **Mobil-Framework zeigt Aktionen sofort** (Karte 2635): `mobil.js` markiert den gedrueckten Knopf, schreibt
  `<Knopf> …` in die Statuszeile und blendet eine bestaetigt geloeschte Zeile aus, bevor der Server antwortet; die
  Antwort ersetzt das wie bisher. Ohne Verbindung kommt der alte Inhalt zurueck, nichts wird wiederholt. Keine
  API-Aenderung, kein Modul muss etwas tun (`MobilSeitePlaywrightIT`, WATCH-UI-GUIDE Abschnitt 7).

## [3.120.0] - 2026-12-04

### Changed
- **New module `plaintext-root-search`** (Karte 2628, root schlank): `SearchService`, `SearchRestController`,
  `MenuSearchProvider`, `FuzzyText` and their tests move out of `plaintext-root-webapp`, same package. `UserSearchProvider`
  stays in root-webapp, the contract stays in `plaintext-root-interfaces`. Opt-out possible (`docs/OPTIONAL_MODULES.md`).

## [3.119.0] - 2026-12-03

### Changed
- **New module `plaintext-admin-performance`** (Karte 2628, root schlank): the performance log (`PerformanceService`,
  `PerformanceMenu`, `TimingAspect`, `SlowRequestFilter`, `SlowRequestConfig`, `SlowRequestProperties`, `performance.xhtml`)
  moves out of `plaintext-root-webapp`, same package and paths, tests included. `plaintext-root-webapp` depends on it, so
  the default is unchanged; it can be opted out of (`docs/OPTIONAL_MODULES.md`, `SchlankerKontextTest`,
  `AbwaehlbareModuleXhtmlTest`). No consumer breaks.

## [3.118.0] - 2026-12-03

### Changed
- **New module `plaintext-admin-styleguide`** (Karte 2628, root schlank): the UI 2 styleguide (`StyleguideBackingBean`,
  `StyleguideMenu`, `styleguide.xhtml`, `styleguide.css`) moves out of `plaintext-root-webapp`, same package and paths.
  `plaintext-root-webapp` depends on it, so the default is unchanged; it can be opted out of (`docs/OPTIONAL_MODULES.md`,
  `SchlankerKontextTest`, `AbwaehlbareModuleXhtmlTest`). No consumer breaks.

## [3.117.0] - 2026-12-03

### Changed
- **`plaintext-root-freigabe` can be opted out of** (Karte 2628, root schlank): listed in `docs/OPTIONAL_MODULES.md`, covered by
  `SchlankerKontextTest` and `AbwaehlbareModuleXhtmlTest` (package `ch.plaintext.freigabe.link`; the contracts in `-interfaces` stay).
  The tag `pt:freigabeLinks` renders nothing without the module (null guard). `AbwaehlbareModuleXhtmlTest` now also checks the
  core tags under `META-INF/tags`, not only the pages. Default unchanged; modules that inject `LinkTokenStore` (drawio,
  praesentation, files) still need freigabe loaded. No consumer breaks.

## [3.116.0] - 2026-12-03

## [3.115.0] - 2026-12-03

## [3.114.0] - 2026-12-03

### Changed
- **Log level `ch.plaintext` INFO instead of DEBUG** in `plaintext-root-webapp/application.yml` (Karte 2646/2628): `TimingAspect`
  logged every call on DEBUG, about 15 MB/min on modules.plaintext.ch. Instances that want DEBUG set it in their own config.
- **`plaintext-root-role-assignment` can be opted out of** (Karte 2628, root schlank): listed in `docs/OPTIONAL_MODULES.md`,
  covered by `SchlankerKontextTest` and `AbwaehlbareModuleXhtmlTest`. Default unchanged (still in `plaintext-root-webapp`);
  plaintext-app will load it from modules.plaintext.ch (group root) instead of the shell. No consumer breaks.

## [3.113.0] - 2026-12-03

### Changed
- **Laufzeit-Module: «Neu starten» in blue-green instances** (Karte 2631): with `PLAINTEXT_MODULE_NEUSTART=blue-green`
  the button no longer exits the app (exit 75 restarted the *active* slot) but writes `neustart.anforderung` into the
  selection directory; the `neustart-dienst` outside the containers (plaintext-config, plaintext-modules) runs
  `bg-deploy --neustart` (inactive slot, guard, switch, otherwise the old slot stays). The page shows the pending
  request, a warning after 15 minutes without a result, and the last result. Without the variable the behaviour is
  unchanged (exit 75), now with a clear single-instance warning on the page. Not breaking.

## [3.112.0] - 2026-12-03

### Changed
- **Lader: status.txt also on the `module.yaml` path** (Karte 2626): without a selection (`auswahl.yaml`) the loader now
  writes `status.txt` with `ergebnis=OK` and the loaded modules, so the blue-green guard (Karte 2623) can check
  instances such as folien and shorts before switching. A real fallback (selection present but not applicable) stays
  `RUECKFALL-MODULE-YAML`, now with the modules it loaded. Not breaking: no status file without `module.yaml`.
- **Lader: a fallback without any loadable module stops the start** (Karte 2634/2628): if the selection is not
  applicable, there is no last good state and `module.yaml` yields no module, the start ends before Spring and Flyway
  (`START ABGEBROCHEN`, reason in `status.txt`) instead of running without modules.

## [3.111.0] - 2026-12-03

### Added
- **Root › Claude API: choose the default model** (Karte 2633): a field with the models listed by «Jetzt prüfen»,
  «Modell speichern» and «Vorgabe». Stored in `claude_einstellung` (migration `V1796249446`), it takes precedence over
  `plaintext.claude.default-model` and applies at once to every module that names no model; another slot reads it at
  its start. Not breaking: without a choice everything stays as before.

## [3.110.0] - 2026-12-02

### Added
- **Testkonto with one-time link** (Karte 2622): with `plaintext.testkonto.benutzer`, `.mandat` and
  `.schluessel-sha256` set (env `PLAINTEXT_TESTKONTO_*`, default off) the instance creates the account in its own
  tenant (role `user` only) and `POST /nosec/testkonto/link` with `Authorization: Bearer <key>` returns the path of a
  one-time link (`GET /nosec/testkonto/anmelden?t=…`, 5 min, single use, magic-link token store). Everything stays off
  if the account carries other roles or tenants, or the tenant has other users. For smoke tests on the inactive slot.

## [3.109.0] - 2026-12-02

### Changed
- **Sonar KW49: 15 findings fixed** (Karte 2594), no suppressions. Behaviour unchanged; methods split for cognitive
  complexity (`ModulAuswahl.aufloesen`, `ModulAuswahlBackingBean`, `MenuDebugController`), duplicated literals as
  constants, `SecretService.store` no longer calls the transactional `set` via `this`, `FilesApiController` uses
  `defaultValue`. **API:** `LokaleAblageArt.ART` is renamed to `LokaleAblageArt.KENNUNG` (value `lokal` unchanged; no
  user outside root-v2 found).
  Released by a follow-up merge: the squash commit of #132 carried `[skip ci]` from a CHANGELOG commit and started no release.

## [3.108.0] - 2026-12-02

### Changed
- **Module loader: SNAPSHOT allow-list per module, also on prod** (Karte 2613, decision Daniel 02.12.2026).
  `PLAINTEXT_MODULE_SNAPSHOTS=erlaubt:<modul>[,<modul>]` allows exactly these modules as SNAPSHOT, even with profile
  `prod` (app: bookmarks); every other SNAPSHOT stays rejected. `erlaubt` alone still means: any module, never prod.
  Loaded SNAPSHOTs are recorded in `plaintext.module.snapshot-geladen`; `UnsigniertWaechter` aborts a start if one of
  them is not allowed for the active profiles. Unsigned index lines (Karte 1610) still never run with prod.

## [3.107.0] - 2026-12-02

## [3.106.0] - 2026-12-02

### Added
- **Module loader: SNAPSHOT channel for development and test** (Karte 2611). A selection `version: <x>-SNAPSHOT` in
  `auswahl.yaml` loads the newest jar from Reposilite `snapshots` (fixed base, `maven-metadata.xml`) at every start,
  without signature and without sha256. Only with `PLAINTEXT_MODULE_SNAPSHOTS=erlaubt` (or
  `-Dplaintext.module.snapshots-erlaubt=true`) and never with profile `prod`; otherwise the module is rejected loudly
  (`!!! MODUL AUSGELASSEN`, status `TEILWEISE`, deploy red). `UnsigniertWaechter` aborts a prod start as a second
  barrier. No index may carry such a line, SNAPSHOTs never go into `stand.txt` or a fixed image. status.txt gets
  `snapshot=…`; the page "Laufzeit-Module" offers the SNAPSHOT versions (source `snapshots`) only on released
  instances and shows "SNAPSHOT, unsigniert".

## [3.104.0] - 2026-12-02

### Fixed

- Karte 2608: Login-Link `?modus=oidc` leitet wieder automatisch zu Keycloak weiter (der Auto-Redirect stand im ausgeblendeten Abschnitt «Mit lokalem Konto»).

## [3.103.0] - 2026-12-02

## [3.102.0] - 2026-12-02

## [3.101.0] - 2026-12-02

### Added
- **Login links with parameters** (Karte 2608): `/login.html?modus=oidc|lokal|beide&idp=<alias>&theme=hell|dunkel&lang=de|en|fr|it`.
  The login page is split into «Mit plaintext-Konto (SSO)» and «Mit lokalem Konto»; `modus` shows one or both,
  `modus=oidc` (or just `idp`) with a single provider redirects straight to it. `idp`, `lang` and `theme` travel on to
  the provider as `kc_idp_hint`, `ui_locales` and `pt_theme` (read by the Keycloak theme `plaintext`); `lang` also
  translates the page, `theme` sets the `plaintext-theme` cookie. Instance default `plaintext.login.modus`
  (default `beide`). Root > OIDC has a builder «Login-Links erstellen». Docs: `docs/LOGIN_LINKS.md`.

## [3.100.0] - 2026-12-01

### Fixed
- **MCP: a tool is listed and callable only if the caller may open a page of the tool's jar** (Karte 2607, 2606).
  `McpWerkzeugKatalog` evaluated only `@PreAuthorize`, which for most tools checks just the scope; module roles
  (`plaintext.menu.module-roles`), menu roles and checks in the method body did not reach `tools/list`. A customer of
  folien saw 101 tools including invoices, contacts, mailbox and operator tools. Now the page-guard rule
  (`MenuItemImpl.isOn()`: menu roles, module roles, module enabled, tenant) applies to every tool from a jar with menu
  pages; a blocked call answers with `isError: true`. Jars without pages behave as before. `MenuItemImpl` carries the
  jar of its annotated class (`quelle`).

## [3.99.0] - 2026-12-01

## [3.98.0] - 2026-12-01

### Changed
- **Module loader: a version conflict drops only the affected module, not the whole selection** (Karte 2593, after
  incident 2592). Two `-api` contracts of the same line (major.minor, e.g. 3.0.4 and 3.0.6) resolve to the higher
  version with a warning; any other conflict (module or library twice in different versions) skips the module that
  brought it (with its `braucht=` targets), logs `MODUL AUSGELASSEN` and writes `ergebnis=TEILWEISE` to `status.txt`
  (the app deploy check treats everything but `OK` as red). Modules of the deployed app jar are resolved first, so a
  later selection loses a conflict, not the base. The fixed-image path (`einbetten`) stays strict.

## [3.97.0] - 2026-11-29

## [3.96.0] - 2026-11-29

### Added

- **MCP-Werkzeuge: `tools/list` nach den Rechten des Tokens, Hinweise fürs Claude-Connector-Directory** (Karte 2583).
  `McpWerkzeugKatalog` gilt für root und alle geladenen Module: Ein Werkzeug erscheint in `tools/list` nur, wenn sein
  `@PreAuthorize` für den Aufrufer gilt (Rollen, `@modulRolle`, Scope); Werkzeuge ohne Annotation (Rumpfprüfung,
  Ausnahmen im Scope-Vertrag) nur mit `SCOPE_ADMIN` und Rolle ADMIN/ROOT. Nur die Liste, der Aufruf wird wie bisher
  geprüft. Werkzeuge ohne eigenen Titel bekommen Titel und Hinweise aus dem Scope (`SCOPE_READ` allein = readOnlyHint,
  sonst destructiveHint). Neu `plaintext.mcp.server-info.{title,description,website-url,icon-url}` für `serverInfo`.
  Bricht nichts: ohne Token (stdio, Tests) bleibt die Liste vollständig.
- **`plaintext.oberflaeche.benutzermenue`**: Links im Benutzermenü der Topbar unter «Mein Profil» (Karte 2583),
  z. B. die Seite KI-Verbindung statt im Hauptmenü. Vorgabe leer.

## [3.95.0] - 2026-11-28

## [3.94.0] - 2026-11-28

### Added

- **Hinweis auf AGB und Datenschutzerklärung bei der Registrierung** (Karte 2574, Epic 2553). Neu
  `plaintext.selfservice.agb-url` und `plaintext.selfservice.datenschutz-url` (Vorgabe leer = kein Hinweis): `/register`
  zeigt dann «Mit dem Konto gelten die AGB und die Datenschutzerklärung» mit Links (escaped). Bestehende Instanzen
  sind unverändert.
- **`plaintext.oberflaeche`: Links, Stylesheets, Topbar-Schalter und hell/dunkel je Instanz** (Karte 2566, Presenter
  Karte 2565). `links` erscheinen in der Fusszeile der App, auf der Login-Seite und auf den Self-Service-Seiten
  (Registrierung, Bestaetigung, Passwort-Reset); `stylesheets` werden dort zuletzt geladen (fuer
  plaintext-modul-stil). `topbar-benachrichtigungen: false` und `topbar-api-token: false` blenden Glocke und
  «API Token» im Benutzermenue aus. `standard-modus: dark|light` gilt fuer Anonyme und neue Benutzer, bestehende
  behalten ihre Wahl. Ohne Eintrag bleibt alles wie bisher.
- **OIDC-Neuanlage mit eigenem Mandanten** (Karte 2566): mit `plaintext.selfservice.mandant-je-registrierung` bekommt
  ein per OIDC automatisch angelegtes Konto wie die Registrierung einen eigenen Mandanten und die `standard-rollen`
  (Google/Microsoft/GitHub ueber Keycloak). Dafuer verlangt die Neuanlage dann `email_verified=true`.
- **`LoginRuecksprung`: ein Modul kann nach dem Login zurueck auf seine Seite fuehren** (Karte 2566), fuer den
  OAuth-Ablauf von plaintext-modul-ki-verbindung (Claude-Connector). Nur lokale Pfade, kein offener Redirect;
  erzwungener Passwortwechsel und gemerkter Deep-Link gehen vor.
- **`MandantDaten`: Export und Loeschung je Mandant** (Karte 2566/2571), Vertrag fuer plaintext-modul-loeschung
  (Loesch-Lebenszyklus Presenter). Ein Fachmodul exportiert die Daten eines Mandanten (etwa Foliensaetze als PPTX)
  und loescht sie, auch ausserhalb der Datenbank.

## [3.93.0] - 2026-11-28

### Fixed

- **`KonfigurierteAblagenRegister`: kein Kreisaufruf mehr zwischen Registern** (Karte 2544). `andere()`
  filterte nur `r != this`; ein Proxy desselben Registers (TimingAspect) oder ein zweites konfiguriertes
  Register galt als «weiteres Register», `namen()` rief sich bis zum `StackOverflowError` im Kreis. In app
  2.2140.0 und 2.2142.0 brach so der Start ab (`ModulZugriff`). Jetzt zaehlt kein `KonfigurierteAblagenRegister`
  als weiteres Register.

## [3.92.0] - 2026-11-28

### Added

- **Personen in den eigenen Mandanten einladen** (Karte 2560, Epic 2553 SaaS Präsentationen, Abo «Verein»). Neue Seite
  «Personen einladen» (`einladen.html`, Menü nur mit der Rolle `einladen`). Die Einladung schickt über das System-Mailkonto
  einen Link (7 Tage, `plaintext.selfservice.einladung-ttl`) auf die bekannte Bestätigung `/register/verify`. Das Konto
  entsteht im Mandanten des Einladenden, auch bei `mandant-je-registrierung`. Höchstens 30 offene Einladungen je Mandant
  (`max-offene-einladungen`). Migration `V1795855117`: Spalte `REGISTRATION_TOKEN.EINLADUNG`.

## [3.91.0] - 2026-11-28

### Added

- **Selbstregistrierung mit eigenem Mandanten** (Karte 2554, Epic 2553 SaaS Präsentationen). Neu
  `plaintext.selfservice.mandant-je-registrierung` (Vorgabe `false`): Jede abgeschlossene Registrierung bekommt einen
  eigenen Mandanten `k` + 10 Zufallszeichen (wie «Mandate › Neu», `MandateMenuConfig`), statt alle in `default`.
  `plaintext.selfservice.standard-rollen` vergibt zusätzliche Rollen. Bestehende Instanzen sind unverändert.
- **Nach der Bestätigung direkt angemeldet**: Nach der Passwortwahl baut `SessionLoginFinalizer` die Sitzung auf, auf
  demselben Weg wie der Formular-Login (Session-Id neu, Sperre, 2FA, Startseite). Scheitert das, bleibt die Seite
  «Zur Anmeldung».

### Fixed

- **Versandfehler der Verifikationsmail wurde verschluckt** (Karte 2554). `/register` zeigte «Prüfen Sie Ihren
  Posteingang», auch wenn die Mail nicht ging (gemessen modules.plaintext.ch 27.11.2026 23:33: `Invalid Addresses`).
  Jetzt «Mail konnte nicht gesendet werden». Das gilt nur für Adressen ohne Konto und verrät darum keine Konten.

## [3.90.0] - 2026-11-27

### Fixed

- **Login/Dashboard sprang mitten in der Arbeit auf** (Karte 2548, Auftrag Daniel 27.11.2026). Ein Ajax-POST mit
  veraltetem CSRF-Token ging bisher immer auf `/login.html`. War die Anmeldung noch gültig (ein anderer Tab hatte
  sich neu angemeldet und dabei das Token gewechselt), meldete die Login-Seite per SSO erneut an, wechselte das Token
  wieder und warf den nächsten Tab hinaus: eine endlose Schleife zwischen offenen Tabs, jeder landete auf dem
  Dashboard (PROD 20.11. rund 600 Durchläufe in 4 h, 27.11. ab 16:07 jede Minute). `JsfAjaxAwareAccessDeniedHandler`
  lädt bei gültiger Anmeldung jetzt die eigene Seite neu (nur Pfad und Query des Referers, nie dessen Host, sonst die
  angefragte View als `.html`); ohne Anmeldung bleibt es beim Login.

## [3.89.0] - 2026-11-27

## [3.88.0] - 2026-11-27

### Changed

- **tablesettings: Sonar-Wartbarkeitsmeldungen behoben** (Karte 2380). 11 von 15 offenen Meldungen in
  `plaintext-root-tablesettings`. `TableKomponenten.verschoben` (package-privat) liefert ohne gültige Verschiebung eine
  leere Liste statt `null`. `TableReihenfolgeRequest.ausColumnOrderFeld` nimmt `UnaryOperator<String>` statt
  `Function<String, String>`. Aufrufer mit einem Methodenverweis kompilieren unverändert, Aufrufer mit einer
  `Function`-Variablen müssen angepasst werden. S7467 (`_` im catch) bleibt offen, weil das Repo mit release 21 baut.

### Fixed

- **Benutzerverwaltung: Dialog «Neuer Benutzer» verschwand beim Verlassen des E-Mail-Felds** (Auftrag Daniel,
  27.11.2026). Die Tabellenauswahl war an `selected` gebunden, das auch der Dialog bearbeitet. Jeder Request,
  der die Tabelle dekodiert (Filter, Sortierung, Seite), schrieb die leere Auswahl dorthin; der nächste Blur
  im Dialog scheiterte mit «Target Unreachable, [username] returned null». Die Tabelle hat jetzt ein eigenes
  Feld `tabellenAuswahl`, `rowSelect` öffnet den Datensatz über `edit(..)`.

## [3.87.0] - 2026-11-27

3.86.0: Release-Lauf 413 hing nach dem Kontextstart in `ErrorDispatchChainTest` und wurde nach dem Timeout
abgebrochen; `plaintext-root-webapp` und `plaintext-root-files` wurden am 27.11.2026 mit `scripts/release-nachliefern.sh`
nachgeliefert (Gegenprobe: Reposilite und GitHub Packages je 67 von 67 Dateien). Die Einträge unten erschienen in 3.86.0.

### Added

- **Rollenbedarf von aussen lesbar, Teil 1: Modell und Sammlung** (Karte 2377, ROOT-5). `PlaintextRole` kennt
  zusätzlich `modul`, `art` (neu `ch.plaintext.rollen.RollenArt`: ZUGANG, BEARBEITEN, ADMIN, TECHNISCH) und
  `ohneUmgehung`; der 2-Arg-Konstruktor bleibt, bestehende Provider kompilieren unverändert
  (`new PlaintextRole("terminal", "…").modul("terminal").ohneUmgehung(true)`). Neu `ch.plaintext.rollen.RollenBedarf`
  (eine Rolle mit Quelle `deklariert`, `module-roles`, `menu-auto` nur unter `STRICT`, `menu-annotation`, `bestand`
  und der Zahl der Benutzer, nie Namen), gesammelt von `RollenBedarfService` (`plaintext-root-role-assignment`);
  den Bestand liefert `RollenBestandQuelle`, in root aus `my_user_entity.roles`. OIDC-Gruppen sind nicht gezählt
  (Entscheid ENT-5 = A).
- **`GET /api/root/rollen[?modul=…]` und MCP `list_roles`** (Karte 2377, ROOT-6): die Rollenliste aus
  `RollenBedarfService` als JSON (`RollenBedarf`), nur Sitzung ADMIN/ROOT bzw. Token (`SCOPE_READ`) eines ADMIN/ROOT
  (Entscheid ENT-4 = A, kein neuer Scope); Header `X-Plaintext-Hinweis: OIDC-Gruppen nicht gezaehlt`. Für Tokens
  den Pfad in `plaintext.mcp.bearer-filter.url-patterns` aufnehmen (Vorgabe nur `/mcp/*`).
- **Modul-Manifest `META-INF/plaintext/modul.yaml`** (Karte 2377, ROOT-7; ENT-3 = A: Test statt Maven-Plugin).
  `ch.plaintext.lader.ModulManifest` (nur JDK) schreibt und liest das Manifest (modul, rollen, menue mit Vorgabe,
  properties); `ModulManifest.lesen(jar)` liest es ohne Spring und nimmt die Version aus `pom.properties` des Jars
  (in der Datei stünde sie nach jedem Release-Bump falsch). Basisklasse `ch.plaintext.testsupport.ModulManifestTest`:
  ein Modul legt eine Unterklasse mit `modul()` und `paket()` an; der Test vergleicht und wird rot, wenn Rolle, Menü
  oder Properties vom Manifest abweichen, `mvn test -Dplaintext.manifest.schreiben=true` schreibt es neu.
  `plaintext-root-testsupport` hängt dafür an root-common, root-menu und root-lader. `plaintext-root-files` trägt sein
  Manifest als erstes.
- **Lader zeigt die Rollen der Module** (Karte 2377, ROOT-8): `java -jar plaintext-root-lader.jar --rollen a.jar b.jar`
  listet die Rollen aus den Manifesten als Tabelle (Tab-getrennt), je Jar ohne Manifest eine Hinweiszeile `#`; Exit 0,
  1 bei einem unlesbaren Jar oder kaputten Manifest. Beim Hüllenstart loggt der Lader je geladenem Modul
  `[modul-lader] <modul> <version>: Rollen …` (fehlendes Manifest = Hinweis, kein Fehler).
- **Doku und ADRs zum Backport Phase A** (Karte 2377, ROOT-10): `docs/MENU_SYSTEM.md` «Placement from outside»,
  `docs/ROLE_REGISTRY.md` «Strict module roles», «Reading roles from outside», «Manifest»; ADR 0009
  (Menüplatz von aussen), ADR 0010 (Rollenbedarf lesbar).
- **`ohneUmgehung` macht das Modul streng** (ROOT-5): Deklariert ein Modul eine Rolle mit `.modul(x).ohneUmgehung(true)`,
  gilt `x` in der Vorgabe als `strenge-module-roles` (ROOT und ADMIN brauchen die Rolle). Wie jede yml-Vorgabe
  schreibt Root › Module das einmal nach settings («root/admin = false»), danach gilt settings.

### Changed

- **`PlaintextRole` hat drei Komponenten mehr** (ROOT-5): `equals`/`hashCode` vergleichen sie mit. Wer Rollen mit
  `equals` vergleicht statt über `normalizedName()`, prüft das; doppelte Deklarationen vereinigt die Registry jetzt
  feldweise (erste nicht leere Beschreibung und Modul, `ohneUmgehung` wenn eine es verlangt).
- Ohne Verhaltensänderung zerlegt (S3776/S1192): `ModulKonfig.parsen`/`stueckliste`, `ModulPruefung.pruefen`,
  `TableKomponenten.kinderOrdnen`, `MyUserBackingBean.save`, `McpBearerTokenFilter.doFilter`,
  `BenutzerMcpTools.importBenutzer`, `RateLimitFilter.doFilter`.

### Deprecated

- **`plaintext-root-files` ist veraltet, Nachfolger `ch.plaintext:plaintext-modul-files`** (Karte 2377, ROOT-11).
  Umstieg: die Abhängigkeit `plaintext-root-files` durch `plaintext-modul-files` ersetzen (bzw. das Modul über die
  Laufzeit-Module laden). Freigabe-Links in `freigabe_link` (Art `files`, `files-inline`, Adresse
  `/nosec/files/{token}`, Objekt `<benutzer>/<pfad>`) liest der Nachfolger ohne Migration weiter, ebenso die Dateien im
  Layout `files/<benutzer>/…` unter `plaintext.files.verzeichnis` – **solange** keine Speicher-Ablage gilt: Ist unter
  Root › Sidecars genau eine Speicher-Ablage eingerichtet oder die Einstellung `files.verzeichnis` gesetzt, liest der
  Nachfolger dort (README plaintext-modul-files). Die Rolle heisst in beiden `files`, aber **Admin und Root sehen im
  Nachfolger keine fremden Ablagen mehr** (in root-files sahen sie alle). Sind beide Module geladen, bricht der Start
  jetzt vor dem Einlesen der Beans mit einer Meldung ab (sonst Namenskonflikt `filesService` u. a. ohne Hinweis);
  allein geladen meldet root-files beim Start «veraltet». Das Modul fällt in einem späteren Release weg.

### Security

- **Sonar-Wochenarbeit KW48** (Karte 2483). `plaintext-root-lader`: `ModulPruefung` weist ein Archiv mit mehr als
  200 000 Einträgen ab (Sonar S5042; vorher unbegrenzt, gelesen werden weiterhin nur Namen). Linter in
  `plaintext-root-common`: `InlineJsLinter` (Tag-Ausdruck) und `JsfViewLinter` (`onchange="submit()"`) mit
  possessiven Quantoren, damit lange offene Tags nicht mehr polynomiell zurücksetzen (S5852); Treffer unverändert.

## [3.83.0] - 2026-11-26

### Fixed

- **`my_user_entity.roles` auf `VARCHAR(4000)`** (Karte 2517): Das Rollen-Set wird mit vielen Modulrollen
  länger als 255 Zeichen; Speichern unter Rollenzuteilung scheiterte mit «Value too long». Migration
  `V1795639075__benutzer_rollen_spalte_breiter.sql`, nur Verbreitern.

## [3.82.0] - 2026-11-26

### Changed

- **`plaintext-root-lader`: Framework-Module von root dürfen sich in den Spring-Start einhängen** (Karte 2514,
  Entscheid Daniel 25.11.2026). Ein nachgeladenes `plaintext-root-*`/`plaintext-admin-*` darf
  `META-INF/spring/*.imports` bzw. `spring.factories` mitbringen: In der Hülle wirkt es so wie heute, weil die Hülle
  `ch.plaintext` scannt und Überschreiben erlaubt. Für alle anderen Module bleibt die Regel.

## [3.80.0] - 2026-11-26

## [3.79.0] - 2026-11-25

### Changed
- **Mehr Abstand in Formularen** (Karte 2425, Test Daniel im Träger): `plaintext-layout/css/layout.css`
  gibt dem Seiteninhalt mehr Abstand zum oberen Rand (2.25rem statt 1.5rem), Fieldsets und Dialoginhalten
  mehr Luft oben, der Suche in Dropdowns (`selectOneMenu`/`selectCheckboxMenu`) und Autocomplete Polster sowie
  Tabellen-Kopf und Spaltenfiltern Abstand. Wirkt in allen Apps, keine Seite muss angepasst werden.

## [3.78.0] - 2026-11-23

## [3.77.0] - 2026-11-22

## [3.75.0] - 2026-11-22

### Added
- **Modul-Zugriff: MCP-Schreibweg auf ROOT im globalen Mandanten** (Karte 2390, Übergabe chef
  417): `set_setting`/`delete_setting` verweigern `*.zugriff.*`-Schlüssel im Mandanten `global`,
  wenn der Aufrufer nicht ROOT ist. Bisher konnte ein globaler Admin-Token den Modul-Zugriff ändern;
  UI-Wege (settings-Seite, Modulverwaltung) prüften ROOT bereits. Schreiben im eigenen Mandanten
  bleibt Admin-Sache und wirkt auf den Modul-Zugriff nicht.
- **Übersetzungen: Tabelle mit Tabellen-Einstellungen** (Karte 2464): `i18n-translations.html`
  nutzt jetzt denselben Bedienbereich wie die übrigen Tabellen (Vorbild useradmin, Karte 1904):
  Spalten wählen und ordnen, Breiten ziehen, Sortierung und Seitengrosse speichern je Benutzer
  und Mandant. Neue Bean-Felder: `I18nBackingBean.anzeige` (TableSettings) mit init über den
  optionalen `TableStateStore`; die Aktionen-Spalte ist weder ausblendbar noch verschiebbar.

## [3.73.0] - 2026-11-22

## [3.72.0] - 2026-11-22

### Added
- **Modul-Zugriff, Teil 2: Sichtbarkeit und Bearbeiten je Modul** (Karte 2390, Entscheid 3):
  - `<key>.zugriff.sichtbar=false` blendet Menüpunkt und Dashboard-Kachel des Moduls aus — auch
    für ROOT/ADMIN, denn es ist keine Rollenprüfung: Die Seite bleibt per direktem Link erreichbar,
    `isOn()` und PageAccessGuard sind unberührt (wie `plaintext.menu.platzierung.<menuId>.sichtbar`,
    aber je Modul über die Modulverwaltung in settings).
  - `<key>.zugriff.bearbeiten=false` macht das Modul für alle schreibgeschützt, die es nutzen
    dürfen — auch für ROOT/ADMIN. Auswertung über `@modulRolle.darfBearbeiten('<key>')`
    (root-common); zuerst nutzt das files-Modul ihn (eigener PR).
  - Beide Schalter lesen und anwenden `ModulZugriff` (admin-settings) wie Teil 1: kein yml-Pendant,
    Standard ist sichtbar/bearbeitbar, nur exakt «true» öffnet, jeder andere Wert schliesst
    (fail-closed); eine Änderung wirkt nach dem Commit ohne Neustart. Module ohne Rollen-Eintrag
    können die Schalter ebenfalls bekommen; die Pflege-Oberfläche folgt in Teil 3.
  - Neu: `ModuleRoleProperties.nichtSichtbar`/`ohneBearbeitung` (canonical),
    `ModuleRoleService.isModuleSichtbarForLink` (Kacheln), `MenuItemImpl.moduleRoleSichtbar`
    (Menü-Filter im MenuModelBuilder, bewusst nicht in `isOn()`).
- **Modul-Zugriff, Teil 3: Pflege-Oberfläche in der Modulverwaltung** (Karte 2390): in
  `module.xhtml` je Modul ein «Zugriff»-Dialog (Schloss-Knopf), der dieselben fünf
  `<key>.zugriff.*`-Schlüssel in settings pflegt (Mandant `global`). Dialog nur, wenn
  `plaintext-admin-settings` läuft (optionale Abhängigkeit von `plaintext-admin-modules`); ohne
  ihn bleibt alles wie bisher. Seitenhilfe nennt die Semantik inkl. Root-trägt-meist-ADMIN und
  «Rolle leer öffnet wieder».

## [3.70.0] - 2026-11-22

### Added
- **Die Hülle liefert `plaintext-admin-requirements` mit** (Karte 2450): `plaintext-root-webapp`
  hängt compile an `ch.plaintext.v2:plaintext-admin-requirements` (optional, eigene Version). Das
  Artefakt steckt damit im Hüllen-Exec-Jar; Apps und Module können es künftig `provided` einbinden
  statt es als eigenes Modul mitzubringen. Das löst bei app den registry.sh-Classifier-Fund
  (Karte 2459): `registry.sh` überspringt es als Hüllen-Modul, die Zeile
  `plaintext-root-tablesettings:jar:ohne-taglib` wird nicht mehr geparst. `spring-ai-mcp`
  (spring-ai-starter-mcp-server-webmvc samt Transitiven) liefert die Hülle schon seit 3.0.0 mit
  (zuletzt gehoben auf 2.0.2); Module mit MCP (z. B. z-schuetu) können ebenfalls auf `provided`
  umstellen. Folgeschritte je App
  (provided-Umstellen) sind eigene Karten. Wegen der neuen Abhängigkeit baut Maven
  `plaintext-admin-requirements` vor `plaintext-root-webapp`; der ArchUnit-Lauf der webapp prüft
  seine Klassen nun mit (Regelkommentar angepasst), der eigene Lauf des Moduls bleibt.
- **Modul-Zugriff je App in settings** (Karte 2390, Teil 1, Entscheide Daniel 21.11.2026):
  - Wer ein Modul mit Modulrolle nutzen darf, steht in settings (Mandant `global`): `<key>.zugriff.rolle` (leer = frei), `<key>.zugriff.root` und `<key>.zugriff.admin` (`true` = darf ohne die Rolle). Pflege über die settings-Seite (Gruppe des Moduls); die Oberfläche in der Modulverwaltung folgt in Teil 3.
  - Beim ersten Start schreibt `ModulZugriff` (plaintext-admin-settings) aus `plaintext.menu.module-roles`/`strenge-module-roles` die fehlenden Schlüssel, nie überschreibend: root/admin `true`, bei strengen Modulen `false`. Module ohne Eintrag bekommen nichts (frei bleibt frei). Danach gilt settings; eine Änderung wirkt sofort (Ereignis `EinstellungGeaendert` aus `SettingsServiceImpl`), ohne Neustart, und steht im Log mit Benutzer.
  - Fehlt ein yml-Modul in settings (Vorgabe nicht geschrieben), gilt für dieses Modul weiter die yml: der Zugriff öffnet sich nie aus Versehen.
  - Root- und Admin-Umgehung getrennt: `ModuleRoleProperties` kennt neu `ohne-root-umgehung`/`ohne-admin-umgehung` (strenge Module = beides), `ModuleRoleService.holdsAny(..., ohneRoot, ohneAdmin)`, `MenuItemImpl.moduleRoleOhneRoot/OhneAdmin`, Kacheln und `@modulRolle.darf` (REST/MCP) nach derselben Regel. `ModuleRoleService.neuAufloesen()` löst nach einer Änderung neu auf. Hinweis: Ein Root-Benutzer trägt meist auch ADMIN; «root nein, admin ja» lässt ihn über die Admin-Umgehung trotzdem hinein.
  - Ohne plaintext-admin-settings in einer App bleibt alles wie bisher aus der yml. Keine Migration.

## [3.69.0] - 2026-11-22

### Changed
- **Seite «Laufzeit-Module» übersichtlicher** (Karte 2456, Test Daniel im Träger):
  - Im Dropdown steht jede Version einmal. Die Registry nennt es nur, wenn sich die Kopien einer Version in den Registries unterscheiden (sha256, Signatur oder Passung zur Hülle). Gleiche Kopien lädt der Lader ohne Registry aus der ersten, mit demselben Ergebnis. Eine gespeicherte Registry bei gleichen Kopien zeigt die Seite als diese eine Version.
  - «Verfügbar» zählt nicht mehr jede Kopie auf, sondern zeigt «n Versionen (Registries)» und dahinter nur, was nicht geht (Signatur ungültig, passt nicht).
  - Die Registry-Liste zählt Module und Versionen («1 Modul, 4 Versionen») statt Index-Zeilen als «4 Modul(e)».

### Fixed
- **Kein «Registry-Fehler» beim Start für eine noch nicht vorgeladene Quelle aus der Oberfläche** (Karte 2456): Eine mit «Quelle übernehmen» angelegte Quelle hat `vorbereitet/<name>/index.txt` erst, wenn «Auswahl speichern» ein Modul daraus gewählt hat. Bis dahin meldete jeder Start «Registry-Fehler (Auswahl trotzdem aufgelöst): {kunde=…/vorbereitet/kunde/index.txt}». Jetzt übergeht der Lader die Quelle mit einer Logzeile. Nennt die Auswahl sie trotzdem, scheitert das Auflösen wie bisher, und es gilt der letzte gute Stand.

## [3.68.0] - 2026-11-21

### Fixed
- **Verbrauchter Bestätigungs- oder Reset-Link zeigt sofort «Link ungültig»** (Karte 2410): `GET /register/verify` und `GET /password-reset/confirm` zeigten bisher immer das Passwortformular; erst das Absenden meldete «Link ungültig». Jetzt prüfen beide den Link beim Aufruf (`tokenGueltig`: vorhanden, nicht verbraucht, `expiresAt > now`, wie das atomare `consumeToken`, ohne ihn zu verbrauchen) und zeigen sonst gleich die bekannte Seite «Link ungültig».

## [3.67.0] - 2026-11-21

### Added
- **Speicher-Konfiguration in settings** (Karte 2425, PR C, Entscheid Daniel (284) 1):
  - Die Ablagen aus `plaintext.speicher.<name>` stehen auch in settings, Mandant `global`, unter `speicher.<name>.<einstellung>` (z. B. `speicher.files.art`, `speicher.files.pfad`). Beim Start schreibt root die yml-Werte als **fehlende** Vorgaben dorthin und überschreibt nie.
  - Danach gilt je Einstellung der Wert aus settings, bei jedem Öffnen gelesen, also ohne Neustart. ROOT kann in settings auch einen neuen Speicher anlegen (`speicher.<name>.art` und die Einstellungen der Art).
  - Geheimnisse nie in settings: Ein Schlüssel `passwort`, `token`, `secret` … wird nicht nach settings geschrieben, und ein Speicher mit einem solchen Schlüssel (aus yml oder settings) wird abgewiesen. Der Verweis heisst `passwort-secret` (Name im Secret-Store).
  - **Secret-Verweise nur im eigenen Namensraum** (Fund claude2, Entscheid chef (299)): Ein `…-secret` muss auf `speicher.<name>.<feld>` zeigen, sonst bleibt der Speicher aus. So kann niemand über settings ein beliebiges vorhandenes Secret an einen fremden Host schicken.
  - Settings-Seite: «Geheimnis eines Speichers setzen (nur schreiben)» legt den Wert über `SecretWriter` unter `speicher.<name>.<feld>` ab und setzt den Verweis `speicher.<name>.<feld>-secret`. Der Wert wird nie angezeigt.
  - Ohne settings in der Anwendung gilt nur die yml.

## [3.66.0] - 2026-11-21

### Added
- **Vorgaben der Module in settings, Gruppen je Modul** (Karte 2425, PR B, Auftrag Daniel):
  - `ModuleDescriptor.einstellungen()` (neu, Vorgabe leer) meldet die Vorgaben eines Moduls als `Vorgabe(schluessel, wert, typ, beschreibung)`. Beim Start schreibt admin-settings (`ModulVorgaben`) jede **fehlende** nach Mandant `global`; ein vorhandener Wert wird nie überschrieben.
  - Ein Schlüssel muss mit `<moduleId>.` beginnen; sonst, oder wenn er wie ein Geheimnis heisst (`…passwort`, `…token`, `…secret`), wird er mit einer Log-Zeile übergangen.
  - Settings-Seite: Auswahl «Gruppe» über der Tabelle. Die Gruppe ist der Teil des Schlüssels vor dem ersten Punkt, wenn er eine `moduleId` ist, sonst «root». Vorgaben eines Moduls sind als «Vorgabe des Moduls» markiert; andere Schlüssel derselben Gruppe (z. B. persönliche Werte) nicht.

## [3.65.0] - 2026-11-21

### Added
- **Benannte Speicher** (Karte 2425, PR A, Auftrag Daniel):
  - Neue Schnittstelle `DateiAblageArt` (root-interfaces): eine Speicher-Art mit Namen (`art()`) öffnet eine `DateiAblage` aus Einstellungen. Jede Anwendung kann eigene Arten als Bean beitragen (z. B. das Inventar eine Art für seinen Code-Service).
  - Arten in root: `lokal` (root-common, Unterordner `pfad` unter `plaintext.ablagen.lokal.basis`), `nextcloud` und `git` (sidecars, dieselben Klassen wie unter Root > Sidecars).
  - Ablagen per Name in der `application.yml`: `plaintext.speicher.<name>.art` plus die Einstellungen der Art. Geheimnisse stehen dort nie: `passwort-secret` nennt den Namen im Secret-Store.
  - Das Register, das Module bekommen (`DateiAblagenRegister`, jetzt `KonfigurierteAblagenRegister` in root-common, `@Primary`), führt die yml-Ablagen mit Root > Sidecars zusammen; bei gleichem Namen gilt die yml (WARN). Eine unbekannte Art oder eine nicht nutzbare Ablage ergibt ein leeres Ergebnis mit Log-Zeile, kein Startabbruch.
  - Damit hat auch eine Anwendung ohne sidecars (z. B. das Inventar) ein Register.
  - **Achtung für Anwendungen:** Ein eigenes `DateiAblagenRegister` (z. B. `DemoAblagenRegister` oder ein Test-Register) bleibt eine Quelle und wird mit zusammengeführt. Es darf aber **nicht** `@Primary` sein, sonst gibt es zwei primäre Beans (`NoUniqueBeanDefinitionException`).

## [3.64.0] - 2026-11-21

### Added
- **Laufzeit-Module: Quelle per JSON aus modules** (Karte 2408, Teil 2):
  - Auf «Laufzeit-Module» kann ROOT das JSON `plaintext-modul-quelle/1` (Seite «Meine Zugänge» auf modules) einfügen. Geprüft wird streng: unbekannte Felder werden abgewiesen, `index` nur https, Ed25519-Schlüssel, und der Index muss mit dem Zugang abrufbar sein und mindestens ein Modul mit gültiger Signatur enthalten.
  - Der Zugang geht über die neue Schnittstelle `SecretWriter` (root-interfaces, umgesetzt von `SecretService`) in das **aktive Backend des Secret-Stores** unter `modul-quelle.<name>`. In `quellen-ui.txt` steht nur Name, Index und Schlüssel.
  - Die Seite zeigt Datei- und UI-Quellen zusammen.
  - «Auswahl speichern» lädt die gewählten Module einer UI-Quelle mit `ModulAuswahl.vorladen` nach `vorbereitet/<name>/` vor (Signatur, sha256; erst vollständig, dann umbenannt). Scheitert das, wird nichts gespeichert.
  - «Entfernen» nimmt Quelle, Vorgeladenes und Zugang weg.
  - Hinweis: Ohne eingerichtetes Backend ist das aktive Backend des Secret-Stores VAULTWARDEN. Wer LOCAL_DB will, stellt es unter Root > Secrets ein.

## [3.63.0] - 2026-11-21

### Added
- **Lader: Quellen aus der Oberflaeche** (Karte 2408, Teil 1, Variante A nach chef (227)):
  - Neben `auswahl.yaml` darf `quellen-ui.txt` stehen. Erlaubt ist dieselbe Syntax wie in `module-quellen.txt`, aber nur `https` und ohne `anmeldung-env` und `eingebettet`. Die Datei enthält nie ein Passwort.
  - Der Zugang liegt im Secret-Store der App. Die App lädt beim Speichern Index und Jars nach `vorbereitet/<name>/` (`index.txt` mit signierten Zeilen samt Jars).
  - Der Lader liest dieses Verzeichnis als `file:`-Registry, also ohne Netz und ohne Passwort. Signatur und sha256 prüft er wie bei jeder Registry, je Slot in den eigenen Cache.
  - Bei gleichem Namen gilt `module-quellen.txt`.
  - **Erster Start ohne Vorgeladenes:** kein Absturz. `status.txt` nennt die Quelle, dann gilt der letzte gute Stand, ohne ihn `module.yaml`, ohne beide ein Start ohne Module.
  - Eine unlesbare `quellen-ui.txt` wird mit einer Log-Zeile übergangen.
  - Die Oberfläche (JSON einfügen, Secret, Vorladen) folgt in Teil 2 (admin-modules).

## [3.62.0] - 2026-11-21

### Fixed
- **pt:-Tags fehlten in root-v2-Apps** (Karte 2411): `plaintext-root-tablesettings` bringt eine eigene Taglib im
  Namensraum `http://plaintext.ch/ui` mit (nur `tableSettings`). Mojarra fuehrt Taglibs mit gleichem Namensraum nicht
  zusammen, sondern behaelt die erste; im Exec-Jar lag sie vor `plaintext.taglib.xml` des Templates und verdeckte alle
  uebrigen pt:-Tags (`dateiAblage`, `freigabeLinks`, `table`, `chip`, `filter`, …), z. B. 500 auf «Ablage ausprobieren».
  `plaintext-root-common` haengt jetzt am Jar mit Classifier `ohne-taglib`; Apps ohne Template (Inventar) nehmen weiter
  das Haupt-Jar. Neuer Test `TaglibNamensraumEindeutigTest` (webapp): jeder Taglib-Namensraum genau einmal.

## [3.61.0] - 2026-11-20

### Added
- **Laufzeit-Module: Registry je Wahl, Registries mit Status** (Karte 2377, Backport ROOT-9). `auswahl.yaml` kennt je
  Eintrag optional `registry: <name>` (Name aus `module-quellen.txt`); der Lader laedt dann genau aus dieser Registry,
  ohne Angabe wie bisher aus der ersten mit passender Version. Die Seite «Laufzeit-Module» zeigt die Registries der
  Quellen mit Status (Fehler, leer, Anzahl Module, ungueltige Signaturen) und bietet eine Version, die in mehreren
  Registries liegt, je Registry an («Version (Registry)»); `auswahl.yaml` erhaelt `registry` nur, wenn so gewaehlt.
  Hinweis: eine `auswahl.yaml` mit `registry` ist fuer aeltere Huellen ein Fehler («optional 'registry'» kennt erst
  diese Version); root-min des Huellen-Release beachten.

## [3.60.0] - 2026-11-20

### Added
- **ArchUnit-Regel `menuIdPflichtBeiModuleId`** (Karte 2377, Backport ROOT-4): eine Klasse mit
  `@MenuAnnotation(moduleId=…)` braucht eine nicht-leere `menuId`; sie ist der stabile Schluessel fuer die
  Platzierung von aussen und die Auto-Rolle. Verstoesse in Konsumenten-Repos ueber `plaintext-arch-allowlist.txt`
  (`menu-id <Klasse>  # <Karte, Grund>`), Uebergang ein Release. Beschrieben in `docs/MENU_SYSTEM.md`.
  Schalter `plaintext.arch.menu-id` wie `plaintext.arch.inline-js`: Vorgabe **melden** (Konsumenten-Repos werden beim
  root-Bump nicht rot, die Verstoesse stehen im Testlog), `enforce` = rot; root selbst laeuft mit `enforce`.

### Changed
- **menuIds der root-eigenen Menueeintraege** (Karte 2377, ROOT-4): `claude-api`, `i18n`, `mailtemplate`,
  `notifications`, `secrets`, `settings`, `setup`, `ablage-ausprobieren`, `sidecars`, `webhooks`, `misc`, `deeplinks`,
  `cron`.
  Nur unter `plaintext.menu.access-policy=STRICT` sichtbar: die Auto-Rollen heissen jetzt `ROLE_MENU_<MENUID>`
  (z. B. `ROLE_MENU_SECRETS` statt `ROLE_MENU_ROOT_SECRETS`, `ROLE_MENU_I18N` statt `ROLE_MENU_ROOT_UEBERSETZUNGEN`);
  unter der Vorgabe PERMISSIVE aendert sich nichts. Platzierungen (`plaintext.menu.platzierung.<menuId>`) nutzen die
  neuen Ids.

## [3.59.0] - 2026-11-19

### Added
- **Menueplatzierung von aussen: Modell und Konfiguration** (Karte 2377, Backport ROOT-1). Neu in plaintext-root-interfaces
  `MenuPlatzierung` (parent, order, title, icon, sichtbar; alle optional), `MenuGruppe` (order, icon),
  `MenuPlatzierungProvider` (`@ModulApi` SCHNITTSTELLE, NEU) und `MenuPlatzierungProperties`
  (`plaintext.menu.platzierung.<menuId>`, `plaintext.menu.gruppen.<Titel>`). plaintext-root-menu registriert den
  Standard-Provider aus den Properties (`@ConditionalOnMissingBean`, eine eigene Bean gewinnt). Noch keine
  Verhaltensaenderung: angewendet wird die Platzierung erst mit ROOT-2.
- **Menueplatzierung von aussen: anwenden** (Karte 2377, Backport ROOT-2). `MenuRegistryPostProcessor` wendet
  `plaintext.menu.platzierung` (oder eine eigene `MenuPlatzierungProvider`-Bean) vor der Registrierung an:
  parent/order/title/icon werden gesetzt, die wirksame `menuId` wird vorher eingefroren (Auto-Rolle
  `ROLE_MENU_<menuId>` und `moduleId` bleiben). Fehlende Eltern aus `plaintext.menu.gruppen` entstehen als Gruppe ohne
  Link (`MenuItemImpl.gruppe`, keine eigene Rollenpruefung, faellt ohne sichtbares Kind aus dem Menue).
  `sichtbar: false` nimmt den Eintrag aus dem Menue, PageGuard und Suche sehen ihn weiter. Unbekannte menuId, Elter
  weder vorhanden noch Gruppe und Zyklus ueber parent: WARN, Eintrag bleibt auf der Vorgabe, kein Startabbruch.
  Startlog `MenuPlatzierung : n Eintraege umgehaengt, m Gruppen angelegt - erkannte menuIds: [...]`.
  `/debug/menu-scan` und die Menue-Diagnose zeigen die Vorgabe neben dem wirksamen Platz (`MenuDiagnoseZeile.platzVorgabe`
  neu). Ohne Konfiguration unveraendert. **Achtung beim Umhaengen:** der volle Titel (`Elter | Titel`) aendert sich;
  Mandanten-Menuelisten und Kachel-`menuTitle`, die den alten Titel nennen, greifen dann nicht mehr. Umhaengen unter
  «Root» unterstellt den Eintrag der Root-Zweig-Regel (nur ROOT).
- **Strenge Modulrollen ohne ADMIN/ROOT-Umgehung** (Karte 2377, Backport ROOT-3). Neu
  `plaintext.menu.strenge-module-roles` (Liste von Modul-Keys): fuer diese Module brauchen auch ADMIN und ROOT die
  Modulrolle, in Menue, Kacheln, PageGuard (`isOn`) und `@modulRolle.darf(...)`. Ein strenges Modul ohne Eintrag in
  `module-roles` verlangt die gleichnamige Rolle (geschlossen statt offen). `ModuleRoleService.holdsAny(..., streng)`
  neu, `MenuItemImpl.moduleRoleStreng` neu; Startlog nennt die strengen Module, die Menue-Diagnose sagt «streng».
  Nicht gelistete Module unveraendert.

## [3.58.0] - 2026-11-19

### Added
- **Systemlauf: eine Maschinen-Identitaet** (Karte 1863, Etappe 1). `ch.plaintext.security.Systemlauf` (root-common)
  baut den Kontext fuer Laeufe ohne Benutzer an EINER Stelle: Principal `SYSTEM`, `ROLE_SYSTEM`,
  `PROPERTY_MANDAT_<m>`, danach der vorherige Kontext zurueck. SuperCron und PlaintextBusDispatcher nutzen ihn
  (verhaltensgleich). Neu: `TaskDecorator` (AutoConfiguration in root-common) -> `@Scheduled`/`@Async` ohne
  Kontext laufen als Systemlauf im Mandat `global`, ein vorhandener Kontext bleibt. Die Benutzerrolle `system`
  wird in keinem Anmeldeweg (Formular, OIDC, Mandatswechsel, MCP-Token, Watch-Link) zur Authority, ADMIN kann sie
  nicht vergeben, ROOT auch nicht (UI, Rollenzuteilung). Auditing ohne Benutzer schreibt `SYSTEM` statt `system`.
  Keine neuen Gates (Etappe 2). **Verhaltensaenderung fuer Konsumenten:** rohe `@Scheduled`-/`@Async`-Threads hatten
  bisher keinen Kontext (`getMandat()` = `NO_AUTH`); jetzt `ROLE_SYSTEM` + `PROPERTY_MANDAT_global`, neue Entitaeten
  ohne gesetztes Mandat bekommen also `global` statt `NO_AUTH` (`SuperModel` @PrePersist). Pruefpunkt beim
  schuetu-Bump: KorrekturWrapper, RevokedTokenService, ResultateVerarbeiter persistieren ohne eigenen Kontext.
- **Flyway-Vorpruefung mit Modul-Hinweis** (Karte 2343, Folge des app-Vorfalls 17.11.). Neue
  `FlywayMigrationStrategy` in plaintext-root-webapp (`ch.plaintext.boot.flyway`): bei `validate-on-migrate: true`
  validiert sie vor dem Migrate genau wie `Flyway.migrate()` (konfigurierte Muster plus `*:pending`) und bricht bei
  Fehlschlag mit Versionen und dem Hinweis auf `module/gemeinsam/auswahl.yaml` ab, statt mit Flyways nackter
  Versionsnummer. Bei Erfolg eine INFO-Zeile «Flyway-Vorpruefung ok». Wirkt in der Huelle fuer alle Apps; eine
  App mit eigener `FlywayMigrationStrategy` muss diese beim Bump entfernen (sonst zwei Beans). Der ModulLader
  meldet Module aus `module.yaml`, die die Auswahl nicht nennt (`[modul-lader] ACHTUNG: … NICHT in der Auswahl`).

### Changed
- **Release benennt den CHANGELOG-Block selbst um** (Karte 2366): `scripts/release.sh` macht aus
  `[Unreleased]` die Sektion `[<version>] - <datum>` und legt ein neues leeres `[Unreleased]` an, im
  selben `[skip ci]`-Commit wie der SNAPSHOT-Schritt. Die Sektionen 3.1.0 bis 3.57.0 werden nicht
  nachgetragen.
- **`plaintext-root-files`: unter «Misc», mit Rolle `files`, Admin/Root sehen alle, Links zum Anzeigen**
  (Karte 2354). **Verhaltensaenderung fuer Konsumenten:** die Ablage hatte bisher jeder Angemeldete (`USER`);
  jetzt braucht sie die Rolle `files` - auf der Seite, an `/files/api/*` und an den MCP-Werkzeugen (dort wird die
  Rolle neu geprueft, vorher genuegte das Token). `admin` und `root` kommen weiter hinein. Beim Bump die Rolle
  vergeben (`FilesRoleProvider` meldet sie der Benutzerverwaltung), sonst ist die Ablage fuer alle anderen zu;
  die Dateien bleiben liegen und laufen nach `plaintext.files.frist` ab wie immer. Ohne Seitenschutz
  (`page-guard.enabled=false`) galt «angemeldet genuegt», jetzt gelten dort dieselben drei Rollen.
  Der Menueeintrag haengt neu unter «Misc»; das Modul bringt dieses Elternmenue mit (`order` 60). Eine Anwendung
  mit eigenem «Misc» setzt `plaintext.files.misc-menue=false` (sonst doppelter Titel, WARN bei jedem Menueaufbau)
  und oeffnet ihr «Misc» fuer die Rolle. `menuId = files` ist fest, `ROLE_MENU_FILES` bleibt also gueltig.
  Admin und Root sehen auf der Seite die Dateien aller Benutzer mit Besitzer (Schalter «Nur meine Dateien»),
  laden sie herunter und loeschen sie; teilen kann nur der Besitzer. REST: `dateien?alle=true` (Eintraege mit
  `besitzer`), `datei?benutzer=…`, `loeschen {benutzer}`; wer nicht Admin/Root ist und einen fremden Ordner
  nennt, bekommt 403. Fremdzugriffe stehen im Log (`[FilesApi] … fremde Datei`). `Datei` hat neu die Komponente
  `besitzer` an erster Stelle - wer den Record selbst baut, muss nachziehen.
  Freigabe-Links: Haken «Direkt im Browser anzeigen statt Download» (Vorgabe aus). Ein solcher Link liefert
  Bilder, PDF und Textdateien mit `Content-Disposition: inline` und ihrem Typ (Text immer `text/plain`, SVG mit
  `Content-Security-Policy: sandbox`); alles andere - HTML zuerst - laedt er weiter herunter, weil es unter der
  Adresse der Anwendung mit der Sitzung des Oeffnenden liefe. Gespeichert ist die Wahl als zweite Link-Art
  `files-inline` im `LinkTokenStore`, ohne neue Spalte und ohne Aenderung am Vertrag; eine Token-Uebersicht, die
  nach Art `files` filtert, zeigt diese Links erst, wenn sie auch `files-inline` liest. MCP `create_file_link`
  hat den optionalen Parameter `imBrowser`. Bestehende Links bleiben Download-Links.
- **`system` an zwei weiteren Schreibwegen nie vergebbar, `Systemlauf` ist `@StabileApi`** (Karte 2352, Nits aus
  dem Review zu 1863). Der MCP-Import (`BenutzerMcpTools`) verwirft `system` ausdruecklich, nicht nur ueber
  `isPrivileged`; das per OIDC automatisch angelegte Konto uebernimmt `system` nicht aus den Default-Rollen der
  OIDC-Konfiguration (bisher gespeichert, beim Anmelden gefiltert). `ch.plaintext.security.Systemlauf` ist als
  stabile API deklariert. **Fuer Konsumenten:** ein `root-common-api`-Eintrag `-> ch.plaintext.security.Systemlauf`
  in `plaintext-arch-allowlist.txt` ist beim Bump auf diese Version verwaist und muss raus (guild PR 561).
- **Java-21-Ziel seit 3.46.0** (afb1525 + #57, Karte 2302/2347): der Parent setzt `release 21` fest
  (Class-Version 65 fuer die BIT-Laufzeit); ein eigenes `java.version` in der App greift nicht. Konsumenten
  kompilieren damit ebenfalls fuer 21: unbenannte Variablen (`catch (X _)`, `_ ->`) und Java-22+-APIs
  brechen den Build — vor dem Bump `grep -rnE 'catch \([A-Za-z.| ]+ _\)|\b_ ->' --include=*.java`
  und umbenennen (app 1acf4da6 als Muster).
- **Tomcat 11.0.27 → 11.0.29** und **PrimeFaces 16.0.1 → 16.0.2** (Renovate #51/#53 gebuendelt, Karte 2029):
  Bugfix-Releases ohne CVE-Druck. PrimeFaces setzt die Defaults von `p:commandButton` `escape` und
  `renderDisabledClick` wieder auf true; bekannte HTML-Werte in Buttons pruefen (app zeiterfassung.xhtml
  ist korrekt).
- **MY_OBJECT auf TEXT** (Karte 2347, Folge 2333): Migration in plaintext-root-webapp hebt
  `simple_storable_entity.my_object` von VARCHAR(30000) auf TEXT (`SET DATA TYPE`, laeuft auch auf dem
  demo-H2-Pfad). Kommt in jeder App mit dem naechsten root-Bump an; die Entity bleibt unveraendert
  (`ddl-auto: none`). Dazu `white-space: nowrap` fuer die Beschriftung «Fixed width:» der
  Tabelleneinstellungen.
- **pt:tableSettings nach Daniels Test** (Karte 2333, 17.11.). Die Griffe im Tabellenkopf folgen wieder dem Modus:
  «Anpassen» zeigt keine, «Verschieben» nur die Verschiebe-Griffe, «Vergrössern» nur den Verbreitern-Griff
  (`isGroesseAendernAktiv()` = `mitBreiten` und Modus 2; gespeicherte Breiten gelten in jedem Modus). Das Feld
  «Feste Breite» steht nur im Modus «Vergrössern» neben dem Modus-Knopf, ohne Spaltenname; sein Wert lebt nur in
  der Sitzung. Doppelklick auf einen Verbreitern-Griff: leeres Feld übernimmt die Breite dieser Spalte und das
  Panel öffnet sich am Regler-Symbol (nie an der Spalte); steht ein Wert im Feld, bekommt die Spalte genau diese
  Breite, die wie jede Spaltenbreite sofort gespeichert wird. Das Panel bleibt beim Anlegen eines Profils offen.
  Die Spaltenliste im Reiter «Spalten» nutzt die ganze Breite und merkt sich ihre von Hand gezogene Höhe
  (`TableState.listenHoehe`). Scheitert das Speichern des Stands, werden die Profile des Altbestands verworfen
  und der laufende Stand neu gespeichert; ein unlesbarer Stand beim Laden ergibt einen frischen.
  Apps müssen nichts ändern. Playwright-validiert auf `useradmin.xhtml`.

### Fixed
- **`plaintext-root-files`: `FilesAufraeumen` ist `@Scope("prototype")`** (Karte 2354). Die Angabe fehlte; mit
  `plaintext-admin-cron` am Klassenpfad brach der `CronBeanPostProcessor` den Start der Anwendung ab
  («PlaintextCron bean 'filesAufraeumen' must be @Scope("prototype")»). Aufgefallen bei der Pruefung der Seite in
  der root-Anwendung; ein Test haelt die Angabe fest.
- **`plaintext-root-freigabe`: `JpaLinkTokenStore.anlegen` schreibt das Recht als `r`/`rw`** (Karte 2354). Die
  Spalte `freigabe_link.recht` ist `VARCHAR(2)`; der Store schrieb `lesen`/`schreiben`, und jedes Anlegen eines
  Token-Links (Files, Draw.io, Diashows) scheiterte auf PostgreSQL mit «value too long for type character
  varying(2)». Der Test lief gegen einen Repository-Mock und sah es nie. Gelesen wird wie bisher ueber
  `LinkRecht.von()`, das `rw` schon als Schreibrecht kennt; keine Migration, bestehende Zeilen gibt es keine.
- **`plaintext-root-files`: der Dialog «Link teilen» bleibt nach «Link erzeugen» offen** (Karte 2354). Erzeugen
  und Zurueckziehen renderten den ganzen `p:dialog` neu, der damit wieder zu war - die Adresse, die nur in diesem
  Moment angezeigt wird, sah niemand. Erneuert wird jetzt nur der Inhalt.

### Removed
- **pt:tableSettings: fester Stand** (Karte 2333). «Aktuellen Stand festhalten» und der Doppelklick auf den
  Modus-Knopf sind weg, ebenso `TableSettings.festerStandErfassen()`, `festerStandHerstellen(String)`,
  `isFesterStandErfasst()`, `getBreiteFixSpalte()`, `breiteFixOeffnen(String)` und `breiteFixUebernehmen(String)`
  (das Tag war der einzige Aufrufer). `TableState.festerStand` bleibt als Feld, damit gespeicherte Stände lesbar
  bleiben.

### Added
- **pt:tableSettings: exakte Breite per Doppelklick auf den Verbreitern-Griff** (Karte 2160). Ein Doppelklick auf
  das ↔-Viereck im Kopf einer Spalte (Daniel 15.11. — ersetzt die Zwischenlösung über den Modus-Knopf vom 14.11.)
  wählt diese Spalte und öffnet das Panel am Griff: das Eingabefeld im Ansicht-Reiter (dauerhaft sichtbar beim
  «Fester Stand»-Block, Vorschlag = aktuelle Breite) speichert beim Verlassen ohne Übernehmen-Knopf — der Wert
  (unter 44 px wird verworfen) wandert über `persist()` ins aktive Profil und wirkt am Tabellenkopf auch nach dem
  Reload. Der Doppelklick auf den Modus-Knopf stellt durchgehend den festen Stand her (Runde 7).
  Playwright-validiert auf `useradmin.xhtml`.
- **File store type «Lokale Datei» (`LOKAL`)** (Karte 2096): `ch.plaintext.boot.ablage.LokaleDateiAblage` implements
  `DateiAblage` on a folder of the server's file system, confined to a base the operator sets with
  `plaintext.ablagen.lokal.basis` (no `..`, no symlink leading outside, atomic writes). Under *Root → Sidecars →
  Speicher-Ablagen* the new type only asks for the sub-folder below that base - never an absolute path, so an admin
  cannot read the server's file system through it. Without the property the type is off (greyed out in the form,
  rejected by `set_speicher_ablage`). Non-breaking: existing NEXTCLOUD/GIT stores are unchanged; apps without
  `plaintext-admin-sidecars` can use `LokaleDateiAblage` directly behind their own `DateiAblagenRegister`.

### Removed
- **pt:tableSettings: Gesamtbreite und Zielspaltenbreite samt Java** (Karte 2160). Der Reiter «Breiten» war seit
  Runde 7 (3.31.0) ohne Bedienelemente; jetzt sind auch die Felder `TableState.totalWidth`/`targetColumnWidth`,
  `TableColumnProfile.totalWidth`/`targetColumnWidth` und die `FesterStand`-Komponente `totalWidth` weg, ebenso
  `getGesamtBreite`/`getZielSpaltenBreite` (jeweils mit Setter und Change-Listener), `isBreiteAbweichend`,
  `getBreitenKnopfText`, `breitenKnopfGedrueckt`, `breiteAufSpaltenVerteilen`, `resetColumnWidths`,
  `onSpaltenbreiteGemeldet`, `TableKomponenten.verteilen` und `zuBreite`. **Nicht** entfernt: `getTabellenBreite`,
  `spaltenSumme`, `widthStyle`, `breite` — die Summen-basierte Tabellenbreite bleibt (gebunden u.a. von
  `useradmin.xhtml` und guild). Breaking für Aufrufer der gelöschten Methoden (guild nutzt nur
  `resetColumnWidths` in einem Test; Inventar in eigenen Tests — Bumps passen mit an). Daten bleiben kompatibel:
  alte Stände mit den Feldern überliest die Ablage dank `ignoreUnknown` auf allen drei Typen (Test mit echten
  Alt-Feldern auf Stand-, Profil- und FesterStand-Ebene).

### Changed
- **pt:tableSettings: Modus wird nie gespeichert, Verbreitern-Griff haengt immer** (Karte 2160, Daniel 15.11.).
  Der Dreifach-Modus-Knopf startet je Anmeldung neutral mit «Anpassen» und rotiert nur noch sitzungsintern —
  `TableState.moveEnabled`/`resizeEnabled` sind entfernt (alte Stände/Profile mit den Feldern laden weiter über
  `ignoreUnknown`). `isGroesseAendernAktiv()` liefert jetzt `mitBreiten`: das Resize-Viereck im Spaltenkopf ist auf
  jeder Seite mit Breiten dauerhaft sichtbar (Daniel: «wird aktuell gar nicht angezeigt — fixen») und das Ziehen
  jederzeit möglich; nur das Verschieben der Köpfe hängt noch am Modus «Verschieben». Im Panel steht der Modus-Knopf
  zuoberst über die volle Breite, mit einem Trennstrich vor der Profilzeile, und `modusWechseln` schreibt nichts
  in den Stand (Playwright prüft den Neustart mit «Anpassen»).

### Fixed
- **pt:tableSettings: Wrap-Binding request-gebunden (JSF1104, session-scoped Beans)** (Karte 2097). `TableSettings`
  kept the wrap component bound via `binding="#{anzeige.reihenfolgeZiel}"` in a field; in a session-scoped backing
  bean the getter returned the component of the PREVIOUS request and JSF re-attached it with its children (JSF1104
  in development, «create profile» only on the second click, buttons/grips missing after a mode switch). The
  component now lives in `FacesContext.getAttributes()` under a per-instance key; without a FacesContext the getter
  returns `null`. Tag unchanged.

### Changed
- **`pt:tableSettings` Runde 7** (Karte 1853): the «Breiten» tab is gone (widths are dragged in Resize mode;
  the click-to-target-width on the header square went with it). New in the View tab: «save current layout» keeps
  widths, total width and column order (`TableState.festerStand`, also stored in the profile); a double-click on
  the mode button restores exactly that layout. Mode label «Adjust»/«Anpassen» (outline in that mode, filled in
  Reorder/Resize), real icons for Reorder/Resize, and header grips per mode again - `table-settings.js` looked
  for the mode row inside the wrap, where it has not been since Runde 5. Script and stylesheet now load even
  without `mitBreiten`. The wrap attribute `data-pt-remote` is replaced by `data-pt-breiten`.
- **`ch.plaintext.boot.table` lives only in `plaintext-root-tablesettings`** (Karte 2086). Until now the package was
  compiled twice (into `plaintext-root-common` and into the standalone `plaintext-root-tablesettings`, which also
  picked up `FacesMessages` and `StabileApi` through the source path). `plaintext-root-common` now depends on
  `plaintext-root-tablesettings`; class names and packages are unchanged. The arch rule `modulgrenze` counts
  `plaintext-root-tablesettings` as a base module like root-common. **Consumers with `root-common-api` allowlist
  entries pointing at `ch.plaintext.boot.table.*`** (guild: 9 lines) must delete them on the bump - the rule no
  longer sees those edges as root-common, and the orphan check fails otherwise.
- **The shipped table store is an AutoConfiguration** (Karte 2086): `UserPreferenceTableStateStore` moved to
  `ch.plaintext.boot.tablestore` and is registered by `TableStateStoreAutoConfiguration` only when the app has no
  `TableStateStore` bean of its own (`@ConditionalOnMissingBean`) - an own bean replaces it without property,
  exclude or `@Primary`. User and tenant come from the new `TableStateOwner` bean (backed by `PlaintextSecurity`).

### Added
- **`TableSettings` covers what the inventory app needs** (Karte 2086): `PagingVorgabe` (paginator top/bottom/
  both/off as page default), `displayPriority`/`prioAmEnde`, `pageValue`/`pageFlag`/`setPageValue` (stored in
  `TableState.pageState` and in profiles), `setSpaltenBedingung` (`SpalteGerendert`), `setNachProfilwechsel`
  (`NachProfilwechsel`), `neuAufsetzen`, `TableColumn.listenLabel`/`waehlbar`/`verschiebbar` with the factories
  `ausBlock`, `blockPlatzhalter`, `knopfSpalte`, and `TableState.expandedRows` (`expand`/`collapse`/`isExpanded`).
  All additive; existing constructors and pages behave as before.

## [3.0.0] - 2026-11-08

### Changed
- **Version cut to 3.0.0 with the end of v1** (Karte 1621, Daniel's decision). `plaintext-root`
  (v1) is archived read-only; this repository is now the one and only root development line.
  Releases continue as `3.x` under groupId `ch.plaintext.v2` (GitHub Packages + Reposilite
  `ch/plaintext/v2/` + the `plaintext-mvn` git mirror). The version arithmetic in
  `scripts/release.sh` releases the POM version exactly when its major is ahead of the highest
  `v2-` tag (the cut), otherwise highest-tag-plus-one-minor; after every release the next
  SNAPSHOT version is committed (`[skip ci]`).
- **The v1→v2 sync machinery is dismantled** (Karte 1621): `v2/sync.sh`, `v2/transformation.sh`,
  `v2/umbenennen.sh`, `v2/transformation.patch`, the nightly sync schedule and the
  `v2-abgleich-agent` cron are gone. `release.sh`, `purge.py` and the loader probe live in
  `scripts/` now and are maintained directly. Renovate is re-enabled; the `koordinaten` CI step
  guards the reactor against stray `ch.plaintext` groupIds. Details: `docs/v2/README.md`.

### Removed
- **`PlaintextSecWrapper` and `PlaintextAuthentication` (`plaintext-root-common`) are gone** (Karte 1615). root
  never had an implementation of `PlaintextAuthentication`, so the wrapper returned `null` from `getUser()` (the
  fwtool adfliste NPE, Karte 1614) and `true` from `hasRole()` for every caller. **Breaking** for code that still
  references either type; the only consumer, plaintext-fwtool, moved off it in fwtool#131. Use
  `PlaintextSecurityHolder` (mandate, user, authentication) or an injected `PlaintextSecurity` (`ifGranted`) instead.
  No new arch rule: the existing `root-common-api` rule already forbids non-`@StabileApi` types for other repos.
- **The "Laufzeit-Module (Konfig im PV)" section of `module.html` is gone** (Karte 1612, from Karte 1515), with
  `LaufzeitModuleBackingBean` and `LaufzeitModuleService`. It wrote `module/module.yaml`, which the `huelle/start.sh`
  of app, guild, schuetu and iot rewrites from the app jar on every start, and which the loader ignores once
  `module/auswahl.yaml` exists (demo); the audit log of all four PROD instances has no `LAUFZEIT_MODULE_*` entry.
  Its replacement is `modulauswahl.html` (Karte 1608, behind `plaintext.module.auswahl=true`). The rest of
  `module.html` (switching modules, interfaces, clearing data) and the loader's `module.yaml` path are unchanged.
- **`modulauswahl.html` moved to the Root menu and is ROOT-only** (Karte 1612, Daniel). It was under Admin with a
  read-only view for ADMIN; now menu `parent = "Root"`, `roles = {"ROOT"}`, and `ModulAuswahlService.ansicht()` refuses
  ADMIN. The saved version of a module stays selectable when no registry offers it (before, the page preselected the
  first option, so "Auswahl speichern" during a registry outage silently switched to `latest`).

### Changed
- **`plaintext-admin-requirements` no longer ships `AutoConfiguration.imports`** (Karte 1520). The module is not
  part of `plaintext-root-webapp`; in the shell it is loaded by the module loader, which refuses any module jar
  with an imports file ("Module haengen sich nicht in den Spring-Start"), so plaintext-app could not move to the
  shell. `AnforderungenModuleConfiguration` stays (still `@AutoConfiguration`) and is picked up by the
  `ch.plaintext` component scan of the shell and of plaintext-app; an application that does not scan
  `ch.plaintext` enables it with `@ImportAutoConfiguration`. Same pattern as plaintext-app#1136 (drawio,
  praesentation). No consumer other than plaintext-app declares the module.
- **`scripts/release-vollstaendig.sh` counts again in CI and fails closed** (Karte 1603). The Woodpecker step
  `vollstaendigkeit` had never counted a file in v1 or v2: `printf | grep -q '</parent>'` under `pipefail` lost to
  SIGPIPE in the CI image (200 of 200 runs, 0 of 200 locally), the root artifactId fell back to
  `spring-boot-starter-parent`, the probe got 404 and the script exited 0 with "kein Befund". The check is now a bash
  pattern match (as in `release-nachliefern.sh`), and "not assessable" (probe not 200, unclear answers, no version,
  GitHub requested but not countable) is exit 3 instead of 0; `--letzte` counts it as a failure. Self-test cases 5-9.
- **`scripts/release-vollstaendig.sh` keeps `GITHUB_TOKEN` off the command line** (Karte 1602). With
  `PRUEFE_GITHUB=1` the Authorization header reaches curl only through a `--config` file in `/dev/shm`
  (directory 0700, file 0600, shredded on exit) instead of `-H`, so it no longer shows up in `ps`. Output and exit
  codes are unchanged. New self-test `scripts/test-release-vollstaendig.sh` (mock server and curl).
- **`scripts/release-nachliefern.sh` works for plaintext-root-v2 too** (Karte 1596). groupId and path come from the
  tagged `pom.xml` instead of a fixed `ch/plaintext`, `TAG_PRAEFIX` selects prefixed tags (`v2-<version>`), and the
  rounds "measure, upload, build" plus the check against both repositories moved from `./build nachliefern` into
  `release-nachliefern.sh --runden` (no behaviour change for root). Tokens no longer appear in any curl command
  line (`ps`): they are passed via `--config` files in `/dev/shm` that are shredded on exit. New self-test
  `scripts/test-release-nachliefern.sh` (mock server, curl and mvn).
- **Release upload hardened against hung and aborted uploads** (Karte 1563). Runs 634 and 641 (22 October 2026)
  each stalled 46 minutes on one `PUT` to GitHub Packages and died with `Read timed out`, leaving 1.789.0 and
  1.790.0 half published in both repositories and `master` without the next SNAPSHOT commit. The release step
  now sets `aether.transport.http.requestTimeout=300000` and explicit `retryHandler.count=3`/`interval=5000`
  (Resolver 2.0.24 names, as shipped with Maven 3.10.0; the 1.9.x `aether.connector.*` keys are no longer read),
  and a red `./build release` is followed by `./build nachliefern`: `scripts/release-nachliefern.sh` probes every
  file of every built module in both repositories and uploads only what is missing (a 409 on a file the probe did
  not see is an error, not swallowed), `mvn clean deploy -pl` builds the modules the reactor never reached,
  `release-vollstaendig.sh` verifies both repositories, then plaintext-mvn is mirrored and the SNAPSHOT commit is
  made as `do_release` would have. Neither `deployAtEnd` nor `retryFailedDeploymentCount` is used: both re-upload
  files that are already there and run into the same 409. The half releases 1.789.0 and 1.790.0 are not reused;
  1.791.0 went out complete on 23 October 2026 (run 645) still without this fix, so the first release carrying it
  is 1.792.0.

### Fixed
- **`plaintext-root-files`: link expiry on the same day as the store** (Karte 1559). `FilesService` computed the
  last valid day of a share link in `Europe/Zurich`, the `LinkTokenStore` checks it against the JVM default zone.
  Between midnight in Zurich and midnight UTC the two disagreed by a day, so `FilesServiceTest` failed in the
  release build of 1.786.0 (22:49 UTC) and left that release without `plaintext-root-files` and
  `plaintext-admin-requirements`. Both now count days in the JVM default zone, as Draw.io and Diashow links do.

### Added
- **`plaintext-root-archtests` run in a module repository** (Karte 1604). A repository of a few modules without a
  webapp (template `plaintext-modul-vorlage`) sets `-Dplaintext.archtests.modul-repo=true` in Surefire
  `<systemPropertyVariables>`. Then the lower bounds measured on the six app reactors become "at least one", the two
  empty-should ArchUnit rules (raw `@Scheduled`, cron prototype) accept an empty set, and the four classes that need
  a whole application (`MethodSecurityEnabledTest`, `SecurityAllowlistGuardTest`, `PageGuardZuordnungTest`,
  `PlaintextRootTemplateDriftTest`, now `@Tag("nur-app")`) skip themselves with a reason. Measured in the template:
  before 22 of 35 classes red, after 0 red, 4 skipped. Without the switch nothing changes; in a reactor that ships a
  `src/main/resources/application.yml` the switch is red instead of active, so an app cannot lower its own bounds.
  `McpToolParamVertragTest` no longer asks for `@McpToolParam` when no tool has a parameter at all.
- **UI 2 foundation** (Karte 1548, the five UI principles decided on 15.10.2026). All additive; existing pages look
  the same after the bump. New file `plaintext-layout/css/layout.css`, loaded by the template after
  `layout-light/dark.css`: tokens for four colour roles (`--pt-flaeche*`, `--pt-text*`, `--pt-akzent*`,
  `--pt-status-{ok,warnung,fehler,info}*`), four spacing steps (`--pt-abstand-1..4`), `--pt-radius` and one font
  in three sizes (`--pt-schrift-{klein,normal,gross}`); dark as a second variable set in the same file. New tags:
  `pt:seitenkopf` (title left, one main action right, rare actions in a «⋯» menu), `pt:tabelle` (= `pt:table`
  with paginator only from page 2, German empty state with a way out via `leerText`/`leerWeg`, rows as cards
  below 640px; columns the card does not need get `colClass="pt-mobil-aus"`), `pt:chip` (status as a quiet chip)
  and `pt:filter` (filters behind a button on the phone, behaviour in `js/ui-grundlage.js`). `pt:table` gets the
  optional attributes `paginatorAlwaysVisible`, `leerText`, `leerWeg`, `leerIcon` (unset = unchanged).
  Living reference: `/styleguide.html` (Admin → Styleguide, ADMIN/ROOT). Screenshots in `docs/ui/1548/`.
- **`PlaintextUiGrundlageLinterTest`** in `plaintext-root-archtests` (Karte 1548): XHTML without `style="`,
  without its own `p:growl`, every `h:form` with `_csrf`; the existing state is frozen per file in
  `plaintext-ui-bestand.txt` at the reactor root and may only shrink. Enforced in root; in consumers it only
  reports (default `report`) until they write their own baseline with
  `-Dplaintext.arch.ui-grundlage=bestand-schreiben` and set `enforce`.
- **Personal file store `plaintext-root-files`** (Karte 1559, ported from the Inventar): every user uploads, lists,
  downloads and deletes their own files under `files/<user>/<name>`; a file lives `plaintext.files.frist` (default
  21 days) after its last change, uploading the same name again replaces it and restarts the period. Share links
  without login at `GET /nosec/files/{token}` (address as in the Inventar) through the `LinkTokenStore` (art
  `files`), with expiry, purpose and call counter; they die with the file. Page `files/ablage.html` (menu
  `moduleId = files`), REST `/files/api/*` in the format of the Draw.io store widget, MCP tools `list_files`,
  `get_file`, `save_file`, `create_file_link` (optional identity question `plaintext.files.mcp-identitaet`). New port
  `ch.plaintext.files.DateiSpeicher` in `plaintext-root-interfaces` (`upload`, `download`, `exists`, `list`,
  `delete`, flag `raeumtSelbstAuf`); default file system under `plaintext.files.verzeichnis`, replaced by any own
  bean. Without `raeumtSelbstAuf` the cron `FilesAufraeumen` deletes expired files. **Not** in the
  `plaintext-root-webapp` aggregate: an application adds the dependency, and on that bump raises
  `mindestens.werkzeuge` in its `mcp-scope-vertrag.properties` by 4. New module, additive.
- **One token-link store for Draw.io, slide shows and Files** (Karte 1559): port `ch.plaintext.linktoken.LinkTokenStore`
  in `plaintext-root-interfaces` (`anlegen`, `finde`, `liste`, `widerrufe`, `widerrufeFuer`, `zieheUm`, `aufgerufen`)
  with `LinkToken`, `LinkTokenAntrag`, `LinkRecht` (`lesen`/`schreiben`). Default `JpaLinkTokenStore` in
  `plaintext-root-freigabe`, registered `@ConditionalOnMissingBean`, so an application with its own store (Inventar:
  config list) replaces it with one bean. It shares the table `freigabe_link` (token only as SHA-256, same expiry and
  call counter): Flyway `V1792612327` makes `objekt_id` optional and adds `schluessel` and `besitzer`.
  `FreigabeLinkService` ignores rows with a `schluessel`, so a store token never opens a `FreigabeQuelle`. Additive;
  consumers only run the migration.
- **Claude API for every module** (Karte 1560): contract `ch.plaintext.claude.ClaudeClient` in
  `plaintext-root-interfaces` (`frage(ClaudeAnfrage)`, `frage(quelle, prompt)`, `isKonfiguriert()`, errors as
  `ClaudeException` with `Art` and `retryAfter`), implemented by the new module `plaintext-admin-claude` (comes with
  `plaintext-root-webapp`, can be opted out). JDK `HttpClient`, no SDK; retries 429/529 twice. Properties
  `plaintext.claude.api-key` (e.g. `vault:anthropic.api-key`), `admin-key` (optional, for costs), `default-model`
  (`claude-sonnet-5-5`), `base-url`. Without a key the bean exists and reports "not configured". Consumption per
  day, calling module and model in the new table `claude_nutzung` (no tenant: the key is per installation). ROOT
  page *Root → Claude API* (`claude-api.html`, in `ROOT_ONLY_PAGES`): connection check, models, organisation,
  rate-limit headroom, own consumption, test question, costs via the Admin API cost report. The remaining credit
  cannot be read through the API — the page says so.
- **Share links from module code** (Karte 1498): contract `ch.plaintext.freigabe.FreigabeLinks` in
  `plaintext-root-interfaces` (`erzeugeAdresse` with days, `erzeugeAdresseBis` with a fixed last day set by the
  module, `widerrufeAlle`), implemented by `FreigabeLinkService` with the same tenant and `darfFreigeben` checks.
  Modules no longer need a compile dependency on `plaintext-root-freigabe` (app: drop the allowlist exception for
  `WikiFreigabeLinks`). Additive, nothing breaks.
- **`MailSender` is a contract of the shell** (Karte 1504): `ch.plaintext.mailversand.MailSender`, `MailAccountRef`,
  `MailAttachment` in `plaintext-root-interfaces`, `AutomatischerVersand` in `plaintext-root-common`. New package on
  purpose: app still has `ch.plaintext.mail.*` and switches in its own PR. Helper code from app-interfaces now in
  `plaintext-root-common` under the same names (`@StabileApi`): `Auswertungszeitraum`, `AbstractHoehenService`,
  `ILatLon`, `McpLiterale`, `AbstractGcmPasswordCipher`, `Telefonnummern` — app deletes its copies on the bump.
- **Share links without login, for every module** (Karte 1476): new module `plaintext-root-freigabe` (comes with
  `plaintext-root-webapp`). A module registers a `FreigabeQuelle` (`plaintext-root-interfaces`, package
  `ch.plaintext.freigabe`: `typ`, `darfFreigeben`, `zeige`, optional `schreibe`); root handles the token (24 bytes
  `SecureRandom`, only the SHA-256 is stored), right `r` or `rw`, expiry, revocation, call counter and an optional
  part (stored with the link, not in the address). `GET /nosec/freigabe/{token}` only renders, `POST` only with an
  `rw` link (`r` → 403); unknown, expired and revoked all answer 404. The module runs with an empty
  SecurityContext, so the token is the only credential (no CSRF surface under `/nosec`). Default CSP
  `FreigabeInhalt.STRENG` with `sandbox`, `no-store`, `no-referrer`, `noindex`. Management through the tag
  `pt:freigabeLinks typ objektId teil`, the page *Admin → Freigabe-Links* and the MCP tools
  `erstelle_freigabe_link`, `list_freigabe_links`, `widerrufe_freigabe_link` (consumers: raise
  `mindestens.werkzeuge` in `mcp-scope-vertrag.properties` by 3 on the bump). Flyway `V1791641837` (table
  `freigabe_link`). Without a registered `FreigabeQuelle` every address answers 404.
- **Folder management in `DateiAblage` and `pt:dateiAblage`** (Karte 1475). The interface gets `legeOrdnerAn`,
  `verschiebe` (move or rename a file or folder; target must not exist or lie inside the source) and
  `loescheOrdner(pfad, rekursiv)` (non-empty without `rekursiv` → `DirectoryNotEmptyException`). Nextcloud uses
  MKCOL/MOVE (`Overwrite: F`)/DELETE; Git makes one commit per operation and keeps an otherwise empty folder with a
  hidden `.gitkeep` (moving or deleting the last file of a folder without it removes the folder, Git has no empty
  folders). **Breaking for own implementations of `DateiAblage`** (none outside root). `AblageAuswahl` offers
  `legeOrdnerAn`, `verschiebe`, `loesche` with server-side write check; the tag shows them only with
  `ordnerVerwaltung="true"` (default off) and write right; a non-empty folder is deleted only with the
  explicit tick «Mit gesamtem Inhalt löschen».
- `AblageAuswahl` and `AblageEinsatz` are now `@StabileApi` (Karte 1475): the draw.io module in app uses both;
  the constructor `AblageAuswahl(AblageEinsatz)` is unchanged, folder management stays off unless the tag enables it.
- **`pt:dateiAblage`, a reusable UI for the file stores** (Karte 1440), tag file in `plaintext-root-template`,
  Java side `ch.plaintext.boot.ablage.AblageAuswahl` in `plaintext-root-common`: choose a store (only those the
  user may read), browse folders below a fixed root, open, download, upload and save. Each place of use passes an
  `AblageEinsatz`: stores with read and write roles (`*` = every configured store), root folder, allowed file
  types (required as soon as writing is allowed) and a size limit. Rights, names, types and size are checked
  server side on every access; names are single segments, so nothing leaves the root; downloads are always
  `attachment` with `application/octet-stream`. Try it under Root → Ablage ausprobieren (ROOT only, folder
  `ablage-demo/<mandat>`).
- **`@ModulApi` and `@ModulApiUmsetzung`** (Karte 1422, Daniel 04.10.2026), in
  `plaintext-root-interfaces` (`ch.plaintext.modules`). `@ModulApi(art = SCHNITTSTELLE | DTO,
  stabilitaet = STABIL | NEU | VERALTET, seit, ersatz)` marks a contract other modules may use; a DTO's
  name must start with `I`. `@ModulApiUmsetzung(beschreibung, seiteneffekte = KEINE | INTERN | AUSSEN,
  hinweise, beispiele)` describes how an implementation behaves, on the class and optionally on methods.
- **The interface catalog runs in every module.** The parent now puts `plaintext-root-katalog` in front
  of Lombok in `annotationProcessorPaths` and passes `-Aplaintext.katalog.modul=${project.artifactId}`.
  Outside `*-interfaces` it records only `@ModulApi` interfaces and `@ModulApiUmsetzung` descriptions and
  writes no file when there are none; in `*-interfaces` it still records every public interface.
  `SchnittstellenKatalog` and the MCP tools show art, stability, origin and the implementation's
  description next to each implementer. **Consumer impact:** a module that declares its own
  `annotationProcessorPaths` must use `combine.self="override"` with the catalog before Lombok, or it
  loses the catalog (Maven merges these lists by position). Catalogs written by older processors stay
  readable. Test sources get no catalog (`default-testCompile` without the module option).
- **Module page shows the interfaces** (Karte 1422): search, filter by kind, expandable rows with
  methods, "Genutzt von" (required/optional) and the implementers with their `@ModulApiUmsetzung`.
- **MCP `analysiere_module` and `bauplan`** (Karte 1422): who provides, implements and uses which
  interface in the running version (from the beans' injection points), what breaks when a module is
  left out, and for a question the matching interfaces, MCP tools, sidecar capabilities and gaps.
  `get_modul_schnittstelle` adds `genutztVon`. ADMIN/ROOT only, like the existing catalog tools.
- **`PlaintextModulApiVertragTest`** (shared rule, Karte 1422): a DTO interface is named `I…`, every
  implementation of a `SCHNITTSTELLE` carries `@ModulApiUmsetzung`, and its texts contain no secrets
  or internal addresses. Records may be DTOs and keep their name; `ERWEITERUNG` marks framework
  extension points whose implementations need no description.
- **root's own contracts are marked** (Karte 1422, Etappe B): in `plaintext-root-interfaces` 21 services
  carry `@ModulApi(art = SCHNITTSTELLE)`, 8 extension points `ERWEITERUNG` (`PlaintextCron`,
  `ModuleDescriptor`, `DashboardTileDataProvider`, `SearchProvider`, `DeepLinkTarget`,
  `MenuVisibilityProvider`, `PlaintextBusSubscriber`, `StoreBacked`) and 2 DTOs; the 19 root
  implementations carry `@ModulApiUmsetzung`. `MenuItem`, `TileItem` and `SearchHit` stay unmarked
  until they are renamed with their consumers. **Consumer impact:** a consumer class that implements one
  of the 21 services (e.g. `PlaintextSecurity`, `SystemMailSender`, `DateiAblage`) fails
  `PlaintextModulApiVertragTest` until it carries `@ModulApiUmsetzung` — add it with the bump.

### Changed
- **PrimeFaces 15.0.18 → 16.0.1** (Karte 1511, analysis Karte 1507; first cut of the family). **Breaking for
  consumers** — on the bump:
  1. **Drop `<classifier>jakarta</classifier>`** from every `org.primefaces:primefaces` (and
     `primefaces-extensions`) dependency. PF 16 is Jakarta-only and publishes no `-jakarta` jar; a leftover
     classifier fails the build with `Could not find artifact org.primefaces:primefaces:jar:jakarta:16.0.1`.
     The root parent now manages `primefaces`, `primefaces-extensions` and `primefaces-themes` without classifier
     and excludes the `jakarta` jars that JoinFaces 6.1.x's `primefaces-spring-boot-starter` (6.1.2: BOM on PF 15.0.19) still pulls. A
     consumer that declares the starter **with its own `<exclusions>`** does not inherit those exclusions (Maven
     applies managed exclusions only when a dependency has none) and must repeat the two
     (`org.primefaces:primefaces`, `org.primefaces.extensions:primefaces-extensions`). A consumer page using
     `pe:` needs an explicit `primefaces-extensions` dependency unless it gets it through
     `plaintext-admin-apitoken`.
  2. **Replace `p:separator` with `p:divider`** — the tag is gone in PF 16 and Facelets fails the page. A
     vertical separator in a toolbar becomes `<p:divider layout="vertical"/>`.
  3. **Dialog CSS on `.ui-dialog-box`**: PF 16 renders `.ui-dialog` as the full-viewport scroll layer and
     `.ui-dialog-box` as the visible box. Own CSS that sets width, height, shadow or flex on `.ui-dialog` must
     move to `.ui-dialog .ui-dialog-box`. Root's `mobile-responsive.css` and the `primefaces-plaintext` theme
     are converted (dialog rules taken over from saga-blue 16.0.1); the `[aria-hidden="false"]` display
     workaround is gone.
  4. `p:selectOneButton` renders its text as `label.ui-button-text` instead of `span`; selectors on
     `span.ui-button-text` need adjusting (none in root).
  5. `p:accordionPanel activeIndex` is deprecated in PF 16, use `active` (none in root).
  6. **The EL functions `p:ifGranted`, `p:ifAllGranted`, `p:ifAnyGranted`, `p:ifNoneGranted`, `p:remoteUser`,
     `p:userPrincipal` are gone** — a page using one fails with `Function [p:ifGranted] not found` (HTTP 500).
     Root's `topbar.xhtml` now calls `facesContext.externalContext.isUserInRole('ROLE_…')`, which is what
     `p:ifGranted` did internally.
  7. Attributes removed in PF 16 (none used in root; grep in consumers): `p:dataExporter exporter`,
     `p:autoComplete effect/effectDuration`, `p:button onchange/readonly`, `p:calendar showLongMonthNames`,
     `p:dataTable initMode`, `p:fileUpload validateContentType/virusScan`, `p:graphicImage url`,
     `collectionType` on `p:selectCheckboxMenu`/`p:selectManyCheckbox`/`p:selectManyMenu`,
     `p:selectOneMenu inputmode`, `p:timeline timeChangeable`, `p:tree sourceFilterPlaceholder`,
     `p:treeTable touchable`, `p:chip removeIconClass`, `p:confirmPopup showEffect/hideEffect`.
  Renovate keeps blocking PrimeFaces majors until the last application is on 16; that rule goes with the last
  app PR.
- **Three colour variants instead of ten** (Karte 1548): green (default for new users), blue (fallback for unknown
  names) and orange (the warm side). Users with a removed variant get the nearest one by hue — turquoise/purple →
  blue, avocado/lime → green, red/crimson/yellow → orange — written back to their preferences on the next load
  (`ThemeColorProvider.VARIANTEN`/`RUECKFALL`, also for the colour cookie, the REST endpoint and the login page).
  Custom colours stay. Visible for those users: their accent colour changes once.
- `pt:colAmount` cells carry `.pt-zahl` (`font-variant-numeric: tabular-nums`) — digits equally wide, alignment
  unchanged.
- **Contracts live with their provider** (Karte 1504, decisions in Karte 1502). New ArchUnit rule `vertragsort`
  (`PlaintextVertragsortTest`): an interface implemented only in another module and not used in its own belongs in
  that provider's `<modul>-api` jar; root's shell (`plaintext-root-interfaces` + platform layer) is exempt.
  `modulgrenze` no longer frees every `-interfaces` module: allowed targets are `-api` modules, root-interfaces and
  the frozen `plaintext-app-interfaces`. **Consumers on the bump:** freeze the current `vertragsort` hits in
  `plaintext-arch-allowlist.txt` (the failure message prints the lines).
- **Removed dead interfaces** `TileRegistry` (with `TileItem`), `apitoken.IApiErrorResponse`,
  `sessions.ISessionAuditService` — no consumer in any repository; `TileRegistryImpl` is gone with them.
- **All watch pages of root on the mobile framework** (Karte 1387, Daniel 01.10.2026: «bitte alles
  umstellen»). `WatchHomePage` (tiles from `WatchWidget`) and `WatchTestPage` (page switches plus a
  gallery of the building blocks) implement `MobilWatchPage`; `home.xhtml`, `elemente.xhtml`,
  `WatchHomeBean`, `WatchUebersichtBean` and `WatchElementeBean` are gone. New blocks in
  `MobilSeite`, each once: `Kacheln`, `Aktion` (large button with a running time that keeps counting
  in the browser and small side buttons), `Schalter`, chosen state of a `Knopf`, `Eintrag` with
  leading column, line below and editable fields (`Aenderung`/`Feld`, saved on change, handed to
  `MobilWatchPage.handle(aktion, wert, felder)` as `f-<name>` only). `MobilAltadressenFilter`
  redirects the old `/watch/<id>.html|.xhtml` of every migrated page to `/watch/m/<id>`.
  `mobil.js` stays under 5 KB. **Consumer impact:** the root pages move to `/watch/m/home` and
  `/watch/m/elemente` (old addresses redirect); the page-guard aliases `watch/home` and
  `watch/elemente` are removed. The Facelet frame (`frame.xhtml`, `WatchFrameBean`, `w:aktion`)
  stays for modules that still ship a Facelet watch page (guild with an older
  `plaintext-z-kalenderhost`). A module page without editable fields needs no change.
- **Watch tiles at phone width** (Karte 1387): three tiles per row only from 481 px; below, two.
  Measured at 390 px, three columns of ~105 px could not hold a four-character figure at 2.8rem
  and the home screen scrolled sideways (row 382 px in a 332 px card). Same rule as the Facelet
  home had; the font size is unchanged.

### Added
- **Mobile framework for watch/phone pages** (Karte 1355, prototype). A module describes a page
  (`MobilWatchPage.beschreibe()`: figure, buttons, list, note) and handles its actions
  (`handle(aktion, wert)`); `MobilSeitenController` renders plain HTML under `/watch/m/{id}` with
  `watch.css` and one script (`mobil.js`, under 5 KB), and runs actions as `fetch` without a page
  reload (no-JavaScript fallback: POST/303). Same registry, rotation, visibility, phone-link
  confinement and CSRF as the Facelet pages; no inline script. `WatchPageRegistry.uebersicht()`
  now holds the overview rule that `WatchFrameBean` had. **Consumer impact:** none until a page
  implements `MobilWatchPage`.

### Security
- **Security audit part B hardenings** (Karte 1360, 30 September 2026).
  - Requirements module: every by-id path is tenant-scoped (`anforderungdetail`/`claudesummary`/
    `howtodetail` `?id=`, REST `/nosec/api/claude/howtos`, `/anforderung/{id}/howtos`, `ack`,
    `ack/{nr}/status`, `summary`, howto and constraint-template lookups in the prompt context). A
    foreign id reads as "not found".
  - MCP `set_secret` with backend `VAULTWARDEN` and `set_secret_backend` now require the role
    **ROOT** (the vault belongs to the whole instance; the HashiCorp URL is called from the
    container). LOCAL_DB/HASHICORP secrets stay available to ADMIN. **Consumer impact:** none for
    instances whose admins also hold `root`; an ADMIN-only token gets `FEHLER: … erfordert die Rolle ROOT`.
  - Faces pages: `plaintext-defaults.yml` sets `joinfaces.primefaces.csp-policy` to
    `base-uri 'self'; object-src 'none'; frame-ancestors 'self'; script-src 'self'` (PrimeFaces
    appends the nonce). Deliberately without `default-src`/`form-action` — see the comment there.
  - Claude summary: rendered markdown goes through DOMPurify 3.4.16 (local) before `innerHTML`;
    without DOMPurify the page shows plain text.
  - `plaintext.mcp.bearer-filter.validation` defaults to `DATABASE` (was `JWT`). API JWTs carry
    `iss` (`plaintext.jwt.issuer`, else `plaintext.baseurl`); a token with a foreign `iss` is
    rejected, tokens without `iss` stay valid.
  - Removed the unused `CardDavHttpFirewall` (a `DefaultHttpFirewall`), the entity editor no longer
    logs field values at DEBUG, ADR 0002 corrected (there is no Hibernate tenant filter).

### Fixed
- **User preferences belonged to `anonymousUser` instead of the person** (Karte 1336, 29 September
  2026). `UserPreferencesBackingBean` is session-scoped and was created on the login page already
  (`#{i18n.t(...)}` asks it for the language), i.e. for `anonymousUser`; the session survives the
  login (`ChangeSessionIdAuthenticationStrategy`), so every user who came through the login page
  wrote theme, language and table states into the one shared record `anonymousUser`. The bean
  now checks the signed-in name on every access and loads that person's record when it changes;
  without a sign-in it keeps an in-memory state that is never saved. Found by the new
  `TabellenstandZweiBenutzerPlaywrightIT` (two users, useradmin column selection).
  **Consumer impact:** settings stored so far under `anonymousUser` are no longer read; every
  user starts from their own record (or the defaults). The old record stays in the table.

### Added
- **Start page edit mode** (Karte 1351). A button "Anpassen" on `index.xhtml` opens an edit mode:
  hide and show tiles, order them by drag and drop (HTML5, in `js/dashboard.js`, no inline
  handlers) or with arrow buttons (touch, keyboard), switch each tile between half and full row,
  "Speichern", "Abbrechen", "Standard wiederherstellen". Stored per person and tenant in the new
  `UserPreference.startseiten` (JSON, same store as the table states — no migration).
  Rights are unchanged: the arrangement only orders what `TileItemImpl.isOn()` permits; a stored
  or submitted id without the right is dropped. Hidden tiles are not enriched
  (`DashboardTileModelBuilder.buildTiles(Predicate)`). New `DashboardTileData.hidden/halfWidth`.
  **Consumer impact:** the grid is now two columns (half tile = one column) instead of
  `auto-fill minmax(300px)`, i.e. two tiles per row by default instead of three or four; below
  768 px one per row. Every tile starts half-width and visible; new tiles are appended.
- **Table sorting stored per person** (Karte 1346). `TableState` and every profile carry a new
  field `sortBy` (list of `TableSort{column, field, descending}` in priority order; `null` = the
  page default, i.e. the behaviour so far). Multi-column sorting (`sortMode="multiple"`, the
  PrimeFaces 15 default) is kept with its priority. It takes effect when the page binds
  `sortBy="#{…anzeige.sortMeta}"` and `<p:ajax event="sort" listener="#{…anzeige.onSort}"/>` on
  its `p:dataTable` — like widths, visibility and paginator. Columns are mapped by header text
  (like resize), falling back to the sort field when it is itself a column key. Only entries whose
  column is visible and whose field the rendered table really has are handed to PrimeFaces, which
  otherwise throws `FacesException: No column with field …` (HTTP 500) on every page load.
  Applying a profile resets the table's sort map so the profile's sorting shows at once.
  `useradmin.xhtml` binds it (new `TabellenSortierungZweiBenutzerPlaywrightIT`).
  **Consumer impact:** none without the two bindings; older roots ignore the new field.

- **`pt:tableSettings`: paginator top/bottom, rows per page, one handle per column header**
  (Karte 1336). Two checkboxes switch the paginator above and below the table; "Zeilen pro Seite"
  offers 20 to 3000 (new: 250, 1000, 2000, 3000 plus the page default). Both are stored in
  `TableState` and in every profile (`paginatorTop`, `paginatorBottom`, `rowsPerPage`; `null` =
  previous behaviour). They take effect when the page binds `paginator`, `paginatorPosition`,
  `rows`, `rowsPerPageTemplate` and `<p:ajax event="page">` to the `TableSettings` object — the
  same way as widths and visibility; the page default comes from the new constructor
  `TableSettings(page, mitBreiten, vorgabeZeilen)`. In the column header the drag handle and the
  separate ↔ button are merged into one square: drag = free width, click = set width. Header
  cells get 32 px right padding, so title and filter field no longer touch the handle.

- **Seven guards lifted from the consumers into `plaintext-root-archtests`, plus a new module
  `plaintext-root-testsupport`** (Karte 1298, 23 September 2026). `QualityGateTest`,
  `WurzelVersionVertragTest`, `XhtmlWohlgeformtVertragTest`, `AjaxZielAufloesbarTest`,
  `MethodSecurityEnabledTest`, `McpToolParamVertragTest` and `PageGuardZuordnungTest` existed as
  3 to 6 copies across root/app/guild/schuetu/iot/fwtool and had measurably drifted. The shared
  version is the strongest copy in each case; per-repository lower bounds stay per repository
  (keyed on the reactor's root `artifactId`, `ReactorLayout.mindestensFuerDiesenReactor`).
  `@Tag("quality-gate")` on `QualityGateTest` is unchanged. `EmbeddedPg` and `Seitenliste` (five
  identical copies) move to `plaintext-root-testsupport` (package `ch.plaintext.testsupport`),
  which consumers pull in with `<scope>test</scope>` instead of `io.zonky.test:embedded-postgres`.
  **Consumer impact:** after bumping to this release, consumers delete their copies (otherwise the
  test runs twice); fwtool now gets `MethodSecurityEnabledTest` and needs `@EnableMethodSecurity`.
- **Drift guard widened from 3 to 35 files** (Karte 1088, 7 September 2026).
  `PlaintextTableSettingsDriftTest` is renamed to `PlaintextRootTemplateDriftTest` and now pins
  the SHA-256 of 35 of the 42 `plaintext-root-template` resource files that
  `plaintext-oblique-theme` carries as its own copy — not just the three `pt:tableSettings`
  files. A full comparison against `coreit-arch-inventar-design` (7 September 2026) found 17 of
  42 files had drifted since Karte 1077, all but the three known ones unnoticed; 14 were pure
  translation drift (fixed by taking root's file verbatim), one was a stale Java-class reference
  in a comment (fixed), and two were the already-known mobile-width rule missing from
  `table-settings.css`/`.js` (pulled back in). The other 7 shared paths carry a documented,
  permanent Oblique-specific addition on top of root's content and are deliberately NOT in this
  guard's list — see the class Javadoc. **Known limitation:** `coreit-arch-inventar-design` does
  not include `plaintext-root-archtests` (needs BIT-Nexus access for `ch.plaintext` coordinates,
  Karte 1089), so this guard does not run there automatically; the assertion message names the
  known consumer explicitly as a manual follow-up reminder, and that repo carries its own
  self-contained `ObliqueTemplateDriftTest` instead.
- **`pt:tableSettings` has its storage and is ready for consumers** (Karte 1077, 6 September
  2026). The building block from 1.657.0 shipped `TableStateStore` as an interface only — every
  app would have had to write its own storage, and none did. root now ships
  `UserPreferenceTableStateStore` (`plaintext-root-common`): the table state is stored per
  **user and tenant** (key `mandat + "/" + page`) as JSON in `UserPreference.tabellenStaende`,
  through the session bean that already owns the record — no entity, no repository, no Flyway.
  A page needs one injected `TableStateStore`, one `TableSettings` field and a `@PostConstruct`.
  The previous storage `UserPreference.tabellenSpalten` (column visibility only, no tenant) is
  read as a fallback and taken over on first save, so the `useradmin` selection of 25.08.2026
  survives; `MyUserBackingBean` now runs on the shared building block. New drift guard
  `PlaintextTableSettingsDriftTest` (runs in every consumer): every copy of
  `tableSettings.xhtml`, `table-settings.js` and `table-settings.css` — root's own or the one in
  `plaintext-oblique-theme` — must hash to the released root version. Below 768px the tag no
  longer applies stored column widths (visibility and profiles still apply).
  **Consumers:** the classes moved from `ch.plaintext.boot.web.table` (`plaintext-root-web`)
  to `ch.plaintext.boot.table` (`plaintext-root-common`) — no consumer imported them yet, and
  `plaintext-root-common` is on every module's class path already, so `pt:tableSettings` needs
  no new POM entry. `UserPreference`, `TableState` and `TableColumnProfile` carry
  `@JsonIgnoreProperties(ignoreUnknown = true)`: from this version on, a rollback no longer
  discards a user's whole preference record because of a field the older version does not know.

### Security
- **Reset and verification links no longer take their host from the request** (Karte 1068,
  5 September 2026). `SelfServiceController` used `request.getServerName()` as the fallback
  for `plaintext.selfservice.public-base-url`; behind the `ForwardedHeaderFilter` that is the
  value of `X-Forwarded-Host`, which the reverse proxy did not overwrite until Karte 1054 —
  a forged header made a genuine password-reset mail carry a genuine token that pointed to a
  foreign host. The base URL now comes from `EigeneAdresse` (setting `app.ownhost`, then
  `plaintext.app.ownhost`, then `plaintext.baseurl`) and is empty rather than request-derived
  when nothing is configured. `PlaintextAuthenticationSuccessHandler` no longer reads
  `X-Forwarded-Proto/-Host/-Port` for the login event either. New ArchUnit rule
  `PlaintextHostAbleitungTest` (runs in every consumer) forbids `getServerName()` and
  `ServletUriComponentsBuilder` outside a frozen list of legacy classes (Karte 1069 A-01).
  Consumers: set `plaintext.baseurl` (already the case in PROD) or `app.ownhost`.

### Removed
- **`ch.plaintext.upload.IUploadTarget` deleted** (Karte 1204, 13 September 2026). The contract
  and its `UploadResultTest` are gone from `plaintext-root-interfaces`; the successor has lived
  under **the same** fully qualified name in `plaintext-app-interfaces` since plaintext-app
  2.1792.0 (PR #745, merged 13 September 2026). This completes the expand/contract move announced
  under *Deprecated* in [1.643.0]. The mandatory order was kept: app first published its own
  contract, root deletes only now, and app pins the root version without this copy afterwards.
  Consumers change no import. Measured before the deletion: no module in root uses the type
  except the module's own test, and `plaintext-guild`, `plaintext-iot` and `plaintext-schuetu`
  do not mention it at all (fresh clones, 0 hits each; the same search finds 8 files in
  plaintext-app).

### Changed
- **Documentation overhauled and switched to English** (30 August 2026). All code
  comments and Javadoc across the 24 modules, the Woodpecker pipeline comments and
  every document are now English; identifiers, UI strings, `@DisplayName` values and
  log messages stay as they are, because four consuming repositories depend on them.
  The documentation list at the bottom of the [README](README.md#documentation) is
  the entry point, grouped by what you are trying to do.
- `docs/ARCHITECTURE.md` rewritten: six diagrams read off the `pom.xml` files
  instead of eight that named three modules which do not exist and left out eight
  that do.
- `docs/CI-UMSCHALTEN.md` (594 lines about a one-time migration) replaced by
  [docs/CI.md](docs/CI.md) — what actually runs, on Woodpecker.
- Corrected against the code: the Flyway timestamp is **Unix epoch seconds**, not
  seconds since 2000 (a number computed the old way would sort below every
  migration of the last year); the module role is the **second** menu filter, not
  the fourth; the TOTP migration is PostgreSQL, and `dev.samstevens.totp` is not a
  Spring library; `plaintext-root-webapp` bundles **22** internal modules, not 20.

### Added
- `docs/ci/WOODPECKER_SETUP.md` — runbook for wiring a
  repository to `ci.plaintext.ch`, written to be executed by an AI agent: what to
  configure, how to verify it really ran, and the pitfalls that cost us a day
  (`${...}` in a YAML comment, a `.woodpecker/` subdirectory, the shared Maven
  build cache, a pipeline `error` producing no GitHub status).
- `docs/MENU_SYSTEM.md` — moved out of `plaintext-root-menu/README.md`, with the
  `.html` link invariant corrected in the examples.

### Removed
- GitHub Actions workflows (`ci-cd.yaml`, `playwright.yaml`, `housekeeping.yml`).
  The repository runs on Woodpecker; `.ci-engine` decides, and it says `woodpecker`.
- Nine documents and ten `INFO.md` files, about 2 700 lines that described classes
  which do not exist (`ConfigEncryptionService`, `XStreamSerializer`, `Chat*`),
  plans never carried out, and a test report written on a different machine.

### Added
- `docs/OPTIONAL_MODULES.md` and [ADR 0007](docs/adr/0007-admin-module-abwaehlbar-per-exclusions.md):
  an application can throw admin modules out of `plaintext-root-webapp` via Maven `<exclusions>`
  (status report of 29 August 2026, §3 „Aggregator ohne Opt-out"). Opting out is possible for
  `plaintext-admin-webhooks`, `-notifications`, `-secrets` and `-modules`; for every module the table
  states whether it can be dropped and, where it cannot, why. **Nothing changes for the existing applications** —
  the dependencies stay non-`optional`, the default stays "everything on". `<optional>true</optional>`
  would have silently taken modules away from all four applications at the next bump; a BOM of its
  own would be a second copy of the list that `plaintext-root-parent` already keeps; and
  `@ConditionalOnProperty` on the module auto-configurations would have no effect, because in root
  as in all four applications the beans hang off the
  `@ComponentScan("ch.plaintext")` and not off their auto-configuration.
- `SchlankerKontextTest` (plaintext-root-webapp) with the second Surefire execution
  `kontext-ohne-abwaehlbare-module`: it takes the place on the test classpath away from the four
  module jars via `classpathDependencyExcludes` — the absence is real, not simulated — and starts the
  Spring context against an embedded PostgreSQL. That proves the opting out and locks it down at the
  same time: whoever imports a class from one of these packages in the core, or hard-injects one of
  their beans, brings this run down instead of only the PROD start of a slim application.
- `AbwaehlbareModuleXhtmlTest` (plaintext-root-webapp): the context start renders no page, so a
  core XHTML with `#{webhookBean.x}` does not catch its eye. The test collects the bean names of
  the optional modules and requires, for every mention in an XHTML from
  `plaintext-root-webapp` or `plaintext-root-template`, a null guard in the same document (the
  notification bell in `includes/topbar.xhtml` has one; that is precisely why
  `plaintext-admin-notifications` can be opted out of).
- **Wave 4 (CSP without `'unsafe-inline'`) — groundwork.** `plaintext.security.csp.script-unsafe-inline`
  (default `true` = previous behaviour) controls whether `script-src` carries the token
  `'unsafe-inline'`. As long as it is in there, the browser executes EVERY `<script>` that stands in
  the document — an injected one as well; at this point the CSP is not XSS protection. The policy is
  now built in `PlaintextSecurityConfig.cspPolicy(boolean)`, `PlaintextCspPolicyTest` checks both
  positions and that no other directive changes in the process. **The switch is thrown per
  application and not in this PR** — precondition per application: `joinfaces.primefaces.csp=true`
  AND no more inline JavaScript of its own in the markup.
  **Finding for the switching step (measured on 30 August 2026 against the running root application,
  not derived):** with `joinfaces.primefaces.csp=true` PrimeFaces writes its own
  `Content-Security-Policy` header on EVERY Faces page and replaces the one built by Spring
  Security — what remains is `script-src 'self' 'nonce-…';`, so neither `default-src` nor
  `frame-ancestors`, `form-action`, `img-src` or `connect-src`. On non-Faces paths (REST, Actuator,
  static files) the Spring header stays in force. That affects app, guild, iot and schuetu **today
  already**, because `csp: true` has been set there for a long time. Whoever switches has to hand
  PrimeFaces the complete policy (`joinfaces.primefaces.csp-policy`), and there `script-src` must be
  the LAST directive — PrimeFaces appends the nonce to the end of the string and it otherwise ends up
  in the wrong directive (measured: `… form-action 'self' 'nonce-…'`).
- Shared test `PlaintextInlineJsVertragTest` (plaintext-root-archtests) with two rules:
  **(1)** `<script>`/`<h:outputScript>` WITH a body instead of an extracted `.js` file;
  **(2)** an `on…` attribute on a non-`p:` tag. `on…` on `p:` components stays unchallenged:
  `oncomplete`/`onstart`/`onerror` are PrimeFaces events of the Ajax lifecycle and not HTML
  attributes at all, and where PrimeFaces really does generate an HTML handler (`onclick` on
  `p:commandButton`), the CSP mode pulls it out itself. Exceptions: `<!-- inline-js-ok -->` on the
  same line or allowlist rule `inline-js`.
  **Two positions:** enforcing only with `-Dplaintext.arch.inline-js=enforce` — set that way in the
  Surefire block of `plaintext-root-webapp`. Without the property the test only reports on
  `System.err` and passes. That way a root release does not knock over a consumer build while app,
  guild, iot and schuetu are still clearing up their existing stock; whoever is through sets the same
  two lines in their webapp `pom.xml`.
- `InlineJsLinter` (plaintext-root-common): the scanner for it. Before the evaluation it masks out
  XML comments as well as the bodies of `<script>`/`<style>` — otherwise an
  `<img src=x onerror=…>` from an explanatory comment and a JS property such as
  `xhr.onreadystatechange = …` count as a violation.
- i18n seed `plaintext-root.csv`: **French and Italian** for all 287 keys, plus
  25 **menu titles** from the `@MenuAnnotation` classes (en/fr/it) — 312 keys × 3 target languages
  = 936 lines. So far only `en` was in the seed; whoever switched to FR or IT in the topbar read
  `X_Speichern`, because `I18nService.translate()` silently creates an `X_` placeholder for a
  missing language. `getAvailableLanguages()` already offered `de, en, fr, it` before, the content
  was missing. The menu titles already run through the i18n layer
  (`PrimefacesMenuItem.getValue()` / `PrimefacesSubmenu.getLabel()` call
  `I18nProvider.translate(title, lang)`) but had no pre-population — **no change to the
  menu classes needed**. Translated for a Swiss club and business application:
  „Mandant/Mandat" is the application's tenant term (fr `mandant`, it `mandante`, not
  `mandat` in the sense of an assignment). Proper names stay: `Flyway`, `Swagger`, `Cron`,
  `Howtos`, `Secrets`, `Magic-Link`, `Deep-Links`, `Root`, `Admin`, `OIDC`, `TOTP`.
- Test `I18nSeedSprachabdeckungTest` (plaintext-admin-i18n): for every seed key there is a
  line for every target language from `getAvailableLanguages()` without `de`; no `de` or foreign
  language codes; no `(key, language)` twice; every `@MenuAnnotation` title of the reactor
  is in the seed. Justified gaps go into `BEGRUENDETE_LUECKEN` (empty today). Complements
  `PlaintextI18nSeedTest`, which only checks the other axis (every `i18n.t('…')` has an
  `en` line), but not whether the same key is also present in fr/it.
- ADR-0008 `docs/adr/0008-vertragsbesitz-und-split-packages.md`: measurement of contract ownership in
  `plaintext-root-interfaces` and of the split packages of the whole family (status report of
  29 August 2026, §3 — wave 3). Result: 41 of the 42 contracts are framework and stay; the
  domain terms in the module appear exclusively in Javadoc examples, not in signatures. 29
  packages are filled by more than one module, most of them the intended pattern
  "contract in the interface module, implementation in the domain module"; they stay. Family-wide
  there is exactly one name collision (`ForwardedHeaderConfig`, three times identical in app-, guild-
  and iot-webapp), and it is inconsequential, because the three copies never share a classpath.
- i18n seed `plaintext-admin-i18n/src/main/resources/i18n/plaintext-root.csv`: 287 English
  pre-populations for every `i18n.t('…')` of the root facelets (status report of 29 August 2026, §4 —
  the seed importer had been running empty at every start, family-wide there was no seed CSV; all
  texts are derived from the German default text, PROD had only `X_` placeholders). The importer
  only creates missing entries or `X_` placeholders; texts maintained in the database survive
  every deploy (`I18nServiceSeedImportTest` proves it).
- Shared test `PlaintextI18nSeedTest` (plaintext-root-archtests): every `i18n.t('…')` in a
  facelet of the reactor needs a seed line for the lead language `en`; seed lines without use
  are reported as a warning. Runs in root and, via `dependenciesToScan`, in every consumer —
  seeds from jars (root) count as delivered there. Exceptions: `<!-- i18n-seed-ok -->` or
  allowlist rule `i18n-seed`.
- `I18nSeedLinter` (plaintext-root-common): shared CSV parser and facelet scanner for
  importer and test; resolves the protective apostrophe of the export, so that an export can be
  checked in unchanged as a seed.
- Shared test `PlaintextLayeringTest` (plaintext-root-archtests, status report of 29 August 2026,
  measure 12) with two rules: **L1** — a class in a `service`/`services` package does not hang off
  `jakarta.faces..` or `org.primefaces..` (allowlist rule `layering-jsf-in-service`);
  **L2** — a `*BackingBean` does not lie in a package with the segment `service`, `services`,
  `repository`, `repositories` or `jpa`, unless the same package also names the web layer
  (`web`, `view(s)`, `ui`, `gui`, `jsf`, `bean(s)`; allowlist rule `layering-backingbean-paket`).
  `jakarta.servlet..` is deliberately **not** in L1: the finding of the report is the JSF coupling,
  and a session registry or a servlet filter rightly needs the Servlet API. The web exception in L2
  prevents the module namespace (`ch.plaintext.jpa.web`) from counting against the class. Unlike the
  other ArchUnit rules this test imports only the `target/classes` of its own reactor — a consumer
  should judge its own code and not root classes from jars that it cannot change. root is green on
  both rules **without exception** and still keeps no `plaintext-arch-allowlist.txt`.
- Shared test `PlaintextGroessenLeitplankeTest` (plaintext-root-archtests): no `.java` file
  in `src/main/java` or `src/test/java` of the reactor over 1500 lines (allowlist rule
  `groesse-max-loc`). The threshold is deliberately not a property — a justified exception is
  traceable, a dialled-up limit is not. root keeps to it without exception (largest
  file: `ClaudeAutomationServiceTest`, 1128 lines).
- **Not** implemented: the planned third rule "no cycles between the `ch.plaintext.*` packages".
  The measurement produced 31 cycle groups over practically all top-level packages (hub
  `ch.plaintext.boot`, e.g. `boot -> settings -> modules -> jpa -> boot`). A rule with thirty
  exceptions checks nothing; the finding is recorded as a Javadoc section in `PlaintextLayeringTest`
  and the disentangling is a stage of its own.
- **Woodpecker pipeline and CI switch** (`.ci-engine`, `.woodpecker/`,
  [docs/CI.md](docs/CI.md) (then `docs/CI-UMSCHALTEN.md`)). root is the last repository of the family to get the
  switchover; app, guild, iot and schuetu already run over `.ci-engine=woodpecker`.
  **`.ci-engine` is set to `github` — nothing is armed**, the Woodpecker files bail out again
  immediately on every run. Three workflows instead of the four of the apps: `verify-dev.yml` and
  `verify-prod.yml` are deliberately missing, because the shared GitHub pipeline skips both jobs for
  `deploy-target: release-only` anyway (`!= 'release-only'` respectively `== 'release-all'`)
  and the root container has been shut down since 12 August 2026. The release call is taken character
  for character from the GitHub deploy job (`./build release`), including `MVN_TEST_FLAG` and the
  `[fast]` special handling; nothing has been changed about the order of the three publication targets
  (GitHub Packages, Reposilite, git mirror `plaintext-mvn`) — `deployAtEnd` stays out of the game
  (409 from Reposilite, 29 August 2026). Deliberately added compared with the iot template: `gh` is
  installed afterwards, otherwise the GitHub release with notes would be dropped silently, and a
  manual run accepts only `ci-only`/`release-only` — the replacement for the
  `release-all` option deleted in the GitHub UI. **Weaker than today:** Woodpecker knows no
  concurrency groups; two simultaneous release runs can compute the same version and only fall apart
  at the rejected `git push` respectively at the Reposilite collision check (details in section 7.1 of
  the documentation).

### Changed
- `RepoMaster.repos` is `@Autowired(required = false)`: a context without a single
  `PlaintextRepository` bean now starts. Previously the standard injection of an empty list held the
  start up — and the only implementations in the framework lie in
  `plaintext-admin-modules` and `plaintext-admin-secrets`; whoever opted out of both got a
  startup error at a place that has nothing to do with either module. Nothing changes about the
  behaviour of the applications: as soon as a bean is there, Spring injects the list as before,
  without one the already initialised `new ArrayList<>()` remains.
- **root is free of inline JavaScript** (wave 4): 15 inline blocks (13 `<script>` with a body,
  2 `<h:outputScript>` with a body) and 16 real HTML event attributes have been extracted. New under
  `plaintext-layout/js/`: `menu.js`, `topbar.js`, `global-search.js`, `primefaces-fixes.js`,
  `pushstate.js`; new under the library `plaintext-root`: `login.js`, `login-totp.js`,
  `myuser.js`, `dashboard.js` (root-webapp), `cron.js`, `claudesummary.js`, `secrets.js`.
  Server-side values arrive throughout as a `data-` attribute on an element instead of as EL in the
  script body (`data-pt-pushstate`, `data-pt-redirect`, `data-pt-copy-target`,
  `data-pt-delete-color`, `data-pt-config-aktion`, `data-pt-dropdown`, `data-pt-logout-form`).
  The 69 `on…` attributes on `p:` components stay unchanged — they are not in the way of the
  enforcing header.
- `I18nService.importSeedTranslations()` and `I18nExportController` read CSV lines via
  `I18nSeedLinter` instead of via a private copy of the parser each.
- `I18nServiceSeedImportTest` and `I18nServiceTest` now distinguish stored entries by
  `(label, language)` instead of only by label: with fr/it in the seed the same label carries three
  texts, and the rule that a maintained entry is never overwritten
  (`I18nServiceSeedImportTest.gepflegterTextWirdNichtUeberschrieben`) applies only to the
  maintained pair —
  the missing languages of the same label are indeed pre-populated.
- `plaintext-root-jpa` no longer hangs off `plaintext-admin-sessions` (status report of 29 August 2026,
  measure 12): that was a layering inversion — a base module hung off an admin module
  that conversely builds on the substructure. No source of the module names `ch.plaintext.sessions`;
  the dependency was dead and has been removed without replacement. Nothing changes for consumers,
  `plaintext-root-webapp` declares `plaintext-admin-sessions` itself.

### Fixed
- Topbar: the notification dropdown menu stopped reacting after 60 seconds. Its
  `<p:poll interval="60" update="@form"/>` replaces bell and list with new elements, but the
  inline block had attached its listeners once to the original nodes. The
  extracted `topbar.js` binds by delegation on the `document` and survives every Ajax update.
- Session beans in `plaintext-admin-requirements` are serialisable again:
  `AnforderungSettingsBackingBean.apiSettingsRepository`/`.claudeAutomationService` and
  `HowtoBackingBean.howtoRepository` are `transient` (rule `PlaintextSessionBeanSerialisierbarTest`,
  card 915). root had not seen the violations, because the shared ArchUnit rules run only in
  `plaintext-root-webapp` and that does not hang off `plaintext-admin-requirements` — the base
  package was already `ch.plaintext`, the classpath was not. Now the module runs the
  class-based rules (`PlaintextSessionBeanSerialisierbarTest`, `PlaintextMcpScopeVertragTest`)
  itself via Surefire `dependenciesToScan`, and the new `SessionBeanRegelDeckungTest` in the webapp
  reports every session-scoped bean in the reactor that neither the webapp sees nor its own module checks.
- Duplicate Flyway migration `V1774038471__create_branding_logo_table.sql` (identical in
  `plaintext-root-flyway` and `plaintext-admin-settings`): the copy in the Flyway module has been
  removed, the table belongs to `BrandingLogo` in settings. Flyway had not reported this only
  because the classpath scanner collapses resources of the same name; a diverging line in one
  copy would have produced a checksum conflict at startup. Nothing changes for consumers
  (same resource name, same checksum, no entry in `flyway_schema_history` affected).

### Changed
- **JaCoCo gate enforcing (status report of 29 August 2026, measure 13).** The `coverage-check` execution
  in the reactor parent breaks the build off if a module falls below 40 % line coverage
  (`jacoco.halt-on-failure=true`, `jacoco.coverage.minimum=0.40`, both properties). All root modules
  keep to the threshold without staggering; `plaintext-root-archtests` does not measure (its main sources are
  the test rules), `plaintext-root-template` has no Java. **Consumer note:** app, guild, iot and
  schuetu inherit the execution and, when bumping to this version, have to put
  `<jacoco.halt-on-failure>false</jacoco.halt-on-failure>` into their pom until they are clean
  themselves — otherwise `mvn verify` breaks off there.
- Coverage raised (lines, before → after): `plaintext-root-web` 3.5 % → 59.3 % (the tests for
  `UrlRewriteConfig`, `PathParameterConfig`, `SessionTrackingConfig`, `MenuBean`, `MenuDebugController`,
  `XhtmlDebugController`, `SpringSecurityProvider`, `DashboardController` lay in the webapp and did
  not count there — now in the module), `plaintext-admin-oidc` 15.4 % → 91.1 %
  (`OidcConfigServiceTest`, `OidcConfigBackingBeanFlowTest`), `plaintext-admin-secrets` 19.3 % → 48.5 %
  (`PasswordGeneratorTest`, `SecretServiceVerwaltungTest`), `plaintext-admin-i18n` 28.1 % → 57.7 %
  (`I18nServiceTest` incl. CSV seed import), `plaintext-admin-notifications` 38.0 % → 82.3 %
  (`NotificationCleanupCronTest`, `NotificationBeansTest`), `plaintext-admin-mailtemplate`
  39.6 % → 91.2 % (`MailTemplateBackingBeanTest`), `plaintext-root-flyway` without a test → 98.3 %
  (`FlywayServiceTest`, `FlywayMigrationenTest`: file name, version unique across the reactor,
  PostgreSQL syntax of all migrations).
- `plaintext-root-webapp` measures honestly: excluded are only `RootBootApplication`, the empty
  `@MenuAnnotation` declarations and five pure `@Bean` wirings without branching (each group
  with a reason in the pom); `PlaintextSecurityConfig` & co. stay in.

### Deprecated
- `ch.plaintext.upload.IUploadTarget` (plaintext-root-interfaces) is `@Deprecated(forRemoval =
  true)`: the only contract of the module that is application domain logic. No module in root uses it,
  both implementations (`PostkontoUploadTarget`, `RunningUploadTarget`) and the driving
  `RootUploadController` lie in plaintext-app, and guild/iot/schuetu do not know it — the endpoint
  name `/nosec/root/upload` had feigned a root responsibility that never existed.
  The successor lies under **the same** fully qualified name in `plaintext-app-interfaces`
  (plaintext-app PR „IUploadTarget nach app-interfaces"), so consumers change no imports.
  **Not yet removed:** app is pinned to a published root version; it will be deleted
  only once app has released its own contract and is pinned to a root version without this copy.
  The order is mandatory: app first, then the deletion here.

## [1.635.0] — 2026-08-29

### Fixed
- Language switching (topbar) can be turned off in the setup again: `I18nService.isI18nEnabled()`
  only read the old global key `i18n.enabled`, but the setup writes
  `branding.i18n.enabled` per tenant — now the tenant switch applies first, then the old
  key, otherwise on. Affects the topbar icon, translated menu titles and `i18n.t()`.
- The setup page is cleanly aligned on the phone: the six rigid two-column tables
  are flex grids (side by side from `md`, on mobile the label above the field), fixed widths are fluid.
- Menü-Diagnose (`menudiagnose.html`) renders again: `MenuDiagnoseZeile` is a record, and
  the RecordELResolver resolves `#{z.modulKeysText}` only via a method `modulKeysText()`
  — the previous bean getters `getModulKeysText()`/`getErsterGrund()` left the page
  empty with a `PropertyNotFoundException`. The new `MenuDiagnoseZeileElTest` checks every
  `#{z.…}` reference of the page against the record methods.
- Datenverwaltung (`rootentities.html`, `adminentities.html`): the type selection did not trigger
  a request via `onchange="submit()"`, no table appeared. Now a `p:ajax` event
  with listener `entityTypeChanged()`, which reloads list and messages and discards the selection
  of the old type.
- The menu item „Swagger" only appears when `springdoc.swagger-ui.enabled=true`.
  Previously in PROD (springdoc off) it led to a 404 and from there — via
  `PlaintextErrorViewResolver` — to the dashboard. For that the `MenuAnnotationScanner` evaluates
  `@Conditional` annotations on `@MenuAnnotation` classes against the application environment
  (`mitUmgebung(Environment)`); `SwaggerMenu` carries `@ConditionalOnProperty`.

### Changed
- Menuesteuerung guide: no menu item of its own any more (`MenuesteuerungAnleitungMenu`
  removed). It opens via an info button on `mandatemenu`, `mandatemenudetail`
  and `menudiagnose`; in the `PageAccessGuardService` it stands on the framework allowlist,
  ROOT-only is still enforced by `PlaintextSecurityConfig`.
- Mailtexte (`mailtemplates.html`) now hang in the **Admin** submenu and can be operated by ADMIN and
  ROOT (previously root-only). The overrides are tenant-specific; `ADMIN_PAGES` instead of
  `ROOT_ONLY_PAGES` in `PlaintextSecurityConfig`.

### Added
- Configurable module roles: `plaintext.menu.module-roles.<modulKey>=<rolle>` switches a
  whole module on or off per application — menu item, dashboard tile and the direct call of the
  pages (`PageAccessGuard`) additionally require the configured role, `admin`/`root`
  bypass it. The module key is the `moduleId` (admin panel „Root | Module"), alternatively the
  menu root id; modules without an entry behave unchanged. The configured roles
  appear automatically in the `PlaintextRoleRegistry` without the application writing a
  `PlaintextRoleProvider` of its own. New: `ModuleRoleProperties` (`plaintext-root-interfaces`),
  `ModuleRoleService` (`plaintext-root-menu`), `ModuleRoleDeclarationProvider`
  (`plaintext-root-common`). Documentation: `docs/ROLE_REGISTRY.md`.
- `plaintext-root-web`: reusable JSF/web infrastructure carved out of
  `plaintext-root-webapp` — `UrlRewriteConfig` (the `.html`/`.htm` → `.xhtml` rewrite
  filter), `SpringSecurityProvider`, `MenuBean` and the two debug controllers.
  Applications on `plaintext-root-webapp` are unaffected; the module is pulled in
  transitively. The point of the split is that `plaintext-root-webapp` is an
  *application* module — it carries its own `application.yml`, its own
  `SecurityFilterChain`, its own JPA entities and pulls eighteen `ch.plaintext`
  modules plus Flyway and PostgreSQL. An application that only wants the URL
  rewriting cannot take all of that.
- `WebAutoConfiguration` registers `SpringSecurityProvider` and `UrlRewriteConfig`
  through `AutoConfiguration.imports`, guarded by `@ConditionalOnWebApplication` and
  `@ConditionalOnMissingBean`. As with the page guard, these were previously reachable
  only by component-scanning `ch.plaintext`; an application that did not scan it
  started cleanly and silently had no URL rewriting, so every `.html` link 404'd.
  `MenuBean` deliberately keeps its `@Component`: it runs in the JSF `view` scope,
  which only an application with JoinFaces knows.
- `plaintext-root-pageguard`: the page access guard is now its own module instead of
  living inside `plaintext-root-webapp`. It carries `PageAccessGuardFilter`, the
  service, the startup report, the `preRenderView` backing bean and `PageGuardMode`.
  Applications on `plaintext-root-webapp` are unaffected — the module is pulled in
  transitively and the filter is still registered by `PlaintextSecurityConfig`, where
  its position in the Spring Security chain is documented. The point of the split is
  that an application consuming single modules can now have page-level authorization
  without taking the whole web stack.
- `PageGuardAutoConfiguration` registers the guard through `AutoConfiguration.imports`
  rather than through `@Service`/`@Component`, and `MenuAutoConfiguration` now
  registers `MenuRegistryImpl` the same way. Both were previously reachable only by
  component-scanning `ch.plaintext`; an application that did not scan it started
  cleanly and silently had no page guard at all.
- `plaintext.security.page-guard.startup-report` (default `true`) switches off the
  boot-time scan that lists views without an access rule.
- `plaintext-root-pageguard` publishes a `test-jar`. `PageAccessGuardTestFactory`
  builds a guard over a mocked menu registry, so a consuming application can assert
  its own views against its own menus — see `MenuLinkInvariantTest` in
  `plaintext-root-webapp` for the pattern.
- Menu access policy `STRICT` (`plaintext.menu.access-policy`): a menu item stays
  hidden unless a rule admits the user — `ROLE_ROOT`, `ROLE_ADMIN` outside the Root
  menu, the derived `ROLE_MENU_<menuId>`, one of the declared `roles`, or a prefix
  from the new `roleStartsWith`. The default stays `PERMISSIVE`, so existing
  applications are unaffected, and an unknown value falls back to it rather than
  failing startup. New `menuId` and `roleStartsWith` attributes on `MenuAnnotation`,
  `getAutoRole()`/`getEffectiveMenuId()`/`isUnderRootMenu()` on `MenuItemImpl`,
  `hasAnyRoleStartingWith()` as a default method on `SecurityProvider`.
- `MenuRoleService`: lists every assignable menu role and resolves a request path
  back to its menu item, ignoring the current user's permissions — a screen that
  grants roles must show the ones its operator does not hold. Registered through
  `MenuAutoConfiguration` so consumers need not component-scan `ch.plaintext`.
- `CronConfigStore` as the seam for cron configuration, with `JpaCronConfigStore`
  as the unchanged default (`plaintext.cron.store`, default `jpa`). Applications
  that keep their cron configuration outside the database — a wiki page, a config
  service — contribute their own bean.
- `plaintext.cron.default-enabled` / `default-startup` (both `true`, unchanged
  behaviour) plus `isEnabledByDefault()` / `isStartupByDefault()` on
  `PlaintextCron`, so a deployment need not fire every newly registered job at once.
- `CronModuleConfiguration` registers the cron beans explicitly (guarded by
  `@ConditionalOnMissingBean`) and is announced through `AutoConfiguration.imports`
  — the module now works in applications that do not component-scan `ch.plaintext`.

### Fixed
- `WebAutoConfiguration` is now ordered `@AutoConfigureBefore(MenuAutoConfiguration.class)`.
  Both offer a `SecurityProvider` bean guarded by `@ConditionalOnMissingBean`: the menu module
  contributes a *permissive* default so that an application without security still gets a menu,
  the web module contributes the real, Spring-Security-backed one. Without the ordering the
  permissive default won — every menu item visible to everyone, and since the page guard derives
  its rules from menu visibility, every page reachable. Fail-open, with no error message.
  `SecurityProviderReihenfolgeTest` pins it down.

### Changed
- `PlaintextSecurityProperties.PageGuardProperties` is now the top-level class
  `ch.plaintext.boot.security.PageGuardProperties`, and `getPageGuard()` is gone from
  `PlaintextSecurityProperties`. **The configuration prefix is unchanged** —
  `plaintext.security.page-guard.*` binds exactly as before, so no `application.yml`
  and no environment variable needs touching; `PageGuardAutoConfigurationTest` pins
  this down. Only code that referenced the nested Java class has to adjust its import.
- `PageAccessGuardService` takes `PageGuardProperties` rather than
  `PlaintextSecurityProperties` in its constructor.

### Fixed
- Cron key derivation resolves CGLIB proxies via `ClassUtils.getUserClass`. A job
  annotated `@Transactional` or `@Async` was filed as `MyCron$$SpringCGLIB$$0`,
  never found its stored configuration again and silently created a fresh one.
- `SessionAttribute` formats sizes with `Locale.ROOT`; `SessionAttributeTest`
  failed on every machine whose locale uses a decimal comma.

### Security
- Validate CSRF tokens on JSF pages: `/**/*.xhtml` and `/**/*.html` removed
  from `DEFAULT_CSRF_IGNORE` — the JSF ViewState is state management, not a
  CSRF protection. Every `h:form` must embed the
  `<input type="hidden" name="_csrf" value="#{_csrf.token}"/>` convention;
  the new repo-wide `CsrfFormInvariantTest` enforces this and the missing
  inputs in `menu.xhtml`, `debug.xhtml`, `adminentities.xhtml` and
  `rootentities.xhtml` were added. (Spec 22)

### Added
- App-wide mobile-responsive forms: new central
  `plaintext-layout/css/mobile-responsive.css` (loaded last from the shared
  `includes/template.xhtml`, so it wins the cascade) caps every `p:dialog`
  at `96vw`/`92vh` with a scrolling content area, and on `max-width: 768px`
  makes inputs/textareas/selects `max-width: 100%`. Fixes `p:dialog width="NNN"`
  (fixed px) dialogs running off the right edge on phones. Adds a
  `.mobile-safe` helper class; all root dialogs with fixed px widths were
  converted from `width="NNN"` to `styleClass="mobile-safe"`.
- `MobileFormLinter` (in `plaintext-root-common`) + `MobileFormLinterTest`
  fail the build on mobile anti-patterns (`p:dialog` with fixed px width
  without a `mobile-exempt`/`<!-- mobile-ok -->` opt-out). The utility is
  reusable by dependent apps (app, iot, fwtool, schuetu) after the next root
  release. `scripts/mobile-form-lint.sh` reports fixed-width dialogs / inputs
  and `panelGrid`s per file:line and offers an idempotent `--fix`.
- `ConfigEncryptionService` now uses authenticated AES/GCM with a versioned
  `ENCv2[…]` envelope; `ConfigEncryptionMigrator` re-encrypts legacy
  `ENC[…]` (CBC) values. (#117 / closes #116)
- `docs/CRYPTO.md` documents the wire format and migration procedure.
- `plaintext.security.remember-me-key` makes the persistent-token signing
  key configurable; an ephemeral random key is generated when not set, with
  a startup WARN. (#120)
- `docs/IMPROVEMENT_PROPOSALS.md` and `docs/DOCS_OVERHAUL_PLAN.md` capture
  prioritised follow-ups and the docs-site rewrite plan. (#119)

### Changed
- README, `docs/index.md`, and `SECURITY.md` corrected to use the
  Plaintext-Gmbh organisation URLs and current Spring Boot 4 / framework
  v1.167 versions. (#118)
- `plaintext-root-menu` README no longer pins a stale SNAPSHOT version in
  the dependency snippet. (#118)

### Removed
- The `email_config` legacy table and `EmailConfigMigration` (start-up data
  backfill marked `@Deprecated(forRemoval = true, since = "1.94.0")`). (#121)

## [1.166.0] - 2026-04-29

### Added
- SonarQube integration: build option `s` plus a weekly CI analysis
  workflow. (#89)

### Security
- Escape error messages instead of concatenating them into `innerHTML`
  in admin pages. (#115)
- Stop leaking exception messages in REST error responses. (#114)
- Mark theme cookies `Secure` + `SameSite=Lax`. (#113)

### Changed
- Bump base image from `eclipse-temurin:25.0.2_10-jre-alpine` to
  `26_35-jre-alpine`. (#109)

### Fixed
- Align redirect-path expectations with handler logic in tests. (#111)

## [1.164.0] - 2026-04 (approximate)

### Added
- Multi-OIDC provider configuration in `plaintext-admin-oidc`.

### Changed
- Spring Boot 4.0.6 baseline; PrimeFaces 15.x; JoinFaces 5.x.

## [1.162.0] - 2026-04 (approximate)

### Added
- API token module (`plaintext-admin-apitoken`).
- Custom branding (per-mandate logo and colour palette).

### Fixed
- Logout flow on dynamic theme; integration-test stability.

## [1.158.x] - 2026-03

### Added
- Release workflow scaffolding.
- Dynamic theming (light/dark + per-tenant accent colour).

### Changed
- Build configuration extracted into `plaintext-build.cfg`.

---

For older history, run `git log` against the relevant tags. Release tags
follow the `<major>.<minor>.<patch>` pattern (no `v` prefix); the
`maven-release-plugin` is the source of truth.
