-- Bring your own AI: a workspace's key (set by its admins) or a person's
-- own (for every workspace they are in), for a model provider (ai_provider.rs:
-- anthropic, openrouter, openai, gemini, xai, mistral, openai-compatible),
-- with the model to use and, for an OpenAI-compatible server, its address.
-- The key is encrypted (AES-256-GCM with AI_KEYS_SECRET, bound to its owner)
-- and never answered back: only its last four characters are kept apart.
CREATE TABLE ai_keys (
    key_id         uuid PRIMARY KEY,
    workspace_id   uuid REFERENCES workspaces ON DELETE CASCADE,
    user_id        uuid REFERENCES users ON DELETE CASCADE,
    provider       text NOT NULL,
    base_url       text,
    model          text,
    key_ciphertext text,
    key_last4      text,
    updated_by     uuid REFERENCES users ON DELETE SET NULL,
    updated        timestamptz NOT NULL DEFAULT now(),
    CHECK ((workspace_id IS NULL) <> (user_id IS NULL))
);
CREATE UNIQUE INDEX ai_keys_of_workspace ON ai_keys (workspace_id) WHERE workspace_id IS NOT NULL;
CREATE UNIQUE INDEX ai_keys_of_user ON ai_keys (user_id) WHERE user_id IS NOT NULL;

-- Whether members may use their own keys in the workspace (else the
-- workspace's key, or the server's).
ALTER TABLE workspaces ADD COLUMN ai_personal_keys boolean NOT NULL DEFAULT true;
