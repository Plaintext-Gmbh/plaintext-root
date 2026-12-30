# TOTP / two-factor authentication (2FA)

Optional second factor via an **authenticator app** (TOTP, RFC 6238) for Plaintext Root's own
user administration. It concerns **local password users only** (`MY_USER_ENTITY`).
OIDC/Keycloak-only users (`passwordless`) are fundamentally unaffected – their second factor
lives with the IdP.

> **Security default: OFF.** The feature is gated by a property and disabled by default. Without
> activation nothing changes for anyone: no second login step, no profile option, no active
> verification gate.

## Enabling it

```properties
# application.yml / environment variable
plaintext.security.totp.enabled=true          # PLAINTEXT_SECURITY_TOTP_ENABLED
```

Alternatively ROOT switches it on in the application under *Root → Einstellungen → Anmeldung*. The feature is active as soon as the property
**or** the setup of any tenant enables it.

Optional fine-tuning (with defaults):

| Property | Default | Meaning |
| --- | --- | --- |
| `plaintext.security.totp.enabled` | `false` | master switch for the whole feature |
| `plaintext.security.totp.issuer` | `Plaintext` | issuer name in the authenticator app (part of the `otpauth://` URI) |
| `plaintext.security.totp.allowed-time-period-discrepancy` | `1` | tolerance in 30-second windows (±1 against clock drift, the RFC 6238 recommendation) |
| `plaintext.security.totp-encryption-key` | remember-me key | key material that encrypts the stored secrets, see below |
| `plaintext.security.totp.recovery-code-count` | `10` | number of one-time recovery codes generated during setup |
| `plaintext.security.totp.enforce-for-roles` | `[]` | **placeholder** (not enforced yet), see *Enforcing* below |

## Setting it up (self-service)

When the feature is active, the section **"Zwei-Faktor-Authentifizierung"** appears in your own
profile (`myuser.html`) — for non-`passwordless` users only:

1. Click **Einrichten** ("set up") → a fresh Base32 secret and a QR code are generated.
   At this point 2FA is **not yet** active.
2. Scan the QR code with the app (Google Authenticator, Aegis, 1Password, …) or enter the key
   manually.
3. Enter the **6-digit code** shown by the app as confirmation and click **Aktivieren**
   ("activate"). Only now does 2FA go live – nobody locks themselves out by activating it by
   accident.
4. The **recovery codes** are shown **exactly once**. Store them safely!

**Disabling:** in the same section, **with password confirmation** (this prevents somebody
else's open session from silently switching the second factor off). Where no password can be asked for,
because the password way is off or the account is «OpenID only», a code of the app or a recovery code takes its place; wrong ones count on the
lockout of the second sign-in step. An active second factor can be switched off even while the feature is off. The secret and the recovery
codes are deleted in the process.

## Login flow (two steps)

```
POST /login  (username + password + _csrf)
   │
   ├─ wrong password ───────────────► /login.html?error=true
   │
   └─ password ok
        │
        ├─ feature OFF  OR  user without totpEnabled ─► home page (unchanged)
        │
        └─ feature ON  AND  user totpEnabled=true
             │  (the full Authentication is NOT set;
             │   it is placed in the session as "pending" instead,
             │   the SecurityContext stays empty/anonymous)
             ▼
           302 /login/totp   (code entry: 6 digits OR recovery code)
             │
             ├─ wrong code ──────────► /login/totp?error=totp_invalid  (rate limit applies)
             ├─ lockout ─────────────► /login.html?error=totp_locked
             └─ valid code ──────────► full Authentication in SecurityContext ► home page
```

## Recovery codes

- `recovery-code-count` of them, format `XXXX-XXXX-XXXX` (without the easily confused
  characters 0/O/1/I/L).
- They are stored **hashed** (SHA-256, hex) – the plaintext never lands in the database and is
  displayed only once, at setup time.
- **Valid once** (one-time): a redeemed code is removed atomically from the stored set and does
  not work afterwards.
- Input is insensitive to hyphens, whitespace and case.

## Security invariants

- **No bypass.** As long as the second factor is outstanding, the real Authentication is *not*
  in the `SecurityContext` (only "pending" in the session). Every access to a protected resource
  is rejected. Whoever has the password alone does not get through without a valid code (test:
  `TotpLoginIntegrationTest.totpUser_wirdNachPasswortAufTotpSchrittGeleitet_undErstMitCodeRein`).
- **No lockout.** Recovery codes make sure a legitimate user gets back in even without their
  authenticator. Activation requires a confirmed code (no accidental arming).
- **`/login/totp` is safe against "cold calls".** Without the pending session state (which only
  the success handler sets after a correct password) the endpoint logs nobody in – it redirects
  back to the login.
- **Applies to every login path.** The gate hangs off the success handler, not off the individual
  login path – which is why it automatically covers new paths as well. See
  [Login paths](LOGIN_PATHS.md).
- **Rate limit.** Failed attempts at the second factor go through the existing
  `AccountLockoutService` (brute-force protection).
- **CSRF stays active** on the TOTP page (token in the form).

## Enforcing

The property `plaintext.security.totp.enforce-for-roles` exists as a **placeholder** but is
**not enforced**: setting up a second factor is up to the user.

## Stored secrets

The TOTP secret is encrypted with AES-256-GCM. **Keep the encryption key:** if it changes, the stored secrets can no longer be read and the
users have to set up their second factor again. If neither `plaintext.security.totp-encryption-key` nor the remember-me key is configured, secrets are
stored unencrypted, with a warning in the log.

The client secret of an OpenID Connect provider uses the same key. Both forms are always readable; with
`plaintext.oidc.secret-verschluesseln=true` (default `false`) the next save of the provider encrypts it. **Switch it on only when no older
release may take over again:** an older release cannot read the encrypted form. To go back, switch it off and save each provider once.
If the key is missing or wrong, only the providers with an encrypted secret disappear from the login page, with an error in the log.
