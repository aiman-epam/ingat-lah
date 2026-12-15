-- Team task history (BE 7.3, ADR-0002). One row for every change to a task that belongs to a team. A personal task
-- writes nothing. Rows are written by the service in the same transaction as the change, and are never updated or
-- deleted (the entity is immutable and its repository has no update or delete). They stay after a task is soft-deleted.
-- user ids in old_value and new_value are written as text. A new table only, so the previous app version runs on this schema.

CREATE TABLE task_history
(
    id         UUID         PRIMARY KEY,
    task_id    UUID         NOT NULL,
    team_id    UUID         NOT NULL,
    changed_by UUID         NOT NULL,
    action     VARCHAR(20)  NOT NULL,
    field      VARCHAR(30),
    old_value  TEXT,
    new_value  TEXT,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_task_history_task FOREIGN KEY (task_id) REFERENCES tasks (id),
    CONSTRAINT fk_task_history_team FOREIGN KEY (team_id) REFERENCES teams (id),
    CONSTRAINT fk_task_history_changed_by FOREIGN KEY (changed_by) REFERENCES users (id),
    CONSTRAINT ck_task_history_action CHECK (action IN ('CREATED', 'STATUS_CHANGED', 'ASSIGNED', 'UPDATED', 'COMPLETED', 'DELETED'))
);

-- Every timeline asks for one task's rows in order. On 750,000 rows (150,000 tasks, 5 each) the lookup was a parallel
-- sequential scan, 26.5 ms in all, and a bitmap index scan with this index (6.1 ms in all, most of it the test's own sub-select).
CREATE INDEX idx_task_history_task_id ON task_history (task_id, created_at);
