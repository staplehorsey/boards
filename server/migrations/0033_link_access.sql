-- The workspace's public link access (Settings → General, the original's
-- Security "Public link access", `[:public :workspace-external-links]`):
-- true lets editors share files by link with people outside the workspace
-- (and embed them); false turns every link of the workspace off.
ALTER TABLE workspaces ADD COLUMN external_links boolean NOT NULL DEFAULT true;
