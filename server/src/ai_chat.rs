//! The AI chat (the original's agent panel, `defmod-.`): a conversation with
//! Claude (model `claude-sonnet-5-5`, Messages API) that can read and edit the
//! user's boards with the same tools the MCP endpoint offers, as that user.
//!
//! `ai.chat {workspace-id, board-id?, messages: [{role, content}]}` →
//! `{message, tool-calls: [{name, input, error?}], stop}`: `messages` is the
//! conversation so far (`user` and `assistant` turns, text; up to 40 of them),
//! `board-id` the board the person has open (the agent is told). The server
//! runs the model's tool calls (up to 8 rounds) and answers its final text.
//! Member role or more (the tools write); 501 `ai-disabled` without
//! `ANTHROPIC_API_KEY`; 502 `ai-unavailable` when the API fails. The tools
//! leave out what can't be undone from a chat: deleting items, inviting,
//! sharing, and importing or exporting files.

use axum::http::StatusCode;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::ai::MODEL;
use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

const MAX_ROUNDS: usize = 8;
const MAX_MESSAGES: usize = 40;
const MAX_CHARS: usize = 20_000;

/// Tools the chat doesn't offer.
const WITHHELD: &[&str] = &["delete_item", "invite_member", "import", "export", "share_item", "unshare_item", "delete_objects"];

pub fn system_prompt(workspace: Uuid, board: Option<Uuid>) -> String {
    let mut s = String::from(
        "You are the Boards agent, an assistant inside a whiteboard app. People ask you about their boards and to \
         change them: add stickies, shapes, text, mind maps, cards and more, tidy a board, summarize it, or answer \
         questions about what is on it. Use the tools to read before you edit, and to make the changes asked for; \
         do not claim a change you did not make. Be brief and plain; no headings. Coordinates are board pixels.",
    );
    s.push_str(&format!("\n\nThe workspace is {workspace}."));
    if let Some(b) = board {
        s.push_str(&format!(" The person has the board {b} open; unless they say otherwise, \"this board\" means it."));
    }
    s
}

/// The tools for the Messages API: the MCP tools in its format.
pub fn api_tools() -> Vec<Value> {
    crate::mcp::tools()
        .into_iter()
        .filter(|t| !WITHHELD.contains(&t["name"].as_str().unwrap_or_default()))
        .map(|t| json!({ "name": t["name"], "description": t["description"], "input_schema": t["inputSchema"] }))
        .collect()
}

/// The conversation as the API takes it: alternating turns starting with the
/// user's, empty turns dropped, consecutive turns of one role joined.
pub fn clean_messages(raw: &Value) -> ApiResult<Vec<Value>> {
    let Some(list) = raw.as_array() else { return Err(ApiError::BadRequest("messages: a list".into())) };
    let mut out: Vec<(String, String)> = vec![];
    for m in list.iter().rev().take(MAX_MESSAGES).collect::<Vec<_>>().into_iter().rev() {
        let role = m["role"].as_str().unwrap_or_default();
        if role != "user" && role != "assistant" {
            return Err(ApiError::BadRequest("messages: roles are user and assistant".into()));
        }
        let text: String = m["content"].as_str().unwrap_or_default().chars().take(MAX_CHARS).collect();
        if text.trim().is_empty() {
            continue;
        }
        match out.last_mut() {
            Some((r, t)) if r == role => {
                t.push_str("\n\n");
                t.push_str(&text);
            }
            _ => out.push((role.to_string(), text)),
        }
    }
    while out.first().is_some_and(|(r, _)| r != "user") {
        out.remove(0);
    }
    if out.last().map(|(r, _)| r.as_str()) != Some("user") {
        return Err(ApiError::BadRequest("messages: end with something to answer".into()));
    }
    Ok(out.into_iter().map(|(role, content)| json!({ "role": role, "content": content })).collect())
}

/// What one model answer holds: its text, and the tools it asks for.
#[derive(Debug, PartialEq)]
pub struct Step {
    pub text: String,
    pub tool_uses: Vec<(String, String, Value)>,
    pub stop: String,
}

pub fn read_step(body: &Value) -> Step {
    let mut text = String::new();
    let mut tool_uses = vec![];
    for part in body["content"].as_array().into_iter().flatten() {
        match part["type"].as_str() {
            Some("text") => text.push_str(part["text"].as_str().unwrap_or_default()),
            Some("tool_use") => tool_uses.push((
                part["id"].as_str().unwrap_or_default().to_string(),
                part["name"].as_str().unwrap_or_default().to_string(),
                part["input"].clone(),
            )),
            _ => {}
        }
    }
    Step { text, tool_uses, stop: body["stop_reason"].as_str().unwrap_or_default().to_string() }
}

/// A tool's result as text for the model, kept to a size it can use.
fn result_text(v: &Value) -> String {
    let s = serde_json::to_string(v).unwrap_or_default();
    if s.chars().count() > 30_000 {
        format!("{}… (cut)", s.chars().take(30_000).collect::<String>())
    } else {
        s
    }
}

