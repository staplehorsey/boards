-- Offboarding (the original's user-offboarding): when a member leaves or is
-- removed and the workspace has an offboarding folder, what is in their
-- private section moves into a folder of their own inside it, now or after
-- 72 hours (offboarding-delay move-now / move-later), or stays hidden
-- (leave-files). A move that is waiting is cancelled when they come back.
CREATE TABLE offboarding_moves (
    move_id      uuid PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    user_id      uuid NOT NULL,
    section_id   uuid NOT NULL,
    requested_by uuid,
    due          timestamptz NOT NULL,
    done         timestamptz,
    cancelled    timestamptz,
    folder_id    uuid,
    created      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX offboarding_moves_due ON offboarding_moves (due) WHERE done IS NULL AND cancelled IS NULL;
