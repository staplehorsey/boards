-- Anonymous visitors (visitors.rs): someone who opens a share link without
-- signing in gets an account of their own that can do nothing but use links,
-- with a session in the `boards_visitor` cookie. They are never members of a
-- workspace and are forgotten 30 days after their last visit.
ALTER TABLE users ADD COLUMN visitor boolean NOT NULL DEFAULT false;
CREATE INDEX users_visitors ON users (created) WHERE visitor;

-- A link share's settings for those visitors (the original's public access
-- `:allow-visitor-updates`, "Allow anonymous comments (and edits)"): without
-- it a visitor only views, whatever the link grants. And the link's own
-- address, so its editors can copy it again (links made before this keep
-- only their hash).
ALTER TABLE shares
    ADD COLUMN allow_anonymous boolean NOT NULL DEFAULT false,
    ADD COLUMN link_token      text;
