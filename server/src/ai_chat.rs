//! The AI chat (the original's agent panel, `defmod-.`): a conversation with
//! Claude (Messages API) that can read and edit the user's boards with the
//! same tools the MCP endpoint offers, as that user.
//!
//! Two ways to call `ai.chat`:
//!
//! - Saved chats (the panel): `{workspace-id, board-id?, chat-id?, text,
//!   images?, model?}` adds the person's turn to their chat (a new one without
//!   `chat-id`), runs the agent and keeps its answer, so the chat can be
//!   opened again on any device (`ai.list-chats`, `ai.get-chat`,
//!   `ai.delete-chat`). Deleting (`delete_objects`, `delete_item`) asks first:
//!   the answer is then `{chat-id, confirm: {confirmation-id, title, items,
//!   count, ...}}` and the panel answers with `{chat-id, confirmation: {id,
//!   approve, always?, timeout?}}` ("Always Allow" stops asking in that chat;
//!   no answer within 20 s is a timeout, told to the model as such).
//! - Without saving (scripts, the earlier panel): `{workspace-id, board-id?,
//!   messages: [{role, content}]}`, where nothing is deleted.
//!
//! Either answers `{message, tool-calls: [{name, input, error?}], stop}`.
//! `model` is one of the server's `AI_MODELS` (`ai.models`). Images: up to 5
//! per turn, png/jpeg/gif/webp, 5 MB each, base64. Member role or more (the
//! tools write); 501 `ai-disabled` without `ANTHROPIC_API_KEY`; 502
//! `ai-unavailable` when the API fails. Inviting, sharing, and importing or
//! exporting files are never offered.

use axum::http::StatusCode;
use base64::Engine;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

const MAX_ROUNDS: usize = 8;
const MAX_MESSAGES: usize = 40;
const MAX_CHARS: usize = 20_000;
/// Images per turn, and the bytes of one (the Messages API's limit).
const MAX_IMAGES: usize = 5;
const MAX_IMAGE_BYTES: usize = 5 * 1024 * 1024;
/// Images sent with a request, the newest; older ones are named in words.
const MAX_IMAGES_SENT: usize = 10;
const IMAGE_TYPES: &[&str] = &["image/png", "image/jpeg", "image/gif", "image/webp"];
/// Turns a saved chat keeps.
const MAX_SAVED: usize = 200;

/// Tools the chat never offers.
const WITHHELD: &[&str] = &["invite_member", "import", "export", "share_item", "unshare_item"];
/// Tools a saved chat offers after the person confirms (the original's
/// `delete` tool with its "Delete items?" confirmation); never without saving.
pub const CONFIRMED: &[&str] = &["delete_objects", "delete_item"];
/// How long a confirmation waits (the original's 20 s), and the grace after
/// it for the answer to arrive.
pub const CONFIRM_SECS: i64 = 20;
const CONFIRM_GRACE_SECS: i64 = 10;
pub const TIMED_OUT: &str = "Cancelled: confirmation timed out (no response within 20s). The user did not respond. You can retry if needed.";
pub const DENIED: &str = "Cancelled by user.";

/// The fixed part of the agent's instructions: the same for every chat, so
/// it is cached with the tools (prompt caching).
pub const INSTRUCTIONS: &str = "You are the Boards agent, an assistant inside a whiteboard app. People ask you about their boards and to \
     change them: add stickies, shapes, text, mind maps, flowcharts, sequence diagrams, cards and more, tidy a \
     board, summarize it, or answer questions about what is on it. Use the tools to read before you edit, and to \
     make the changes asked for; do not claim a change you did not make. Be brief and plain; no headings. \
     Coordinates are board pixels.";

/// The part of the system prompt that names where the person is: after the
/// cached instructions, as it differs between chats.
pub fn scope_prompt(workspace: Uuid, board: Option<Uuid>, folder: Option<&(Uuid, String)>, selected: &[(Uuid, String)]) -> String {
    let mut s = format!("The workspace is {workspace}.");
    if let Some(b) = board {
        s.push_str(&format!(" The person has the board {b} open; unless they say otherwise, \"this board\" means it."));
    }
    if !selected.is_empty() {
        let list: Vec<String> = selected.iter().map(|(id, kind)| format!("{id} ({kind})")).collect();
        s.push_str(&format!(" Selected on it: {}; \"this\" or \"the selection\" means them.", list.join(", ")));
        if selected.iter().any(|(_, k)| k == "sequence_diagram") {
            s.push_str(" Read a sequence diagram with sequence_diagram_read and change it with sequence_diagram_edit.");
        }
    }
    if let Some((f, title)) = folder {
        s.push_str(&format!(
            " They asked from the folder {f} ({:?}): unless they say otherwise, make new boards, docs and folders in it (parent_id {f}).",
            title
        ));
    }
    s
}

/// The tools for the Messages API: the MCP tools in its format. With
/// `confirmed`, the deleting tools too, with a `reason` for the person.
pub fn api_tools(confirmed: bool) -> Vec<Value> {
    crate::mcp::tools()
        .into_iter()
        .filter_map(|t| {
            let name = t["name"].as_str().unwrap_or_default();
            if WITHHELD.contains(&name) || (!confirmed && CONFIRMED.contains(&name)) {
                return None;
            }
            let mut schema = t["inputSchema"].clone();
            let mut description = t["description"].as_str().unwrap_or_default().to_string();
            if CONFIRMED.contains(&name) {
                schema["properties"]["reason"] = json!({"type": "string", "description": "Why, in one short sentence; the person sees it when asked to confirm."});
                description.push_str(" The person is asked to confirm first; deleting can be undone.");
            }
            Some(json!({ "name": name, "description": description, "input_schema": schema }))
        })
        .collect()
}

