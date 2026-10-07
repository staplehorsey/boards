//! The model providers behind the agent, the chat and the ideas: one
//! interface over each provider's API. Anthropic's Messages API is the
//! reference (the agent's conversation, tools and answers are kept in its
//! shape); the others speak OpenAI's Chat Completions (OpenAI, OpenRouter,
//! Google Gemini through its OpenAI endpoint, xAI, Mistral, and any
//! OpenAI-compatible base URL such as Ollama or LM Studio), and are mapped to
//! and from it here:
//!
//! - messages: the system blocks become one system message; text and images
//!   (data URLs) become content parts; an assistant's `tool_use` blocks become
//!   `tool_calls` and the person's `tool_result` blocks `tool` messages;
//! - tools: `{name, description, input_schema}` become functions;
//! - answers: the text and `tool_calls` (arguments as JSON text, or an
//!   object) become `text` and `tool_use` blocks, `finish_reason` the stop
//!   reason (a turn with tool calls is `tool_use` whatever it says), and the
//!   usage the Messages API's fields (cached prompt tokens as cache reads);
//! - prompt caching: Anthropic's breakpoints (the request body is built by
//!   `anthropic_body`); OpenAI-style providers cache long prompts by
//!   themselves, which the usage reports.
//!
//! Requests are whole turns (no streaming): the agent answers a turn when it
//! is done. Keys go only in the request's authorization header and are never
//! logged or answered back; a provider's error text is passed on with the key
//! taken out (`scrub`). An OpenAI-compatible base URL is checked like a link
//! preview's: http(s), and no private or local address unless the server is
//! self-hosted (billing off) or `AI_ALLOW_PRIVATE_URLS=1`.

use axum::http::StatusCode;
use serde_json::{json, Value};

use crate::ai::Secret;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

/// How a provider's API is spoken.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Format {
    Anthropic,
    OpenAi,
}

/// A provider people can use with their own key.
#[derive(Debug, PartialEq)]
pub struct Provider {
    pub id: &'static str,
    pub label: &'static str,
    pub format: Format,
    /// Its API's address; None: the person gives it (OpenAI-compatible).
    pub base_url: Option<&'static str>,
    pub key_required: bool,
    /// The model to use when none is picked.
    pub default_model: Option<&'static str>,
}

pub const PROVIDERS: &[Provider] = &[
    Provider { id: "anthropic", label: "Anthropic", format: Format::Anthropic, base_url: Some("https://api.anthropic.com"),
               key_required: true, default_model: Some("claude-sonnet-5-5") },
    Provider { id: "openrouter", label: "OpenRouter", format: Format::OpenAi, base_url: Some("https://openrouter.ai/api/v1"),
               key_required: true, default_model: None },
    Provider { id: "openai", label: "OpenAI", format: Format::OpenAi, base_url: Some("https://api.openai.com/v1"),
               key_required: true, default_model: None },
    Provider { id: "gemini", label: "Google Gemini", format: Format::OpenAi,
               base_url: Some("https://generativelanguage.googleapis.com/v1beta/openai"), key_required: true, default_model: None },
    Provider { id: "xai", label: "xAI", format: Format::OpenAi, base_url: Some("https://api.x.ai/v1"), key_required: true, default_model: None },
    Provider { id: "mistral", label: "Mistral", format: Format::OpenAi, base_url: Some("https://api.mistral.ai/v1"),
               key_required: true, default_model: None },
    Provider { id: "openai-compatible", label: "OpenAI-compatible (Ollama, LM Studio, …)", format: Format::OpenAi, base_url: None,
               key_required: false, default_model: None },
];

pub fn provider(id: &str) -> Option<&'static Provider> {
    PROVIDERS.iter().find(|p| p.id == id)
}

/// Where requests go: a provider, its address and the key.
#[derive(Debug, Clone)]
pub struct Endpoint {
    pub provider: &'static Provider,
    pub base_url: String,
    pub key: Option<Secret>,
}

