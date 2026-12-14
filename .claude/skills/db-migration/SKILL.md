---
name: db-migration
description: Use when adding or changing a Flyway migration or any schema change in backend/ (tables, columns, constraints, indexes). Covers naming, the upgrade test with data, proof for indexes, and rollback notes.
---

# Database migrations

The schema changes only through Flyway, and Hibernate runs with `ddl-auto=validate`, so an entity that does not match the schema stops the app at startup.

## The file
- Path: `backend/src/main/resources/db/migration/V<n>__<what_it_does>.sql`, with `n` one higher than the highest version on `origin/main`.
- If another open PR already uses that number, use the next one and say in the PR which must merge first.
- Never edit a migration that has merged. Add the next version.
- Start the file with a comment that says why the change exists. V1 to V5 do this.

## Conventions
- Time columns are `TIMESTAMPTZ`, mapped to `Instant`.
- Enums are `VARCHAR` plus a `CHECK`, mapped with `@Enumerated(STRING)`.
- Names: `uk_` (unique), `fk_` (foreign key), `ck_` (check), `idx_` (index).
- Ids are UUID v7, generated in Java, so tables have no database default for ids. A migration cannot make a v7 id. If it must create rows for existing data, key them by an id that already exists (V5 uses the user's id). If that is not possible, ask the owner.

## Changing existing data or constraints
- A new `NOT NULL`, `CHECK` or smaller column needs the existing rows fixed first: update, then add the constraint (V3 does this for `assignee_id`).
- A local database that already ran a later-numbered migration from another branch must be reset. Tell the user before running `docker compose down -v`, because it deletes their local data.

## Test the upgrade, not only a fresh database
A fresh database has no rows to move, so every test passes on it. When a migration moves or rewrites data, add a test like `UserCredentialsMigrationTest`:
1. Start a `postgres:17-alpine` Testcontainer and migrate to the previous version with Flyway `target`.
2. Insert rows with values you can recognise afterwards (fixed timestamps, distinct hashes).
3. Migrate to the latest version.
4. Assert that every row arrived unchanged, the old column is gone, and any cascade works.
5. Break the migration on purpose (leave out the copy, or the timestamps) and confirm the test fails. Then restore it.

## Indexes
Add one only when a query plan asks for it. Measure on a throwaway PostgreSQL 17 with generated data (about 150,000 rows), run `EXPLAIN (ANALYZE, BUFFERS)` on the query the app really sends, and check the row counts of the data first. Put the timings and the plan's index in the decisions entry. Every index slows every write, so drop one that no query uses (#27).

## Rollback and old app versions
Flyway has no down migrations. In the decisions entry, say whether the previous app version can run on the new schema. A migration that copies and drops in one step (V5) cannot be rolled back, and an old instance fails against it. That is fine for one instance. When more than one replica runs, or a rollback must work, split it: add and copy in one release, drop in a later one.

## Finish
Update the entity, run `./mvnw verify`, add the decisions entry, and update the `Migrations` line in `STATUS.md`. For the rest, follow the `finish-slice` skill.
