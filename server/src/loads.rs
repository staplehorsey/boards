//! First loads: a member's `items.sync` from 0 (the whole workspace) and a
//! guest's `items.sync-shared` (the shared board or folder and everything in
//! it). They are the largest answers the server gives (a board of 2,000
//! objects is about 4 MB of JSON), and when many people open a board at once
//! they are the same answer many times over.
//!
//! So each is built once — for a workspace, without any of its private
//! sections; for a shared item, per role — gzipped once, and given to
//! everyone who asks for it while nothing has been written in the workspace
//! since: however many ask at once, the first builds it, the others wait for
//! it. What is the caller's own goes with it per request: a member's private
//! section and the private teams they are in (`items.sync` from 0), read
//! then. The gzip is kept open at the end of the shared part (a sync flush),
//! and each answer adds its own end, so the bulk is compressed once.
//!
//! A load is never older than what the caller could have seen: each request
//! notes the workspace's stag when it arrives, and is given a load built at
//! that stag or later (a load holds everything up to the stag it was built
//! at). So a board, a team's section or a share made just before is in it.
//! While a board is busy, the requests that arrive during one build share the
//! next one: there is at most one build at a time per key.
//!
//! A workspace's load is kept in parts: the objects of each board, and the
//! rest (the tree: sections, folders, boards…). When the workspace has
//! changed since, only what changed is read (by stag), and only the boards
//! whose objects changed are read again; their parts are put together with
//! the others as they were (each part is deflated on its own, so the gzip
//! too is only put together). Any change to the rest reads it all again.

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};

use axum::body::Bytes;
use axum::http::{header, HeaderMap, HeaderValue};
use axum::response::{IntoResponse, Response};
use flate2::{Compress, Compression, FlushCompress};
use sqlx::PgPool;
use uuid::Uuid;

use crate::error::{ApiError, ApiResult};
use crate::items::Item;

/// Loads kept at most (the oldest go first).
const MAX_ENTRIES: usize = 64;

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
enum Key {
    /// A workspace, without its private sections (hashed here: making a team
    /// private or open changes them without writing anything, so the stag
    /// alone wouldn't tell).
    Workspace(Uuid, u64),
    /// A shared item (whatever the guest's role: it says so per answer).
    Shared(Uuid),
}

/// The shared part of a load: `{"items":[` and the items, as JSON and as the
/// start of a gzip stream (header and deflate blocks, sync-flushed).
struct Built {
    /// The workspace's stag when it was built: it has every change up to it.
    stag: i64,
    json: Bytes,
    /// Whether any item is in it (the next one then needs a comma).
    any: bool,
    gzip: Bytes,
    crc: crc32fast::Hasher,
    len: u64,
    /// The whole of it as a snapshot (`{"items": […], "stag": …}`, JSON and
    /// gzipped), made when first asked for.
    snapshot: std::sync::OnceLock<(Bytes, Bytes)>,
}

type Slot = Arc<tokio::sync::Mutex<Option<Arc<Built>>>>;

/// A run of items in a load: as JSON (joined by commas, no brackets) and
/// deflated on its own (a stream of its own, sync-flushed: parts put
/// together are one valid deflate stream).
struct Seg {
    ids: HashSet<Uuid>,
    json: Bytes,
    deflated: Bytes,
    crc: crc32fast::Hasher,
}

impl Seg {
    fn new(items: &[Item]) -> ApiResult<Seg> {
        let mut json = String::new();
        for (i, item) in items.iter().enumerate() {
            if i > 0 {
                json.push(',');
            }
            json.push_str(&serde_json::to_string(item).map_err(|e| ApiError::Internal(e.into()))?);
        }
        Ok(Seg::of(json.into_bytes(), items.iter().map(|i| i.item_id).collect()))
    }

    fn of(json: Vec<u8>, ids: HashSet<Uuid>) -> Seg {
        let mut compress = Compress::new(Compression::new(5), false);
        let deflated = deflate(&mut compress, &json, FlushCompress::Sync);
        let mut crc = crc32fast::Hasher::new();
        crc.update(&json);
        Seg { ids, json: Bytes::from(json), deflated: Bytes::from(deflated), crc }
    }
}

