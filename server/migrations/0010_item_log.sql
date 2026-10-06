-- The log of changes to a board's items (history mode: the board's past).
-- ktag is the stag the change got, which is unique and increasing within a
-- workspace; board_id is the board file an object belongs to (a file is its
-- own board).
CREATE TABLE item_log (
    workspace_id uuid        NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    ktag         bigint      NOT NULL,
    board_id     uuid        NOT NULL,
    item_id      uuid        NOT NULL,
    parent_id    uuid,
    item_type    text        NOT NULL,
    data         text        NOT NULL,
    title        text        NOT NULL DEFAULT '',
    created      timestamptz NOT NULL,
    updated      timestamptz NOT NULL,
    deleted      timestamptz,
    user_id      uuid        REFERENCES users ON DELETE SET NULL,
    PRIMARY KEY (workspace_id, ktag)
);
CREATE INDEX item_log_board ON item_log (board_id, ktag DESC);
