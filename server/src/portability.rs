//! `.boards` files (docs/EDITIONS.md, "Portability"): export a board, a
//! folder or a whole workspace, and import one as copies.
//!
//! A `.boards` file is a zip, written the same way by the desktop app and the
//! client (`src/cljs/local/boards_file.cljs`):
//!
//! ```text
//! manifest.json   {"format": "boards/1", "scope", "title", "exported-at",
//!                  "source", "items", "assets": [{"id", "type", "size"}]}
//! items.ndjson    one item per line: {"item-id", "parent-id", "item-type",
//!                  "title", "created", "data"}, data in transit-JSON
//! assets/<id>     uploaded files
//! ```
//!
//! The old local backups (`boards-backup-v1`: JSON with the library as one
//! transit document and base64 assets) import too.
//!
//! - `POST /api/workspace.export` (`{params: {workspace-id | item-id}}`, or
//!   the same as query parameters) answers the file.
//! - `POST /api/workspace.import?workspace-id=…&parent-id=…` takes the file as
//!   the request body. Every item id and asset id is replaced by a fresh one
//!   (also inside item data: connector ends, asset URLs, …), so importing
//!   twice makes two copies. Imported items reach open clients over live
//!   sync.

use std::collections::{HashMap, HashSet};
use std::io::{Cursor, Read, Write};

use axum::body::Bytes;
use axum::extract::{Query, State};
use axum::http::header;
use axum::response::{IntoResponse, Response};
use axum::Json;
use base64::Engine;
use serde::Deserialize;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, Item, ItemWrite};
use crate::state::AppState;
use crate::transit;
use crate::workspaces::{self as ws, Role};

pub const FORMAT: &str = "boards/1";

/// Item types that make up a workspace itself: never exported or imported.
const STRUCTURE_TYPES: &[&str] = &["workspace", "section", "trash", "user-item"];
/// Item types an import may create.
const CONTENT_TYPES: &[&str] = &["folder", "multipage", "file", "object", "block", "task-container", "comment", "template"];

/// An item in a `.boards` file.
#[derive(Clone, Debug)]
pub struct Entry {
    pub item_id: Uuid,
    pub parent_id: Option<Uuid>,
    pub item_type: String,
    pub title: String,
    pub created: Option<String>,
    /// Transit JSON of the item's data.
    pub data: String,
    pub deleted: bool,
}

#[derive(Clone, Debug)]
pub struct Asset {
    pub id: String,
    pub content_type: String,
    pub bytes: Vec<u8>,
}

#[derive(Debug)]
pub struct Contents {
    pub manifest: Value,
    pub items: Vec<Entry>,
    pub assets: Vec<Asset>,
}

fn bad(message: impl Into<String>) -> ApiError {
    ApiError::BadRequest(message.into())
}

// ---------------------------------------------------------------------------
// The file

/// The `.boards` zip for `items` and `assets`; `manifest` adds scope, title
/// and source.
pub fn encode(manifest: Value, items: &[Entry], assets: &[Asset]) -> anyhow::Result<Vec<u8>> {
    let mut m = json!({ "format": FORMAT, "exported-at": now_iso() });
    if let (Some(m), Value::Object(extra)) = (m.as_object_mut(), manifest) {
        m.extend(extra);
    }
    m["items"] = json!(items.len());
    m["assets"] = json!(assets.iter().map(|a| json!({"id": a.id, "type": a.content_type, "size": a.bytes.len()})).collect::<Vec<_>>());
    let mut lines = String::new();
    for it in items {
        let mut line = json!({
            "item-id": it.item_id, "parent-id": it.parent_id, "item-type": it.item_type, "data": it.data,
        });
        if let Some(c) = &it.created {
            line["created"] = json!(c);
        }
        if it.item_type == "file" || it.item_type == "folder" || it.item_type == "multipage" {
            line["title"] = json!(if it.title.is_empty() { title_of(&it.data) } else { it.title.clone() });
        }
        lines.push_str(&line.to_string());
        lines.push('\n');
    }
    let mut zip = zip::ZipWriter::new(Cursor::new(Vec::new()));
    let deflated = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Deflated);
    zip.start_file("manifest.json", deflated)?;
    zip.write_all(serde_json::to_string_pretty(&m)?.as_bytes())?;
    zip.start_file("items.ndjson", deflated)?;
    zip.write_all(lines.as_bytes())?;
    for a in assets {
        zip.start_file(format!("assets/{}", a.id), deflated)?;
        zip.write_all(&a.bytes)?;
    }
    Ok(zip.finish()?.into_inner())
}

