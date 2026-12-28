-- When the due date reminder email of a task was claimed for sending. NULL means not sent yet.
-- reminder_failures counts the mails that failed. After 3 the job stops trying that task, so a bad address cannot
-- fill every run. Changing the due date resets both (Task.setDueDate).
ALTER TABLE tasks ADD COLUMN reminder_sent_at TIMESTAMPTZ;
ALTER TABLE tasks ADD COLUMN reminder_failures SMALLINT NOT NULL DEFAULT 0;
