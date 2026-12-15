-- The app stores emails trimmed and lowercased, but the database did not enforce it: a row written by hand or by another
-- client could still differ only in case. This makes the database refuse it. uk_users_email stays, so the previous app
-- version runs on this schema unchanged (it only adds a second, stricter check).
-- If existing rows already collide after lowercasing, the migration stops with their emails instead of picking a winner.

DO $$
DECLARE
    duplicates TEXT;
BEGIN
    SELECT string_agg(DISTINCT lower(email), ', ') INTO duplicates
    FROM users
    WHERE lower(email) IN (SELECT lower(email) FROM users GROUP BY lower(email) HAVING count(*) > 1);
    IF duplicates IS NOT NULL THEN
        RAISE EXCEPTION 'Cannot add uk_users_email_lower: emails differ only in case: %', duplicates;
    END IF;
END $$;

CREATE UNIQUE INDEX uk_users_email_lower ON users (lower(email));