fn now_iso() -> String {
    chrono::Utc::now().to_rfc3339_opts(chrono::SecondsFormat::Millis, true)
}

/// The contents of a `.boards` file, or of a legacy `boards-backup-v1` JSON
/// backup.
pub fn decode(bytes: &[u8]) -> ApiResult<Contents> {
    if !bytes.starts_with(b"PK") {
        let v: Value = serde_json::from_slice(bytes).map_err(|_| bad("Not a .boards file"))?;
        return decode_legacy(&v);
    }
    let mut zip = zip::ZipArchive::new(Cursor::new(bytes)).map_err(|_| bad("Not a .boards file (no zip directory)"))?;
    let mut entries: HashMap<String, Vec<u8>> = HashMap::new();
    for i in 0..zip.len() {
        let mut f = zip.by_index(i).map_err(|e| bad(format!("Damaged .boards file: {e}")))?;
        if f.is_dir() {
            continue;
        }
        let name = f.name().to_string();
        let mut out = Vec::with_capacity(f.size() as usize);
        f.read_to_end(&mut out).map_err(|e| bad(format!("Damaged entry {name}: {e}")))?;
        entries.insert(name, out);
    }
    let manifest: Value = entries
        .get("manifest.json")
        .and_then(|b| serde_json::from_slice(b).ok())
        .ok_or_else(|| bad("Not a .boards file (no manifest)"))?;
    if manifest["format"] != FORMAT {
        return Err(bad(format!("Unsupported .boards format {}", manifest["format"])));
    }
    let text = entries.get("items.ndjson").map(|b| String::from_utf8_lossy(b).into_owned()).unwrap_or_default();
    let mut items = vec![];
    for line in text.lines().filter(|l| !l.trim().is_empty()) {
        let o: Value = serde_json::from_str(line).map_err(|_| bad("Invalid item in .boards file"))?;
        let (Some(id), Some(ty)) = (o["item-id"].as_str().and_then(|s| Uuid::parse_str(s).ok()), o["item-type"].as_str()) else {
            return Err(bad("Invalid item in .boards file"));
        };
        let data = o["data"].as_str().unwrap_or("[\"^ \"]").to_string();
        items.push(Entry {
            item_id: id,
            parent_id: o["parent-id"].as_str().and_then(|s| Uuid::parse_str(s).ok()),
            item_type: ty.to_string(),
            title: o["title"].as_str().map(str::to_string).unwrap_or_else(|| title_of(&data)),
            created: o["created"].as_str().map(str::to_string),
            data,
            deleted: false,
        });
    }
    let assets = manifest["assets"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|a| {
            let id = a["id"].as_str()?.to_string();
            let bytes = entries.remove(&format!("assets/{id}"))?;
            Some(Asset { content_type: a["type"].as_str().unwrap_or_default().to_string(), id, bytes })
        })
        .collect();
    Ok(Contents { manifest, items, assets })
}

/// A transit map (`["^ ", k, v, …]`) as key/value pairs.
fn raw_map(v: &Value) -> Option<Vec<(&str, &Value)>> {
    let a = v.as_array()?;
    if a.first()?.as_str()? != "^ " {
        return None;
    }
    Some(a[1..].chunks(2).filter_map(|kv| Some((kv[0].as_str()?, kv.get(1)?))).collect())
}

fn raw_uuid(v: &Value) -> Option<Uuid> {
    v.as_str().and_then(|s| Uuid::parse_str(s.strip_prefix("~u").unwrap_or(s)).ok())
}