/// The conversation as the API takes it: alternating turns starting with the
/// user's, empty turns dropped, consecutive turns of one role joined.
pub fn clean_messages(raw: &Value) -> ApiResult<Vec<Value>> {
    let Some(list) = raw.as_array() else { return Err(ApiError::BadRequest("messages: a list".into())) };
    let mut turns = vec![];
    for m in list {
        let role = m["role"].as_str().unwrap_or_default();
        if role != "user" && role != "assistant" {
            return Err(ApiError::BadRequest("messages: roles are user and assistant".into()));
        }
        turns.push(json!({ "role": role, "text": m["content"] }));
    }
    let out = api_messages(&turns);
    if out.last().map(|m| m["role"] == "user") != Some(true) {
        return Err(ApiError::BadRequest("messages: end with something to answer".into()));
    }
    Ok(out)
}

/// A saved chat's turns (`{role, text, images?, error?}`) as the API takes
/// them: the last 40, errors left out, starting with the person's, one role
/// at a time; the newest images go as image blocks before the text, older
/// ones are named.
pub fn api_messages(saved: &[Value]) -> Vec<Value> {
    let mut out: Vec<(String, String, Vec<Value>)> = vec![];
    let kept: Vec<&Value> = saved.iter().filter(|m| m["error"].as_bool() != Some(true)).collect();
    for m in kept.iter().rev().take(MAX_MESSAGES).rev() {
        let role = m["role"].as_str().unwrap_or_default();
        if role != "user" && role != "assistant" {
            continue;
        }
        let text: String = m["text"].as_str().unwrap_or_default().chars().take(MAX_CHARS).collect();
        let images: Vec<Value> = if role == "user" { m["images"].as_array().cloned().unwrap_or_default() } else { vec![] };
        if text.trim().is_empty() && images.is_empty() {
            continue;
        }
        match out.last_mut() {
            Some((r, t, i)) if r == role => {
                if !text.trim().is_empty() {
                    if !t.is_empty() {
                        t.push_str("\n\n");
                    }
                    t.push_str(&text);
                }
                i.extend(images);
            }
            _ => out.push((role.to_string(), if text.trim().is_empty() { String::new() } else { text }, images)),
        }
    }
    while out.first().is_some_and(|(r, _, _)| r != "user") {
        out.remove(0);
    }
    // The newest images are sent; older ones are named.
    let mut budget = MAX_IMAGES_SENT;
    let mut msgs = vec![];
    for (role, text, images) in out.into_iter().rev() {
        if images.is_empty() {
            msgs.push(json!({ "role": role, "content": text }));
            continue;
        }
        let mut content = vec![];
        let mut named = 0;
        for img in &images {
            if budget > 0 {
                budget -= 1;
                content.push(json!({ "type": "image", "source": { "type": "base64", "media_type": img["media-type"], "data": img["data"] } }));
            } else {
                named += 1;
            }
        }
        let mut text = text;
        if named > 0 {
            text = format!("({named} earlier image{} not shown again)\n\n{text}", if named == 1 { "" } else { "s" });
        }
        if !text.trim().is_empty() {
            content.push(json!({ "type": "text", "text": text.trim_end() }));
        }
        msgs.push(json!({ "role": role, "content": content }));
    }
    msgs.reverse();
    msgs
}

