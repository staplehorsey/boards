-- Built-in accounts (Personal and Team editions, no identity provider):
-- password hashes, two-factor (TOTP), lockout after repeated failures.
ALTER TABLE users
    ADD COLUMN password_hash  text,
    ADD COLUMN totp_secret    text,
    ADD COLUMN totp_enabled   boolean NOT NULL DEFAULT false,
    ADD COLUMN failed_logins  integer NOT NULL DEFAULT 0,
    ADD COLUMN locked_until   timestamptz;

-- A session that still has to set up two-factor sign-in (its workspace
-- requires it) can only do that.
ALTER TABLE sessions ADD COLUMN needs_totp boolean NOT NULL DEFAULT false;

-- One-time password reset links (made by an admin, or emailed).
CREATE TABLE password_resets (
    token_hash text PRIMARY KEY,
    user_id    uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    created_by uuid REFERENCES users ON DELETE SET NULL,
    created    timestamptz NOT NULL DEFAULT now(),
    expires    timestamptz NOT NULL,
    used       timestamptz
);

-- Each workspace's sign-in settings: password on/off, require 2FA.
ALTER TABLE workspaces
    ADD COLUMN password_sign_in boolean NOT NULL DEFAULT true,
    ADD COLUMN require_2fa      boolean NOT NULL DEFAULT false;

-- Single sign-on providers a workspace has turned on. In Zitadel mode they
-- live in the workspace's Zitadel organization too (idp_id).
CREATE TABLE sso_providers (
    provider_id     uuid PRIMARY KEY,
    workspace_id    uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    kind            text NOT NULL,              -- google | microsoft | oidc | saml
    name            text NOT NULL,
    client_id       text NOT NULL DEFAULT '',
    client_secret   text NOT NULL DEFAULT '',
    issuer          text NOT NULL DEFAULT '',   -- oidc issuer; microsoft tenant
    metadata_url    text NOT NULL DEFAULT '',   -- saml
    allowed_domains text NOT NULL DEFAULT '',   -- comma-separated email domains that may join
    idp_id          text,
    created         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX sso_providers_workspace ON sso_providers (workspace_id);