fn decode_legacy(backup: &Value) -> ApiResult<Contents> {
    let format = backup["format"].as_str().unwrap_or_default();
    let doc = backup["document"]["data"].as_str();
    if !format.ends_with("-backup-v1") || doc.is_none() || !backup["assets"].is_array() {
        return Err(bad("Unrecognized backup"));
    }
    let raw: Value = serde_json::from_str(doc.unwrap_or_default()).map_err(|_| bad("Damaged backup"))?;
    // The library is one transit document: write its cache out, so each
    // item's data stands on its own.
    let full = transit::uncache(&raw);
    let mut items = vec![];
    for it in full.as_array().into_iter().flatten() {
        let Some(m) = raw_map(it) else { continue };
        let get = |k: &str| m.iter().find(|(key, _)| *key == k).map(|(_, v)| *v);
        let (Some(id), Some(ty)) = (get("~:item-id").and_then(raw_uuid), get("~:item-type").and_then(Value::as_str)) else {
            continue;
        };
        let data = get("~:data").map(Value::to_string).unwrap_or_else(|| "[\"^ \"]".into());
        items.push(Entry {
            item_id: id,
            parent_id: get("~:parent-id").and_then(raw_uuid),
            item_type: ty.strip_prefix("~:").unwrap_or(ty).to_string(),
            title: title_of(&data),
            created: None,
            data,
            deleted: get("~:deleted").is_some_and(|v| !v.is_null()),
        });
    }
    let assets = backup["assets"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|a| {
            Some(Asset {
                id: a["id"].as_str()?.to_string(),
                content_type: a["type"].as_str().unwrap_or_default().to_string(),
                bytes: base64::engine::general_purpose::STANDARD.decode(a["data"].as_str()?).ok()?,
            })
        })
        .collect();
    Ok(Contents { manifest: json!({ "format": format, "scope": "library" }), items, assets })
}

/// A board's or folder's title, from its transit data.
fn title_of(data: &str) -> String {
    let d = transit::decode(data);
    d[":title"].as_str().or(d[":name"].as_str()).unwrap_or_default().to_string()
}

fn removed(data: &str) -> bool {
    let d = transit::decode(data);
    d.get(":removed").is_some_and(|v| !v.is_null())
}

/// Items worth importing: no workspace structure, nothing deleted, removed
/// or in the trash, and nothing below those.
pub fn content_items(items: Vec<Entry>) -> Vec<Entry> {
    let mut dropped: HashSet<Uuid> =
        items.iter().filter(|i| i.item_type == "trash" || i.deleted || removed(&i.data)).map(|i| i.item_id).collect();
    loop {
        let more: Vec<Uuid> = items
            .iter()
            .filter(|i| !dropped.contains(&i.item_id) && i.parent_id.is_some_and(|p| dropped.contains(&p)))
            .map(|i| i.item_id)
            .collect();
        if more.is_empty() {
            break;
        }
        dropped.extend(more);
    }
    items
        .into_iter()
        .filter(|i| !dropped.contains(&i.item_id) && !STRUCTURE_TYPES.contains(&i.item_type.as_str()))
        .collect()
}

/// What an import makes of a file's items: its content, of the types an
/// import may create (a tabbed folder with its pages too).
pub fn importable(items: Vec<Entry>) -> Vec<Entry> {
    content_items(items).into_iter().filter(|i| CONTENT_TYPES.contains(&i.item_type.as_str())).collect()
}

/// The first UUID in `s`.
fn first_uuid(s: &str) -> Option<Uuid> {
    (0..s.len().saturating_sub(35)).find_map(|i| s.get(i..i + 36).and_then(|t| Uuid::parse_str(t).ok().filter(|_| t.len() == 36 && t.as_bytes()[8] == b'-')))
}

/// `s` with every URL of a file in `files` (`…/assets/<id>`, from any
/// server, or the desktop's `/local/assets/<id>`) pointing at `base` and the
/// file's new id.
pub fn rewrite_asset_urls(s: &str, files: &HashMap<String, Uuid>, base: &str) -> String {
    const MARK: &str = "/assets/";
    let mut out = String::with_capacity(s.len());
    let mut last = 0;
    let mut from = 0;
    while let Some(pos) = s[from..].find(MARK).map(|p| p + from) {
        let after = pos + MARK.len();
        let rest = &s[after..];
        let id = files
            .keys()
            .filter(|id| {
                rest.starts_with(id.as_str())
                    && !rest[id.len()..].starts_with(|c: char| c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == '_')
            })
            .max_by_key(|id| id.len());
        let Some(id) = id else {
            from = after;
            continue;
        };
        // The URL's start: an optional `/local`, after an optional origin.
        let mut start = pos;
        if s[..start].ends_with("/local") {
            start -= "/local".len();
        }
        let host_start = s[..start]
            .rfind(|c: char| !(c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == ':' || c == '[' || c == ']'))
            .map(|i| i + 1)
            .unwrap_or(0);
        let before = &s[..host_start];
        if host_start < start && before.ends_with("//") {
            let scheme = &before[..before.len() - 2];
            if scheme.ends_with("http:") || scheme.ends_with("https:") {
                start = host_start - 2 - if scheme.ends_with("https:") { 6 } else { 5 };
            }
        }
        out.push_str(&s[last..start]);
        out.push_str(&format!("{base}/assets/{}", files[id]));
        last = after + id.len();
        from = last;
    }
    out.push_str(&s[last..]);
    out
}

