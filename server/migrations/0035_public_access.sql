-- Public access on an item's own address, as the original has it
-- (`[:policy :public {:access :password :allow-visitor-updates}]`): anyone
-- who opens the board or folder's URL gets `access` (view, comment or
-- readwrite; `disabled` turns it off, here and for what is inside, until
-- something inside turns it on again), behind a password if it has one;
-- people who aren't signed in only view unless `allow_visitor_updates`.
-- The nearest item up the tree with a row decides.
CREATE TABLE item_public (
    item_id               uuid PRIMARY KEY REFERENCES items ON DELETE CASCADE,
    access                text NOT NULL,              -- disabled | view | comment | readwrite
    password_hash         text,
    allow_visitor_updates boolean NOT NULL DEFAULT false,
    updated_by            uuid REFERENCES users ON DELETE SET NULL,
    updated               timestamptz NOT NULL DEFAULT now()
);

-- Who opened an item by its public access (so it is listed as shared with
-- them, and its guests are known), and, for one with a password, has
-- entered it. A new password clears them.
CREATE TABLE public_visits (
    item_id uuid NOT NULL REFERENCES items ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    visited timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (item_id, user_id)
);

-- Link shares and their secret tokens are gone: old links stop working.
DROP TABLE share_visits;
DELETE FROM shares WHERE grantee_kind = 'link';
ALTER TABLE shares
    DROP COLUMN link_hash,
    DROP COLUMN link_token,
    DROP COLUMN password_hash,
    DROP COLUMN allow_anonymous;
