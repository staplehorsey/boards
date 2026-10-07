-- Live updates too large for a NOTIFY payload, when several server processes
-- share the database (HUB_BUS=postgres, bus.rs): the notification carries the
-- row's id. Rows are forgotten after a few minutes.
CREATE TABLE hub_events (
    id      bigserial   PRIMARY KEY,
    payload text        NOT NULL,
    created timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX hub_events_created ON hub_events (created);
