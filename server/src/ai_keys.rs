//! Bring your own AI: a workspace's key (its admins set it) or a person's
//! own, for one of the providers in `ai_provider::PROVIDERS`, with the model
//! to use. Which key a turn uses (`resolve`):
//!
//! 1. the person's own key, unless the workspace's admins require the
//!    workspace's (`allow-personal` off);
//! 2. the workspace's key;
//! 3. the server's (`ANTHROPIC_API_KEY`), metered by credits;
//! 4. none: 501 `ai-no-key` ("Add an AI key in Settings → AI"), and the app
//!    shows how to add one.
//!
//! Turns on someone's own key spend no credits; their usage is recorded as
//! `byo`. Keys are encrypted at rest (AES-256-GCM with `AI_KEYS_SECRET`, 32
//! bytes as base64 or hex, each bound to its workspace or person), are never
//! answered back (only the last four characters, `key-last4`), never logged,
//! and aren't part of exports or the app's state. Without `AI_KEYS_SECRET`
//! keys can't be added.
//!
//! Actions: `ai.providers`; `ai.get-settings {workspace-id}`; `ai.set-key
//! {workspace-id, scope: workspace|personal, provider, key?, model?,
//! base-url?}` (a missing key keeps the saved one for the same provider);
//! `ai.remove-key {workspace-id, scope}`; `ai.set-policy {workspace-id,
//! allow-personal}`; `ai.test-connection {workspace-id, scope, provider?,
//! key?, model?, base-url?}` → `{ok, model, error?}`; `ai.list-provider-models
//! {workspace-id, scope, provider, key?, base-url?}` → `{models: [{id, label}]}`.

use aes_gcm::aead::{Aead, KeyInit, Payload};
use aes_gcm::{Aes256Gcm, Nonce};
use axum::http::StatusCode;
use base64::Engine;
use rand::RngCore;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::ai::Secret;
use crate::ai_provider::{self as provider, Endpoint, Provider};
use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

const MAX_KEY: usize = 500;
const MAX_MODEL: usize = 200;

/// `AI_KEYS_SECRET`: 32 bytes, as base64 or hex.
pub fn parse_secret(v: &str) -> Option<[u8; 32]> {
    let v = v.trim();
    let bytes = if v.len() == 64 && v.chars().all(|c| c.is_ascii_hexdigit()) {
        hex::decode(v).ok()?
    } else {
        base64::engine::general_purpose::STANDARD.decode(v).ok()?
    };
    bytes.try_into().ok()
}

/// Whether people may add their own keys here (`AI_KEYS_SECRET` is set).
pub fn byo_possible(st: &AppState) -> bool {
    st.config.ai_keys_secret.is_some()
}

fn owner_aad(workspace: Option<Uuid>, user: Option<Uuid>) -> String {
    match (workspace, user) {
        (Some(w), _) => format!("boards-ai-key:workspace:{w}"),
        (_, Some(u)) => format!("boards-ai-key:user:{u}"),
        _ => "boards-ai-key".into(),
    }
}

/// `secret` encrypted for its owner: base64 of nonce and ciphertext.
pub fn encrypt(master: &[u8; 32], aad: &str, secret: &str) -> String {
    let cipher = Aes256Gcm::new(master.into());
    let mut nonce = [0u8; 12];
    rand::thread_rng().fill_bytes(&mut nonce);
    let ct = cipher.encrypt(Nonce::from_slice(&nonce), Payload { msg: secret.as_bytes(), aad: aad.as_bytes() }).expect("encrypting a key");
    let mut out = nonce.to_vec();
    out.extend(ct);
    base64::engine::general_purpose::STANDARD.encode(out)
}

/// The key `encrypt` made, if it opens with this secret for this owner.
pub fn decrypt(master: &[u8; 32], aad: &str, stored: &str) -> Option<String> {
    let raw = base64::engine::general_purpose::STANDARD.decode(stored).ok()?;
    if raw.len() < 13 {
        return None;
    }
    let (nonce, ct) = raw.split_at(12);
    let pt = Aes256Gcm::new(master.into()).decrypt(Nonce::from_slice(nonce), Payload { msg: ct, aad: aad.as_bytes() }).ok()?;
    String::from_utf8(pt).ok()
}

