-- Email verification (BE 8.0). An account can log in only after its email is verified.
-- Every account that exists now counts as verified (its verification time is its creation time), so nobody is locked out.
-- Only new columns and a new table: the previous app version runs on this schema unchanged (it never sets the column,
-- so its new accounts stay unverified, and it does not check it at login).
-- A verification link is stored as a SHA-256 hash, like refresh tokens and invite links. A used link is deleted, so it
-- works once. A user has one row: a new link replaces the token in place, so the row also counts the mails sent in the
-- current window (send_count since window_started_at), which caps the mail to one address, and last_sent_at, which spaces them.

ALTER TABLE users ADD COLUMN email_verified_at TIMESTAMPTZ;
-- Every row has NULL here, so the WHERE changes nothing: it only says the update is meant for all existing users.
UPDATE users SET email_verified_at = created_at WHERE email_verified_at IS NULL;

CREATE TABLE email_verifications
(
    id         UUID        PRIMARY KEY,
    user_id    UUID        NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    last_sent_at TIMESTAMPTZ NOT NULL,
    window_started_at TIMESTAMPTZ NOT NULL,
    send_count SMALLINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_email_verifications_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uk_email_verifications_token_hash UNIQUE (token_hash),
    CONSTRAINT uk_email_verifications_user UNIQUE (user_id)
);
