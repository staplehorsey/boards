-- More emails per account (the original's account.state.email): each is
-- verified with a six-digit code mailed to it. A verified one belongs to one
-- account only. The account's default email stays in users.email.
CREATE TABLE user_emails (
    user_id      uuid NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    email        text NOT NULL,
    verified     timestamptz,
    code_hash    text,
    code_expires timestamptz,
    attempts     int NOT NULL DEFAULT 0,
    sent         timestamptz,
    sends_today  int NOT NULL DEFAULT 0,
    created      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, email)
);
CREATE UNIQUE INDEX user_emails_verified ON user_emails (lower(email)) WHERE verified IS NOT NULL;
CREATE INDEX user_emails_email ON user_emails (lower(email));

-- The email a member uses in a workspace (for its notifications); NULL is
-- the account's default email.
ALTER TABLE members ADD COLUMN email text;