/// A workspace's load in parts (see above), by its key.
struct Parts {
    /// Every change up to this stag is in it.
    checked: i64,
    rest: Arc<Seg>,
    /// Each board's objects, in the order first built.
    boards: Vec<(Uuid, Arc<Seg>)>,
    /// What is in the private sections left out (its changes don't count).
    hidden: HashSet<Uuid>,
    built: Arc<Built>,
}

type PartsSlot = Arc<tokio::sync::Mutex<Option<Parts>>>;

#[derive(Default)]
pub struct Loads {
    slots: Mutex<HashMap<Key, Slot>>,
    parts: Mutex<HashMap<Key, PartsSlot>>,
    /// What snapshot URLs are signed with.
    secret: std::sync::OnceLock<Vec<u8>>,
}

const GZIP_HEADER: [u8; 10] = [0x1f, 0x8b, 8, 0, 0, 0, 0, 0, 0, 0xff];

fn deflate(compress: &mut Compress, input: &[u8], flush: FlushCompress) -> Vec<u8> {
    let mut out = Vec::with_capacity(input.len() / 4 + 64);
    let start_in = compress.total_in();
    loop {
        let done = (compress.total_in() - start_in) as usize;
        if out.capacity() - out.len() < 1024 {
            out.reserve(out.capacity().max(4096));
        }
        let status = compress.compress_vec(&input[done..], &mut out, flush).expect("deflate");
        let consumed = (compress.total_in() - start_in) as usize == input.len();
        // Finished, or flushed with room to spare (all of it is out).
        if status == flate2::Status::StreamEnd || (consumed && flush == FlushCompress::Sync && out.len() < out.capacity()) {
            return out;
        }
    }
}

impl Built {
    fn new(stag: i64, items: &[Item]) -> ApiResult<Built> {
        Ok(Built::of(stag, &[&Seg::new(items)?]))
    }

    /// The parts put together (with the commas between them).
    fn of(stag: i64, segs: &[&Seg]) -> Built {
        let head = Seg::of(b"{\"items\":[".to_vec(), HashSet::new());
        let comma = Seg::of(b",".to_vec(), HashSet::new());
        let mut json = Vec::with_capacity(segs.iter().map(|s| s.json.len() + 1).sum::<usize>() + 16);
        let mut gzip = GZIP_HEADER.to_vec();
        gzip.reserve(segs.iter().map(|s| s.deflated.len() + 8).sum::<usize>() + 16);
        let mut crc = crc32fast::Hasher::new();
        let mut any = false;
        let mut add = |s: &Seg, json: &mut Vec<u8>, gzip: &mut Vec<u8>| {
            json.extend_from_slice(&s.json);
            gzip.extend_from_slice(&s.deflated);
            crc.combine(&s.crc);
        };
        add(&head, &mut json, &mut gzip);
        for s in segs.iter().filter(|s| !s.json.is_empty()) {
            if any {
                add(&comma, &mut json, &mut gzip);
            }
            add(s, &mut json, &mut gzip);
            any = true;
        }
        Built { stag, len: json.len() as u64, json: Bytes::from(json), any, gzip: Bytes::from(gzip), crc, snapshot: Default::default() }
    }

    /// It as a snapshot: (JSON, gzipped).
    fn snapshot(&self) -> ApiResult<(Bytes, Bytes)> {
        if let Some(s) = self.snapshot.get() {
            return Ok(s.clone());
        }
        let tail = format!("],\"stag\":{}}}", self.stag);
        let made = (self.answer(&[], &tail, false)?, self.answer(&[], &tail, true)?);
        Ok(self.snapshot.get_or_init(|| made).clone())
    }

