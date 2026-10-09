-- The diff writes the server has applied lately (server/src/diff.rs), by a digest of the item and the
-- write: a client that never heard the answer sends the same write again, and it must not undo what
-- was written since. Forgotten after an hour.
CREATE TABLE diff_replays (
    item_id uuid        NOT NULL,
    digest  bytea       NOT NULL,
    created timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (item_id, digest)
);
CREATE INDEX diff_replays_created ON diff_replays (created);
