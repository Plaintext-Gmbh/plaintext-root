# Creating Flyway Database Migrations

## Overview

Plaintext Root uses [Flyway](https://flywaydb.org/) for database schema management. Migrations are SQL files that are automatically executed on application startup.

**Database:** PostgreSQL (development via Docker Compose, tests against an embedded PostgreSQL).

## Migration File Location

Each module can have its own migrations in:

```
{module}/src/main/resources/db/migration/
```

All migrations from all modules on the classpath are discovered and executed in order.

## Naming Convention

```
V{timestamp}__{description}.sql
```

- **V**: Prefix (required by Flyway)
- **{timestamp}**: Unix time in seconds (sorts in the order the migrations were written)
- **__**: Double underscore separator (required by Flyway)
- **{description}**: Snake_case description of the change

### Examples

```
V820503544__create_webapp_tables.sql
V1770481749__add_expires_at_and_enlarge_token.sql
```

## Generating a Timestamp

```bash
date +%s
```

> **The epoch changed, and the old one now sorts wrong.** The oldest migrations count seconds from 1 January 2000 (eleven of
> them are still here, `820…` to `838…` million); everything written since March 2026 uses Unix time. A number computed the
> old way today would sort **below every newer migration** and be applied out of order. `PlaintextFlywayVersionSchemaTest`
> checks the scheme.

The number must be unique across all modules and applications that share a database. The CI step `flyway-dubletten` reports
duplicates in this repository.

## Writing Migrations

### SQL Syntax

Write migrations in **PostgreSQL syntax** — PostgreSQL is the only database the framework runs on (there is no H2/HSQLDB fallback; `BIGSERIAL` and friends are fine):

```sql
-- Use IF NOT EXISTS for idempotent table creation
CREATE TABLE IF NOT EXISTS my_table (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    active BOOLEAN DEFAULT TRUE,
    created_date TIMESTAMP,
    last_modified_date TIMESTAMP,
    mandat VARCHAR(255)
);

-- Add columns safely
ALTER TABLE my_table ADD COLUMN IF NOT EXISTS new_column VARCHAR(100);

-- Create indexes
CREATE INDEX IF NOT EXISTS idx_my_table_name ON my_table(name);
```

### Common Data Types

| Type | Description |
|------|-------------|
| `BIGSERIAL` | Auto-increment BIGINT |
| `SERIAL` | Auto-increment INT |
| `VARCHAR(n)` | Variable-length string |
| `TEXT` | Unlimited text |
| `BOOLEAN` | True/false |
| `TIMESTAMP` | Date and time |
| `BYTEA` | Binary data |
| `INTEGER` | 32-bit integer |
| `BIGINT` | 64-bit integer |

### Base Entity Columns

If your entity extends `SuperModel`, include these standard columns:

```sql
CREATE TABLE IF NOT EXISTS my_entity (
    id BIGSERIAL PRIMARY KEY,

    -- Your fields
    name VARCHAR(255),

    -- SuperModel fields (multi-tenancy + audit)
    mandat VARCHAR(255),
    created_by VARCHAR(255),
    created_date TIMESTAMP,
    last_modified_by VARCHAR(255),
    last_modified_date TIMESTAMP,
    deleted BOOLEAN DEFAULT FALSE,
    tags VARCHAR(5000)
);
```

## Best Practices

1. **Never modify existing migrations** — Create new ones instead
2. **Expand, then contract** — During a rollout the old and the new version run against the same database. Add first; remove only in a later release, once nothing uses it any more. CI checks migrations for this
3. **Use `IF NOT EXISTS`** — Makes migrations idempotent
4. **One change per migration** — Easier to debug
5. **Test locally** — `docker compose up` starts PostgreSQL, app runs migrations on startup
6. **Include rollback comments** — Document how to undo if needed
7. **Add indexes for foreign keys** — PostgreSQL doesn't auto-index FKs

## Development Setup

```bash
docker compose up -d                           # PostgreSQL on port 5434
mvn spring-boot:run -pl plaintext-root-webapp  # applies the migrations at startup
```

## Configuration

```yaml
# application.yml
spring:
  flyway:
    enabled: true
    locations: classpath:db/migration
    baseline-on-migrate: true     # Creates baseline for existing DBs
    out-of-order: true            # Allows migrations from different modules
    validate-on-migrate: false    # Applied migrations of removed modules do not block the start
```

## Troubleshooting

### Migration fails on startup

The app does not start. `FlywayRepairCallback` only removes the failed entry from the history, so the next start runs
the migration again. Fix the cause, then restart.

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