/// One request to a model, in the Messages API's terms.
pub struct Request<'a> {
    pub model: &'a str,
    /// System blocks (`{type: text, text, cache_control?}`).
    pub system: &'a [Value],
    pub messages: &'a [Value],
    pub tools: &'a [Value],
    pub max_tokens: u32,
}

// ---------------------------------------------------------------------------
// Request bodies

/// The Messages API body. Prompt caching: the system blocks carry their own
/// breakpoints; the top-level `cache_control` (automatic caching) puts one
/// at the end of the conversation.
pub fn anthropic_body(r: &Request) -> Value {
    let mut body = json!({
        "model": r.model,
        "max_tokens": r.max_tokens,
        "cache_control": { "type": "ephemeral" },
        "system": r.system,
        "messages": r.messages,
    });
    if !r.tools.is_empty() {
        body["tools"] = json!(r.tools);
    }
    body
}

/// The text of a content value: a string, or the text blocks of a list.
fn text_of(content: &Value) -> String {
    match content {
        Value::String(s) => s.clone(),
        Value::Array(parts) => parts.iter().filter_map(|p| p["text"].as_str()).collect::<Vec<_>>().join("\n"),
        _ => String::new(),
    }
}

/// A Chat Completions body for `provider` from a Messages API request.
pub fn openai_body(provider: &Provider, r: &Request) -> Value {
    let mut messages = vec![];
    let system = r.system.iter().filter_map(|b| b["text"].as_str()).collect::<Vec<_>>().join("\n\n");
    if !system.is_empty() {
        messages.push(json!({ "role": "system", "content": system }));
    }
    for m in r.messages {
        let role = m["role"].as_str().unwrap_or("user");
        let parts: Vec<Value> = match &m["content"] {
            Value::String(s) => vec![json!({ "type": "text", "text": s })],
            Value::Array(a) => a.clone(),
            _ => vec![],
        };
        if role == "assistant" {
            let text = parts.iter().filter(|p| p["type"] == "text").filter_map(|p| p["text"].as_str()).collect::<Vec<_>>().join("");
            let calls: Vec<Value> = parts
                .iter()
                .filter(|p| p["type"] == "tool_use")
                .map(|p| {
                    json!({ "id": p["id"], "type": "function",
                            "function": { "name": p["name"], "arguments": serde_json::to_string(&p["input"]).unwrap_or_else(|_| "{}".into()) } })
                })
                .collect();
            let mut out = json!({ "role": "assistant", "content": if text.is_empty() { Value::Null } else { json!(text) } });
            if !calls.is_empty() {
                out["tool_calls"] = json!(calls);
            }
            messages.push(out);
            continue;
        }
        // The person's turn: tool results first (each its own message, right
        // after the assistant's calls), then what they wrote.
        let mut content = vec![];
        for p in &parts {
            match p["type"].as_str() {
                Some("tool_result") => {
                    let mut text = text_of(&p["content"]);
                    if p["is_error"].as_bool() == Some(true) {
                        text = format!("Error: {text}");
                    }
                    messages.push(json!({ "role": "tool", "tool_call_id": p["tool_use_id"], "content": text }));
                }
                Some("text") => content.push(json!({ "type": "text", "text": p["text"] })),
                Some("image") if p["source"]["type"] == "base64" => content.push(json!({
                    "type": "image_url",
                    "image_url": { "url": format!("data:{};base64,{}", p["source"]["media_type"].as_str().unwrap_or("image/png"),
                                                  p["source"]["data"].as_str().unwrap_or_default()) },
                })),
                _ => {}
            }
        }
        if !content.is_empty() {
            // Text alone goes as a string: every compatible server takes that.
            let only_text = content.iter().all(|c| c["type"] == "text");
            messages.push(json!({ "role": "user", "content": if only_text { json!(text_of(&json!(content))) } else { json!(content) } }));
        }
    }
    let mut body = json!({ "model": r.model, "messages": messages });
    // OpenAI's newer models take max_completion_tokens; the others max_tokens.
    body[if provider.id == "openai" { "max_completion_tokens" } else { "max_tokens" }] = json!(r.max_tokens);
    if !r.tools.is_empty() {
        body["tools"] = json!(r
            .tools
            .iter()
            .map(|t| json!({ "type": "function", "function": {
                "name": t["name"], "description": t["description"], "parameters": t["input_schema"] } }))
            .collect::<Vec<_>>());
    }
    body
}

