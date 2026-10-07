-- AI credits bought on top of a plan's monthly allowance ($8 per 100,
-- kept until used; ai_credits.rs), and how much of them each month used:
-- the credits spent beyond that month's allowance (the most seen).
CREATE TABLE ai_credit_grants (
    grant_id       uuid PRIMARY KEY,
    workspace_id   uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    credits        numeric NOT NULL,
    stripe_session text UNIQUE,
    granted_by     uuid,
    created        timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_credit_grants_workspace ON ai_credit_grants (workspace_id);

CREATE TABLE ai_credit_overflow (
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    month        date NOT NULL,
    overflow     numeric NOT NULL DEFAULT 0,
    PRIMARY KEY (workspace_id, month)
);

-- Extra storage bought in blocks, billed monthly with the plan
-- (billing_plans.rs): how many blocks the workspace has.
ALTER TABLE workspaces ADD COLUMN storage_blocks int NOT NULL DEFAULT 0;
