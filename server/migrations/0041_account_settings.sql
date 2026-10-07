-- Account settings (the original's settings.account.views): two-factor
-- recovery codes, re-authentication before sensitive changes, and the
-- profile photo.

-- When the session last proved who it is (password or two-factor code)
-- again: sensitive changes need that, or a fresh sign-in, in the last minutes.
ALTER TABLE sessions ADD COLUMN reauthed timestamptz;

-- One-time codes to sign in (or re-authenticate) without the authenticator
-- app, made when two-factor sign-in is turned on. Kept hashed.
CREATE TABLE recovery_codes (
    user_id   uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    code_hash text NOT NULL,
    used      timestamptz,
    PRIMARY KEY (user_id, code_hash)
);

-- The profile photo (a small square picture), served at /avatars/{user_id}.
CREATE TABLE user_photos (
    user_id      uuid PRIMARY KEY REFERENCES users ON DELETE CASCADE,
    content_type text NOT NULL,
    bytes        bytea NOT NULL,
    updated      timestamptz NOT NULL DEFAULT now()
);
