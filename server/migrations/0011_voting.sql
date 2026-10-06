-- Voting on a board: a session (one running at a time per board) and each
-- person's votes on its objects.
CREATE TABLE voting_sessions (
    session_id        uuid        PRIMARY KEY,
    workspace_id      uuid        NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    board_id          uuid        NOT NULL,
    started_by        uuid        REFERENCES users ON DELETE SET NULL,
    votes_per_person  integer,                 -- NULL: unlimited
    started           timestamptz NOT NULL DEFAULT now(),
    ends_at           timestamptz,             -- the timer, if any
    ended             timestamptz              -- set when someone ends it
);
CREATE INDEX voting_sessions_board ON voting_sessions (board_id, started DESC);

CREATE TABLE votes (
    session_id uuid    NOT NULL REFERENCES voting_sessions ON DELETE CASCADE,
    user_id    uuid    NOT NULL,
    object_id  uuid    NOT NULL,
    count      integer NOT NULL CHECK (count > 0),
    PRIMARY KEY (session_id, user_id, object_id)
);
