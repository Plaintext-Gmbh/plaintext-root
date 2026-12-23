# Audit-Log destruktiver Aktionen (append-only)

Generic audit log *who/when/what* for destructive operations (`destructive_action_audit`,
entity `DestructiveActionAudit`, migration `V1784705858`). Every app of the family
(root/app/guild/iot/schuetu) holds its **own local copy** of the table and writes through
`DestructiveActionAuditService.logDestructiveAction` — no cross-service calls.

> **Security default: append-only (Karte 2888, seit 3.159.0).** Entries can be created by
> the code path only; nobody can alter or remove them — not via UI, not via the generic
> service, not via SQL from the application. An admin (or a stolen admin token) must not be
> able to wipe traces of their own changes.

## Who may read

| Role | Scope |
| --- | --- |
| `ADMIN` | none: `DestructiveActionAuditRepository` has no `findByMandat(String)`, so `adminentities.html` never could load the entries and no longer offers them (Karte 3112) |
| `ROOT` | all entries (`rootentities.html`) |

Reading stays untouched: the entity deliberately does **not** appear in the
`SECURITY_SENSITIVE_ENTITIES` filter of `EntityRegistryService` — only the mutating actions
are locked down.

## Where mutation is blocked (three layers)

| Layer | Place | Effect |
| --- | --- | --- |
| UI | `includes/entityverwaltung.xhtml` + `AbstractEntityBackingBean` | *Neu/Bearbeiten/Löschen* disabled for the audit entity (Admin and Root); server side the actions reject with a message |
| Service | `JpaEntityService.save/delete` | throws `IllegalStateException` for `DestructiveActionAudit` — also blocks overwrite via the JSON import |
| Database | trigger `trg_destructive_action_audit_anhaengend` (migration `V1797272928`) | `BEFORE UPDATE OR DELETE` raises an exception; insert-only even against direct table access |

`DestructiveActionAuditService` writes directly on the repository and is intentionally not
affected by the service-layer guard.

## Rollback / manual cleanup

If entries ever have to be removed (e.g. legal erasure), a database operator drops the
trigger and deletes manually — that action is then visible in the database's own logs, and
remains the conscious exception, not the default:

```sql
DROP TRIGGER trg_destructive_action_audit_anhaengend ON destructive_action_audit;
```

## Test

`JpaEntityServiceTest`, `AdminEntityBackingBeanTest`, `RootEntityBackingBeanTest`: an
admin delete attempt is rejected, the repository is never touched.
