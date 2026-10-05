-- Workspaces are the tenants: each has its own members, teams, items, billing
-- and optional custom domains. A workspace maps to an identity-provider
-- organization.
CREATE TABLE workspaces (
    workspace_id    uuid PRIMARY KEY,
    name            text NOT NULL,
    idp_org_id      text UNIQUE,
    plan            text NOT NULL DEFAULT 'free',         -- free | solo | teams
    plan_status     text NOT NULL DEFAULT 'active',       -- active | past_due | canceled
    stripe_customer text UNIQUE,
    stripe_subscription text UNIQUE,
    last_stag       bigint NOT NULL DEFAULT 0,
    created         timestamptz NOT NULL DEFAULT now(),
    deleted         timestamptz
);

CREATE TABLE users (
    user_id     uuid PRIMARY KEY,
    idp_subject text UNIQUE NOT NULL,
    email       text NOT NULL,
    name        text NOT NULL DEFAULT '',
    avatar_url  text,
    created     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX users_email ON users (lower(email));

CREATE TABLE members (
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    user_id      uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    role         text NOT NULL DEFAULT 'member',          -- owner | admin | member | viewer
    joined       timestamptz NOT NULL DEFAULT now(),
    last_active  timestamptz,
    PRIMARY KEY (workspace_id, user_id)
);
CREATE INDEX members_user ON members (user_id);

CREATE TABLE teams (
    team_id      uuid PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    name         text NOT NULL,
    created      timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE team_members (
    team_id uuid NOT NULL REFERENCES teams ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    role    text NOT NULL DEFAULT 'member',               -- admin | member
    PRIMARY KEY (team_id, user_id)
);

CREATE TABLE invitations (
    invitation_id uuid PRIMARY KEY,
    workspace_id  uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    email         text NOT NULL,
    role          text NOT NULL DEFAULT 'member',
    invited_by    uuid REFERENCES users ON DELETE SET NULL,
    token_hash    text NOT NULL UNIQUE,
    created       timestamptz NOT NULL DEFAULT now(),
    accepted      timestamptz,
    revoked       timestamptz
);
CREATE UNIQUE INDEX invitations_open ON invitations (workspace_id, lower(email)) WHERE accepted IS NULL AND revoked IS NULL;

-- Custom domains serve a workspace (kind 'host'); email domains let people
-- with matching addresses join (kind 'join').
CREATE TABLE domains (
    domain       text PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    kind         text NOT NULL DEFAULT 'host',            -- host | join
    verify_token text NOT NULL,
    verified     timestamptz,
    created      timestamptz NOT NULL DEFAULT now()
);

-- Everything the client keeps as items (folders, boards, board objects, …).
-- `data` is the client's transit-encoded payload, kept as-is.
CREATE TABLE items (
    item_id      uuid PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    parent_id    uuid,
    item_type    text NOT NULL,
    data         text NOT NULL,
    title        text NOT NULL DEFAULT '',
    stag         bigint NOT NULL,
    created_by   uuid REFERENCES users ON DELETE SET NULL,
    created      timestamptz NOT NULL DEFAULT now(),
    updated      timestamptz NOT NULL DEFAULT now(),
    deleted      timestamptz
);
CREATE INDEX items_workspace_stag ON items (workspace_id, stag);
CREATE INDEX items_parent ON items (parent_id);

CREATE TABLE sessions (
    session_hash text PRIMARY KEY,
    user_id      uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    created      timestamptz NOT NULL DEFAULT now(),
    expires      timestamptz NOT NULL
);

CREATE TABLE api_tokens (
    token_id     uuid PRIMARY KEY,
    token_hash   text NOT NULL UNIQUE,
    user_id      uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    workspace_id uuid REFERENCES workspaces ON DELETE CASCADE,
    name         text NOT NULL,
    created      timestamptz NOT NULL DEFAULT now(),
    last_used    timestamptz,
    revoked      timestamptz
);

CREATE TABLE stripe_events (
    event_id text PRIMARY KEY,
    received timestamptz NOT NULL DEFAULT now()
);