    /// The answer: these items, then `extra` (more items) and `tail` (what
    /// closes the array and the object), as JSON or gzipped.
    fn answer(&self, extra: &[Item], tail: &str, gzip: bool) -> ApiResult<Bytes> {
        let mut end = String::new();
        for (i, item) in extra.iter().enumerate() {
            if self.any || i > 0 {
                end.push(',');
            }
            end.push_str(&serde_json::to_string(item).map_err(|e| ApiError::Internal(e.into()))?);
        }
        end.push_str(tail);
        if !gzip {
            let mut out = Vec::with_capacity(self.json.len() + end.len());
            out.extend_from_slice(&self.json);
            out.extend_from_slice(end.as_bytes());
            return Ok(Bytes::from(out));
        }
        // The end, compressed on its own (a new deflate stream after a sync
        // flush is a valid continuation), with the whole's checksum and length.
        let mut compress = Compress::new(Compression::new(5), false);
        let rest = deflate(&mut compress, end.as_bytes(), FlushCompress::Finish);
        let mut crc = self.crc.clone();
        let mut more = crc32fast::Hasher::new();
        more.update(end.as_bytes());
        crc.combine(&more);
        let mut out = Vec::with_capacity(self.gzip.len() + rest.len() + 8);
        out.extend_from_slice(&self.gzip);
        out.extend_from_slice(&rest);
        out.extend_from_slice(&crc.finalize().to_le_bytes());
        out.extend_from_slice(&((self.len + end.len() as u64) as u32).to_le_bytes());
        Ok(Bytes::from(out))
    }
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
    /// built by `build` (its stag and items).
    async fn get<F, Fut>(&self, key: Key, seen: i64, build: F) -> ApiResult<Arc<Built>>
    where
        F: FnOnce() -> Fut,
        Fut: std::future::Future<Output = ApiResult<(i64, Vec<Item>)>>,
    {
        let slot = self.slot(key);
        let mut held = slot.lock().await;
        if let Some(b) = held.as_ref().filter(|b| b.stag >= seen) {
            return Ok(b.clone());
        }
        let (stag, items) = build().await?;
        let built = Arc::new(tokio::task::spawn_blocking(move || Built::new(stag, &items)).await.map_err(|e| ApiError::Internal(e.into()))??);
        *held = Some(built.clone());
        Ok(built)
    }

    /// The workspace without its private sections, with every change up to
    /// `seen`; and its private sections. Kept in parts (see above): what
    /// changed since is read, and the boards whose objects changed again.
    async fn workspace_built(&self, db: &PgPool, workspace: Uuid, seen: i64) -> ApiResult<(Arc<Built>, Vec<Uuid>)> {
        let mut private = crate::teams::private_roots(db, workspace).await?;
        private.sort();
        let key = {
            use std::hash::{Hash, Hasher};
            let mut h = std::collections::hash_map::DefaultHasher::new();
            private.hash(&mut h);
            Key::Workspace(workspace, h.finish())
        };
        let slot = {
            let mut parts = self.parts.lock().unwrap();
            if parts.len() >= MAX_ENTRIES && !parts.contains_key(&key) {
                parts.retain(|_, s| Arc::strong_count(s) > 1);
            }
            parts.entry(key).or_default().clone()
        };
        let mut held = slot.lock().await;
        if let Some(p) = held.as_ref().filter(|p| p.checked >= seen) {
            return Ok((p.built.clone(), private));
        }
        if let Some(p) = held.as_mut() {
            // What changed since: only boards' objects (not moved out of what is left out)?
            let (changed, now) = crate::items::since(db, workspace, p.checked).await?;
            let mut stale: HashSet<Uuid> = HashSet::new();
            let mut all = false;
            for i in &changed {
                match i.parent_id.filter(|_| i.item_type == "object") {
                    // On a board left out: not in the load (unless it was moved there from one in it).
                    Some(parent) if p.hidden.contains(&parent) => {
                        for (b, s) in &p.boards {
                            if s.ids.contains(&i.item_id) {
                                stale.insert(*b);
                            }
                        }
                    }
                    Some(parent) if p.boards.iter().any(|(b, _)| *b == parent) => {
                        stale.insert(parent);
                        // Moved here from another board: that one too.
                        for (b, s) in &p.boards {
                            if *b != parent && s.ids.contains(&i.item_id) {
                                stale.insert(*b);
                            }
                        }
                    }
                    _ => {
                        all = true;
                        break;
                    }
                }
            }
            if !all {
                if !stale.is_empty() {
                    let boards: Vec<Uuid> = stale.into_iter().collect();
                    let objects: Vec<Item> = sqlx::query_as(
                        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
                         FROM items WHERE workspace_id = $1 AND item_type = 'object' AND parent_id = ANY($2) ORDER BY stag",
                    )
                    .bind(workspace)
                    .bind(&boards)
                    .fetch_all(db)
                    .await?;
                    let fresh = tokio::task::spawn_blocking(move || -> ApiResult<Vec<(Uuid, Seg)>> {
                        boards.iter().map(|b| {
                            let on: Vec<Item> = objects.iter().filter(|o| o.parent_id == Some(*b)).cloned().collect();
                            Ok((*b, Seg::new(&on)?))
                        }).collect()
                    })
                    .await
                    .map_err(|e| ApiError::Internal(e.into()))??;
                    for (b, seg) in fresh {
                        if let Some(entry) = p.boards.iter_mut().find(|(x, _)| *x == b) {
                            entry.1 = Arc::new(seg);
                        }
                    }
                }
                let segs: Vec<Arc<Seg>> = std::iter::once(p.rest.clone()).chain(p.boards.iter().map(|(_, s)| s.clone())).collect();
                p.built = Arc::new(tokio::task::spawn_blocking(move || Built::of(now, &segs.iter().map(|s| s.as_ref()).collect::<Vec<_>>())).await.map_err(|e| ApiError::Internal(e.into()))?);
                p.checked = now;
                return Ok((p.built.clone(), private));
            }
        }
        // All of it: the rest, and each board's objects.
        // (The stag first: the items read after have all up to it.)
        let (mut items, stag) = crate::items::since(db, workspace, 0).await?;
        let hidden = if private.is_empty() { HashSet::new() } else { descendants(db, &private).await? };
        items.retain(|i| !hidden.contains(&i.item_id));
        let parts = tokio::task::spawn_blocking(move || -> ApiResult<Parts> {
            let mut rest = vec![];
            let mut boards: Vec<(Uuid, Vec<Item>)> = vec![];
            let mut at: HashMap<Uuid, usize> = HashMap::new();
            for item in items {
                match item.parent_id.filter(|_| item.item_type == "object") {
                    Some(b) => {
                        let k = *at.entry(b).or_insert_with(|| {
                            boards.push((b, vec![]));
                            boards.len() - 1
                        });
                        boards[k].1.push(item);
                    }
                    None => rest.push(item),
                }
            }
            let rest = Arc::new(Seg::new(&rest)?);
            let boards = boards.into_iter().map(|(b, on)| Ok((b, Arc::new(Seg::new(&on)?)))).collect::<ApiResult<Vec<_>>>()?;
            let built = Arc::new(Built::of(stag, &std::iter::once(rest.as_ref()).chain(boards.iter().map(|(_, s)| s.as_ref())).collect::<Vec<_>>()));
            Ok(Parts { checked: stag, rest, boards, hidden, built })
        })
        .await
        .map_err(|e| ApiError::Internal(e.into()))??;
        let built = parts.built.clone();
        *held = Some(parts);
        Ok((built, private))
    }