/// Without the `:order` key (an imported root takes the default order in its
/// new parent).
fn without_order(data: &str) -> String {
    let Ok(raw) = serde_json::from_str::<Value>(data) else { return data.to_string() };
    let full = transit::uncache(&raw);
    match raw_map(&full) {
        Some(pairs) if pairs.iter().any(|(k, _)| *k == "~:order") => {
            let mut a = vec![json!("^ ")];
            for (k, v) in pairs.into_iter().filter(|(k, _)| *k != "~:order") {
                a.push(json!(k));
                a.push(v.clone());
            }
            Value::Array(a).to_string()
        }
        _ => data.to_string(),
    }
}

/// Copies of `items` and `assets` with fresh ids everywhere, and asset URLs
/// pointing at `base`. Items whose parent isn't in the file go into
/// `parent`. Returns the copies, the assets with their new ids, and the
/// roots' ids.
pub fn remap(items: Vec<Entry>, assets: Vec<Asset>, parent: Uuid, base: &str) -> (Vec<Entry>, Vec<(Uuid, Asset)>, Vec<Uuid>) {
    let mut ids: HashMap<Uuid, Uuid> = items.iter().map(|i| (i.item_id, Uuid::new_v4())).collect();
    let mut files: HashMap<String, Uuid> = HashMap::new();
    // Plain asset ids first, so `<id>.thumbnail` and `<id>` share the base id.
    let mut sorted: Vec<&Asset> = assets.iter().collect();
    sorted.sort_by_key(|a| a.id.len());
    for a in sorted {
        let new = Uuid::new_v4();
        files.insert(a.id.clone(), new);
        if let Some(u) = first_uuid(&a.id) {
            ids.entry(u).or_insert(new);
        }
    }
    let in_file: HashSet<Uuid> = items.iter().map(|i| i.item_id).collect();
    let mut roots = vec![];
    let copies = items
        .into_iter()
        .map(|it| {
            let root = !it.parent_id.is_some_and(|p| in_file.contains(&p));
            let mut data = transit::remap_str(&rewrite_asset_urls(&it.data, &files, base), &ids);
            if root {
                data = without_order(&data);
                roots.push(ids[&it.item_id]);
            }
            Entry {
                item_id: ids[&it.item_id],
                parent_id: if root { Some(parent) } else { it.parent_id.map(|p| ids[&p]) },
                data,
                ..it
            }
        })
        .collect();
    let assets = assets.into_iter().map(|a| (files[&a.id], a)).collect();
    (copies, assets, roots)
}

/// `items` ordered so every item comes after its parent.
fn parents_first(items: Vec<Entry>) -> Vec<Entry> {
    let ids: HashSet<Uuid> = items.iter().map(|i| i.item_id).collect();
    let mut by_parent: HashMap<Option<Uuid>, Vec<Entry>> = HashMap::new();
    for it in items {
        let key = it.parent_id.filter(|p| ids.contains(p));
        by_parent.entry(key).or_default().push(it);
    }
    let mut out = vec![];
    let mut frontier = by_parent.remove(&None).unwrap_or_default();
    while !frontier.is_empty() {
        let mut next = vec![];
        for it in frontier {
            next.extend(by_parent.remove(&Some(it.item_id)).unwrap_or_default());
            out.push(it);
        }
        frontier = next;
    }
    // Cycles (a damaged file) come last.
    out.extend(by_parent.into_values().flatten());
    out
}

// ---------------------------------------------------------------------------
// Export

/// A file name for an export titled `title`.
pub fn file_name(title: &str) -> String {
    let clean: String = title.chars().map(|c| if "\\/:*?\"<>|".contains(c) || c.is_control() { ' ' } else { c }).collect();
    let clean = clean.trim();
    let clean: String = clean.chars().take(100).collect();
    format!("{}.boards", if clean.is_empty() { "Boards" } else { &clean })
}