// ---------------------------------------------------------------------------
// Answers

/// A Chat Completions answer as a Messages API one: `{content, stop_reason, usage}`.
pub fn from_openai(resp: &Value) -> Value {
    let choice = &resp["choices"][0];
    let msg = &choice["message"];
    let mut content = vec![];
    let text = match &msg["content"] {
        Value::String(s) => s.clone(),
        Value::Array(parts) => parts.iter().filter_map(|p| p["text"].as_str()).collect::<Vec<_>>().join(""),
        _ => String::new(),
    };
    if !text.is_empty() {
        content.push(json!({ "type": "text", "text": text }));
    }
    for (i, call) in msg["tool_calls"].as_array().into_iter().flatten().enumerate() {
        let f = &call["function"];
        let input = match &f["arguments"] {
            Value::String(s) if s.trim().is_empty() => json!({}),
            Value::String(s) => match serde_json::from_str::<Value>(s) {
                Ok(v @ Value::Object(_)) => v,
                // Not an object: the tool is told, and refuses it.
                _ => json!({ "invalid_arguments": s }),
            },
            v @ Value::Object(_) => v.clone(),
            _ => json!({}),
        };
        let id = call["id"].as_str().filter(|s| !s.is_empty()).map(String::from).unwrap_or_else(|| format!("call_{i}"));
        content.push(json!({ "type": "tool_use", "id": id, "name": f["name"], "input": input }));
    }
    let has_calls = content.iter().any(|c| c["type"] == "tool_use");
    let stop = match (has_calls, choice["finish_reason"].as_str()) {
        (true, _) => "tool_use",
        (false, Some("length")) => "max_tokens",
        (false, Some("content_filter")) => "refusal",
        _ => "end_turn",
    };
    let u = &resp["usage"];
    let prompt = u["prompt_tokens"].as_i64().unwrap_or(0);
    let cached = u["prompt_tokens_details"]["cached_tokens"].as_i64().unwrap_or(0);
    json!({
        "content": content,
        "stop_reason": stop,
        "model": resp["model"],
        "usage": {
            "input_tokens": (prompt - cached).max(0),
            "output_tokens": u["completion_tokens"].as_i64().unwrap_or(0),
            "cache_read_input_tokens": cached,
            "cache_creation_input_tokens": 0,
        },
    })
}

// ---------------------------------------------------------------------------
// Calls

/// `msg` without `key` (or anything that looks like an API key).
pub fn scrub(msg: &str, key: Option<&Secret>) -> String {
    let mut out = msg.to_string();
    if let Some(k) = key.map(|k| k.0.trim()).filter(|k| k.len() >= 4) {
        out = out.replace(k, "****");
    }
    // Long token-like words (sk-…, AIza…, xai-…): never pass one on.
    out.split_inclusive(|c: char| c.is_whitespace() || c == '"' || c == '\'' || c == ',')
        .map(|w| {
            let core = w.trim_end_matches(|c: char| c.is_whitespace() || c == '"' || c == '\'' || c == ',');
            let looks = core.len() >= 20 && core.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
                && core.chars().any(|c| c.is_ascii_digit()) && core.chars().any(|c| c.is_ascii_alphabetic());
            if looks { w.replacen(core, "****", 1) } else { w.to_string() }
        })
        .collect()
}

/// Whether a person-given address may be private (a self-hosted server's
/// Ollama, say).
fn private_ok(st: &AppState) -> bool {
    !st.config.billing || std::env::var("AI_ALLOW_PRIVATE_URLS").as_deref() == Ok("1")
}

