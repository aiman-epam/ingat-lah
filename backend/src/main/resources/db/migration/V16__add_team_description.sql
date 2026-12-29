-- A short text about a team, shown on its dashboard. NULL means none. The leader changes it (PATCH /api/teams/{id}).
-- Existing teams keep NULL, so no row needs fixing. The previous app version can run on this schema: it never reads the column.
ALTER TABLE teams ADD COLUMN description VARCHAR(500);
