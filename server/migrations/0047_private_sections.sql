-- Each member's private section in each workspace (the original's
-- :private-section-id): a section only they see. It is made the first time
-- the member's account is read after joining (private_sections.rs), and kept
-- when they leave: hidden from everyone, until they come back or an admin's
-- offboarding moves what is in it.
CREATE TABLE private_sections (
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    -- No reference to users: a deleted account's section stays hidden.
    user_id      uuid NOT NULL,
    section_id   uuid NOT NULL UNIQUE,
    created      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (workspace_id, user_id)
);