pub struct Export {
    pub file_name: String,
    pub bytes: Vec<u8>,
    pub items: usize,
    pub assets: usize,
}

/// Exports board or folder `item` (with everything in it), or the whole of
/// `workspace`.
pub async fn export(st: &AppState, user: &CurrentUser, workspace: Option<Uuid>, item: Option<Uuid>) -> ApiResult<Export> {
    let db = &st.db;
    let (w, root) = match (item, workspace) {
        (Some(id), _) => {
            let it = items::get(db, id).await?;
            crate::sharing::require_item(st, &it, user, Role::Viewer).await?;
            if it.deleted.is_some() {
                return Err(ApiError::NotFound("item".into()));
            }
            (it.workspace_id, Some(it))
        }
        (None, Some(w)) => {
            ws::require(db, w, user, Role::Viewer).await?;
            (w, None)
        }
        (None, None) => return Err(bad("workspace-id or item-id is required")),
    };
    let all: Vec<Item> = sqlx::query_as(
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
         FROM items WHERE workspace_id = $1 AND deleted IS NULL ORDER BY stag",
    )
    .bind(w)
    .fetch_all(db)
    .await?;
    // Not what's in a private team the caller isn't in.
    let hidden = crate::teams::hidden_items(db, w, user.user_id).await?;
    let all: Vec<Item> = all.into_iter().filter(|i| !hidden.contains(&i.item_id)).collect();
    let mut children: HashMap<Uuid, Vec<&Item>> = HashMap::new();
    for it in &all {
        if let Some(p) = it.parent_id {
            children.entry(p).or_default().push(it);
        }
    }
    let structure = |i: &Item| STRUCTURE_TYPES.contains(&i.item_type.as_str());
    // Start from the item, or (for a workspace or section) what's inside it.
    let (mut out, mut frontier): (Vec<&Item>, Vec<Uuid>) = match &root {
        Some(r) if !structure(r) => (all.iter().filter(|i| i.item_id == r.item_id).collect(), vec![r.item_id]),
        Some(r) if r.item_type == "section" => (vec![], vec![r.item_id]),
        _ => (vec![], all.iter().filter(|i| i.item_type == "section").map(|i| i.item_id).collect()),
    };
    while !frontier.is_empty() {
        let mut next = vec![];
        for id in frontier {
            for c in children.get(&id).into_iter().flatten() {
                if structure(c) || removed(&c.data) {
                    continue;
                }
                next.push(c.item_id);
                out.push(c);
            }
        }
        frontier = next;
    }
    let entries: Vec<Entry> = out
        .iter()
        .map(|i| Entry {
            item_id: i.item_id,
            parent_id: i.parent_id,
            item_type: i.item_type.clone(),
            title: i.title.clone(),
            created: Some(i.created.to_rfc3339_opts(chrono::SecondsFormat::Millis, true)),
            data: i.data.clone(),
            deleted: false,
        })
        .collect();

    // The uploads the items refer to.
    let mut referenced: HashSet<Uuid> = HashSet::new();
    for e in &entries {
        let mut v = Value::String(e.data.clone());
        transit::map_strings(&mut v, &mut |s| {
            let b = s.as_bytes();
            let mut i = 0;
            while i + 36 <= b.len() {
                if let Some(u) = s.get(i..i + 36).and_then(|t| Uuid::parse_str(t).ok()) {
                    referenced.insert(u);
                    i += 36;
                } else {
                    i += 1;
                }
            }
            None
        });
    }
    let rows: Vec<(Uuid, String)> = sqlx::query_as(
        "SELECT asset_id, content_type FROM assets WHERE workspace_id = $1 AND asset_id = ANY($2) AND completed IS NOT NULL ORDER BY created",
    )
    .bind(w)
    .bind(referenced.into_iter().collect::<Vec<_>>())
    .fetch_all(db)
    .await?;
    let mut assets = vec![];
    for (id, content_type) in rows {
        if let Ok(Some(bytes)) = crate::storage::get().read(&id.to_string()).await {
            assets.push(Asset { id: id.to_string(), content_type, bytes });
        }
    }

    let (scope, title) = match &root {
        Some(r) if r.item_type == "folder" || r.item_type == "multipage" => ("folder", r.title.clone()),
        Some(r) if !structure(r) => ("board", r.title.clone()),
        _ => (
            "workspace",
            sqlx::query_scalar::<_, String>("SELECT name FROM workspaces WHERE workspace_id = $1").bind(w).fetch_one(db).await?,
        ),
    };
    let manifest = json!({
        "scope": scope, "title": title,
        "source": { "app": "boards-server", "version": env!("CARGO_PKG_VERSION"), "url": st.config.public_url },
    });
    let bytes = encode(manifest, &entries, &assets).map_err(ApiError::Internal)?;
    Ok(Export { file_name: file_name(&title), bytes, items: entries.len(), assets: assets.len() })
}

