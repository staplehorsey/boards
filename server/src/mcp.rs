//! `POST /mcp`: a Model Context Protocol server (JSON-RPC over streamable
//! HTTP, JSON responses), so AI agents can read and edit everything the
//! token's user can. Authenticate with `Authorization: Bearer <api token>`
//! (`account.create-api-token`).
//!
//! Edits go through the same item store and sync as the app's, so people with
//! the board open see an agent's changes live.

use axum::extract::State;
use base64::Engine;
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use axum::Json;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, Item, ItemWrite};
use crate::state::AppState;
use crate::transit;
use crate::workspaces::{self as ws, Role};
use crate::billing;

const PROTOCOL: &str = "2025-06-18";

fn tool(name: &str, description: &str, properties: Value, required: &[&str]) -> Value {
    json!({ "name": name, "description": description,
            "inputSchema": { "type": "object", "properties": properties, "required": required } })
}

fn tools() -> Vec<Value> {
    let id = json!({"type": "string", "description": "a UUID"});
    let object = json!({
        "type": "object",
        "properties": {
            "type": {"type": "string", "enum": ["sticky", "shape", "text"], "description": "what to add"},
            "x": {"type": "number"}, "y": {"type": "number"},
            "width": {"type": "number"}, "height": {"type": "number"},
            "text": {"type": "string", "description": "the object's text; newlines start paragraphs"},
            "color": {"type": "string", "description": "yellow, blue, green, orange, purple, red, white, ..."},
            "shape": {"type": "string", "description": "for shapes: rect, rounded, oval, diamond, triangle, ..."}
        },
        "required": ["type", "x", "y"]
    });
    let update = json!({
        "type": "object",
        "properties": {
            "id": id, "x": {"type": "number"}, "y": {"type": "number"},
            "width": {"type": "number"}, "height": {"type": "number"},
            "text": {"type": "string"}, "color": {"type": "string"}
        },
        "required": ["id"]
    });
    vec![
        tool("list_workspaces", "The workspaces you belong to, with your role and plan.", json!({}), &[]),
        tool("list_items", "Folders and boards in a workspace, or inside one folder.",
             json!({"workspace_id": id, "parent_id": id}), &["workspace_id"]),
        tool("search", "Find boards and folders by title.", json!({"workspace_id": id, "query": {"type": "string"}}), &["workspace_id", "query"]),
        tool("get_board", "A board's objects (stickies, shapes, text, connectors, ...) with their position, size, text and style.",
             json!({"board_id": id}), &["board_id"]),
        tool("create_board", "Creates a board.", json!({"workspace_id": id, "parent_id": id, "title": {"type": "string"}}), &["workspace_id", "title"]),
        tool("create_folder", "Creates a folder.", json!({"workspace_id": id, "parent_id": id, "title": {"type": "string"}}), &["workspace_id", "title"]),
        tool("rename_item", "Renames a board or folder.", json!({"item_id": id, "title": {"type": "string"}}), &["item_id", "title"]),
        tool("move_item", "Moves a board or folder into another folder.", json!({"item_id": id, "parent_id": id}), &["item_id", "parent_id"]),
        tool("delete_item", "Deletes a board, folder or object.", json!({"item_id": id}), &["item_id"]),
        tool("add_objects", "Adds stickies, shapes or text to a board.",
             json!({"board_id": id, "objects": {"type": "array", "items": object}}), &["board_id", "objects"]),
        tool("update_objects", "Moves, resizes, recolors or retexts objects on a board.",
             json!({"board_id": id, "objects": {"type": "array", "items": update}}), &["board_id", "objects"]),
        tool("delete_objects", "Deletes objects from a board.", json!({"board_id": id, "ids": {"type": "array", "items": id}}), &["board_id", "ids"]),
        tool("list_members", "The members of a workspace and their roles.", json!({"workspace_id": id}), &["workspace_id"]),
        tool("invite_member", "Invites someone to a workspace by email.",
             json!({"workspace_id": id, "email": {"type": "string"}, "role": {"type": "string", "enum": ["viewer", "member", "admin"]}}),
             &["workspace_id", "email"]),
        tool("export", "Exports a board or folder (item_id), or a whole workspace (workspace_id), as a .boards file (a zip, base64-encoded).",
             json!({"workspace_id": id, "item_id": id}), &[]),
        tool("import", "Imports a .boards file (base64) into a workspace as copies, under a folder (parent_id) or My boards.",
             json!({"workspace_id": id, "parent_id": id, "file_base64": {"type": "string", "description": "the .boards file, base64-encoded"}}),
             &["workspace_id", "file_base64"]),
    ]
}