/// A saved key's row.
#[derive(sqlx::FromRow)]
struct Row {
    workspace_id: Option<Uuid>,
    user_id: Option<Uuid>,
    provider: String,
    base_url: Option<String>,
    model: Option<String>,
    key_ciphertext: Option<String>,
    key_last4: Option<String>,
    updated: chrono::DateTime<chrono::Utc>,
}

async fn row(st: &AppState, workspace: Option<Uuid>, user: Option<Uuid>) -> ApiResult<Option<Row>> {
    let q = "SELECT workspace_id, user_id, provider, base_url, model, key_ciphertext, key_last4, updated FROM ai_keys";
    Ok(match (workspace, user) {
        (Some(w), _) => sqlx::query_as(&format!("{q} WHERE workspace_id = $1")).bind(w).fetch_optional(&st.db).await?,
        (_, Some(u)) => sqlx::query_as(&format!("{q} WHERE user_id = $1")).bind(u).fetch_optional(&st.db).await?,
        _ => None,
    })
}

fn unreadable() -> ApiError {
    ApiError::Coded(StatusCode::BAD_GATEWAY, "ai-unavailable", "The server can't read its saved AI keys (AI_KEYS_SECRET changed?). Add the key again.".into())
}

/// The endpoint a saved row stands for.
fn endpoint_of(st: &AppState, r: &Row) -> ApiResult<(Endpoint, String)> {
    let p = provider::provider(&r.provider).ok_or_else(unreadable)?;
    let key = match &r.key_ciphertext {
        None => None,
        Some(c) => {
            let master = st.config.ai_keys_secret.as_ref().ok_or_else(unreadable)?;
            Some(Secret(decrypt(master, &owner_aad(r.workspace_id, r.user_id), c).ok_or_else(unreadable)?))
        }
    };
    let model = r.model.clone().or(p.default_model.map(String::from)).ok_or_else(unreadable)?;
    Ok((Endpoint { provider: p, base_url: base_url_of(p, r.base_url.as_deref()), key }, model))
}

fn base_url_of(p: &Provider, given: Option<&str>) -> String {
    match (p.id, p.base_url) {
        // ANTHROPIC_BASE_URL (a proxy, or the tests' stub) is Anthropic's address here.
        ("anthropic", _) => std::env::var("ANTHROPIC_BASE_URL").ok().filter(|s| !s.is_empty()).unwrap_or_else(|| "https://api.anthropic.com".into()),
        (_, Some(u)) => u.to_string(),
        (_, None) => given.unwrap_or_default().to_string(),
    }
}

/// What a turn runs on.
#[derive(Debug, Clone)]
pub struct Resolved {
    pub endpoint: Endpoint,
    /// The model to use when the person doesn't pick one.
    pub model: String,
    /// The models they may pick from.
    pub models: Vec<(String, String)>,
    /// On someone's own key (no credits).
    pub byo: bool,
    /// `personal`, `workspace` or `server`.
    pub source: &'static str,
}

pub fn no_key() -> ApiError {
    ApiError::Coded(StatusCode::NOT_IMPLEMENTED, "ai-no-key", "Add an AI key in Settings → AI to use the agent.".into())
}

pub fn disabled() -> ApiError {
    ApiError::Coded(StatusCode::NOT_IMPLEMENTED, "ai-disabled", "AI is not set up on this server.".into())
}

pub(crate) async fn allow_personal(st: &AppState, w: Uuid) -> ApiResult<bool> {
    Ok(sqlx::query_scalar("SELECT ai_personal_keys FROM workspaces WHERE workspace_id = $1")
        .bind(w)
        .fetch_optional(&st.db)
        .await?
        .unwrap_or(true))
}

/// The key, provider and model `user`'s turns in workspace `w` use.
pub async fn resolve(st: &AppState, user: &CurrentUser, w: Uuid) -> ApiResult<Resolved> {
    if byo_possible(st) {
        let personal = if allow_personal(st, w).await? { row(st, None, Some(user.user_id)).await? } else { None };
        for (r, source) in [(personal, "personal"), (row(st, Some(w), None).await?, "workspace")] {
            if let Some(r) = r {
                let (endpoint, model) = endpoint_of(st, &r)?;
                let label = format!("{model} ({})", endpoint.provider.label);
                return Ok(Resolved { endpoint, models: vec![(model.clone(), label)], model, byo: true, source });
            }
        }
    }
    if let Some(ai) = &st.config.anthropic {
        let p = provider::provider("anthropic").expect("anthropic");
        let model = ai.models.first().map(|(id, _)| id.clone()).unwrap_or_else(|| crate::ai::MODEL.to_string());
        return Ok(Resolved {
            endpoint: Endpoint { provider: p, base_url: ai.base_url.clone(), key: Some(ai.api_key.clone()) },
            model,
            models: ai.models.clone(),
            byo: false,
            source: "server",
        });
    }
    Err(if byo_possible(st) { no_key() } else { disabled() })
}