// ---------------------------------------------------------------------------
// Import

/// Imports `.boards` file (or legacy backup) `bytes` into `workspace`, as
/// copies under `parent` (a folder; the workspace's "My boards" when none).
pub async fn import(st: &AppState, user: &CurrentUser, workspace: Option<Uuid>, parent: Option<Uuid>, bytes: &[u8]) -> ApiResult<Value> {
    let db = &st.db;
    let parent_item = match parent {
        Some(p) => Some(items::get(db, p).await?),
        None => None,
    };
    let workspace = workspace
        .or(parent_item.as_ref().map(|p| p.workspace_id))
        .ok_or_else(|| bad("workspace-id or parent-id is required"))?;
    ws::require(db, workspace, user, Role::Member).await?;
    crate::billing::check_writable(st, workspace).await?;
    let parent = match parent_item {
        Some(it) => {
            if it.workspace_id != workspace || it.deleted.is_some() || !matches!(it.item_type.as_str(), "folder" | "section") {
                return Err(bad("parent-id must be a folder of the workspace"));
            }
            it.item_id
        }
        None => sqlx::query_scalar("SELECT item_id FROM items WHERE workspace_id = $1 AND item_type = 'section' AND deleted IS NULL ORDER BY created LIMIT 1")
            .bind(workspace)
            .fetch_optional(db)
            .await?
            .ok_or_else(|| bad("the workspace has no My boards section"))?,
    };
    let contents = decode(bytes)?;
    let title = contents.manifest["title"].clone();
    let items = importable(contents.items);
    if items.is_empty() {
        return Err(bad("The file has no boards"));
    }
    let (items, assets, roots) = remap(items, contents.assets, parent, &st.config.public_url);
    let items = parents_first(items);
    let objects: Vec<Uuid> = items.iter().filter(|i| i.item_type == "object").map(|i| i.item_id).collect();
    crate::billing::check_objects(st, workspace, &objects).await?;

    // Its files fit the plan's storage (and file size), or nothing is imported.
    for (_, a) in &assets {
        crate::billing::check_upload(st, workspace, a.bytes.len() as i64).await?;
    }
    crate::billing::check_upload(st, workspace, assets.iter().map(|(_, a)| a.bytes.len() as i64).sum()).await?;
    // Files first, so the boards never point at missing uploads.
    // The files belong to the imported content: who reads it reads them.
    let owner: Option<Uuid> = roots.iter().next().copied();
    for (id, a) in &assets {
        crate::storage::get().put(&id.to_string(), &a.bytes).await.map_err(|e| ApiError::Internal(e))?;
        let ct = if a.content_type.is_empty() { "application/octet-stream" } else { &a.content_type };
        sqlx::query(
            "INSERT INTO assets (asset_id, workspace_id, uploaded_by, content_type, size, completed, item_id) VALUES ($1, $2, $3, $4, $5, now(), $6)",
        )
        .bind(id)
        .bind(workspace)
        .bind(user.user_id)
        .bind(ct)
        .bind(a.bytes.len() as i64)
        .bind(owner)
        .execute(db)
        .await?;
    }
    let count = items.len();
    let root_info: Vec<Value> = items
        .iter()
        .filter(|i| roots.contains(&i.item_id))
        .map(|i| json!({ "item-id": i.item_id, "item-type": i.item_type, "title": i.title }))
        .collect();
    // The imported roots go after what is already in the folder, so the app's
    // tree index never sees two siblings without an order.
    let mut next = crate::agent_more::next_order(st, parent).await?[0].as_i64().unwrap_or(1);
    let writes = items
        .into_iter()
        .map(|i| {
            let mut data = i.data;
            if roots.contains(&i.item_id) {
                let mut d = crate::transit::decode(&data);
                if d.is_object() && d.get(":order").map_or(true, |o| o.is_null()) {
                    d[":order"] = json!([next]);
                    next += 1;
                    data = crate::transit::encode(&d);
                }
            }
            ItemWrite { restore: false, item_id: i.item_id, parent_id: i.parent_id, item_type: i.item_type, data, title: i.title, deleted: false }
        })
        .collect();
    items::write(db, &st.hub, workspace, user.user_id, writes, None).await?;
    Ok(json!({ "title": title, "items": count, "assets": assets.len(), "parent-id": parent, "roots": root_info }))
}

