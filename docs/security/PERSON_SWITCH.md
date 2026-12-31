# Acting as somebody else

| Who | As whom |
|---|---|
| `ROOT` | everybody, from the user administration |
| an account named in `plaintext.personenwechsel` | invented people of one tenant (Karte 3442), from a page a module brings |

The own rights rest meanwhile: whoever acts as a customer is a customer. What is done is stored under the name of that person.
Every page shows who one is and «Zurück zu mir».

- **Recorded first.** Start and end are stored in `impersonation_audit` with the real account. Without the record there is no switch.
- **Not from a switch.** One has to return first, so the way back always leads to the real account.
- **Locking the real account** ends a running switch with the next request.

## Invented people

```yaml
plaintext:
  personenwechsel:
    mandat: beispiel          # holds nothing but invented people and data
    konten:
      12: [terminbuchung]     # account id: roles a person may have at most
```

Empty by default: then nobody gains anything. The list is read at the start; neither a page nor MCP changes it.

A switch needs all of this, checked by the server each time (`Personenwechsel`):

- The person belongs to that tenant and to no other.
- The person is locked ([Sign-in](LOGIN_PATHS.md#locked-accounts)), so no way of signing in is open, and the user name ends in `.invalid`.
- Every role of the person is in the list of the account. `user` needs no entry. Roles only ROOT may assign are refused even if listed;
  the one exception is `admin` for an account that is `ROOT` itself.
- The page is open at the instance's own address, and the tenant has no address of its own
  ([Tenant addresses](TENANT_ADDRESSES.md)): an address decides the tenant of a customer.

**Accounts of this tenant.** Only `ROOT` creates them, not from a switch, and only with a user name on `.invalid`; they are locked from the
start. This holds for every way: administration, import, registration, OIDC, moving an account here, an additional tenant
(`ErfundeneKonten`, on the entities). Only `ROOT` unlocks one, not from a switch either.

The same the other way round: whoever acts as an invented person creates, changes and unlocks no account of another tenant, moves none
out and gives no additional tenant.

## For a module

Whatever leaves the application asks `PlaintextSecurity.isErfundenesMandat(mandat)` first, with the tenant of the **data**: it also holds in a
cron job and for a link opened without sign-in. If `true`, nothing is sent and no link opens. `false` without the setting.

`PlaintextSecurity.getWechselziele()` lists the people for the signed-in account, empty for everybody else.
`startImpersonation(id)` checks again; `isImpersonating()` tells whether it worked.
