//! First loads: a member's `items.sync` from 0 (the whole workspace) and a
//! guest's `items.sync-shared` (the shared board or folder and everything in
//! it). They are the largest answers the server gives (a board of 2,000
//! objects is about 4 MB of JSON), and when many people open a board at once
//! they are the same answer many times over.
//!
//! So each is built once (for one key: the workspace and what is hidden from
//! the caller, or the shared item and the caller's role), gzipped once, and
//! given to everyone who asks for it while nothing has been written in the
//! workspace since — however many ask at once: the first builds it, the
//! others wait for it.
//!
//! A load is never older than what the caller could have seen: each request
//! notes the workspace's stag when it arrives, and is given a load built at
//! that stag or later (a load holds everything up to the stag it was built
//! at). So a board, a team's section or a share made just before is in it.
//! While a board is busy, the requests that arrive during one build share the
//! next one: there is at most one build at a time per key.

use std::collections::hash_map::DefaultHasher;
use std::collections::{HashMap, HashSet};
use std::hash::{Hash, Hasher};
use std::io::Write;
use std::sync::{Arc, Mutex};

use axum::body::Bytes;
use axum::http::{header, HeaderMap, HeaderValue};
use axum::response::{IntoResponse, Response};
use sqlx::PgPool;
use uuid::Uuid;

use crate::error::{ApiError, ApiResult};
use crate::items::Item;

/// Loads kept at most (the oldest go first).
const MAX_ENTRIES: usize = 64;

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
enum Key {
    /// A workspace, as seen by those from whom the private sections hashed here are hidden.
    Workspace(Uuid, u64),
    /// A shared item, as a guest with this role sees it.
    Shared(Uuid, &'static str),
}

struct Built {
    /// The workspace's stag when it was built: it has every change up to it.
    stag: i64,
    json: Bytes,
    gzip: Bytes,
}

type Slot = Arc<tokio::sync::Mutex<Option<Arc<Built>>>>;

#[derive(Default)]
pub struct Loads {
    slots: Mutex<HashMap<Key, Slot>>,
}

impl Loads {
    fn slot(&self, key: Key) -> Slot {
        let mut slots = self.slots.lock().unwrap();
        if slots.len() >= MAX_ENTRIES && !slots.contains_key(&key) {
            // Drop the slots nobody is building or waiting on (all of them
            // are old by now, or about to be rebuilt anyway).
            slots.retain(|_, s| Arc::strong_count(s) > 1);
        }
        slots.entry(key).or_default().clone()
    }

    /// The load for `key` that has every change up to stag `seen` (the
    /// workspace's when the request came): the one there if it does, else
    /// built by `build` (its stag and JSON).
    async fn get<F, Fut>(&self, key: Key, seen: i64, build: F) -> ApiResult<Arc<Built>>
    where
        F: FnOnce() -> Fut,
        Fut: std::future::Future<Output = ApiResult<(i64, String)>>,
    {
        let slot = self.slot(key);
        let mut held = slot.lock().await;
        if let Some(b) = held.as_ref().filter(|b| b.stag >= seen) {
            return Ok(b.clone());
        }
        let (stag, json) = build().await?;
        let (json, gzip) = tokio::task::spawn_blocking(move || -> std::io::Result<(String, Vec<u8>)> {
            let mut enc = flate2::write::GzEncoder::new(Vec::with_capacity(json.len() / 6), flate2::Compression::new(5));
            enc.write_all(json.as_bytes())?;
            Ok((json, enc.finish()?))
        })
        .await
        .map_err(|e| ApiError::Internal(e.into()))?
        .map_err(|e| ApiError::Internal(e.into()))?;
        let built = Arc::new(Built { stag, json: Bytes::from(json), gzip: Bytes::from(gzip) });
        *held = Some(built.clone());
        Ok(built)
    }