// ---------------------------------------------------------------------------
// Routes

#[derive(Deserialize, Default)]
pub struct PortQuery {
    #[serde(rename = "workspace-id")]
    workspace_id: Option<Uuid>,
    #[serde(rename = "item-id")]
    item_id: Option<Uuid>,
    #[serde(rename = "parent-id")]
    parent_id: Option<Uuid>,
}

fn content_disposition(name: &str) -> String {
    let ascii: String = name.chars().map(|c| if c.is_ascii_graphic() && c != '"' && c != '\\' || c == ' ' { c } else { '_' }).collect();
    let encoded: String = name
        .bytes()
        .map(|b| if b.is_ascii_alphanumeric() || b"-._~".contains(&b) { (b as char).to_string() } else { format!("%{b:02X}") })
        .collect();
    format!("attachment; filename=\"{ascii}\"; filename*=UTF-8''{encoded}")
}

/// `POST /api/workspace.export`: the `.boards` file.
pub async fn export_route(State(st): State<AppState>, user: CurrentUser, Query(q): Query<PortQuery>, body: Bytes) -> ApiResult<Response> {
    crate::visitors::require_account(&user)?;
    let p: Value = serde_json::from_slice::<Value>(&body).ok().map(|b| b["params"].clone()).unwrap_or(Value::Null);
    let uuid = |k: &str| p.get(k).and_then(Value::as_str).map(|s| Uuid::parse_str(s).map_err(|e| bad(format!("{k}: {e}")))).transpose();
    let w = uuid("workspace-id")?.or(q.workspace_id);
    let item = uuid("item-id")?.or(q.item_id);
    let out = export(&st, &user, w, item).await?;
    // An export is egress of the workspace it comes from (usage.rs).
    let from = match (w, item) {
        (Some(w), _) => Some(w),
        (None, Some(i)) => crate::items::get(&st.db, i).await.ok().map(|i| i.workspace_id),
        _ => None,
    };
    if let Some(from) = from {
        crate::usage::egress(from, out.bytes.len());
    }
    Ok((
        [(header::CONTENT_TYPE, "application/zip".to_string()), (header::CONTENT_DISPOSITION, content_disposition(&out.file_name))],
        out.bytes,
    )
        .into_response())
}