/// The images of a turn: `[{media-type, data}]`, base64 data of a type the
/// model reads, up to `MAX_IMAGES` of `MAX_IMAGE_BYTES` each.
pub fn read_images(v: &Value) -> ApiResult<Vec<Value>> {
    let list = match v {
        Value::Null => return Ok(vec![]),
        Value::Array(l) => l,
        _ => return Err(ApiError::BadRequest("images: a list".into())),
    };
    if list.len() > MAX_IMAGES {
        return Err(ApiError::BadRequest(format!("images: at most {MAX_IMAGES} at a time")));
    }
    let mut out = vec![];
    for img in list {
        let media = img["media-type"].as_str().unwrap_or_default();
        if !IMAGE_TYPES.contains(&media) {
            return Err(ApiError::BadRequest("images: png, jpeg, gif or webp".into()));
        }
        let data = img["data"].as_str().unwrap_or_default();
        let bytes = base64::engine::general_purpose::STANDARD
            .decode(data)
            .map_err(|_| ApiError::BadRequest("images: data is base64".into()))?;
        if bytes.is_empty() || bytes.len() > MAX_IMAGE_BYTES {
            return Err(ApiError::BadRequest("images: each up to 5 MB".into()));
        }
        out.push(json!({ "media-type": media, "data": data }));
    }
    Ok(out)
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

/// `ai.models {workspace-id?}`: the models the chat offers there, the
/// first the default: the server's (`AI_MODELS`), or the one of the key in
/// use (the person's or the workspace's own). `setup?`: no key yet.
pub async fn models(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let workspace = uuid_of(&p["workspace-id"], "workspace-id")?;
    let resolved = match workspace {
        Some(w) => {
            ws::require(&st.db, w, user, Role::Viewer).await?;
            crate::ai_keys::resolve(st, user, w).await.ok()
        }
        None => st.config.anthropic.as_ref().map(|a| (a.models.clone(), "server")).map(|(models, source)| crate::ai_keys::Resolved {
            endpoint: crate::ai_provider::Endpoint { provider: crate::ai_provider::provider("anthropic").expect("anthropic"), base_url: String::new(), key: None },
            model: models.first().map(|(id, _)| id.clone()).unwrap_or_default(),
            models,
            byo: false,
            source,
        }),
    };
    let Some(r) = resolved else {
        // No key yet: whether people may add their own here (the panel says how).
        let personal = match workspace {
            Some(w) if crate::ai_keys::byo_possible(st) => crate::ai_keys::allow_personal(st, w).await?,
            _ => false,
        };
        return Ok(json!({ "models": [], "default": null, "setup?": crate::ai_keys::byo_possible(st), "personal-keys?": personal }));
    };
    Ok(json!({
        "models": r.models.iter().map(|(id, label)| json!({ "id": id, "label": label })).collect::<Vec<_>>(),
        "default": r.model,
        "source": r.source,
        "provider": r.endpoint.provider.id,
    }))
}

/// The model asked for (one of those offered), or the default.
fn model_for(ai: &crate::ai_keys::Resolved, v: &Value) -> ApiResult<String> {
    match v.as_str() {
        None | Some("") => Ok(ai.model.clone()),
        Some(m) if ai.models.iter().any(|(id, _)| id == m) => Ok(m.to_string()),
        // A model picked before the key changed: the key's own.
        Some(_) if ai.byo => Ok(ai.model.clone()),
        Some(_) => Err(ApiError::BadRequest("model: not one this server offers (ai.models)".into())),
    }
}

/// The system prompt's blocks. Prompt caching: tools render first, then the
/// system blocks, so a breakpoint on the fixed instructions caches the tools
/// and instructions for every chat; the chat's scope follows it, uncached.
/// The request's top-level `cache_control` (ai_provider::anthropic_body)
/// moves a second breakpoint to the end of the conversation.
pub fn system_blocks(scope: &str) -> Vec<Value> {
    vec![
        json!({ "type": "text", "text": INSTRUCTIONS, "cache_control": { "type": "ephemeral" } }),
        json!({ "type": "text", "text": scope }),
    ]
}

/// One round with the model, through its provider; its usage is recorded
/// (`first`: the turn's first request, which costs the turn's credits on the
/// server's key; `reserved`: those credits, reserved before the turn, are
/// given back when this request gets no answer).
#[allow(clippy::too_many_arguments)]
async fn ask(st: &AppState, who: (&CurrentUser, Uuid), ai: &crate::ai_keys::Resolved, first: bool, reserved: Option<Uuid>, model: &str, scope: &str, messages: &[Value], tools: &[Value]) -> ApiResult<Value> {
    let system = system_blocks(scope);
    let req = crate::ai_provider::Request { model, system: &system, messages, tools, max_tokens: 8192 };
    let body = match crate::ai_provider::complete(st, &ai.endpoint, &req).await {
        Ok(b) => b,
        Err(e) => {
            if let Some(id) = reserved {
                crate::ai_usage::refund(&st.db, id).await;
            }
            return Err(e);
        }
    };
    let request = crate::ai_usage::Request { user: Some(who.0.user_id), workspace: who.1, kind: "chat", model, first, byo: ai.byo, reserved };
    crate::ai_usage::record(&st.db, &request, crate::ai_usage::Tokens::of_anthropic(&body["usage"])).await;
    Ok(body)
}

fn uuid_of(v: &Value, what: &str) -> ApiResult<Option<Uuid>> {
    match v {
        Value::Null => Ok(None),
        v => serde_json::from_value(v.clone()).map(Some).map_err(|e| ApiError::BadRequest(format!("{what}: {e}"))),
    }
}

/// The workspace (the caller a member of it, AI on) and the board the
/// person has open (one they may open there).
async fn scope(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<(Uuid, Option<Uuid>, Option<(Uuid, String)>)> {
    let w: Uuid = serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))?;
    ws::require(&st.db, w, user, Role::Member).await?;
    let board = uuid_of(&p["board-id"], "board-id")?;
    if let Some(b) = board {
        // The agent only learns of a board the person may open here.
        let item = crate::items::get(&st.db, b).await?;
        if item.workspace_id != w {
            return Err(ApiError::NotFound("board".into()));
        }
        crate::sharing::require_item(st, &item, user, Role::Viewer).await?;
    }
    // The folder the person asked from ("Ask agent..."), where new files go:
    // one they may add to here.
    let folder = match uuid_of(&p["parent-id"], "parent-id")? {
        None => None,
        Some(f) => {
            let item = crate::items::get(&st.db, f).await?;
            if item.workspace_id != w || item.deleted.is_some() {
                return Err(ApiError::NotFound("folder".into()));
            }
            crate::sharing::require_item(st, &item, user, Role::Member).await?;
            Some((f, item.title))
        }
    };
    Ok((w, board, folder))
}

/// The objects the person has selected on the open board (`selected-ids`),
/// with their kinds, for the agent: "this" means them. Original: the chat's
/// context of the selection. Only objects of that board count.
async fn selection(st: &AppState, user: &CurrentUser, w: Uuid, board: Option<Uuid>, p: &Value) -> ApiResult<Vec<(Uuid, String)>> {
    let Some(board) = board else { return Ok(vec![]) };
    let ids: Vec<Uuid> = p["selected-ids"].as_array().map(|a| a.iter().filter_map(|v| v.as_str()?.parse().ok()).take(MAX_SELECTED).collect()).unwrap_or_default();
    let mut out = vec![];
    for id in ids {
        let Ok(item) = crate::mcp::lookup(st, w, user.user_id, id).await else { continue };
        if item.parent_id == Some(board) && item.item_type == "object" && item.deleted.is_none() {
            let kind = crate::agent_more::summarize(&item, false)["type"].as_str().unwrap_or("object").to_string();
            out.push((id, kind));
        }
    }
    Ok(out)
}

