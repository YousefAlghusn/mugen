---
name: add-migration
description: Use when a Mugen service needs a new table, column, index or constraint, or when an entity's mapping no longer matches the schema (Hibernate "Schema-validation" failure at startup).
argument-hint: "<service> <what changes, e.g. mugen-user add bio column>"
---

# Add a Flyway migration

Flyway owns every schema; Hibernate only validates (`ddl-auto: validate`), so a mapping
that drifts from the migrations fails at startup, not at runtime.

## Rules
- **Never edit a migration that has run anywhere.** Flyway checksums it; a changed file
  fails every existing database. Fix forward with a new version.
- **Next number, no gaps reused:** `ls services/<svc>/src/main/resources/db/migration`
  → `V<n+1>__<verb>_<subject>.sql` (`V4__add_bio_to_user_profiles.sql`). `V1000+` is
  reserved for schema shipped by shared modules (the outbox).
- **The dialect is the service's database** — SQL Server for mugen-auth
  (`UNIQUEIDENTIFIER`, `DATETIME2`, `NVARCHAR`, filtered unique indexes), Postgres for
  mugen-user and mugen-payment (`UUID`, `TIMESTAMPTZ`, `TEXT`). Copy the shape of the
  service's own earlier migrations.
- **A header comment says why** the change exists (see `mugen-user/.../V3__add_follower_counts.sql`),
  never what the SQL already says.
- **Constraints the code relies on live in the database**: a unique index is what
  closes a check-then-insert race; the code then handles `DataIntegrityViolationException`.
- New NOT NULL column on a table with rows: give it a `DEFAULT`, or add nullable,
  backfill, then constrain — in one migration only if the table is small.
- Change the entity in the same commit, so validate passes.

## Prove it
1. `./mvnw -o -pl services/<svc> -am verify` — every integration test boots against the
   real database container, so Flyway runs the new version and Hibernate validates it.
   A green integration tier is the proof that migration and mapping agree.
2. Only if the migration adds a constraint behaviour depends on (unique, check,
   cascade): one integration test that the database refuses the bad row. A column or
   table on its own earns no test of its own.