pub async fn handle(State(st): State<AppState>, user: CurrentUser, Json(req): Json<Value>) -> Response {
    let id = req.get("id").cloned();
    let method = req["method"].as_str().unwrap_or_default().to_string();
    // Notifications get no answer.
    if id.is_none() {
        return StatusCode::ACCEPTED.into_response();
    }
    let result = match method.as_str() {
        "initialize" => Ok(json!({
            "protocolVersion": PROTOCOL,
            "capabilities": { "tools": {} },
            "serverInfo": { "name": "boards", "version": env!("CARGO_PKG_VERSION") },
            "instructions": "Boards: whiteboards in workspaces. Use list_workspaces, then list_items/get_board to find things; add_objects/update_objects to edit boards. Coordinates are board pixels; y grows down."
        })),
        "ping" => Ok(json!({})),
        "tools/list" => Ok(json!({ "tools": tools() })),
        "tools/call" => {
            let name = req["params"]["name"].as_str().unwrap_or_default().to_string();
            let args = req["params"]["arguments"].clone();
            Ok(match call_tool(&st, &user, &name, &args).await {
                Ok(v) => json!({ "content": [{ "type": "text", "text": serde_json::to_string_pretty(&v).unwrap_or_default() }],
                                 "structuredContent": v }),
                Err(e) => json!({ "content": [{ "type": "text", "text": e.to_string() }], "isError": true }),
            })
        }
        _ => Err(json!({ "code": -32601, "message": format!("unknown method {method}") })),
    };
    let body = match result {
        Ok(r) => json!({ "jsonrpc": "2.0", "id": id, "result": r }),
        Err(e) => json!({ "jsonrpc": "2.0", "id": id, "error": e }),
    };
    Json(body).into_response()
}