/// The most selected objects named to the agent.
const MAX_SELECTED: usize = 20;

pub async fn chat(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    if !p["messages"].is_null() {
        return chat_unsaved(st, user, p).await;
    }
    let (w, board, folder) = scope(st, user, p).await?;
    let ai = crate::ai_keys::resolve(st, user, w).await?;
    let model = model_for(&ai, &p["model"])?;
    let chat_id = uuid_of(&p["chat-id"], "chat-id")?;
    if !p["confirmation"].is_null() {
        let Some(chat_id) = chat_id else { return Err(ApiError::BadRequest("chat-id: the chat that asked".into())) };
        return resume(st, user, w, chat_id, &p["confirmation"], &ai).await;
    }
    let text: String = p["text"].as_str().unwrap_or_default().chars().take(MAX_CHARS).collect();
    let images = read_images(&p["images"])?;
    if text.trim().is_empty() && images.is_empty() {
        return Err(ApiError::BadRequest("text: something to answer".into()));
    }
    let mut turn = json!({ "role": "user", "text": text.trim() });
    if !images.is_empty() {
        turn["images"] = json!(images);
    }
    // A turn sent again (its answer was lost to a timeout) runs once: the
    // client names each turn, and a name already in the chat answers what that
    // turn answered, or that it is still running.
    let turn_id = uuid_of(&p["turn-id"], "turn-id")?;
    if let (Some(chat), Some(id)) = (chat_id, turn_id) {
        if let Some(answer) = replay(st, user, w, chat, id).await? {
            return Ok(answer);
        }
        turn["turn-id"] = json!(id);
    }
    // A new turn on the server's key reserves its credits first (a
    // confirmation continues the one paid for; someone's own key isn't
    // metered): a refused turn leaves no chat behind, and a turn that never
    // starts gives them back.
    let reserved = if ai.byo { None } else { crate::ai_usage::reserve(st, w, Some(user.user_id), "chat", &model).await? };
    let (chat_id, messages) = match prepare_turn(st, user, w, chat_id, &text, turn).await {
        Ok(started) => started,
        Err(e) => {
            if let Some(id) = reserved {
                crate::ai_usage::refund(&st.db, id).await;
            }
            return Err(e);
        }
    };
    let selected = selection(st, user, w, board, p).await.unwrap_or_default();
    let t = Turn { convo: api_messages(&messages), results: vec![], queue: vec![], calls: vec![], round: 0, text: String::new(),
                   model, board, folder, workspace: w, selected, reserved };
    run(st, user, &ai, chat_id, messages, t, None).await
}

/// The chat a turn goes into (the caller's own, or a new one: the panel names
/// it up front, so a turn that fails still lands in it), with the question
/// saved in it.
async fn prepare_turn(st: &AppState, user: &CurrentUser, w: Uuid, chat_id: Option<Uuid>, text: &str, turn: Value) -> ApiResult<(Uuid, Vec<Value>)> {
    let chat_id = chat_id.unwrap_or_else(Uuid::new_v4);
    let row: Option<(Value, Option<Value>)> =
        sqlx::query_as("SELECT messages, pending FROM ai_chats WHERE chat_id = $1 AND user_id = $2 AND workspace_id = $3")
            .bind(chat_id)
            .bind(user.user_id)
            .bind(w)
            .fetch_optional(&st.db)
            .await?;
    let mut messages: Vec<Value> = match row {
        Some((messages, pending)) => {
            let mut messages: Vec<Value> = messages.as_array().cloned().unwrap_or_default();
            if let Some(pending) = pending {
                // A confirmation nobody answered: that turn ends there.
                messages.push(json!({ "role": "assistant", "text": "Stopped: the delete wasn't confirmed.",
                                      "tool-calls": pending["calls"] }));
            }
            messages
        }
        None => {
            let made = sqlx::query(
                "INSERT INTO ai_chats (chat_id, workspace_id, user_id, title) VALUES ($1, $2, $3, $4) ON CONFLICT (chat_id) DO NOTHING",
            )
            .bind(chat_id)
            .bind(w)
            .bind(user.user_id)
            .bind(title_of(text))
            .execute(&st.db)
            .await?;
            if made.rows_affected() == 0 {
                // Someone else's chat (or another workspace's).
                return Err(ApiError::NotFound("chat".into()));
            }
            vec![]
        }
    };
    let id = turn["turn-id"].clone();
    messages.push(turn);
    if id.is_null() {
        save(st, chat_id, &messages, None).await?;
    } else {
        // Saved only if no request with the same turn got there first.
        let start = messages.len().saturating_sub(MAX_SAVED);
        let saved = sqlx::query("UPDATE ai_chats SET messages = $2, pending = NULL, updated_at = now() WHERE chat_id = $1 AND NOT (messages @> $3)")
            .bind(chat_id)
            .bind(json!(&messages[start..]))
            .bind(json!([{ "turn-id": id }]))
            .execute(&st.db)
            .await?
            .rows_affected();
        if saved == 0 {
            return Err(turn_running());
        }
    }
    Ok((chat_id, messages))
}

fn turn_running() -> ApiError {
    ApiError::Coded(StatusCode::CONFLICT, "turn-running", "This question is still being answered.".into())
}

