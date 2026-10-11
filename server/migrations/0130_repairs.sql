-- One-time data repairs the server runs at start (repair.rs): each is recorded here once done.
CREATE TABLE IF NOT EXISTS repairs (
    name TEXT PRIMARY KEY,
    done TIMESTAMPTZ NOT NULL DEFAULT now()
);
