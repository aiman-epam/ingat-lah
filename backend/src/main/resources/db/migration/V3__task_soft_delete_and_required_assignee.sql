-- Slice 3 changes to tasks. V1 already created:
--   status/priority with defaults and CHECK constraints (ck_tasks_status, ck_tasks_priority)
--   indexes on owner_id and assignee_id

-- Soft delete: deleted rows stay so task history (slice 5) remains readable.
ALTER TABLE tasks ADD COLUMN deleted_at TIMESTAMPTZ;

-- Every task has an assignee (the owner, until teams exist).
UPDATE tasks SET assignee_id = owner_id WHERE assignee_id IS NULL;
ALTER TABLE tasks ALTER COLUMN assignee_id SET NOT NULL;

-- V1's ON DELETE SET NULL contradicts NOT NULL, so recreate the FK without it.
ALTER TABLE tasks DROP CONSTRAINT fk_tasks_assignee;
ALTER TABLE tasks ADD CONSTRAINT fk_tasks_assignee FOREIGN KEY (assignee_id) REFERENCES users (id);

-- Match the API limit (2000) at the database level.
ALTER TABLE tasks ALTER COLUMN description TYPE VARCHAR(2000);

CREATE INDEX idx_tasks_status ON tasks (status);
CREATE INDEX idx_tasks_priority ON tasks (priority);
CREATE INDEX idx_tasks_deleted_at ON tasks (deleted_at);
