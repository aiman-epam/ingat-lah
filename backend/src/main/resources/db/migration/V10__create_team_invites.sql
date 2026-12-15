-- Invite links for teams (BE 7.1). The raw token is shown once and never stored: only its SHA-256 hash is.
-- A team has at most one active (not revoked) link, enforced here and not only in the service. Making a new link
-- revokes the old one first. A new table only, so the previous app version runs on this schema unchanged.

CREATE TABLE team_invites
(
    id         UUID        PRIMARY KEY,
    team_id    UUID        NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_by UUID        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_team_invites_team FOREIGN KEY (team_id) REFERENCES teams (id),
    CONSTRAINT fk_team_invites_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT uk_team_invites_token_hash UNIQUE (token_hash)
);

CREATE UNIQUE INDEX uk_team_invites_one_active ON team_invites (team_id) WHERE revoked_at IS NULL;
