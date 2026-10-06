-- Notifications: what the inbox lists. One row for each person told of a
-- mention, a reply, a comment on a task they follow, or a task assigned to
-- them (see notifications.rs).
CREATE TABLE notifications (
    notification_id uuid        PRIMARY KEY,
    workspace_id    uuid        NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    user_id         uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    reason          text        NOT NULL,            -- mention | reply | comment | assignment
    actor_id        uuid        REFERENCES users ON DELETE SET NULL,
    item_id         uuid        NOT NULL,            -- the board or task it is about
    board_id        uuid,                            -- the board holding it
    comment_id      uuid,                            -- the comment that caused it
    thread_id       uuid,                            -- the first comment of its thread
    excerpt         text        NOT NULL DEFAULT '',
    created         timestamptz NOT NULL DEFAULT now(),
    read            timestamptz,
    deleted         timestamptz
);
CREATE INDEX notifications_user ON notifications (user_id, workspace_id, created DESC);
-- A comment tells a person of one thing, once (a later edit that adds
-- a mention does not repeat the reply).
CREATE UNIQUE INDEX notifications_once ON notifications (user_id, comment_id) WHERE comment_id IS NOT NULL;
