-- Per-workspace usage, one row a day (usage.rs): what each workspace costs
-- to serve. Storage is the day's largest total of its files; the rest add up.
CREATE TABLE usage_daily (
    workspace_id   uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    day            date NOT NULL,
    storage_bytes  bigint NOT NULL DEFAULT 0,
    egress_bytes   bigint NOT NULL DEFAULT 0,
    emails         int NOT NULL DEFAULT 0,
    editor_seconds bigint NOT NULL DEFAULT 0,
    peak_sockets   int NOT NULL DEFAULT 0,
    PRIMARY KEY (workspace_id, day)
);

-- The unit costs that turn the meters into money (platform admin; defaults
-- in usage.rs from the Hetzner cost model in docs/PRICING.md).
CREATE TABLE cost_units (
    key   text PRIMARY KEY,
    value double precision NOT NULL
);

-- What the workspace pays, kept from Stripe (the webhook and the editors
-- worker), for revenue next to cost.
ALTER TABLE workspaces ADD COLUMN billed_quantity int, ADD COLUMN billing_interval text;