    /// `items.sync` from 0 for a member from whom the sections `hidden` are
    /// hidden: `{"items": […], "stag": …}`.
    pub async fn workspace(&self, db: &PgPool, workspace: Uuid, hidden: &HashSet<Uuid>, headers: &HeaderMap) -> ApiResult<Response> {
        let mut ids: Vec<&Uuid> = hidden.iter().collect();
        ids.sort();
        let mut h = DefaultHasher::new();
        ids.hash(&mut h);
        let seen = last_stag(db, workspace).await?;
        let built = self
            .get(Key::Workspace(workspace, h.finish()), seen, || async move {
                // (The stag first: the items read after have all up to it.)
                let (mut items, stag) = crate::items::since(db, workspace, 0).await?;
                if !hidden.is_empty() {
                    let under = descendants(db, hidden).await?;
                    items.retain(|i| !under.contains(&i.item_id));
                }
                Ok((stag, body(&items, stag, None)))
            })
            .await?;
        Ok(respond(&built, headers))
    }

    /// `items.sync-shared` for a guest with `role` on `item`: `{"items": […], "role": …, "stag": …}`.
    pub async fn shared(&self, db: &PgPool, item: &Item, role: &'static str, headers: &HeaderMap) -> ApiResult<Response> {
        let seen = last_stag(db, item.workspace_id).await?;
        let built = self
            .get(Key::Shared(item.item_id, role), seen, || async move {
                let stag = last_stag(db, item.workspace_id).await?;
                let items = crate::sharing::subtree(db, item.item_id).await?;
                Ok((stag, body(&items, stag, Some(role))))
            })
            .await?;
        Ok(respond(&built, headers))
    }
}

pub async fn last_stag(db: &PgPool, workspace: Uuid) -> ApiResult<i64> {
    sqlx::query_scalar("SELECT last_stag FROM workspaces WHERE workspace_id = $1")
        .bind(workspace)
        .fetch_optional(db)
        .await?
        .ok_or_else(|| ApiError::NotFound("workspace".into()))
}

/// The items under `roots` (and the roots).
async fn descendants(db: &PgPool, roots: &HashSet<Uuid>) -> ApiResult<HashSet<Uuid>> {
    let roots: Vec<Uuid> = roots.iter().copied().collect();
    let ids: Vec<Uuid> = sqlx::query_scalar(
        "WITH RECURSIVE down(item_id, depth) AS (
             SELECT item_id, 0 FROM items WHERE item_id = ANY($1)
             UNION
             SELECT i.item_id, down.depth + 1 FROM items i JOIN down ON i.parent_id = down.item_id WHERE down.depth < 64)
         SELECT item_id FROM down",
    )
    .bind(&roots)
    .fetch_all(db)
    .await?;
    Ok(ids.into_iter().chain(roots).collect())
}

/// The answer's JSON, keys in the order `json!` gives them (sorted).
fn body(items: &[Item], stag: i64, role: Option<&str>) -> String {
    let items = serde_json::to_string(items).unwrap_or_else(|_| "[]".into());
    match role {
        Some(r) => format!("{{\"items\":{items},\"role\":{},\"stag\":{stag}}}", serde_json::Value::from(r)),
        None => format!("{{\"items\":{items},\"stag\":{stag}}}"),
    }
}

fn respond(built: &Built, headers: &HeaderMap) -> Response {
    let gzip = headers
        .get_all(header::ACCEPT_ENCODING)
        .iter()
        .filter_map(|v| v.to_str().ok())
        .any(|v| v.split(',').any(|e| e.trim().split(';').next() == Some("gzip")));
    let mut res = if gzip { built.gzip.clone() } else { built.json.clone() }.into_response();
    let h = res.headers_mut();
    h.insert(header::CONTENT_TYPE, HeaderValue::from_static("application/json"));
    h.insert(header::VARY, HeaderValue::from_static("accept-encoding"));
    h.insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    if gzip {
        h.insert(header::CONTENT_ENCODING, HeaderValue::from_static("gzip"));
    }
    res
}
