-- The password hash gets its own table, so loading a user (for a task list, /me, ...) never reads it.
-- The primary key is the user's id: one credential per user, and no new id to generate (ids are UUID v7 from the
-- application, and the copy below has no way to make one).

CREATE TABLE user_credentials
(
    user_id       UUID         PRIMARY KEY,
    password_hash VARCHAR(100) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_user_credentials_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

INSERT INTO user_credentials (user_id, password_hash, created_at, updated_at)
SELECT id, password_hash, created_at, updated_at
FROM users;

ALTER TABLE users DROP COLUMN password_hash;
