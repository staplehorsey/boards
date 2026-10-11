//! `POST /mcp`: a Model Context Protocol server (JSON-RPC over streamable
//! HTTP, JSON responses), so AI agents can read and edit everything the
//! token's user can. Authenticate with `Authorization: Bearer <api token>`
//! (`account.create-api-token`) or an OAuth access token (oauth.rs: MCP
//! clients sign in through the authorization server described at
//! `/.well-known/oauth-protected-resource/mcp`).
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

pub(crate) fn tools() -> Vec<Value> {
    let id = json!({"type": "string", "description": "a UUID"});
    let mut all = vec![
        tool("list_workspaces", "The workspaces you belong to, with your role and plan.", json!({}), &[]),
        tool("list_items", "Folders and boards in a workspace, or inside one folder.",
             json!({"workspace_id": id, "parent_id": id}), &["workspace_id"]),
        tool("search", "Find boards and folders by title.", json!({"workspace_id": id, "query": {"type": "string"}}), &["workspace_id", "query"]),
        tool("rename_item", "Renames a board or folder.", json!({"item_id": id, "title": {"type": "string"}}), &["item_id", "title"]),
        tool("move_item", "Moves a board or folder into another folder.", json!({"item_id": id, "parent_id": id}), &["item_id", "parent_id"]),
        tool("delete_item", "Deletes a board, folder or object.", json!({"item_id": id}), &["item_id"]),
        tool("list_members", "The members of a workspace and their roles.", json!({"workspace_id": id}), &["workspace_id"]),
        tool("invite_member", "Invites someone to a workspace by email.",
             json!({"workspace_id": id, "email": {"type": "string"}, "role": {"type": "string", "enum": ["viewer", "member", "admin"]}}),
             &["workspace_id", "email"]),
        tool("export", "Exports a board or folder (item_id), or a whole workspace (workspace_id), as a .boards file (a zip, base64-encoded).",
             json!({"workspace_id": id, "item_id": id}), &[]),
        tool("import", "Imports a .boards file (base64) into a workspace as copies, under a folder (parent_id) or My boards.",
             json!({"workspace_id": id, "parent_id": id, "file_base64": {"type": "string", "description": "the .boards file, base64-encoded"}}),
             &["workspace_id", "file_base64"]),
    ];
    all.extend(crate::agent_more::tools());
    all.extend(crate::agent_mermaid::tools());
    all.extend(crate::agent_sequence::tools());
    all.extend(crate::agent_arrange::tools());
    all
}