    /// The shared item `item` of `workspace` and what is in it, with every change up to `seen`.
    async fn shared_built(&self, db: &PgPool, item: Uuid, workspace: Uuid, seen: i64) -> ApiResult<Arc<Built>> {
        self.get(Key::Shared(item), seen, || async move {
            let stag = last_stag(db, workspace).await?;
            Ok((stag, crate::sharing::subtree(db, item).await?))
        })
        .await
    }

    /// `items.sync` from 0 for `user`, a member, from whom the sections
    /// `hidden` are hidden: `{"items": […], "stag": …}`. The workspace without
    /// its private sections is shared; what is in the private sections the
    /// member sees (their own, their private teams') is added for them.
    /// With `snapshot`, the shared part is a snapshot's URL instead
    /// (`{"snapshot": url, "items": [the member's own], "stag": …}`).
    ///
    /// With per-item settings (member_access.rs), what they set is left out
    /// of the shared part too, and `hidden_all` (what is hidden from the
    /// member, item by item) says what of it is added for them.
    pub async fn workspace(&self, db: &PgPool, workspace: Uuid, hidden: &HashSet<Uuid>, hidden_all: Option<&HashSet<Uuid>>, snapshot: bool, headers: &HeaderMap) -> ApiResult<Response> {
        let seen = last_stag(db, workspace).await?;
        let (built, private) = self.workspace_built(db, workspace, seen).await?;
        // The member's own private sections, read now (so as new as the rest, or newer).
        let mine: Vec<Uuid> = private.into_iter().filter(|r| !hidden.contains(r) && !hidden_all.is_some_and(|h| h.contains(r))).collect();
        let mut extra = if mine.is_empty() { vec![] } else { items_under(db, &mine).await? };
        if let Some(h) = hidden_all {
            let mut seen_ids = HashSet::new();
            extra.retain(|i| !h.contains(&i.item_id) && seen_ids.insert(i.item_id));
        }
        if snapshot {
            let url = self.snapshot_url('w', workspace, built.stag);
            return Ok(axum::Json(serde_json::json!({ "snapshot": url, "items": extra, "stag": built.stag })).into_response());
        }
        let gzip = accepts_gzip(headers);
        let body = built.answer(&extra, &format!("],\"stag\":{}}}", built.stag), gzip)?;
        Ok(respond(body, gzip, false))
    }

