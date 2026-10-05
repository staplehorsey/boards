-- Sharing a board or folder beyond (or within) its workspace: with a user, a
-- team, or anyone who has the link.
CREATE TABLE shares (
    share_id     uuid PRIMARY KEY,
    item_id      uuid NOT NULL REFERENCES items ON DELETE CASCADE,
    grantee_kind text NOT NULL,                 -- user | team | link
    grantee_id   uuid,                          -- the user or team
    link_hash    text UNIQUE,                   -- for link shares
    role         text NOT NULL DEFAULT 'viewer',-- viewer | member (can edit)
    created_by   uuid REFERENCES users ON DELETE SET NULL,
    created      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX shares_item ON shares (item_id);
CREATE INDEX shares_grantee ON shares (grantee_kind, grantee_id);
CREATE UNIQUE INDEX shares_one_per_grantee ON shares (item_id, grantee_kind, grantee_id) WHERE grantee_id IS NOT NULL;

-- Link shares a user has opened, so they find the item again.
CREATE TABLE share_visits (
    share_id uuid NOT NULL REFERENCES shares ON DELETE CASCADE,
    user_id  uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    visited  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (share_id, user_id)
);
