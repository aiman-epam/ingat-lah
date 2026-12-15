-- Optimistic locking: every change to a task adds 1 to version, and an update that started from an older version is
-- rejected. Existing rows start at 0. The previous app version can still run on this schema, because the column has a
-- default and Hibernate's UPDATE without version simply never touches it.

ALTER TABLE tasks ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
