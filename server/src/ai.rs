//! AI "generate ideas" (the original's a0g): sticky note ideas for a topic,
//! written by Claude through the Messages API.
//!
//! Off unless `ANTHROPIC_API_KEY` is set; the key is only ever sent to the API
//! and is never logged (`Secret` prints as `***`). `ANTHROPIC_BASE_URL`
//! points the calls elsewhere (a proxy, or the stub of the tests).

use axum::http::StatusCode;
use serde_json::{json, Value};

use crate::error::ApiError;
use crate::state::AppState;

/// The model that writes the ideas.
pub const MODEL: &str = "claude-sonnet-5-5";
const MAX_TOPIC: usize = 4000;
const MAX_IDEAS: usize = 12;

/// A secret value: it never shows in `Debug` output.
#[derive(Clone)]
pub struct Secret(pub String);

impl std::fmt::Debug for Secret {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("***")
    }
}

#[derive(Clone, Debug)]
pub struct Anthropic {
    pub api_key: Secret,
    pub base_url: String,
    /// The models the agent chat offers (`AI_MODELS`), as (id, label); the
    /// first is the default.
    pub models: Vec<(String, String)>,
}

/// The chat's models when `AI_MODELS` doesn't say: the current Claude models.
/// Sonnet first: the default (a credit is a Sonnet turn); Opus costs two.
pub const DEFAULT_MODELS: &[(&str, &str)] =
    &[("claude-sonnet-5-5", "Sonnet 5.5"), ("claude-opus-5-5", "Opus 5.5"), ("claude-haiku-4-5", "Haiku 4.5")];

/// `AI_MODELS`: `id=Label` pairs separated by commas (a bare id is its own
/// label); the first is the default. Empty or unset: `DEFAULT_MODELS`.
pub fn parse_models(v: Option<&str>) -> Vec<(String, String)> {
    let out: Vec<(String, String)> = v
        .unwrap_or_default()
        .split(',')
        .filter_map(|pair| {
            let (id, label) = pair.split_once('=').unwrap_or((pair, pair));
            let (id, label) = (id.trim(), label.trim());
            (!id.is_empty()).then(|| (id.to_string(), if label.is_empty() { id } else { label }.to_string()))
        })
        .collect();
    if out.is_empty() {
        DEFAULT_MODELS.iter().map(|(i, l)| (i.to_string(), l.to_string())).collect()
    } else {
        out
    }
}

/// Whether AI shows in the app: the server has a key, or people may bring
/// their own (ai_keys.rs; without one the app shows how to add it).
pub fn enabled(st: &AppState) -> bool {
    st.config.anthropic.is_some() || crate::ai_keys::byo_possible(st)
}

fn prompt(topic: &str, existing: &[String], count: usize) -> String {
    let mut p = format!(
        "You help people brainstorm on a whiteboard. Write {count} new ideas for the topic below, each a short \
         phrase of at most 12 words, suited to a sticky note. Answer with only a JSON array of {count} strings.\n\n\
         Topic: {topic}\n"
    );
    if !existing.is_empty() {
        p.push_str("\nIdeas already on the board (do not repeat them):\n");
        for e in existing {
            p.push_str(&format!("- {e}\n"));
        }
    }
    p
}

/// The ideas in the model's answer: the JSON array in it, as short strings.
pub fn parse_ideas(text: &str, count: usize) -> Vec<String> {
    let (Some(a), Some(b)) = (text.find('['), text.rfind(']')) else { return vec![] };
    if b < a {
        return vec![];
    }
    let Ok(Value::Array(items)) = serde_json::from_str::<Value>(&text[a..=b]) else { return vec![] };
    items
        .iter()
        .filter_map(|v| v.as_str())
        .map(|s| s.trim().chars().take(200).collect::<String>())
        .filter(|s| !s.is_empty())
        .take(count)
        .collect()
}

pub async fn generate_ideas(st: &AppState, user: &crate::auth::CurrentUser, w: uuid::Uuid, topic: &str, existing: &[String], count: usize) -> Result<Vec<String>, ApiError> {
    let ai = crate::ai_keys::resolve(st, user, w).await?;
    // Ideas take Sonnet on the server's key; on someone's own, their model.
    let model = if ai.byo { ai.model.clone() } else { MODEL.to_string() };
    let topic = topic.trim();
    if topic.is_empty() || topic.chars().count() > MAX_TOPIC {
        return Err(ApiError::BadRequest("topic: give some text to start from".into()));
    }
    // Their credits are reserved first (ai_usage::reserve), and given back without an answer.
    let reserved = if ai.byo { None } else { crate::ai_usage::reserve(st, w, Some(user.user_id), "ideas", &model).await? };
    let count = count.clamp(1, MAX_IDEAS);
    let messages = [json!({ "role": "user", "content": prompt(topic, existing, count) })];
    let req = crate::ai_provider::Request { model: &model, system: &[], messages: &messages, tools: &[], max_tokens: 1024 };
    let body = match crate::ai_provider::complete(st, &ai.endpoint, &req).await {
        Ok(b) => b,
        Err(e) => {
            if let Some(id) = reserved {
                crate::ai_usage::refund(&st.db, id).await;
            }
            return Err(e);
        }
    };
    let request = crate::ai_usage::Request { user: Some(user.user_id), workspace: w, kind: "ideas", model: &model, first: true, byo: ai.byo, reserved };
    crate::ai_usage::record(&st.db, &request, crate::ai_usage::Tokens::of_anthropic(&body["usage"])).await;
    let text: String = body["content"]
        .as_array()
        .map(|parts| parts.iter().filter_map(|p| p["text"].as_str()).collect::<Vec<_>>().join(""))
        .unwrap_or_default();
    let ideas = parse_ideas(&text, count);
    if ideas.is_empty() {
        return Err(ApiError::Coded(StatusCode::BAD_GATEWAY, "ai-unavailable", "The AI service gave no ideas.".into()));
    }
    Ok(ideas)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ideas_are_read_from_the_json_array_in_the_answer() {
        let text = "Here you go:\n[\"Try a pilot\", \" Ask customers \", \"\", 3, \"Write it down\"]\nEnjoy";
        assert_eq!(parse_ideas(text, 5), vec!["Try a pilot", "Ask customers", "Write it down"]);
        assert_eq!(parse_ideas(text, 1), vec!["Try a pilot"]);
        assert!(parse_ideas("no array", 3).is_empty());
    }

    #[test]
    fn the_key_is_not_printed() {
        let a = Anthropic { api_key: Secret("sk-secret".into()), base_url: "x".into(), models: vec![] };
        assert!(!format!("{a:?}").contains("sk-secret"));
    }

    #[test]
    fn the_models_come_from_ai_models() {
        assert_eq!(parse_models(None)[0].0, "claude-sonnet-5-5");
        assert_eq!(parse_models(Some(" ")).len(), 3);
        assert_eq!(
            parse_models(Some("claude-haiku-4-5=Fast, claude-opus-5-5")),
            vec![("claude-haiku-4-5".to_string(), "Fast".to_string()), ("claude-opus-5-5".to_string(), "claude-opus-5-5".to_string())]
        );
    }
}