// ---------------------------------------------------------------------------
// Actions

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "ai.providers" | "ai.get-settings" | "ai.set-key" | "ai.remove-key" | "ai.set-policy" | "ai.test-connection" | "ai.list-provider-models"
    )
}

fn workspace_of(p: &Value) -> ApiResult<Uuid> {
    serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))
}

/// `(workspace, user)` of the key `scope` names, the caller allowed to change it.
async fn scope_owner(st: &AppState, user: &CurrentUser, p: &Value, w: Uuid, change: bool) -> ApiResult<(Option<Uuid>, Option<Uuid>)> {
    match p["scope"].as_str() {
        Some("workspace") => {
            ws::require(&st.db, w, user, if change { Role::Admin } else { Role::Member }).await?;
            Ok((Some(w), None))
        }
        Some("personal") | None => Ok((None, Some(user.user_id))),
        Some(_) => Err(ApiError::BadRequest("scope: workspace or personal".into())),
    }
}

fn describe(r: &Option<Row>, with_last4: bool) -> Value {
    match r {
        None => Value::Null,
        Some(r) => json!({
            "provider": r.provider,
            "provider-label": provider::provider(&r.provider).map(|p| p.label),
            "model": r.model,
            "base-url": r.base_url,
            "key-last4": if with_last4 { json!(r.key_last4) } else { Value::Null },
            "has-key?": r.key_ciphertext.is_some(),
            "updated": r.updated,
        }),
    }
}

