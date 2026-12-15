-- Teams (BE 7.0). A team has members, and exactly one of them is the leader. Tasks do not know about teams yet:
-- tasks.team_id comes in a later migration. A deleted team is hidden with deleted_at, like a task, and its members stay.
-- A new table only, so the previous app version runs on this schema unchanged.

CREATE TABLE teams
(
    id         UUID         PRIMARY KEY,
    name       VARCHAR(100) NOT NULL,
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- created_at is the moment the user joined.
CREATE TABLE team_members
(
    id         UUID        PRIMARY KEY,
    team_id    UUID        NOT NULL,
    user_id    UUID        NOT NULL,
    role       VARCHAR(10) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_team_members_team FOREIGN KEY (team_id) REFERENCES teams (id),
    CONSTRAINT fk_team_members_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uk_team_members_team_user UNIQUE (team_id, user_id),
    CONSTRAINT ck_team_members_role CHECK (role IN ('LEADER', 'MEMBER'))
);

-- One leader per team, enforced by the database and not only by the service.
CREATE UNIQUE INDEX uk_team_members_one_leader ON team_members (team_id) WHERE role = 'LEADER';
