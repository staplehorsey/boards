-- Uploaded files (images and attachments on boards).
CREATE TABLE assets (
    asset_id     uuid PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    uploaded_by  uuid REFERENCES users ON DELETE SET NULL,
    content_type text NOT NULL,
    size         bigint,
    upload_hash  text,
    created      timestamptz NOT NULL DEFAULT now(),
    completed    timestamptz
);
