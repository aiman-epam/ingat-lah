-- When the due date reminder email of a task was claimed for sending. NULL means not sent yet.
-- Changing the due date sets it back to NULL (Task.setDueDate), so the new date gets its own reminder.
ALTER TABLE tasks ADD COLUMN reminder_sent_at TIMESTAMPTZ;