    /// `items.sync-shared` for a guest with `role` on `item`: `{"items": […],
    /// "role": …, "stag": …}`; with `snapshot`, the items are a snapshot's URL
    /// (`{"snapshot": url, "items": [], "role": …, "stag": …}`).
    pub async fn shared(&self, db: &PgPool, item: &Item, role: &'static str, snapshot: bool, headers: &HeaderMap) -> ApiResult<Response> {
        let seen = last_stag(db, item.workspace_id).await?;
        let built = self.shared_built(db, item.item_id, item.workspace_id, seen).await?;
        if snapshot {
            let url = self.snapshot_url('s', item.item_id, built.stag);
            return Ok(axum::Json(serde_json::json!({ "snapshot": url, "items": [], "role": role, "stag": built.stag })).into_response());
        }
        let gzip = accepts_gzip(headers);
        let body = built.answer(&[], &format!("],\"role\":{},\"stag\":{}}}", serde_json::Value::from(role), built.stag), gzip)?;
        Ok(respond(body, gzip, false))
    }

    // ---- Snapshots

    /// Sets the key snapshot URLs are signed with (the same for every server
    /// process on the database: see `load_secret`).
    pub fn set_secret(&self, secret: Vec<u8>) {
        let _ = self.secret.set(secret);
    }

    fn sign(&self, path: &str) -> String {
        use hmac::Mac;
        let mut mac = hmac::Hmac::<sha2::Sha256>::new_from_slice(self.secret.get().map(Vec::as_slice).unwrap_or(b"")).expect("any key");
        mac.update(path.as_bytes());
        hex::encode(&mac.finalize().into_bytes()[..16])
    }

    /// The URL of the snapshot of `id` (`w`: a workspace without its private
    /// sections; `s`: a shared item and what is in it) at stag `stag`, good
    /// until the end of the hour (see `expiry`).
    fn snapshot_url(&self, kind: char, id: Uuid, stag: i64) -> String {
        let exp = expiry(now());
        let path = format!("{kind}/{id}/{stag}");
        format!("/snapshots/{path}/{exp}-{}.json", self.sign(&format!("{path}/{exp}")))
    }

    /// Whether `last` (`<expiry>-<signature>.json`) is a signature this server
    /// made for `path`, not expired at `at`; its expiry when it is.
    fn verified(&self, path: &str, last: &str, at: i64) -> Option<i64> {
        let (exp, sig) = last.strip_suffix(".json").unwrap_or(last).split_once('-')?;
        let exp: i64 = exp.parse().ok()?;
        let expected = self.sign(&format!("{path}/{exp}"));
        (self.secret.get().is_some() && exp > at && constant_eq(sig.as_bytes(), expected.as_bytes())).then_some(exp)
    }

    /// `GET /snapshots/{kind}/{id}/{stag}/{expiry}-{sig}.json`: the snapshot a
    /// first load named, to whoever has its signed URL until it expires — or
    /// one newer, which is as good: it says its own stag. Kept until it
    /// expires: by anyone in between (a CDN) for a board open to anyone
    /// (public access on, no password), else only by the browser.
    pub async fn serve_snapshot(&self, db: &PgPool, kind: &str, id: Uuid, stag: i64, last: &str, headers: &HeaderMap) -> ApiResult<Response> {
        let at = now();
        let Some(exp) = self.verified(&format!("{kind}/{id}/{stag}"), last, at) else {
            return Err(ApiError::NotFound("snapshot".into()));
        };
        let (built, public) = match kind {
            "w" => (self.workspace_built(db, id, stag).await?.0, false),
            "s" => {
                let item = crate::items::get(db, id).await?;
                let public = crate::sharing::open_to_anyone(db, id).await?;
                (self.shared_built(db, id, item.workspace_id, stag).await?, public)
            }
            _ => return Err(ApiError::NotFound("snapshot".into())),
        };
        let gzip = accepts_gzip(headers);
        let (json, gz) = built.snapshot()?;
        let mut res = respond(if gzip { gz } else { json }, gzip, false);
        let cache = format!("{}, max-age={}", if public { "public" } else { "private" }, exp - at);
        res.headers_mut().insert(header::CACHE_CONTROL, HeaderValue::from_str(&cache).expect("a header"));
        Ok(res)
    }
}