/// Checks an OpenAI-compatible base URL people give.
pub async fn check_base_url(st: &AppState, url: &str) -> ApiResult<reqwest::Url> {
    let bad = |m: &str| ApiError::BadRequest(format!("base-url: {m}"));
    let u = reqwest::Url::parse(url.trim()).map_err(|_| bad("an http(s) address"))?;
    if !matches!(u.scheme(), "http" | "https") || !u.username().is_empty() || u.password().is_some() {
        return Err(bad("an http(s) address, without a user or password in it"));
    }
    crate::links::checked_addr(&u, private_ok(st)).await.map_err(|_| bad("not an address this server may call"))?;
    Ok(u)
}

fn unavailable(m: String) -> ApiError {
    ApiError::Coded(StatusCode::BAD_GATEWAY, "ai-unavailable", m)
}

/// Sends `body` (or GETs, without one) to `path` of the endpoint; answers
/// the JSON. Errors name the provider's status and its message, scrubbed.
async fn send(st: &AppState, ep: &Endpoint, path: &str, body: Option<&Value>) -> ApiResult<Value> {
    let url = format!("{}/{}", ep.base_url.trim_end_matches('/'), path.trim_start_matches('/'));
    let custom = ep.provider.base_url.is_none();
    let client = if custom {
        // A person-given address: checked, called as checked (no redirects, no proxy).
        let u = check_base_url(st, &url).await?;
        let addr = crate::links::checked_addr(&u, private_ok(st)).await?;
        reqwest::Client::builder()
            .redirect(reqwest::redirect::Policy::none())
            .no_proxy()
            .resolve(u.host_str().unwrap_or_default(), addr)
            .build()
            .map_err(|e| ApiError::Internal(e.into()))?
    } else {
        st.http.clone()
    };
    let mut req = match body {
        Some(b) => client.post(&url).json(b),
        None => client.get(&url),
    };
    req = req.timeout(std::time::Duration::from_secs(300));
    match (ep.provider.format, &ep.key) {
        (Format::Anthropic, Some(k)) => req = req.header("x-api-key", &k.0).header("anthropic-version", "2023-06-01"),
        (Format::Anthropic, None) => req = req.header("anthropic-version", "2023-06-01"),
        (Format::OpenAi, Some(k)) => req = req.bearer_auth(&k.0),
        (Format::OpenAi, None) => {}
    }
    if ep.provider.id == "openrouter" {
        req = req.header("X-Title", "Boards");
    }
    let res = req.send().await.map_err(|e| unavailable(format!("The AI service did not answer: {}", scrub(&e.without_url().to_string(), ep.key.as_ref()))))?;
    let status = res.status();
    let text = res.text().await.unwrap_or_default();
    if !status.is_success() {
        let detail: Value = serde_json::from_str(&text).unwrap_or(Value::Null);
        let m = detail["error"]["message"].as_str().or(detail["error"].as_str()).or(detail["message"].as_str()).unwrap_or("");
        let m: String = scrub(m, ep.key.as_ref()).chars().take(300).collect();
        tracing::warn!(provider = ep.provider.id, status = status.as_u16(), "the AI provider refused a request");
        return Err(unavailable(if m.is_empty() {
            format!("The AI service refused the request ({}).", status.as_u16())
        } else {
            format!("The AI service refused the request ({}): {m}", status.as_u16())
        }));
    }
    serde_json::from_str(&text).map_err(|_| unavailable("The AI service answered something that isn't JSON.".into()))
}

/// One round with the model: the answer in the Messages API's shape.
pub async fn complete(st: &AppState, ep: &Endpoint, r: &Request<'_>) -> ApiResult<Value> {
    match ep.provider.format {
        Format::Anthropic => send(st, ep, "v1/messages", Some(&anthropic_body(r))).await,
        Format::OpenAi => Ok(from_openai(&send(st, ep, "chat/completions", Some(&openai_body(ep.provider, r))).await?)),
    }
}

/// The provider's models `[(id, label)]`, from its model list API.
pub async fn list_models(st: &AppState, ep: &Endpoint) -> ApiResult<Vec<(String, String)>> {
    let path = match ep.provider.format {
        Format::Anthropic => "v1/models?limit=100",
        Format::OpenAi => "models",
    };
    let body = send(st, ep, path, None).await?;
    Ok(models_of(&body))
}

