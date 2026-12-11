-- The token a refresh token replaced when it was rotated (NULL for the first token of a login).
-- Lets the grace window allow at most one extra re-issue per rotated token.
-- No foreign key on purpose: the nightly purge deletes expired rows in any order.
ALTER TABLE refresh_tokens ADD COLUMN parent_id UUID;

CREATE INDEX idx_refresh_tokens_parent_id ON refresh_tokens (parent_id);
