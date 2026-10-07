-- OAuth 2.1 for MCP clients (oauth.rs): clients register themselves
-- (dynamic client registration), a person approves one on the consent page
-- (a grant, the original's "installation"), and the client trades the
-- authorization code (with PKCE) for short-lived access tokens and rotating
-- refresh tokens. Secrets are kept as hashes.
CREATE TABLE oauth_clients (
    client_id     text        PRIMARY KEY,
    client_name   text        NOT NULL,
    redirect_uris jsonb       NOT NULL,
    secret_hash   text,                              -- confidential clients only
    created       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE oauth_grants (
    grant_id     uuid        PRIMARY KEY,
    client_id    text        NOT NULL REFERENCES oauth_clients ON DELETE CASCADE,
    user_id      uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    scope        text        NOT NULL,
    created      timestamptz NOT NULL DEFAULT now(),
    last_used    timestamptz,
    revoked      timestamptz
);
CREATE INDEX oauth_grants_user ON oauth_grants (user_id) WHERE revoked IS NULL;

CREATE TABLE oauth_codes (
    code_hash      text        PRIMARY KEY,
    grant_id       uuid        NOT NULL REFERENCES oauth_grants ON DELETE CASCADE,
    redirect_uri   text        NOT NULL,
    code_challenge text        NOT NULL,
    expires        timestamptz NOT NULL,
    used           timestamptz
);

CREATE TABLE oauth_tokens (
    token_hash text        PRIMARY KEY,
    grant_id   uuid        NOT NULL REFERENCES oauth_grants ON DELETE CASCADE,
    kind       text        NOT NULL,                 -- access | refresh
    expires    timestamptz NOT NULL,
    revoked    timestamptz,
    created    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX oauth_tokens_grant ON oauth_tokens (grant_id);
