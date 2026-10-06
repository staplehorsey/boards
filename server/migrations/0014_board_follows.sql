-- Boards whose comments a person follows (the comments panel's "Receive
-- notifications for all comments"): each new comment on them tells the person
-- (see notifications.rs).
CREATE TABLE board_follows (
    board_id uuid NOT NULL,
    user_id  uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    created  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (board_id, user_id)
);
CREATE INDEX board_follows_user ON board_follows (user_id);