/// The `(id, label)` pairs of a model list answer (`{data: [{id, display_name? | name?}]}`).
pub fn models_of(body: &Value) -> Vec<(String, String)> {
    let mut out: Vec<(String, String)> = body["data"]
        .as_array()
        .or(body["models"].as_array())
        .into_iter()
        .flatten()
        .filter_map(|m| {
            let id = m["id"].as_str().or(m["name"].as_str())?.trim_start_matches("models/").to_string();
            let label = m["display_name"].as_str().or(m["name"].as_str()).unwrap_or(&id).to_string();
            Some((id, label))
        })
        .collect();
    out.truncate(500);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fixture(name: &str) -> Value {
        let path = format!("{}/tests/fixtures/ai/{name}.json", env!("CARGO_MANIFEST_DIR"));
        serde_json::from_str(&std::fs::read_to_string(&path).unwrap_or_else(|_| panic!("{path}"))).unwrap()
    }

    /// The agent's conversation after one tool call, in the Messages API's shape.
    fn convo() -> Vec<Value> {
        vec![
            json!({"role": "user", "content": [
                {"type": "image", "source": {"type": "base64", "media_type": "image/png", "data": "AAAA"}},
                {"type": "text", "text": "Add a sticky"}]}),
            json!({"role": "assistant", "content": [
                {"type": "text", "text": "Adding it."},
                {"type": "tool_use", "id": "call_9xY", "name": "add_objects", "input": {"board_id": "b1", "objects": [{"type": "sticky"}]}}]}),
            json!({"role": "user", "content": [
                {"type": "tool_result", "tool_use_id": "call_9xY", "content": "{\"ids\":[\"o1\"]}"},
                {"type": "tool_result", "tool_use_id": "call_9xZ", "content": "not allowed", "is_error": true}]}),
        ]
    }

    fn tools() -> Vec<Value> {
        vec![json!({"name": "add_objects", "description": "Adds objects", "input_schema": {"type": "object", "properties": {"board_id": {"type": "string"}}}})]
    }

    #[test]
    fn requests_map_to_chat_completions() {
        let system = [json!({"type": "text", "text": "You are the agent.", "cache_control": {"type": "ephemeral"}}), json!({"type": "text", "text": "Workspace w."})];
        let (messages, tools) = (convo(), tools());
        let r = Request { model: "m", system: &system, messages: &messages, tools: &tools, max_tokens: 100 };
        for p in PROVIDERS.iter().filter(|p| p.format == Format::OpenAi) {
            let b = openai_body(p, &r);
            assert_eq!(b["messages"][0], json!({"role": "system", "content": "You are the agent.\n\nWorkspace w."}));
            assert_eq!(b["messages"][1]["content"][0], json!({"type": "image_url", "image_url": {"url": "data:image/png;base64,AAAA"}}));
            assert_eq!(b["messages"][1]["content"][1], json!({"type": "text", "text": "Add a sticky"}));
            let a = &b["messages"][2];
            assert_eq!(a["content"], "Adding it.");
            assert_eq!(a["tool_calls"][0]["id"], "call_9xY");
            assert_eq!(a["tool_calls"][0]["function"]["name"], "add_objects");
            let args: Value = serde_json::from_str(a["tool_calls"][0]["function"]["arguments"].as_str().unwrap()).unwrap();
            assert_eq!(args["board_id"], "b1");
            assert_eq!(b["messages"][3], json!({"role": "tool", "tool_call_id": "call_9xY", "content": "{\"ids\":[\"o1\"]}"}));
            assert_eq!(b["messages"][4], json!({"role": "tool", "tool_call_id": "call_9xZ", "content": "Error: not allowed"}));
            assert_eq!(b["tools"][0]["function"]["parameters"]["properties"]["board_id"]["type"], "string");
            let max = if p.id == "openai" { "max_completion_tokens" } else { "max_tokens" };
            assert_eq!(b[max], 100, "{}", p.id);
        }
    }

    #[test]
    fn the_anthropic_body_keeps_its_breakpoints() {
        let system = [json!({"type": "text", "text": "Fixed", "cache_control": {"type": "ephemeral"}})];
        let (messages, tools) = (convo(), tools());
        let b = anthropic_body(&Request { model: "claude-sonnet-5-5", system: &system, messages: &messages, tools: &tools, max_tokens: 10 });
        assert_eq!(b["cache_control"], json!({"type": "ephemeral"}));
        assert_eq!(b["system"][0]["cache_control"], json!({"type": "ephemeral"}));
        assert_eq!(b["messages"], json!(messages));
    }

    /// Each provider's tool call answer (fixtures in the shape each API
    /// documents) reads as the same `tool_use` block.
    #[test]
    fn tool_calls_map_back_from_every_provider() {
        for name in ["openai", "openrouter", "gemini", "xai", "mistral", "ollama"] {
            let a = from_openai(&fixture(&format!("{name}-tool-call")));
            assert_eq!(a["stop_reason"], "tool_use", "{name}");
            let call = a["content"].as_array().unwrap().iter().find(|c| c["type"] == "tool_use").unwrap_or_else(|| panic!("{name}"));
            assert_eq!(call["name"], "add_objects", "{name}");
            assert_eq!(call["input"]["board_id"], "b1", "{name}");
            assert_eq!(call["input"]["objects"][0]["text"], "Hello", "{name}");
            assert!(!call["id"].as_str().unwrap().is_empty(), "{name}");
            assert!(a["usage"]["output_tokens"].as_i64().unwrap() > 0, "{name}");
        }
        // Cached prompt tokens are cache reads.
        let a = from_openai(&fixture("openai-tool-call"));
        assert_eq!(a["usage"]["cache_read_input_tokens"], 1024);
        assert_eq!(a["usage"]["input_tokens"], 176);
        // Text answers end the turn.
        let t = from_openai(&fixture("openai-text"));
        assert_eq!(t["stop_reason"], "end_turn");
        assert_eq!(t["content"], json!([{"type": "text", "text": "Done."}]));
    }

    #[test]
    fn odd_arguments_reach_the_tool_as_such() {
        let a = from_openai(&json!({"choices": [{"finish_reason": "tool_calls", "message": {"tool_calls": [
            {"id": "", "function": {"name": "x", "arguments": "not json"}},
            {"id": "c2", "function": {"name": "y", "arguments": ""}}]}}]}));
        assert_eq!(a["content"][0]["input"], json!({"invalid_arguments": "not json"}));
        assert_eq!(a["content"][0]["id"], "call_0");
        assert_eq!(a["content"][1]["input"], json!({}));
    }

    #[test]
    fn keys_are_taken_out_of_messages() {
        let key = Secret("sk-proj-abcdefghijklmnop1234".into());
        assert_eq!(scrub("Incorrect API key provided: sk-proj-abcdefghijklmnop1234.", Some(&key)), "Incorrect API key provided: ****.");
        assert_eq!(scrub("bad key AIzaSyA1234567890abcdefghij, try again", None), "bad key ****, try again");
        assert_eq!(scrub("model not found", Some(&key)), "model not found");
    }

    #[test]
    fn model_lists_read_from_each_shape() {
        assert_eq!(models_of(&json!({"data": [{"id": "claude-sonnet-5-5", "display_name": "Claude Sonnet 5.5"}]})),
                   vec![("claude-sonnet-5-5".to_string(), "Claude Sonnet 5.5".to_string())]);
        assert_eq!(models_of(&json!({"object": "list", "data": [{"id": "gpt-x", "object": "model"}]}))[0].0, "gpt-x");
        assert_eq!(models_of(&json!({"data": [{"id": "models/gemini-x"}]}))[0].0, "gemini-x");
        assert_eq!(models_of(&json!({"data": [{"id": "anthropic/claude", "name": "Anthropic: Claude"}]}))[0].1, "Anthropic: Claude");
    }
}
