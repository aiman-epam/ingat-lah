-- Team tasks get a fourth status, IN_REVIEW, between IN_PROGRESS and DONE (BE 7.4, #95).
-- A personal task has no team_id and can never be in review, so the database refuses that too.
-- Existing rows keep their status: the new check only widens the old one.
ALTER TABLE tasks DROP CONSTRAINT ck_tasks_status;
ALTER TABLE tasks ADD CONSTRAINT ck_tasks_status CHECK (status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'));
ALTER TABLE tasks ADD CONSTRAINT ck_tasks_in_review_team CHECK (status <> 'IN_REVIEW' OR team_id IS NOT NULL);
