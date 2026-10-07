-- AI usage, one row per request to a model (an agent or chat round, the
-- ideas of a mind map): who and which workspace, the model, the tokens the
-- provider reported (input, output, cache reads and writes) and the credits
-- it costs: a turn costs its model's weight (Sonnet 1, Opus 2, Haiku 0.5),
-- counted on its first request, the agent's further rounds 0; a request on
-- the person's or workspace's own key (`source` 'byo') costs none.
-- ai_usage.rs.
CREATE TABLE ai_usage (
    usage_id           uuid PRIMARY KEY,
    user_id            uuid REFERENCES users ON DELETE SET NULL,
    workspace_id       uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    kind               text NOT NULL,                    -- chat | ideas
    source             text NOT NULL DEFAULT 'server',   -- server | byo
    model              text NOT NULL,
    input_tokens       bigint NOT NULL DEFAULT 0,
    output_tokens      bigint NOT NULL DEFAULT 0,
    cache_read_tokens  bigint NOT NULL DEFAULT 0,
    cache_write_tokens bigint NOT NULL DEFAULT 0,
    credits            double precision NOT NULL DEFAULT 0,
    created            timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_usage_by_workspace ON ai_usage (workspace_id, created);
CREATE INDEX ai_usage_by_user ON ai_usage (user_id, created);