fn arg<T: serde::de::DeserializeOwned>(a: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(a.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

fn opt_arg<T: serde::de::DeserializeOwned>(a: &Value, key: &str) -> ApiResult<Option<T>> {
    match a.get(key) {
        None | Some(Value::Null) => Ok(None),
        Some(v) => serde_json::from_value(v.clone()).map(Some).map_err(|e| ApiError::BadRequest(format!("{key}: {e}"))),
    }
}

/// An item, checking `user` may at least view it (or edit, with `min`).
async fn item_for(st: &AppState, user: &CurrentUser, id: Uuid, min: Role) -> ApiResult<Item> {
    let item = items::get(&st.db, id).await?;
    ws::require(&st.db, item.workspace_id, user, min).await?;
    Ok(item)
}

/// The text of an object's content blocks, a line per block.
fn text_of(data: &Value) -> String {
    let mut blocks: Vec<(String, String)> = data[":content"]
        .as_object()
        .map(|m| {
            m.values()
                .map(|b| {
                    let idx = b[":idx"].as_str().unwrap_or_default().to_string();
                    let text = b[":content"]
                        .as_array()
                        .map(|c| c.iter().map(run_text).collect::<String>())
                        .unwrap_or_default();
                    (idx, text)
                })
                .collect()
        })
        .unwrap_or_default();
    blocks.sort();
    blocks.into_iter().map(|(_, t)| t).collect::<Vec<_>>().join("\n")
}

fn run_text(v: &Value) -> String {
    match v {
        Value::String(s) => s.clone(),
        Value::Array(a) => a.iter().skip(1).map(run_text).collect(),
        _ => String::new(),
    }
}

fn blocks_of(text: &str) -> Value {
    let mut m = serde_json::Map::new();
    for (i, line) in text.split('\n').enumerate() {
        let content = if line.is_empty() { json!([]) } else { json!([line]) };
        m.insert(Uuid::new_v4().to_string(), json!({ ":tag": ":p", ":idx": format!("{}/agent/", 12 + i), ":content": content }));
    }
    Value::Object(m)
}

fn summarize(item: &Item) -> Value {
    let d = transit::decode(&item.data);
    let kind = match d[":object-type"].as_str().unwrap_or(&item.item_type).trim_start_matches(':') {
        "simple-note" => "sticky".to_string(),
        other => other.to_string(),
    };
    let r = &d[":rect"];
    let mut o = json!({ "id": item.item_id, "type": kind, "text": text_of(&d),
                        "x": r[":x"], "y": r[":y"], "width": r[":width"], "height": r[":height"] });
    if let Some(c) = d[":style"][":color"].as_str() {
        o["color"] = json!(c.trim_start_matches(':'));
    }
    if let Some(s) = d[":shape-type"].as_str() {
        o["shape"] = json!(s.trim_start_matches(':'));
    }
    for (k, out) in [(":from-id", "from"), (":to-id", "to"), (":parent-object-id", "parent_object")] {
        if let Some(v) = d[k].as_str() {
            o[out] = json!(v);
        }
    }
    o
}

async fn board_objects(st: &AppState, board: Uuid) -> ApiResult<Vec<Item>> {
    Ok(items::children(&st.db, board).await?.into_iter().filter(|i| i.item_type == "object").collect())
}

fn new_object(kind: &str, o: &Value, order: i64) -> ApiResult<Value> {
    let x = o["x"].as_f64().unwrap_or(0.0);
    let y = o["y"].as_f64().unwrap_or(0.0);
    let text = o["text"].as_str().unwrap_or_default();
    let color = format!(":{}", o["color"].as_str().unwrap_or(match kind { "sticky" => "yellow", "shape" => "white", _ => "default" }));
    let (object_type, w, h) = match kind {
        "sticky" => (":simple-note", 240.0, 240.0),
        "shape" => (":shape", 96.0, 72.0),
        "text" => (":text", 0.0, 24.0),
        other => return Err(ApiError::BadRequest(format!("can't add a {other}"))),
    };
    let mut d = json!({
        ":object-type": object_type,
        ":rect": { ":x": x, ":y": y, ":width": o["width"].as_f64().unwrap_or(w), ":height": o["height"].as_f64().unwrap_or(h) },
        ":content": blocks_of(text),
        ":style": { ":color": color },
        ":order": [order],
        ":v": 91,
    });
    match kind {
        "shape" => d[":shape-type"] = json!(format!(":{}", o["shape"].as_str().unwrap_or("rect"))),
        "text" => {
            d[":autosize"] = json!(true);
            d[":style"][":text-align"] = json!(":left");
        }
        _ => {}
    }
    Ok(d)
}

async fn call_tool(st: &AppState, user: &CurrentUser, name: &str, a: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    Ok(match name {
        "list_workspaces" => json!(ws::list_for_user(db, me).await?),
        "list_members" => {
            let w: Uuid = arg(a, "workspace_id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            json!(ws::members(db, w).await?)
        }
        "invite_member" => {
            let w: Uuid = arg(a, "workspace_id")?;
            ws::require(db, w, user, Role::Admin).await?;
            billing::check_can_add_member(st, w).await?;
            let email: String = arg(a, "email")?;
            let role = Role::parse(&opt_arg::<String>(a, "role")?.unwrap_or_else(|| "member".into()))?;
            let token = ws::invite(db, w, me, &email, role).await?;
            json!({ "invite_url": format!("{}/invite/{}", st.config.public_url, token) })
        }
        "export" => {
            let out = crate::portability::export(st, user, opt_arg(a, "workspace_id")?, opt_arg(a, "item_id")?).await?;
            json!({ "file_name": out.file_name, "size": out.bytes.len(), "items": out.items, "assets": out.assets,
                    "file_base64": base64::engine::general_purpose::STANDARD.encode(&out.bytes) })
        }
        "import" => {
            let w: Uuid = arg(a, "workspace_id")?;
            let data: String = arg(a, "file_base64")?;
            let bytes = base64::engine::general_purpose::STANDARD
                .decode(data.trim())
                .map_err(|e| ApiError::BadRequest(format!("file_base64: {e}")))?;
            crate::portability::import(st, user, Some(w), opt_arg(a, "parent_id")?, &bytes).await?
        }
        "list_items" | "search" => {
            let w: Uuid = arg(a, "workspace_id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let parent: Option<Uuid> = opt_arg(a, "parent_id")?;
            let query: Option<String> = opt_arg(a, "query")?;
            let rows: Vec<Item> = sqlx::query_as(
                "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
                 FROM items WHERE workspace_id = $1 AND deleted IS NULL AND item_type IN ('folder', 'file', 'section')
                   AND ($2::uuid IS NULL OR parent_id = $2) AND ($3::text IS NULL OR title ILIKE '%' || $3 || '%')
                 ORDER BY updated DESC LIMIT 200",
            )
            .bind(w)
            .bind(parent)
            .bind(query)
            .fetch_all(db)
            .await?;
            json!(rows.iter().map(|i| json!({"id": i.item_id, "type": if i.item_type == "file" { "board" } else { &i.item_type },
                                               "title": i.title, "parent_id": i.parent_id, "updated": i.updated})).collect::<Vec<_>>())
        }
        "get_board" => {
            let board: Uuid = arg(a, "board_id")?;
            let item = item_for(st, user, board, Role::Viewer).await?;
            let objects = board_objects(st, board).await?;
            json!({ "id": board, "title": item.title, "objects": objects.iter().map(summarize).collect::<Vec<_>>() })
        }
        "create_board" | "create_folder" => {
            let w: Uuid = arg(a, "workspace_id")?;
            ws::require(db, w, user, Role::Member).await?;
            billing::check_writable(st, w).await?;
            let title: String = arg(a, "title")?;
            let parent = match opt_arg::<Uuid>(a, "parent_id")? {
                Some(p) => p,
                None => sqlx::query_scalar("SELECT item_id FROM items WHERE workspace_id = $1 AND item_type = 'section' ORDER BY created LIMIT 1")
                    .bind(w)
                    .fetch_one(db)
                    .await?,
            };
            let board = name == "create_board";
            let data = if board {
                json!({ ":file-type": ":board", ":title": title, ":font-family": "Dinsical" })
            } else {
                json!({ ":name": title })
            };
            let id = Uuid::new_v4();
            items::write(db, &st.hub, w, me, vec![ItemWrite {
                item_id: id, parent_id: Some(parent), item_type: if board { "file" } else { "folder" }.into(),
                data: transit::encode(&data), title: title.clone(), deleted: false,
            }], None).await?;
            json!({ "id": id, "title": title })
        }
        "rename_item" | "move_item" | "delete_item" => {
            let id: Uuid = arg(a, "item_id")?;
            let item = item_for(st, user, id, Role::Member).await?;
            billing::check_writable(st, item.workspace_id).await?;
            let mut d = transit::decode(&item.data);
            let mut w = ItemWrite { item_id: id, parent_id: item.parent_id, item_type: item.item_type.clone(),
                                    data: item.data.clone(), title: item.title.clone(), deleted: false };
            match name {
                "rename_item" => {
                    let title: String = arg(a, "title")?;
                    let key = if item.item_type == "file" { ":title" } else { ":name" };
                    d[key] = json!(title);
                    w.data = transit::encode(&d);
                    w.title = title;
                }
                "move_item" => {
                    let parent: Uuid = arg(a, "parent_id")?;
                    let p = item_for(st, user, parent, Role::Member).await?;
                    if p.workspace_id != item.workspace_id {
                        return Err(ApiError::BadRequest("can't move between workspaces".into()));
                    }
                    w.parent_id = Some(parent);
                }
                _ => w.deleted = true,
            }
            items::write(db, &st.hub, item.workspace_id, me, vec![w], None).await?;
            json!({ "ok": true })
        }
        "add_objects" => {
            let board: Uuid = arg(a, "board_id")?;
            let b = item_for(st, user, board, Role::Member).await?;
            billing::check_writable(st, b.workspace_id).await?;
            let existing = board_objects(st, board).await?;
            let mut order = existing.iter().filter_map(|i| transit::decode(&i.data)[":order"][0].as_i64()).max().unwrap_or(0);
            let objs: Vec<Value> = arg(a, "objects")?;
            let mut writes = vec![];
            let mut ids = vec![];
            for o in &objs {
                order += 1;
                let kind = o["type"].as_str().unwrap_or("sticky");
                let id = Uuid::new_v4();
                let data = new_object(kind, o, order)?;
                writes.push(ItemWrite { item_id: id, parent_id: Some(board), item_type: "object".into(),
                                        data: transit::encode(&data), title: String::new(), deleted: false });
                ids.push(id);
            }
            billing::check_object_limit(st, b.workspace_id, &writes).await?;
            items::write(db, &st.hub, b.workspace_id, me, writes, None).await?;
            json!({ "ids": ids })
        }
        "update_objects" => {
            let board: Uuid = arg(a, "board_id")?;
            let b = item_for(st, user, board, Role::Member).await?;
            billing::check_writable(st, b.workspace_id).await?;
            let objs: Vec<Value> = arg(a, "objects")?;
            let mut writes = vec![];
            for o in &objs {
                let id: Uuid = arg(o, "id")?;
                let item = items::get(db, id).await?;
                if item.parent_id != Some(board) {
                    return Err(ApiError::BadRequest(format!("{id} isn't on this board")));
                }
                let mut d = transit::decode(&item.data);
                for (k, key) in [("x", ":x"), ("y", ":y"), ("width", ":width"), ("height", ":height")] {
                    if let Some(v) = o[k].as_f64() {
                        d[":rect"][key] = json!(v);
                    }
                }
                if let Some(t) = o["text"].as_str() {
                    d[":content"] = blocks_of(t);
                }
                if let Some(c) = o["color"].as_str() {
                    d[":style"][":color"] = json!(format!(":{c}"));
                }
                // The client redraws an object whose drawing is gone.
                if let Some(m) = d.as_object_mut() {
                    m.remove(":gfx");
                }
                writes.push(ItemWrite { item_id: id, parent_id: item.parent_id, item_type: item.item_type,
                                        data: transit::encode(&d), title: item.title, deleted: false });
            }
            items::write(db, &st.hub, b.workspace_id, me, writes, None).await?;
            json!({ "ok": true })
        }
        "delete_objects" => {
            let board: Uuid = arg(a, "board_id")?;
            let b = item_for(st, user, board, Role::Member).await?;
            let ids: Vec<Uuid> = arg(a, "ids")?;
            let mut writes = vec![];
            for id in ids {
                let item = items::get(db, id).await?;
                if item.parent_id != Some(board) {
                    return Err(ApiError::BadRequest(format!("{id} isn't on this board")));
                }
                writes.push(ItemWrite { item_id: id, parent_id: item.parent_id, item_type: item.item_type,
                                        data: item.data, title: item.title, deleted: true });
            }
            items::write(db, &st.hub, b.workspace_id, me, writes, None).await?;
            json!({ "ok": true })
        }
        other => return Err(ApiError::BadRequest(format!("unknown tool {other}"))),
    })
}

/// `account.create-api-token` / `account.list-api-tokens` /
/// `account.revoke-api-token`: tokens for agents and scripts.
pub async fn token_call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    Ok(match action {
        "account.create-api-token" => {
            if user.token_workspace.is_some() {
                return Err(ApiError::Forbidden("tokens can't make tokens".into()));
            }
            let name: String = opt_arg(p, "name")?.unwrap_or_else(|| "API token".into());
            let workspace: Option<Uuid> = opt_arg(p, "workspace-id")?;
            if let Some(w) = workspace {
                ws::require(db, w, user, Role::Viewer).await?;
            }
            let secret = format!("bds_{}", crate::auth::new_secret());
            let id = Uuid::new_v4();
            sqlx::query("INSERT INTO api_tokens (token_id, token_hash, user_id, workspace_id, name) VALUES ($1, $2, $3, $4, $5)")
                .bind(id)
                .bind(crate::auth::hash_secret(&secret))
                .bind(user.user_id)
                .bind(workspace)
                .bind(name)
                .execute(db)
                .await?;
            json!({ "token-id": id, "token": secret })
        }
        "account.list-api-tokens" => {
            let rows: Vec<(Uuid, String, Option<Uuid>, chrono::DateTime<chrono::Utc>, Option<chrono::DateTime<chrono::Utc>>)> = sqlx::query_as(
                "SELECT token_id, name, workspace_id, created, last_used FROM api_tokens WHERE user_id = $1 AND revoked IS NULL ORDER BY created",
            )
            .bind(user.user_id)
            .fetch_all(db)
            .await?;
            json!(rows.into_iter().map(|(id, name, w, created, used)| json!({"token-id": id, "name": name, "workspace-id": w, "created": created, "last-used": used})).collect::<Vec<_>>())
        }
        "account.revoke-api-token" => {
            let id: Uuid = arg(p, "token-id")?;
            sqlx::query("UPDATE api_tokens SET revoked = now() WHERE token_id = $1 AND user_id = $2").bind(id).bind(user.user_id).execute(db).await?;
            json!({})
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}
