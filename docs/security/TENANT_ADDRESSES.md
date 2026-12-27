# One address per tenant

Several tenants share one instance, each under an address of its own (Karte 3280). Off by default; without
`plaintext.adressen.endung` nothing changes.

```mermaid
graph LR
    A["a-studio.example.com"] --> F
    B["b-studio.example.com"] --> F
    F["AdressFilter<br/>looks the host up in mandat_adresse"] -->|active| T["session works in the tenant<br/>of the address"]
    F -->|unknown, waiting, suspended| N["404 without any tenant"]
    F -->|account without access| L["signed out, back to the sign-in"]
```

| Setting (`plaintext.adressen.`) | Default | Meaning |
|---|---|---|
| `endung` | empty = off | fixed end of every address, e.g. `-studio.example.com`. Needs `plaintext.baseurl` |
| `gesperrt` | empty | names nobody may take, on top of the built-in ones (`www`, `app`, `login`, `test` …) |
| `pruef-url` | `https://{adresse}/nosec/mandat-adresse` | where the check calls, for instances without access to the internet |

## Rules

- **The host is only compared with the table.** No link is ever built from it. A name without a dot, `localhost` and IP addresses count as
  the instance's own address, for health checks.
- **Who gets in under the address of a tenant:** accounts of that tenant, `ROOT`, and plain customers of another tenant if self-registration is
  on in this one. A plain customer has no role beyond `user` and `plaintext.selfservice.standard-rollen`, neither stored nor in the session.
  Roles belong to the account and not to the tenant, therefore nobody with any further role gets into a second tenant this way.
- A customer keeps one account and one home tenant. The other tenant applies to the session only, nothing is stored. Each tenant sees only
  its own data, as everywhere.
- Under the address of a tenant there is no other tenant to switch to, not even for `ROOT`; for customers that holds everywhere. The switch in
  the header then stores nothing.
- While a customer works in a tenant that is not the own one (`MandatAdressen.istZuBesuch()`), nothing is issued that outlives the session. API
  tokens check that; a module with credentials of its own must do the same, while the person is still signed in. An OAuth module asks when
  consent is given, not at the token endpoint. Check this before setting `plaintext.adressen.endung` on an instance with such a module.
- `plaintext.selfservice.standard-rollen` count as customer roles in every tenant, so never put an administrative role there.
- A session used under the address of another tenant ends.
- **The instance's own address** works as before. Only customers of a tenant with an address of its own work there in
  `plaintext.selfservice.default-mandat`, the tenant whose public pages that address shows, if self-registration is on there.
- New accounts (e-mail code, registration, OIDC) belong to the tenant of the address.

## Links

`EigeneAdresse.basis` returns the main address of the tenant first, then `app.ownhost` and the rest as before. It also comes before the
`public-base-url` of self-service and magic link. Code that knows the tenant but has no session, such as a background job, asks
`MandatAdressen.basis(tenant, default)`; public pages ask `MandatAdressen.oeffentlichesMandat()`.

## Administration

`ADMIN` and `ROOT` enter addresses of the active tenant under *Admin → Addresses* or through MCP (`list_mandat_adressen`,
`add_mandat_adresse`, `check_mandat_adresse`, `set_mandat_hauptadresse`, `delete_mandat_adresse`, `release_mandat_adresse`). At most five per tenant.

**An address that was active once stays with its tenant.** Removing it only takes it out of service (`ENTFERNT`): DNS still leads here, so another
tenant entering the name would get the visitors of old links at once. The tenant itself can enter it again; only `ROOT` releases it.
That outlives the tenant: when it is deleted, the name stays reserved without tenant and person, and only `ROOT` sees and releases it.

An address counts only after the check: the application calls it from outside and expects the value it stored for it. That proves DNS,
proxy and certificate in one go. `AdressenCron` repeats it every hour, switches waiting addresses on and suspends one after 24 failures
in a row. The first active address becomes the main address. A change reaches the second slot within 15 seconds.

**Per tenant, outside the application:** the DNS record and the route to the proxy, but only after the right tenant has entered the address.
A name that already leads here becomes active for whoever enters it first. **Once per instance:** the proxy passes on the requested
host and replaces `X-Forwarded-Host` sent by a client; without access to the internet it also forwards the check to names with this ending.

Domains of customers are not possible yet: `endung` is fixed, and `AdressPruefung` must go through `AusgehendesZiel` first.
