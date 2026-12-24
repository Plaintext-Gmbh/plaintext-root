# Flyway migrations

Each module brings its migrations in `src/main/resources/db/migration/`. At the start the application applies the new ones of all modules.
The only database is PostgreSQL.

## Naming

```
V{Unix time in seconds}__{description}.sql      V1770481749__add_expires_at_and_enlarge_token.sql
```

Take the number from `date +%s`. It must be unique across all modules and applications that share a database; the CI step
`flyway-dubletten` finds duplicates in this repository.

> The oldest eleven migrations (`820…` to `838…` million) count seconds from 1 January 2000. Do not compute new numbers that way: they
> would sort below every newer migration. `PlaintextFlywayVersionSchemaTest` checks the scheme.

## Rules

1. **Never change a released migration.** Write a new one.
2. **Expand first, contract later.** During a rollout the old and the new version run against the same database. Add first, remove only in a
   later release, once nothing uses it any more. CI checks this.
3. **PostgreSQL syntax**, with `IF NOT EXISTS`, one change per file.
4. **Index your foreign keys**, PostgreSQL does not do it.

An entity that extends `SuperModel` needs these columns:

```sql
CREATE TABLE IF NOT EXISTS my_entity (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255),                 -- your fields
    mandat VARCHAR(255),
    created_by VARCHAR(255),
    created_date TIMESTAMP,
    last_modified_by VARCHAR(255),
    last_modified_date TIMESTAMP,
    deleted BOOLEAN DEFAULT FALSE,
    tags VARCHAR(5000)
);
```

## Configuration

An application brings its own `application.yml` and needs these values:

```yaml
spring:
  flyway:
    enabled: true
    locations: classpath:db/migration
    baseline-on-migrate: true
    out-of-order: true            # modules are released independently
    validate-on-migrate: false    # migrations of a removed module do not block the start
```

## Troubleshooting

### Migration fails on startup

The application does not start. `FlywayRepairCallback` removes the failed entry from the history, so the next start runs the migration again.
Fix the cause, then restart.

### Unique index fails on duplicate rows

`V1797969156` and `V1797969157` (card 3054) and the two `my_user_entity_*_eindeutig` migrations (card 3184)
and `cron_config_name_mandat_eindeutig` (card 3186) add a unique index and delete nothing. If a table still holds duplicates, the
migration aborts, every row stays and the new version does not start. The old code can create new duplicates at any time,
so count right before every rollout. All numbers must be 0:

```sql
SELECT 'mandate_menu_config' AS tabelle, count(*) - count(DISTINCT mandate_name) AS doppelte FROM mandate_menu_config
UNION ALL
SELECT 'simple_storable_entity', count(*) - count(DISTINCT unique_id) FROM simple_storable_entity
UNION ALL
SELECT 'my_user_entity.username', count(username) - count(DISTINCT username) FROM my_user_entity
UNION ALL
SELECT 'my_user_entity.oidc_subject', count(oidc_subject) - count(DISTINCT oidc_subject) FROM my_user_entity
UNION ALL
SELECT 'cron_config', count(*) - count(DISTINCT (cron_name, mandat)) FROM cron_config;
```

If not, take a dump, then look at the duplicates and decide which row stays:

```sql
SELECT c.id, c.mandate_name, c.is_whitelist_mode, m.menu_title
FROM mandate_menu_config c LEFT JOIN mandate_hidden_menus m ON m.config_id = c.id
WHERE c.mandate_name IN (SELECT mandate_name FROM mandate_menu_config GROUP BY mandate_name HAVING count(*) > 1)
ORDER BY c.mandate_name, c.id, m.menu_title;

-- my_object holds personal settings: do not paste it into tickets or logs
SELECT id, unique_id, version, length(my_object) FROM simple_storable_entity
WHERE unique_id IN (SELECT unique_id FROM simple_storable_entity GROUP BY unique_id HAVING count(*) > 1)
ORDER BY unique_id, id;
```

Usually keep the configuration with the most entries and the settings row with the highest `version`. Copy missing menu
entries to the row that stays, but only from a row with the same `is_whitelist_mode`: with the other mode they mean the
opposite. Then delete the other rows by id, in one transaction, and start the rollout again:

```sql
BEGIN;
DELETE FROM mandate_hidden_menus WHERE config_id = <id>;
DELETE FROM mandate_menu_config WHERE id = <id>;
DELETE FROM simple_storable_entity WHERE id = <id>;
COMMIT;
```

Two rows of the same job and tenant in `cron_config`: keep the one with the settings in use (`cron_expression`, `enabled`,
`startup`) and delete the other by id, no other table refers to it.

Two accounts with the same name need a decision by a person: roles, tenant and second factor may differ. Compare them by
id (`SELECT id, roles, oidc_subject IS NOT NULL, totp_enabled FROM my_user_entity WHERE username = …`), keep the one in
use and delete the other by id. Before that, look for its id in `api_token.user_id`, `user_session.user_id` and
`impersonation_audit`: tokens of the deleted id stop working, the audit rows stay as they are.

### Reset local database

```bash
docker compose down
mv ~/plaintext-root-db ~/plaintext-root-db.old   # the data lives here, not in a Docker volume
docker compose up -d                             # fresh database
```
