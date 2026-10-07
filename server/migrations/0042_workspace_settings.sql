-- A workspace's policy switches (the original's workspace :data, changed with
-- workspace.update {data}): who may invite (`allow-invites`: "admin" or
-- "all"), whether files may be uploaded (`attachments` {"enabled?"}), and
-- whether anything may be shared outside the workspace
-- (`prevent-external-sharing?`). Missing keys take their defaults
-- (workspaces::Settings).
ALTER TABLE workspaces ADD COLUMN settings jsonb NOT NULL DEFAULT '{}';
