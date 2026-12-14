-- No query reads these three indexes. Every task query starts from owner_id (idx_tasks_owner_id), then filters and
-- sorts that one user's rows. status and priority have three values each, and deleted_at is NULL for almost every row,
-- so none of them can narrow a search. They only slow down every insert, status change and soft delete.
-- idx_tasks_owner_id and idx_tasks_assignee_id stay.

DROP INDEX idx_tasks_status;
DROP INDEX idx_tasks_priority;
DROP INDEX idx_tasks_deleted_at;
