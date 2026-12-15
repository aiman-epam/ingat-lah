-- Team tasks (BE 7.2). A task with a team_id belongs to that team and is shared by its members. A task without one is
-- personal, as before. team_id is set when the task is created and never changed.
-- assignee_id becomes nullable: a task is unassigned when its assignee leaves the team (V3 made it required).
-- The previous app version fails on a task without an assignee, so this migration is not safe to roll back once
-- a team task has lost its assignee.

ALTER TABLE tasks ADD COLUMN team_id UUID;
ALTER TABLE tasks ADD CONSTRAINT fk_tasks_team FOREIGN KEY (team_id) REFERENCES teams (id);
ALTER TABLE tasks ALTER COLUMN assignee_id DROP NOT NULL;

-- The board asks for one team's tasks (GET /api/tasks?teamId=). On 150,000 tasks (50,000 of them in teams) that took
-- 10.3 ms with a sequential scan and 1.2 ms with this index. Most tasks are personal, so the index covers team tasks only.
CREATE INDEX idx_tasks_team_id ON tasks (team_id) WHERE team_id IS NOT NULL;
