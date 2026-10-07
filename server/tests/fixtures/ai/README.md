Model provider answers for server/src/ai_provider.rs's tests: a tool call
(and a text answer) as each provider's Chat Completions API returns it,
written from each API's documented response shape (no live keys were used).
The tests check that every one reads as the same `tool_use` block, so a change
in the mapping can't silently break the agent for one provider.