/// The provider, endpoint and model a test or model list asks about: the
/// one given (its key, or the saved one of that scope for the same
/// provider), else the saved one.
async fn asked_endpoint(st: &AppState, p: &Value, owner: (Option<Uuid>, Option<Uuid>)) -> ApiResult<(Endpoint, Option<String>)> {
    let saved = row(st, owner.0, owner.1).await?;
    let Some(pid) = p["provider"].as_str() else {
        let r = saved.ok_or_else(no_key)?;
        let (e, m) = endpoint_of(st, &r)?;
        return Ok((e, Some(m)));
    };
    let prov = provider::provider(pid).ok_or_else(|| ApiError::BadRequest("provider: one of ai.providers".into()))?;
    let base = match prov.base_url {
        Some(_) => None,
        None => {
            let given = p["base-url"].as_str().map(String::from).or(saved.as_ref().filter(|r| r.provider == pid).and_then(|r| r.base_url.clone()));
            let given = given.ok_or_else(|| ApiError::BadRequest("base-url: the server's address, e.g. http://localhost:11434/v1".into()))?;
            Some(provider::check_base_url(st, &given).await?.to_string())
        }
    };
    let key = match p["key"].as_str().map(str::trim).filter(|k| !k.is_empty()) {
        Some(k) => Some(Secret(k.to_string())),
        None => match saved.as_ref().filter(|r| r.provider == pid) {
            // The saved key goes only to the address it was saved for.
            Some(r) if base.is_some() && base != r.base_url.as_ref().and_then(|u| reqwest::Url::parse(u).ok()).map(|u| u.to_string()) => {
                return Err(ApiError::BadRequest("key: give the key again for another server address".into()));
            }
            Some(r) => endpoint_of(st, r)?.0.key,
            None => None,
        },
    };
    if prov.key_required && key.is_none() {
        return Err(ApiError::BadRequest("key: the provider's API key".into()));
    }
    let model = p["model"].as_str().map(String::from).or(saved.as_ref().filter(|r| r.provider == pid).and_then(|r| r.model.clone()));
    Ok((Endpoint { provider: prov, base_url: base_url_of(prov, base.as_deref()), key }, model.or(prov.default_model.map(String::from))))
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    if user.visitor {
        return Err(ApiError::Forbidden("sign in to do this".into()));
    }
    if action == "ai.providers" {
        return Ok(json!({ "providers": provider::PROVIDERS.iter().map(|p| json!({
            "id": p.id, "label": p.label, "key-required?": p.key_required, "base-url?": p.base_url.is_none(),
            "default-model": p.default_model,
        })).collect::<Vec<_>>() }));
    }
    let w = workspace_of(p)?;
    let role = ws::require(&st.db, w, user, Role::Viewer).await?;
    let admin = role >= Role::Admin;
    match action {
        "ai.get-settings" => {
            let personal = row(st, None, Some(user.user_id)).await?;
            let workspace = row(st, Some(w), None).await?;
            let using = resolve(st, user, w).await.ok().map(|r| json!({
                "source": r.source, "provider": r.endpoint.provider.id, "provider-label": r.endpoint.provider.label, "model": r.model,
            }));
            Ok(json!({
                "byo?": byo_possible(st),
                "server-key?": st.config.anthropic.is_some(),
                "allow-personal?": allow_personal(st, w).await?,
                "admin?": admin,
                "workspace": describe(&workspace, admin),
                "personal": describe(&personal, true),
                "using": using,
            }))
        }
        "ai.set-key" => {
            let master = st.config.ai_keys_secret.ok_or_else(|| {
                ApiError::Coded(StatusCode::NOT_IMPLEMENTED, "ai-keys-off", "This server can't keep AI keys (AI_KEYS_SECRET isn't set).".into())
            })?;
            let owner = scope_owner(st, user, p, w, true).await?;
            let pid = p["provider"].as_str().ok_or_else(|| ApiError::BadRequest("provider: one of ai.providers".into()))?;
            let prov = provider::provider(pid).ok_or_else(|| ApiError::BadRequest("provider: one of ai.providers".into()))?;
            let saved = row(st, owner.0, owner.1).await?;
            let base_url = match prov.base_url {
                Some(_) => None,
                None => {
                    let given = p["base-url"].as_str().ok_or_else(|| ApiError::BadRequest("base-url: the server's address".into()))?;
                    Some(provider::check_base_url(st, given).await?.to_string())
                }
            };
            let model = p["model"].as_str().map(str::trim).filter(|m| !m.is_empty()).map(String::from);
            if model.as_ref().is_some_and(|m| m.chars().count() > MAX_MODEL) {
                return Err(ApiError::BadRequest("model: too long".into()));
            }
            if model.is_none() && prov.default_model.is_none() {
                return Err(ApiError::BadRequest("model: pick one (ai.list-provider-models) or type its id".into()));
            }
            let aad = owner_aad(owner.0, owner.1);
            let (ciphertext, last4) = match p["key"].as_str().map(str::trim).filter(|k| !k.is_empty()) {
                Some(k) if k.chars().count() > MAX_KEY || k.chars().any(char::is_control) => {
                    return Err(ApiError::BadRequest("key: an API key".into()));
                }
                Some(k) => (Some(encrypt(&master, &aad, k)), Some(k.chars().rev().take(4).collect::<Vec<_>>().into_iter().rev().collect::<String>())),
                // Unchanged: the saved key, for the same provider and address (it
                // never moves to another server without being given again).
                None => match saved.as_ref().filter(|r| r.provider == pid) {
                    Some(r) if r.key_ciphertext.is_some() && r.base_url != base_url => {
                        return Err(ApiError::BadRequest("key: give the key again for another server address".into()));
                    }
                    Some(r) => (r.key_ciphertext.clone(), r.key_last4.clone()),
                    None => (None, None),
                },
            };
            if prov.key_required && ciphertext.is_none() {
                return Err(ApiError::BadRequest("key: the provider's API key".into()));
            }
            let mut tx = st.db.begin().await?;
            match owner {
                (Some(w), _) => sqlx::query("DELETE FROM ai_keys WHERE workspace_id = $1").bind(w).execute(&mut *tx).await?,
                (_, Some(u)) => sqlx::query("DELETE FROM ai_keys WHERE user_id = $1").bind(u).execute(&mut *tx).await?,
                _ => unreachable!(),
            };
            sqlx::query(
                "INSERT INTO ai_keys (key_id, workspace_id, user_id, provider, base_url, model, key_ciphertext, key_last4, updated_by)
                 VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)",
            )
            .bind(Uuid::new_v4())
            .bind(owner.0)
            .bind(owner.1)
            .bind(pid)
            .bind(&base_url)
            .bind(&model)
            .bind(&ciphertext)
            .bind(&last4)
            .bind(user.user_id)
            .execute(&mut *tx)
            .await?;
            tx.commit().await?;
            tracing::info!(provider = pid, scope = if owner.0.is_some() { "workspace" } else { "personal" }, "AI key saved");
            Ok(describe(&row(st, owner.0, owner.1).await?, true))
        }
        "ai.remove-key" => {
            let owner = scope_owner(st, user, p, w, true).await?;
            match owner {
                (Some(w), _) => sqlx::query("DELETE FROM ai_keys WHERE workspace_id = $1").bind(w).execute(&st.db).await?,
                (_, Some(u)) => sqlx::query("DELETE FROM ai_keys WHERE user_id = $1").bind(u).execute(&st.db).await?,
                _ => unreachable!(),
            };
            Ok(json!({}))
        }
        "ai.set-policy" => {
            ws::require(&st.db, w, user, Role::Admin).await?;
            let allow = p["allow-personal"].as_bool().ok_or_else(|| ApiError::BadRequest("allow-personal: true or false".into()))?;
            sqlx::query("UPDATE workspaces SET ai_personal_keys = $2 WHERE workspace_id = $1").bind(w).bind(allow).execute(&st.db).await?;
            Ok(json!({ "allow-personal?": allow }))
        }
        "ai.list-provider-models" => {
            // The workspace's key is its admins' to test or list with.
            let owner = scope_owner(st, user, p, w, true).await?;
            let (ep, _) = asked_endpoint(st, p, owner).await?;
            let models = provider::list_models(st, &ep).await?;
            Ok(json!({ "models": models.iter().map(|(id, label)| json!({ "id": id, "label": label })).collect::<Vec<_>>() }))
        }
        "ai.test-connection" => {
            // The workspace's key is its admins' to test or list with.
            let owner = scope_owner(st, user, p, w, true).await?;
            let (ep, model) = match asked_endpoint(st, p, owner).await {
                Ok(x) => x,
                Err(e) => return Ok(json!({ "ok": false, "error": e.to_string() })),
            };
            let Some(model) = model else { return Ok(json!({ "ok": false, "error": "Pick a model first." })) };
            let messages = [json!({ "role": "user", "content": "Answer with the word OK." })];
            let req = provider::Request { model: &model, system: &[], messages: &messages, tools: &[], max_tokens: 16 };
            match provider::complete(st, &ep, &req).await {
                Ok(body) => {
                    let r = crate::ai_usage::Request { user: Some(user.user_id), workspace: w, kind: "test", model: &model, first: false, byo: true, reserved: None };
                    crate::ai_usage::record(&st.db, &r, crate::ai_usage::Tokens::of_anthropic(&body["usage"])).await;
                    Ok(json!({ "ok": true, "model": model, "provider": ep.provider.id }))
                }
                Err(ApiError::Coded(_, _, m)) => Ok(json!({ "ok": false, "model": model, "error": provider::scrub(&m, ep.key.as_ref()) })),
                Err(e) => Ok(json!({ "ok": false, "model": model, "error": provider::scrub(&e.to_string(), ep.key.as_ref()) })),
            }
        }
        other => Err(ApiError::UnknownAction(other.to_string())),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keys_open_only_with_their_secret_and_owner() {
        let master = [7u8; 32];
        let w = Uuid::new_v4();
        let aad = owner_aad(Some(w), None);
        let stored = encrypt(&master, &aad, "sk-test-1234567890");
        assert!(!stored.contains("sk-test"));
        assert_eq!(decrypt(&master, &aad, &stored).as_deref(), Some("sk-test-1234567890"));
        // Another workspace's row, or another secret, doesn't open it.
        assert_eq!(decrypt(&master, &owner_aad(Some(Uuid::new_v4()), None), &stored), None);
        assert_eq!(decrypt(&[8u8; 32], &aad, &stored), None);
        // Two saves of one key differ (a fresh nonce).
        assert_ne!(encrypt(&master, &aad, "k"), encrypt(&master, &aad, "k"));
    }

    #[test]
    fn the_secret_is_32_bytes_of_base64_or_hex() {
        assert!(parse_secret(&"ab".repeat(32)).is_some());
        assert!(parse_secret(&base64::engine::general_purpose::STANDARD.encode([1u8; 32])).is_some());
        assert!(parse_secret("short").is_none());
        assert!(parse_secret(&base64::engine::general_purpose::STANDARD.encode([1u8; 16])).is_none());
    }
}
