-- What a workspace's members may do with an item and everything in it, set on
-- the item (the share menu's "Workspace members", "Workspace editors" and
-- "Workspace viewers"; the original's per-item workspace access). `editors`
-- is for its editors (none | view | comment | edit), `viewers` for its
-- viewers and commenters (none | view). The nearest item up the tree with a
-- row decides (member_access.rs); without one, the workspace's roles do. In
-- a member's private section a row opens the item to the others; elsewhere it
-- may also close it. Its owner (in their own private section) and the
-- workspace's admins (where they see it anyway) keep their access.
CREATE TABLE item_member_access (
    item_id      uuid PRIMARY KEY REFERENCES items ON DELETE CASCADE,
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    editors      text NOT NULL,
    viewers      text NOT NULL,
    updated_by   uuid REFERENCES users ON DELETE SET NULL,
    updated      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX item_member_access_workspace ON item_member_access (workspace_id);