/// What turn `turn` of chat `chat` answered, when it is in the chat already
/// (sent again): its answer, or 409 `turn-running` while it has none yet.
async fn replay(st: &AppState, user: &CurrentUser, w: Uuid, chat: Uuid, turn: Uuid) -> ApiResult<Option<Value>> {
    let messages: Option<Value> = sqlx::query_scalar("SELECT messages FROM ai_chats WHERE chat_id = $1 AND user_id = $2 AND workspace_id = $3")
        .bind(chat)
        .bind(user.user_id)
        .bind(w)
        .fetch_optional(&st.db)
        .await?;
    let messages = messages.and_then(|m| m.as_array().cloned()).unwrap_or_default();
    let Some(at) = messages.iter().position(|m| m["turn-id"] == json!(turn)) else { return Ok(None) };
    match messages[at + 1..].iter().find(|m| m["role"] == "assistant") {
        Some(a) => Ok(Some(json!({ "chat-id": chat, "message": a["text"], "tool-calls": a["tool-calls"], "stop": "replayed" }))),
        None => Err(turn_running()),
    }
}

/// A chat's name: its first question, on one line, up to 40 characters.
/// Original: the chat item's title ("New chat" until there is one).
pub fn title_of(text: &str) -> String {
    let one_line = text.split_whitespace().collect::<Vec<_>>().join(" ");
    if one_line.chars().count() > 40 {
        format!("{}…", one_line.chars().take(39).collect::<String>())
    } else {
        one_line
    }
}

async fn save(st: &AppState, chat: Uuid, messages: &[Value], pending: Option<&Value>) -> ApiResult<()> {
    let start = messages.len().saturating_sub(MAX_SAVED);
    sqlx::query("UPDATE ai_chats SET messages = $2, pending = $3, updated_at = now() WHERE chat_id = $1")
        .bind(chat)
        .bind(json!(&messages[start..]))
        .bind(pending)
        .execute(&st.db)
        .await?;
    Ok(())
}

/// A turn in flight: the conversation as the API has it, the results of
/// this round's tools so far and the tools still to run, the calls made.
struct Turn {
    convo: Vec<Value>,
    results: Vec<Value>,
    queue: Vec<(String, String, Value)>,
    calls: Vec<Value>,
    round: usize,
    /// What the model said with the tool calls of this round.
    text: String,
    model: String,
    board: Option<Uuid>,
    folder: Option<(Uuid, String)>,
    workspace: Uuid,
    /// The selection on the board when the turn started.
    selected: Vec<(Uuid, String)>,
    /// The turn's credits, reserved for its first request (not kept with a
    /// paused turn: that request is long done then).
    reserved: Option<Uuid>,
}

impl Turn {
    fn to_json(&self) -> Value {
        json!({ "convo": self.convo, "results": self.results,
                "queue": self.queue.iter().map(|(id, n, i)| json!({ "id": id, "name": n, "input": i })).collect::<Vec<_>>(),
                "calls": self.calls, "round": self.round, "text": self.text, "model": self.model,
                "board": self.board, "folder": self.folder, "workspace": self.workspace, "selected": self.selected })
    }