pub async fn handle(State(st): State<AppState>, user: Option<CurrentUser>, Json(req): Json<Value>) -> Response {
    // Without a token: where to get one (OAuth, oauth.rs; or an API token).
    let Some(user) = user else {
        let mut res = ApiError::Unauthorized.into_response();
        res.headers_mut().insert(axum::http::header::WWW_AUTHENTICATE, crate::oauth::challenge(&st));
        return res;
    };
    // MCP is for accounts (an anonymous visitor's cookie doesn't reach it).
    if let Err(e) = crate::visitors::require_account(&user) {
        return e.into_response();
    }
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
            "instructions": format!("Boards: whiteboards in workspaces. Use list_workspaces, then list_items/get_board to find things; add_objects/update_objects/delete_objects edit boards (stickies, shapes, text, sections, frames, mind maps, sequence diagrams, connectors, links, stacks, cards, images, freehand strokes, wireframe components), layout_objects lays them out, create_doc/update_doc edit docs, add_comment/list_comments handle comments, voting_* run voting, share_item shares, save_as_template/create_from_template use templates. Give objects a `ref` to refer to them (connectors, parents) later in the same call. {}", crate::agent_layout::GUIDE)
        })),
        "ping" => Ok(json!({})),
        "tools/list" => Ok(json!({ "tools": tools() })),
        "tools/call" => {
            let name = req["params"]["name"].as_str().unwrap_or_default().to_string();
            let args = req["params"]["arguments"].clone();
            Ok(match call_tool(&st, &user, &name, &args).await {
                Ok(v) => {
                    let v = structured(&name, v);
                    json!({ "content": [{ "type": "text", "text": serde_json::to_string_pretty(&v).unwrap_or_default() }],
                            "structuredContent": v })
                }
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

pub(crate) fn arg<T: serde::de::DeserializeOwned>(a: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(a.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

pub(crate) fn opt_arg<T: serde::de::DeserializeOwned>(a: &Value, key: &str) -> ApiResult<Option<T>> {
    match a.get(key) {
        None | Some(Value::Null) => Ok(None),
        Some(v) => serde_json::from_value(v.clone()).map(Some).map_err(|e| ApiError::BadRequest(format!("{key}: {e}"))),
    }
}

/// The item `id` an agent or tool names, in `workspace`, for `user`: an item that
/// is missing, in another workspace or hidden from them (in a private team they
/// aren't in) answers exactly alike, not found, with nothing of it.
pub(crate) async fn lookup(st: &AppState, workspace: Uuid, user: Uuid, id: Uuid) -> ApiResult<Item> {
    let not_found = || ApiError::NotFound("item".into());
    let item = items::get(&st.db, id).await.map_err(|_| not_found())?;
    if item.workspace_id != workspace || crate::teams::hidden_items(&st.db, workspace, user).await?.contains(&id) {
        return Err(not_found());
    }
    Ok(item)
}

/// An item, checking `user` may at least view it (or edit, with `min`). Without
/// any access (not in the workspace) it is not found, as when it is missing.
pub(crate) async fn item_for(st: &AppState, user: &CurrentUser, id: Uuid, min: Role) -> ApiResult<Item> {
    let item = items::get(&st.db, id).await?;
    ws::require(&st.db, item.workspace_id, user, Role::Viewer).await.map_err(|_| ApiError::NotFound("item".into()))?;
    ws::require(&st.db, item.workspace_id, user, min).await?;
    // What's in a private team the user isn't in, or what a per-item setting
    // closes to them, doesn't exist for them; one it lets them only read they
    // can't change (member_access.rs).
    match crate::member_access::access(&st.db, item.workspace_id, user.user_id, item.item_id).await? {
        None => Err(ApiError::NotFound("item".into())),
        Some(r) if r < min => Err(ApiError::Forbidden(format!("needs {} access", min.as_str()))),
        Some(_) => Ok(item),
    }
}

/// A tool's result as MCP's `structuredContent`, which must be a JSON object: a list is put under a
/// name for what it lists (`list_workspaces` → `{"workspaces": [...]}`, `search` → `{"results": [...]}`)
/// and any other value under `result`. The text content carries the same object.
fn structured(tool: &str, v: Value) -> Value {
    match v {
        Value::Object(_) => v,
        Value::Array(_) => {
            let key = tool.strip_prefix("list_").filter(|k| !k.is_empty()).unwrap_or("results");
            json!({ key: v })
        }
        other => json!({ "result": other }),
    }
}

pub(crate) async fn call_tool(st: &AppState, user: &CurrentUser, name: &str, a: &Value) -> ApiResult<Value> {
    if let Some(v) = crate::agent_mermaid::call(st, user, name, a).await? {
        return Ok(v);
    }
    if let Some(v) = crate::agent_sequence::call(st, user, name, a).await? {
        return Ok(v);
    }
    if let Some(v) = crate::agent_more::call(st, user, name, a).await? {
        return Ok(v);
    }
    if let Some(v) = crate::agent_arrange::call(st, user, name, a).await? {
        return Ok(v);
    }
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
                 FROM items WHERE workspace_id = $1 AND deleted IS NULL AND item_type IN ('folder', 'file', 'section', 'multipage')
                   AND ($2::uuid IS NULL OR parent_id = $2) AND ($3::text IS NULL OR title ILIKE '%' || $3 || '%')
                 ORDER BY updated DESC LIMIT 200",
            )
            .bind(w)
            .bind(parent)
            .bind(query)
            .fetch_all(db)
            .await?;
            let hidden = crate::teams::hidden_items(db, w, me).await?;
            let rows: Vec<Item> = rows.into_iter().filter(|i| !hidden.contains(&i.item_id)).collect();
            json!(rows.iter().map(|i| json!({"id": i.item_id, "type": match i.item_type.as_str() {
                                                   "file" => if transit::decode(&i.data)[":file-type"].as_str() == Some(":page") { "doc" } else { "board" },
                                                   "multipage" => "tabbed_folder", other => other },
                                               "title": i.title, "parent_id": i.parent_id, "updated": i.updated})).collect::<Vec<_>>())
        }
        "create_board" | "create_folder" => {
            let w: Uuid = arg(a, "workspace_id")?;
            ws::require(db, w, user, Role::Member).await?;
            billing::check_writable(st, w).await?;
            let title: String = arg(a, "title")?;
            let parent = match opt_arg::<Uuid>(a, "parent_id")? {
                Some(p) => lookup(st, w, me, p).await?.item_id,
                None => sqlx::query_scalar("SELECT item_id FROM items WHERE workspace_id = $1 AND item_type = 'section' ORDER BY created LIMIT 1")
                    .bind(w)
                    .fetch_one(db)
                    .await?,
            };
            let board = name == "create_board";
            let tabbed = !board && opt_arg::<bool>(a, "tabbed")?.unwrap_or(false);
            let id = Uuid::new_v4();
            let mut writes = vec![];
            let (item_type, data) = if board {
                // As a board is made in the app: its font and the id of its task container.
                let container = Uuid::new_v4();
                writes.push(ItemWrite { restore: false, item_id: container, parent_id: Some(id), item_type: "task-container".into(),
                    data: transit::encode(&crate::task_config::new_container_data(id, 0)), title: String::new(), deleted: false });
                ("file", json!({ ":file-type": ":board", ":title": title, ":font-family": "Dinsical", ":task-container-id": container }))
            } else if tabbed {
                // A tabbed folder starts with its first page, an untitled board (items.new.state.actions/new-tabbed-folder).
                let (page, container) = (Uuid::new_v4(), Uuid::new_v4());
                writes.push(ItemWrite { restore: false, item_id: container, parent_id: Some(page), item_type: "task-container".into(),
                    data: transit::encode(&crate::task_config::new_container_data(page, 0)), title: String::new(), deleted: false });
                writes.push(ItemWrite { restore: false, item_id: page, parent_id: Some(id), item_type: "file".into(),
                    data: transit::encode(&json!({ ":title": "", ":file-type": ":board", ":font-family": "Dinsical", ":task-container-id": container, ":order": [1] })),
                    title: String::new(), deleted: false });
                crate::agent_more::tabbed_folder(&title)
            } else {
                ("folder", json!({ ":name": title }))
            };
            let mut data = data;
            data[":order"] = crate::agent_more::next_order(st, parent).await?;
            writes.insert(0, ItemWrite { restore: false, item_id: id, parent_id: Some(parent), item_type: item_type.into(),
                data: transit::encode(&data), title: title.clone(), deleted: false });
            items::write(db, &st.hub, w, me, writes, None).await?;
            json!({ "id": id, "title": title })
        }
        "rename_item" | "move_item" | "delete_item" => {
            let id: Uuid = arg(a, "item_id")?;
            let item = item_for(st, user, id, Role::Member).await?;
            billing::check_writable(st, item.workspace_id).await?;
            let mut d = transit::decode(&item.data);
            let mut w = ItemWrite { restore: false, item_id: id, parent_id: item.parent_id, item_type: item.item_type.clone(),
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

#[cfg(test)]
mod structured_tests {
    use super::structured;
    use serde_json::json;

    #[test]
    fn structured_content_is_always_an_object() {
        assert_eq!(structured("list_workspaces", json!([{"id": 1}])), json!({"workspaces": [{"id": 1}]}));
        assert_eq!(structured("list_items", json!([])), json!({"items": []}));
        assert_eq!(structured("search", json!([1])), json!({"results": [1]}));
        assert_eq!(structured("get_board", json!({"id": 2})), json!({"id": 2}));
        assert_eq!(structured("delete_objects", json!(true)), json!({"result": true}));
        assert_eq!(structured("ping", json!(null)), json!({"result": null}));
    }
}
