-- The agent chat's conversations (ai.chat with chat-id, ai.list-chats,
-- ai.get-chat, ai.delete-chat): each person's chats per workspace, kept on the
-- server so any device restores them. `messages` holds the turns as the panel
-- shows them ({role, text, images?, tool-calls?, error?}); `pending` the
-- in-flight turn while the agent waits for the person to confirm a delete;
-- `allow_delete` is "Always Allow" for deletes in this chat.
CREATE TABLE ai_chats (
    chat_id      uuid PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    user_id      uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    title        text NOT NULL DEFAULT '',
    messages     jsonb NOT NULL DEFAULT '[]',
    pending      jsonb,
    allow_delete boolean NOT NULL DEFAULT false,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_chats_by_user ON ai_chats (user_id, workspace_id, updated_at DESC);
