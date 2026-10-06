-- Custom emojis: pictures a workspace's members add and use in reactions and
-- text (`emoji.*`). The picture is an upload (assets), read at /assets/{id}.
CREATE TABLE emojis (
    emoji_id     uuid        PRIMARY KEY,
    workspace_id uuid        NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    name         text        NOT NULL,
    asset_id     uuid        NOT NULL,
    created_by   uuid        REFERENCES users ON DELETE SET NULL,
    created      timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX emojis_name ON emojis (workspace_id, lower(name));

-- Favorites: each user's pinlist of items in a workspace, in order (`idx` is
-- a position; the list reads in `idx` order).
CREATE TABLE favorites (
    user_id      uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    workspace_id uuid        NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    item_id      uuid        NOT NULL,
    idx          bigint      NOT NULL,
    created      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, workspace_id, item_id)
);

-- A viewer's request to become an editor, until an admin answers.
CREATE TABLE role_requests (
    workspace_id uuid        NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    user_id      uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    role         text        NOT NULL DEFAULT 'member',
    created      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (workspace_id, user_id)
);

-- A person without access asking for it on a board or folder.
CREATE TABLE access_requests (
    request_id   uuid        PRIMARY KEY,
    item_id      uuid        NOT NULL REFERENCES items ON DELETE CASCADE,
    user_id      uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    message      text        NOT NULL DEFAULT '',
    status       text        NOT NULL DEFAULT 'pending',  -- pending | approved | denied
    created      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (item_id, user_id)
);

-- A link share's password (argon2), asked once from each person who opens it.
ALTER TABLE shares ADD COLUMN password_hash text;