fn now() -> i64 {
    chrono::Utc::now().timestamp()
}

/// When a snapshot URL made at `at` (unix seconds) expires: the end of the
/// hour (so those joining within an hour share one), or of the next when this
/// one ends in less than 10 minutes (so a URL is good for 10 minutes at least).
fn expiry(at: i64) -> i64 {
    let end = (at / 3600 + 1) * 3600;
    if end - at < 600 { end + 3600 } else { end }
}

fn constant_eq(a: &[u8], b: &[u8]) -> bool {
    a.len() == b.len() && a.iter().zip(b).fold(0u8, |acc, (x, y)| acc | (x ^ y)) == 0
}

/// The key snapshot URLs are signed with: in `settings`, made by the first
/// process that needs it, the same for all.
pub async fn load_secret(db: &PgPool) -> anyhow::Result<Vec<u8>> {
    let fresh = crate::auth::new_secret();
    sqlx::query("INSERT INTO settings (key, value) VALUES ('snapshots.secret', $1) ON CONFLICT (key) DO NOTHING")
        .bind(&fresh)
        .execute(db)
        .await?;
    let secret: String = sqlx::query_scalar("SELECT value FROM settings WHERE key = 'snapshots.secret'").fetch_one(db).await?;
    Ok(secret.into_bytes())
}

pub async fn last_stag(db: &PgPool, workspace: Uuid) -> ApiResult<i64> {
    sqlx::query_scalar("SELECT last_stag FROM workspaces WHERE workspace_id = $1")
        .bind(workspace)
        .fetch_optional(db)
        .await?
        .ok_or_else(|| ApiError::NotFound("workspace".into()))
}

const DOWN: &str = "WITH RECURSIVE down(item_id, workspace_id, depth) AS (
     SELECT item_id, workspace_id, 0 FROM items WHERE item_id = ANY($1)
     UNION
     SELECT i.item_id, i.workspace_id, down.depth + 1 FROM items i JOIN down ON i.parent_id = down.item_id AND i.workspace_id = down.workspace_id WHERE down.depth < 64)";

/// The items under `roots` (and the roots).
async fn descendants(db: &PgPool, roots: &[Uuid]) -> ApiResult<HashSet<Uuid>> {
    let ids: Vec<Uuid> = sqlx::query_scalar(&format!("{DOWN} SELECT item_id FROM down")).bind(roots).fetch_all(db).await?;
    Ok(ids.into_iter().collect())
}

/// The items under `roots` (and the roots), as the wire has them.
async fn items_under(db: &PgPool, roots: &[Uuid]) -> ApiResult<Vec<Item>> {
    Ok(sqlx::query_as(&format!(
        "{DOWN} SELECT i.item_id, i.workspace_id, i.parent_id, i.item_type, i.data, i.title, i.stag, i.created, i.updated, i.deleted
         FROM items i JOIN down USING (item_id) ORDER BY i.stag"
    ))
    .bind(roots)
    .fetch_all(db)
    .await?)
}

fn accepts_gzip(headers: &HeaderMap) -> bool {
    headers
        .get_all(header::ACCEPT_ENCODING)
        .iter()
        .filter_map(|v| v.to_str().ok())
        .any(|v| v.split(',').any(|e| e.trim().split(';').next() == Some("gzip")))
}