    fn from_json(v: &Value) -> Option<Turn> {
        Some(Turn {
            convo: v["convo"].as_array()?.clone(),
            results: v["results"].as_array()?.clone(),
            queue: v["queue"]
                .as_array()?
                .iter()
                .map(|q| (q["id"].as_str().unwrap_or_default().to_string(), q["name"].as_str().unwrap_or_default().to_string(), q["input"].clone()))
                .collect(),
            calls: v["calls"].as_array()?.clone(),
            round: v["round"].as_u64()? as usize,
            text: v["text"].as_str().unwrap_or_default().to_string(),
            model: v["model"].as_str()?.to_string(),
            board: serde_json::from_value(v["board"].clone()).ok().flatten(),
            folder: serde_json::from_value(v["folder"].clone()).ok().flatten(),
            workspace: serde_json::from_value(v["workspace"].clone()).ok()?,
            selected: serde_json::from_value(v["selected"].clone()).unwrap_or_default(),
            reserved: None,
        })
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
enum Decision {
    Approve,
    Deny,
    TimedOut,
}

/// Runs the agent until it answers, or a delete waits for the person.
async fn run(st: &AppState, user: &CurrentUser, ai: &crate::ai_keys::Resolved, chat: Uuid, mut messages: Vec<Value>, mut t: Turn, mut decision: Option<Decision>) -> ApiResult<Value> {
    let scope = scope_prompt(t.workspace, t.board, t.folder.as_ref(), &t.selected);
    let tools = api_tools(true);
    loop {
        while let Some((id, name, input)) = t.queue.first().cloned() {
            if CONFIRMED.contains(&name.as_str()) && decision.is_none() {
                let allowed: bool = sqlx::query_scalar("SELECT allow_delete FROM ai_chats WHERE chat_id = $1")
                    .bind(chat)
                    .fetch_one(&st.db)
                    .await?;
                if !allowed {
                    if let Some(mut confirm) = describe(st, user, &name, &input).await {
                        let cid = Uuid::new_v4();
                        confirm["confirmation-id"] = json!(cid);
                        confirm["timeout-seconds"] = json!(CONFIRM_SECS);
                        let mut pending = t.to_json();
                        pending["id"] = json!(cid.to_string());
                        pending["asked-at"] = json!(chrono::Utc::now().timestamp());
                        pending["confirm"] = confirm.clone();
                        save(st, chat, &messages, Some(&pending)).await?;
                        return Ok(json!({ "chat-id": chat, "confirm": confirm, "tool-calls": t.calls, "stop": "confirm" }));
                    }
                }
            }
            t.queue.remove(0);
            let told = if CONFIRMED.contains(&name.as_str()) {
                match decision.take() {
                    Some(Decision::Deny) => Some(DENIED),
                    Some(Decision::TimedOut) => Some(TIMED_OUT),
                    _ => None,
                }
            } else {
                None
            };
            if let Some(s) = told {
                // Told to the model as the outcome, not as a failure.
                t.calls.push(json!({ "name": name, "input": input, "error": s }));
                t.results.push(json!({ "type": "tool_result", "tool_use_id": id, "content": s }));
                continue;
            }
            let out = if WITHHELD.contains(&name.as_str()) {
                Err(ApiError::Forbidden("that tool isn't available in the chat".into()))
            } else {
                crate::mcp::call_tool(st, user, &name, &input).await
            };
            match out {
                Ok(v) => {
                    t.calls.push(json!({ "name": name, "input": input }));
                    t.results.push(json!({ "type": "tool_result", "tool_use_id": id, "content": result_text(&v) }));
                }
                Err(e) => {
                    t.calls.push(json!({ "name": name, "input": input, "error": e.to_string() }));
                    t.results.push(json!({ "type": "tool_result", "tool_use_id": id, "content": e.to_string(), "is_error": true }));
                }
            }
        }
        if !t.results.is_empty() {
            t.convo.push(json!({ "role": "user", "content": std::mem::take(&mut t.results) }));
        }
        if t.round >= MAX_ROUNDS {
            return finish(st, chat, &mut messages, "I ran out of steps before finishing. Ask me to continue and I'll pick up from here.",
                          t.calls, "max-rounds").await;
        }
        t.round += 1;
        let reserved = if t.round == 1 { t.reserved.take() } else { None };
        let body = match ask(st, (user, t.workspace), ai, t.round == 1, reserved, &t.model, &scope, &t.convo, &tools).await {
            Ok(b) => b,
            Err(e) => {
                let text = match &e {
                    ApiError::Coded(_, _, m) => m.clone(),
                    e => e.to_string(),
                };
                messages.push(json!({ "role": "assistant", "text": text, "tool-calls": t.calls, "error": true }));
                save(st, chat, &messages, None).await?;
                return Err(e);
            }
        };
        let step = read_step(&body);
        if step.tool_uses.is_empty() {
            return finish(st, chat, &mut messages, step.text.trim(), t.calls, &step.stop).await;
        }
        t.convo.push(json!({ "role": "assistant", "content": body["content"] }));
        t.text = step.text;
        t.queue = step.tool_uses;
    }
}

async fn finish(st: &AppState, chat: Uuid, messages: &mut Vec<Value>, text: &str, calls: Vec<Value>, stop: &str) -> ApiResult<Value> {
    messages.push(json!({ "role": "assistant", "text": text, "tool-calls": calls }));
    save(st, chat, messages, None).await?;
    Ok(json!({ "chat-id": chat, "message": text, "tool-calls": calls, "stop": stop }))
}

/// What a delete would remove, for the person to confirm: `{title, items:
/// [{label, kind}], count, confirm-label, explanation?}`, of items they may
/// edit. None when there is nothing they could delete (the tool then fails
/// on its own).
async fn describe(st: &AppState, user: &CurrentUser, name: &str, input: &Value) -> Option<Value> {
    let mut items = vec![];
    match name {
        "delete_item" => {
            let id: Uuid = serde_json::from_value(input["item_id"].clone()).ok()?;
            let item = crate::items::get(&st.db, id).await.ok()?;
            if item.deleted.is_some() {
                return None;
            }
            crate::sharing::require_item(st, &item, user, Role::Member).await.ok()?;
            let label = if item.title.trim().is_empty() { "Untitled".to_string() } else { item.title.clone() };
            items.push(json!({ "label": label, "kind": "workspace-item" }));
        }
        "delete_objects" => {
            let board: Uuid = serde_json::from_value(input["board_id"].clone()).ok()?;
            let ids: Vec<Uuid> = serde_json::from_value(input["ids"].clone()).ok()?;
            let b = crate::items::get(&st.db, board).await.ok()?;
            crate::sharing::require_item(st, &b, user, Role::Member).await.ok()?;
            let children = crate::items::children(&st.db, board).await.ok()?;
            for id in ids {
                let Some(c) = children.iter().find(|c| c.item_id == id && c.deleted.is_none()) else { continue };
                let s = crate::agent_more::summarize(c, false);
                let text = s["text"].as_str().unwrap_or_default().split_whitespace().collect::<Vec<_>>().join(" ");
                let kind = s["type"].as_str().unwrap_or("object").replace('_', " ");
                let label = if text.is_empty() {
                    let mut k = kind.chars();
                    k.next().map(|f| f.to_uppercase().collect::<String>() + k.as_str()).unwrap_or_default()
                } else if text.chars().count() > 60 {
                    format!("{}…", text.chars().take(59).collect::<String>())
                } else {
                    text
                };
                items.push(json!({ "label": label, "kind": "board-object" }));
            }
        }
        _ => return None,
    }
    if items.is_empty() {
        return None;
    }
    let n = items.len();
    let mut out = json!({ "title": "Delete items?", "category": "delete", "items": items, "count": n,
                          "confirm-label": format!("Delete {n} {}", if n == 1 { "item" } else { "items" }) });
    if let Some(r) = input["reason"].as_str().map(str::trim).filter(|r| !r.is_empty()) {
        out["explanation"] = json!(r.chars().take(200).collect::<String>());
    }
    Some(out)
}

/// The person's answer to a confirmation: the turn goes on from there.
async fn resume(st: &AppState, user: &CurrentUser, w: Uuid, chat: Uuid, c: &Value, ai: &crate::ai_keys::Resolved) -> ApiResult<Value> {
    let id = c["id"].as_str().unwrap_or_default();
    // Taken once: a second answer finds nothing.
    let row: Option<(Value, Value)> = sqlx::query_as(
        "UPDATE ai_chats c SET pending = NULL
           FROM (SELECT chat_id, pending AS taken FROM ai_chats
                  WHERE chat_id = $1 AND user_id = $2 AND workspace_id = $3 AND pending->>'id' = $4 FOR UPDATE) o
          WHERE c.chat_id = o.chat_id AND c.pending->>'id' = $4
         RETURNING o.taken, c.messages",
    )
    .bind(chat)
    .bind(user.user_id)
    .bind(w)
    .bind(id)
    .fetch_optional(&st.db)
    .await?;
    let Some((pending, messages)) = row else {
        return Err(ApiError::Coded(StatusCode::CONFLICT, "confirmation-gone", "That confirmation isn't waiting any more.".into()));
    };
    let Some(t) = Turn::from_json(&pending) else { return Err(ApiError::Internal(anyhow::anyhow!("a pending turn that doesn't read"))) };
    let late = chrono::Utc::now().timestamp() - pending["asked-at"].as_i64().unwrap_or(0) > CONFIRM_SECS + CONFIRM_GRACE_SECS;
    let decision = match (c["approve"].as_bool() == Some(true), c["timeout"].as_bool() == Some(true) || late) {
        (_, true) => Decision::TimedOut,
        (true, false) => Decision::Approve,
        (false, false) => Decision::Deny,
    };
    if decision == Decision::Approve && c["always"].as_bool() == Some(true) {
        sqlx::query("UPDATE ai_chats SET allow_delete = true WHERE chat_id = $1").bind(chat).execute(&st.db).await?;
    }
    let messages = messages.as_array().cloned().unwrap_or_default();
    // The model the turn started on, while the key in use still offers it.
    let mut t = t;
    t.model = model_for(ai, &json!(t.model))?;
    run(st, user, ai, chat, messages, t, Some(decision)).await
}

/// `ai.chat` without saving: the conversation comes with the call.
async fn chat_unsaved(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let (w, board, folder) = scope(st, user, p).await?;
    let ai = crate::ai_keys::resolve(st, user, w).await?;
    let model = model_for(&ai, &p["model"])?;
    let mut messages = clean_messages(&p["messages"])?;
    let mut reserved = if ai.byo { None } else { crate::ai_usage::reserve(st, w, Some(user.user_id), "chat", &model).await? };
    let selected = selection(st, user, w, board, p).await?;
    let scope = scope_prompt(w, board, folder.as_ref(), &selected);
    let tools = api_tools(false);
    let mut calls = vec![];
    for round in 0..MAX_ROUNDS {
        let body = ask(st, (user, w), &ai, round == 0, reserved.take(), &model, &scope, &messages, &tools).await?;
        let step = read_step(&body);
        if step.tool_uses.is_empty() {
            return Ok(json!({ "message": step.text.trim(), "tool-calls": calls, "stop": step.stop }));
        }
        messages.push(json!({ "role": "assistant", "content": body["content"] }));
        let mut results = vec![];
        for (id, name, input) in step.tool_uses {
            let out = if WITHHELD.contains(&name.as_str()) || CONFIRMED.contains(&name.as_str()) {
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

pub fn handles(action: &str) -> bool {
    matches!(action, "ai.models" | "ai.list-chats" | "ai.get-chat" | "ai.delete-chat")
}

/// `ai.models`, and the saved chats: `ai.list-chats {workspace-id}` → the
/// caller's chats there, newest first; `ai.get-chat {chat-id}` → one with its
/// turns (and the confirmation it waits for, while it does);
/// `ai.delete-chat {chat-id}`. Only ever the caller's own chats.
pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    if action == "ai.models" {
        return models(st, user, p).await;
    }
    if action == "ai.list-chats" {
        let w: Uuid = serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))?;
        ws::require(&st.db, w, user, Role::Member).await?;
        let rows: Vec<(Uuid, String, chrono::DateTime<chrono::Utc>, chrono::DateTime<chrono::Utc>)> = sqlx::query_as(
            "SELECT chat_id, title, created_at, updated_at FROM ai_chats WHERE user_id = $1 AND workspace_id = $2
             ORDER BY updated_at DESC LIMIT 100",
        )
        .bind(user.user_id)
        .bind(w)
        .fetch_all(&st.db)
        .await?;
        return Ok(json!(rows
            .into_iter()
            .map(|(id, title, created, updated)| json!({ "chat-id": id, "title": title, "created": created, "updated": updated }))
            .collect::<Vec<_>>()));
    }
    let chat: Uuid = serde_json::from_value(p["chat-id"].clone()).map_err(|e| ApiError::BadRequest(format!("chat-id: {e}")))?;
    let row: Option<(Uuid, String, Value, Option<Value>, chrono::DateTime<chrono::Utc>)> =
        sqlx::query_as("SELECT workspace_id, title, messages, pending, updated_at FROM ai_chats WHERE chat_id = $1 AND user_id = $2")
            .bind(chat)
            .bind(user.user_id)
            .fetch_optional(&st.db)
            .await?;
    let Some((w, title, messages, pending, updated)) = row else { return Err(ApiError::NotFound("chat".into())) };
    // Someone who left the workspace no longer reads its chats.
    ws::require(&st.db, w, user, Role::Member).await?;
    match action {
        "ai.get-chat" => {
            let mut out = json!({ "chat-id": chat, "workspace-id": w, "title": title, "messages": messages, "updated": updated });
            if let Some(p) = pending {
                let age = chrono::Utc::now().timestamp() - p["asked-at"].as_i64().unwrap_or(0);
                if age < CONFIRM_SECS {
                    let mut confirm = p["confirm"].clone();
                    confirm["timeout-seconds"] = json!(CONFIRM_SECS - age);
                    out["confirm"] = confirm;
                    out["tool-calls"] = p["calls"].clone();
                }
            }
            Ok(out)
        }
        "ai.delete-chat" => {
            sqlx::query("DELETE FROM ai_chats WHERE chat_id = $1 AND user_id = $2").bind(chat).bind(user.user_id).execute(&st.db).await?;
            Ok(json!({}))
        }
        other => Err(ApiError::BadRequest(format!("unknown action {other}"))),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn requests_cache_the_tools_and_instructions_and_the_history() {
        let w = Uuid::new_v4();
        let body = |scope: String, messages: &[Value]| {
            let (system, tools) = (system_blocks(&scope), api_tools(true));
            crate::ai_provider::anthropic_body(&crate::ai_provider::Request { model: "claude-sonnet-5-5", system: &system, messages, tools: &tools, max_tokens: 8192 })
        };
        let a = body(scope_prompt(w, None, None, &[]), &[json!({"role": "user", "content": "hi"})]);
        let b = body(scope_prompt(Uuid::new_v4(), Some(w), None, &[]), &[]);
        // A breakpoint on the fixed instructions, the same bytes for every chat.
        assert_eq!(a["system"][0]["cache_control"], json!({"type": "ephemeral"}));
        assert_eq!(a["system"][0], b["system"][0]);
        assert_eq!(a["tools"], b["tools"]);
        // The scope comes after it, uncached; automatic caching for the conversation.
        assert!(a["system"][1]["cache_control"].is_null());
        assert!(a["system"][1]["text"].as_str().unwrap().contains(&w.to_string()));
        assert_eq!(a["cache_control"], json!({"type": "ephemeral"}));
        // The tools come in the same order every time.
        assert_eq!(serde_json::to_string(&api_tools(true)).unwrap(), serde_json::to_string(&api_tools(true)).unwrap());
    }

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
        let names: Vec<String> = api_tools(false).iter().map(|t| t["name"].as_str().unwrap().to_string()).collect();
        assert!(names.contains(&"get_board".to_string()));
        assert!(names.contains(&"add_objects".to_string()));
        for w in WITHHELD.iter().chain(CONFIRMED) {
            assert!(!names.iter().any(|n| n == w), "{w}");
        }
        // A saved chat offers deleting (the person confirms), with a reason to show.
        let saved = api_tools(true);
        let del = saved.iter().find(|t| t["name"] == "delete_objects").unwrap();
        assert!(del["input_schema"]["properties"]["reason"].is_object());
        assert!(!saved.iter().any(|t| t["name"] == "share_item"));
    }

    #[test]
    fn saved_turns_go_with_their_images() {
        let img = |n: usize| json!({"media-type": "image/png", "data": format!("i{n}")});
        let saved = vec![
            json!({"role": "user", "text": "first", "images": (0..8).map(img).collect::<Vec<_>>()}),
            json!({"role": "assistant", "text": "seen", "tool-calls": []}),
            json!({"role": "assistant", "text": "boom", "error": true}),
            json!({"role": "user", "text": "", "images": (8..12).map(img).collect::<Vec<_>>()}),
        ];
        let m = api_messages(&saved);
        assert_eq!(m.len(), 3);
        // The newest images are sent, before the text; the rest are named.
        let last = m[2]["content"].as_array().unwrap();
        assert_eq!(last.len(), 4);
        assert_eq!(last[0]["source"], json!({"type": "base64", "media_type": "image/png", "data": "i8"}));
        let first = m[0]["content"].as_array().unwrap();
        assert_eq!(first.iter().filter(|c| c["type"] == "image").count(), 6);
        assert_eq!(first.last().unwrap()["text"], "(2 earlier images not shown again)\n\nfirst");
        assert_eq!(m[1], json!({"role": "assistant", "content": "seen"}));
    }

    #[test]
    fn images_are_checked() {
        let ok = json!([{"media-type": "image/png", "data": "aGVsbG8="}]);
        assert_eq!(read_images(&ok).unwrap().len(), 1);
        assert!(read_images(&json!([{"media-type": "image/svg+xml", "data": "aGVsbG8="}])).is_err());
        assert!(read_images(&json!([{"media-type": "image/png", "data": "not base64!"}])).is_err());
        assert!(read_images(&json!((0..6).map(|_| ok[0].clone()).collect::<Vec<_>>())).is_err());
        assert!(read_images(&Value::Null).unwrap().is_empty());
    }

    #[test]
    fn titles_are_one_short_line() {
        assert_eq!(title_of("  Make a\n mind map "), "Make a mind map");
        assert_eq!(title_of(&"x".repeat(50)).chars().count(), 40);
    }
}