/// `POST /api/workspace.import?workspace-id=…&parent-id=…` with the file as
/// the body.
pub async fn import_route(State(st): State<AppState>, user: CurrentUser, Query(q): Query<PortQuery>, body: Bytes) -> ApiResult<Json<Value>> {
    crate::visitors::require_account(&user)?;
    Ok(Json(import(&st, &user, q.workspace_id, q.parent_id, &body).await?))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn entry(id: Uuid, parent: Option<Uuid>, ty: &str, data: &str) -> Entry {
        Entry { item_id: id, parent_id: parent, item_type: ty.into(), title: String::new(), created: None, data: data.into(), deleted: false }
    }

    #[test]
    fn round_trips_and_remaps() {
        let board = Uuid::new_v4();
        let a = Uuid::new_v4();
        let b = Uuid::new_v4();
        let asset = Uuid::new_v4();
        let section = Uuid::new_v4();
        let items = vec![
            entry(board, Some(section), "file", r#"["^ ","~:file-type","~:board","~:title","Plan","~:order",3]"#),
            entry(a, Some(board), "object", &format!(r#"["^ ","~:object-type","~:image","~:src","http://old.example:8080/assets/{asset}"]"#)),
            entry(b, Some(board), "object", &format!(r#"["^ ","~:object-type","~:connector","~:from-id","~u{a}","~:thumb","/local/assets/{asset}.thumbnail"]"#)),
        ];
        let assets = vec![
            Asset { id: asset.to_string(), content_type: "image/png".into(), bytes: vec![1, 2, 3] },
            Asset { id: format!("{asset}.thumbnail"), content_type: "image/png".into(), bytes: vec![4] },
        ];
        let file = encode(json!({"scope": "board", "title": "Plan"}), &items, &assets).unwrap();
        let back = decode(&file).unwrap();
        assert_eq!(back.manifest["format"], FORMAT);
        assert_eq!(back.items.len(), 3);
        assert_eq!(back.items[0].title, "Plan");
        assert_eq!(back.assets.len(), 2);

        let target = Uuid::new_v4();
        let (copies, files, roots) = remap(content_items(back.items), back.assets, target, "https://new.example");
        assert_eq!(roots.len(), 1);
        assert_eq!(copies[0].parent_id, Some(target));
        assert!(!copies[0].data.contains("order"));
        assert!(copies.iter().all(|c| ![board, a, b].contains(&c.item_id)));
        assert_eq!(copies[1].parent_id, Some(copies[0].item_id));
        let (new_asset, _) = files.iter().find(|(_, f)| f.id == asset.to_string()).unwrap();
        let (new_thumb, _) = files.iter().find(|(_, f)| f.id.ends_with(".thumbnail")).unwrap();
        assert!(copies[1].data.contains(&format!("\"https://new.example/assets/{new_asset}\"")), "{}", copies[1].data);
        assert!(copies[2].data.contains(&format!("~u{}", copies[1].item_id)));
        assert!(copies[2].data.contains(&format!("\"https://new.example/assets/{new_thumb}\"")), "{}", copies[2].data);
    }

    #[test]
    fn reads_legacy_backups() {
        let doc = r#"[["^ ","~:item-id","~u11111111-1111-4111-8111-111111111111","~:item-type","~:section","~:data",["^ ","~:name","My boards"]],["^ ","^0","~u22222222-2222-4222-8222-222222222222","~:parent-id","~u11111111-1111-4111-8111-111111111111","^1","~:file","^3",["^ ","~:title","Old"]],["^ ","^0","~u33333333-3333-4333-8333-333333333333","^5","~u22222222-2222-4222-8222-222222222222","^1","~:object","^3",["^ ","~:removed",true]]]"#;
        let backup = json!({"format": "boards-backup-v1", "document": {"data": doc}, "assets": [{"id": "x", "type": "text/plain", "data": "aGk="}]});
        let c = decode(backup.to_string().as_bytes()).unwrap();
        assert_eq!(c.items.len(), 3);
        assert_eq!(c.items[1].title, "Old");
        assert_eq!(c.items[1].data, r#"["^ ","~:title","Old"]"#);
        assert_eq!(c.assets[0].bytes, b"hi");
        let content = content_items(c.items);
        assert_eq!(content.len(), 1);
        assert_eq!(content[0].item_type, "file");
    }

    #[test]
    fn imports_tabbed_folders_with_their_pages() {
        let (multipage, a, b, note) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let items = vec![
            entry(multipage, Some(Uuid::new_v4()), "multipage", r#"["^ ","~:name","Tabs","~:order",[2]]"#),
            entry(a, Some(multipage), "file", r#"["^ ","~:file-type","~:board","~:title","Alpha","~:order",[1]]"#),
            entry(b, Some(multipage), "file", r#"["^ ","~:file-type","~:page","~:title","Beta","~:order",[2]]"#),
            entry(note, Some(a), "object", r#"["^ ","~:object-type","~:simple-note"]"#),
        ];
        let file = encode(json!({"scope": "folder", "title": "Tabs"}), &items, &[]).unwrap();
        let back = decode(&file).unwrap();
        assert_eq!(back.items[0].title, "Tabs");
        let kept = importable(back.items);
        assert_eq!(kept.iter().map(|i| i.item_type.as_str()).collect::<Vec<_>>(), ["multipage", "file", "file", "object"]);
        let target = Uuid::new_v4();
        let (copies, _, roots) = remap(kept, vec![], target, "https://new.example");
        assert_eq!(roots.len(), 1);
        assert_eq!(copies[0].parent_id, Some(target));
        assert_eq!(copies[1].parent_id, Some(copies[0].item_id));
        assert_eq!(copies[2].parent_id, Some(copies[0].item_id));
        assert!(copies[2].data.contains("[2]"), "a page keeps its place among the tabs: {}", copies[2].data);
    }

    #[test]
    fn names_files() {
        assert_eq!(file_name("a/b: c"), "a b  c.boards");
        assert_eq!(file_name("  "), "Boards.boards");
    }
}