/// A first load, never kept (a snapshot sets its own `Cache-Control`).
fn respond(body: Bytes, gzip: bool, _cacheable: bool) -> Response {
    let mut res = body.into_response();
    let h = res.headers_mut();
    h.insert(header::CONTENT_TYPE, HeaderValue::from_static("application/json"));
    h.insert(header::VARY, HeaderValue::from_static("accept-encoding"));
    h.insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    if gzip {
        h.insert(header::CONTENT_ENCODING, HeaderValue::from_static("gzip"));
    }
    res
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Read;

    fn item(n: i64) -> Item {
        let now = chrono::Utc::now();
        Item {
            item_id: Uuid::new_v4(), workspace_id: Uuid::nil(), parent_id: None, item_type: "object".into(),
            data: format!("[\"^ \",\"~:n\",{n}]"), title: String::new(), stag: n, created: now, updated: now, deleted: None, merged: false, updated_by: None,
        }
    }

    /// A snapshot URL is good until its hour ends (10 minutes at least),
    /// and only as signed.
    #[test]
    fn snapshot_urls_expire_and_are_signed() {
        assert_eq!(expiry(3600 * 5 + 10), 3600 * 6);
        assert_eq!(expiry(3600 * 6 - 60), 3600 * 7, "near the end of the hour: the next one");
        let loads = Loads::default();
        loads.set_secret(b"key".to_vec());
        let url = loads.snapshot_url('s', Uuid::nil(), 42);
        let last = url.rsplit('/').next().unwrap().to_string();
        let path = format!("s/{}/42", Uuid::nil());
        let at = now();
        assert!(loads.verified(&path, &last, at).is_some());
        let exp = loads.verified(&path, &last, at).unwrap();
        assert!(loads.verified(&path, &last, exp).is_none(), "expired");
        assert!(loads.verified(&format!("s/{}/43", Uuid::nil()), &last, at).is_none(), "another stag");
        let (e, sig) = last.split_once('-').unwrap();
        let later = format!("{}-{sig}", e.parse::<i64>().unwrap() + 3600);
        assert!(loads.verified(&path, &later, at).is_none(), "a moved expiry");
    }

    /// Parts deflated on their own, put together (empty ones too), are the
    /// load of all their items: as JSON, and as one valid gzip stream.
    #[test]
    fn parts_put_together_are_the_whole() {
        let all: Vec<Item> = (0..500).map(item).collect();
        let parts = [&all[..0], &all[..120], &all[120..120], &all[120..400], &all[400..]];
        let segs: Vec<Seg> = parts.iter().map(|p| Seg::new(p).unwrap()).collect();
        let built = Built::of(9, &segs.iter().collect::<Vec<_>>());
        let expected = serde_json::json!({ "items": all, "stag": 9 });
        let plain = built.answer(&[item(9999)], "],\"stag\":9}", false).unwrap();
        let parsed: serde_json::Value = serde_json::from_slice(&plain).unwrap();
        assert_eq!(parsed["items"].as_array().unwrap().len(), 501);
        let gz = built.answer(&[], "],\"stag\":9}", true).unwrap();
        let mut text = String::new();
        flate2::read::GzDecoder::new(&gz[..]).read_to_string(&mut text).unwrap();
        assert_eq!(serde_json::from_str::<serde_json::Value>(&text).unwrap()["items"].as_array().unwrap().len(), 500);
        let ids = |v: &serde_json::Value| v["items"].as_array().unwrap().iter().map(|i| i["item-id"].clone()).collect::<Vec<_>>();
        assert_eq!(ids(&serde_json::from_str(&text).unwrap()), ids(&expected));
        let (_, snap) = Built::of(9, &[]).snapshot().unwrap();
        let mut text = String::new();
        flate2::read::GzDecoder::new(&snap[..]).read_to_string(&mut text).unwrap();
        assert_eq!(text, "{\"items\":[],\"stag\":9}");
    }

    /// An answer is the shared part with each caller's own items and end,
    /// gzipped as one valid stream; and the same as JSON.
    #[test]
    fn answers_splice_onto_the_shared_part() {
        let shared: Vec<Item> = (0..300).map(item).collect();
        for (base, extra) in [(shared.clone(), vec![item(1000), item(1001)]), (shared.clone(), vec![]), (vec![], vec![item(7)]), (vec![], vec![])] {
            let built = Built::new(42, &base).unwrap();
            let expected = serde_json::json!({ "items": base.iter().chain(&extra).collect::<Vec<_>>(), "stag": 42 });
            let plain = built.answer(&extra, "],\"stag\":42}", false).unwrap();
            assert_eq!(serde_json::from_slice::<serde_json::Value>(&plain).unwrap(), expected);
            let gz = built.answer(&extra, "],\"stag\":42}", true).unwrap();
            let mut text = String::new();
            flate2::read::GzDecoder::new(&gz[..]).read_to_string(&mut text).unwrap();
            assert_eq!(serde_json::from_str::<serde_json::Value>(&text).unwrap(), expected);
            // And the bulk is compressed: far smaller than the JSON.
            if base.len() > 100 {
                assert!(gz.len() * 4 < plain.len(), "{} vs {}", gz.len(), plain.len());
            }
        }
    }
}