async fn ask(st: &AppState, system: &str, messages: &[Value], tools: &[Value]) -> ApiResult<Value> {
    let Some(ai) = &st.config.anthropic else {
        return Err(ApiError::Coded(StatusCode::NOT_IMPLEMENTED, "ai-disabled", "AI is not set up on this server.".into()));
    };
    let res = st
        .http
        .post(format!("{}/v1/messages", ai.base_url.trim_end_matches('/')))
        .header("x-api-key", &ai.api_key.0)
        .header("anthropic-version", "2023-06-01")
        .timeout(std::time::Duration::from_secs(120))
        .json(&json!({ "model": MODEL, "max_tokens": 4096, "system": system, "messages": messages, "tools": tools }))
        .send()
        .await
        .map_err(|e| ApiError::Coded(StatusCode::BAD_GATEWAY, "ai-unavailable", format!("The AI service did not answer: {}", e.without_url())))?;
    if !res.status().is_success() {
        tracing::warn!("anthropic answered {}", res.status());
        return Err(ApiError::Coded(StatusCode::BAD_GATEWAY, "ai-unavailable", "The AI service refused the request.".into()));
    }
    res.json().await.map_err(|e| ApiError::Internal(e.into()))
}

pub async fn chat(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let w: Uuid = serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))?;
    ws::require(&st.db, w, user, Role::Member).await?;
    if st.config.anthropic.is_none() {
        return Err(ApiError::Coded(StatusCode::NOT_IMPLEMENTED, "ai-disabled", "AI is not set up on this server.".into()));
    }
    let board: Option<Uuid> = match p.get("board-id") {
        None | Some(Value::Null) => None,
        Some(v) => Some(serde_json::from_value(v.clone()).map_err(|e| ApiError::BadRequest(format!("board-id: {e}")))?),
    };
    if let Some(b) = board {
        // The agent only learns of a board the person may open here.
        let item = crate::items::get(&st.db, b).await?;
        if item.workspace_id != w {
            return Err(ApiError::NotFound("board".into()));
        }
        crate::sharing::require_item(st, &item, user, Role::Viewer).await?;
    }
    let mut messages = clean_messages(&p["messages"])?;
    let system = system_prompt(w, board);
    let tools = api_tools();
    let mut calls = vec![];
    for _ in 0..MAX_ROUNDS {
        let body = ask(st, &system, &messages, &tools).await?;
        let step = read_step(&body);
        if step.tool_uses.is_empty() {
            return Ok(json!({ "message": step.text.trim(), "tool-calls": calls, "stop": step.stop }));
        }
        messages.push(json!({ "role": "assistant", "content": body["content"] }));
        let mut results = vec![];
        for (id, name, input) in step.tool_uses {
            let out = if WITHHELD.contains(&name.as_str()) {
                Err(ApiError::Forbidden("that tool isn't available in the chat".into()))
            } else {
                crate::mcp::call_tool(st, user, &name, &input).await
            };
            match out {
                Ok(v) => {
                    calls.push(json!({ "name": name, "input": input }));
                    results.push(json!({ "type": "tool_result", "tool_use_id": id, "content": result_text(&v) }));
                }
                Err(e) => {
                    calls.push(json!({ "name": name, "input": input, "error": e.to_string() }));
                    results.push(json!({ "type": "tool_result", "tool_use_id": id, "content": e.to_string(), "is_error": true }));
                }
            }
        }
        messages.push(json!({ "role": "user", "content": results }));
    }
    Ok(json!({ "message": "I ran out of steps before finishing. Ask me to continue and I'll pick up from here.",
               "tool-calls": calls, "stop": "max-rounds" }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn conversations_start_and_end_with_the_user() {
        let m = json!([
            {"role": "assistant", "content": "Hi"},
            {"role": "user", "content": "one"},
            {"role": "user", "content": "two"},
            {"role": "assistant", "content": "  "},
            {"role": "assistant", "content": "ok"},
            {"role": "user", "content": "three"}
        ]);
        let out = clean_messages(&m).unwrap();
        assert_eq!(out.len(), 3);
        assert_eq!(out[0], json!({"role": "user", "content": "one\n\ntwo"}));
        assert_eq!(out[2]["content"], "three");
        assert!(clean_messages(&json!([{"role": "assistant", "content": "x"}])).is_err());
        assert!(clean_messages(&json!([{"role": "system", "content": "x"}])).is_err());
        assert!(clean_messages(&json!("no")).is_err());
    }

    #[test]
    fn a_tool_use_answer_is_read() {
        let body = json!({"stop_reason": "tool_use", "content": [
            {"type": "text", "text": "Looking."},
            {"type": "tool_use", "id": "t1", "name": "get_board", "input": {"board_id": "b"}}]});
        let s = read_step(&body);
        assert_eq!(s.text, "Looking.");
        assert_eq!(s.tool_uses, vec![("t1".to_string(), "get_board".to_string(), json!({"board_id": "b"}))]);
        assert_eq!(s.stop, "tool_use");
    }

    #[test]
    fn destructive_tools_are_withheld() {
        let names: Vec<String> = api_tools().iter().map(|t| t["name"].as_str().unwrap().to_string()).collect();
        assert!(names.contains(&"get_board".to_string()));
        assert!(names.contains(&"add_objects".to_string()));
        for w in WITHHELD {
            assert!(!names.iter().any(|n| n == w), "{w}");
        }
    }
}
