-- A workspace's short URL key (the original's workspace-key: /w/{key}) and
-- its avatar (a small square picture, served at /workspace-avatars/{id}).
ALTER TABLE workspaces ADD COLUMN workspace_key text;
CREATE UNIQUE INDEX workspaces_key ON workspaces (lower(workspace_key)) WHERE workspace_key IS NOT NULL;

CREATE TABLE workspace_photos (
    workspace_id uuid PRIMARY KEY REFERENCES workspaces ON DELETE CASCADE,
    content_type text NOT NULL,
    bytes        bytea NOT NULL,
    updated      timestamptz NOT NULL DEFAULT now()
);
