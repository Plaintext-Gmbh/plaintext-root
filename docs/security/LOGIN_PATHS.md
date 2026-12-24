# Login paths — and the two that were removed

The framework knows four login paths: **form login**, **OAuth2/OIDC**, **one-time token** (the
magic link by mail) and, only where the instance chooses it, the **e-mail code** (below). Which of them the login page offers is configuration, see
[Login links](../LOGIN_LINKS.md). All of them run through the same gates (account lockout, session fixation, second factor).

There used to be two more. Both have been removed, and both are still documented here, because
their rationale explains why there should not be a third special path.

## E-mail code: `/anmelden` (Karte 3156, `plaintext.login.art=email-code`)

The mailbox is the proof, as with the magic link and the password reset. The pages do not exist without the setting.

- **Two secrets per mail**, both single use and valid for ten minutes: a six-digit code, valid only in the browser that asked for
  it, and a link with 256 random bits for any browser. A new mail ends the one before.
- **Few tries:** five per code, counted in the database in the same statement that checks the limit, so that parallel requests
  gain nothing. Five mails per address in 15 minutes and 20 in 24 hours, which leaves at most 100 tries per address and day; on
  top the login bucket of the rate limit per IP address.
- **Opening the link signs nobody in.** Mail scanners open links; only the button on the page (POST with CSRF token) redeems.
- **The same answer for every address:** page, status and limits do not depend on whether an account exists; the mail leaves in
  the background. An account is created only after the proof.
- **Only hashes are stored.** The session keeps a secret of its own that finds the running sign-in and never leaves the server.
- **Same gates:** `SessionLoginFinalizer` as with the magic link, including lockout, session fixation and second factor.
- **Password without the old one:** in a session opened this way the profile of that very account sets a new password directly,
  because the account may have none anybody knows. The proof is the same as for the password reset. Never while impersonating.

## Removed: `GET /token-login?token=` (card 560, 05.08.2026)

The endpoint exchanged an ApiToken JWT for a fully fledged browser session, intended for
script-driven or kiosk callers (UI tests, PageTester, ZAP, tournament kiosk).

**Why it is gone:** it was a second door next to the marked one. A token that had been issued for
machine access produced a browser session there, carrying the **full database roles** of its
owner. Card 309 secured the path (gates, mandatory scope, emergency stop), card 544 narrowed the
default scope from `ADMIN` to `SESSION` — but as long as the door exists, it can be opened again.

**The precondition was a measurement, not an assumption:** no successful use over 30 days, measured
against the success message and with a positive control of the search itself.

**What was removed along with it:** `TokenLoginController` and its test,
`plaintext.security.token-login.*` (`TokenLoginProperties`), the `permitAll` entry and the CSRF
entry in `PlaintextSecurityConfig`, the rate-limit branch in the `RateLimitFilter`, and the
`SESSION` option in token issuance.

**What was NOT removed:** the scope **value** `SESSION` itself. Existing tokens carry it in their
claim; they remain valid and behave like `READ` tokens (the `McpBearerTokenFilter` does not know
the value and grants `SCOPE_READ`). It is merely no longer *offered* — the same treatment as
`EINTRAGEN` in card 545. The removal therefore needs no migration.

**Scripts now use the form login.**

## Removed: `GET /autologin?key=`

A static plaintext key in `my_user_entity.autologin_key`, neither expiring nor revocable.
Endpoint, column and configuration have been removed.

## Why there should be no further special path

Both removed paths were built the same way: a credential in the URL that opens a session without
a password being entered. Both were well meant (kiosk, automation), and in both of them a secret
issued for a narrow purpose ended up yielding a full session. Anyone with a similar need should
satisfy it inside the existing paths — not next to them.
