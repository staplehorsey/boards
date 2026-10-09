//! Task export (the original's `GET /api/task-export.fetch?workspace-id=&
//! project-id=&include-comments=`, behind the board menu's "Export tasks"):
//! the tasks of a board as a CSV file.
//!
//! `project-id` is the board; its tasks are the `task` items in its task
//! container. One row per task, in the order of the cards, with the columns
//! `Title, Status, Assignee, Due date, Tags, Followers, Created, Updated,
//! Link`, and with `include-comments=true` a last column, `Comments`, with
//! the comments on the task's cards (and their replies), one per line as
//! `Name (date): text`. Cells follow RFC 4180 (quoted when they hold commas,
//! quotes or line breaks; quotes doubled), and a cell that would be read as a
//! formula by a spreadsheet (starting with `=`, `+`, `-` or `@`) gets a
//! leading apostrophe. Needs read access to the board; the file is named
//! after the board.

use axum::extract::{Query, State};
use axum::http::{header, HeaderValue};
use axum::response::{IntoResponse, Response};
use serde::Deserialize;
use serde_json::Value;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, Item};
use crate::state::AppState;
use crate::transit;
use crate::workspaces::Role;

#[derive(Deserialize)]
pub struct Params {
    #[serde(rename = "workspace-id")]
    workspace_id: Uuid,
    #[serde(rename = "project-id")]
    project_id: Uuid,
    #[serde(rename = "include-comments", default)]
    include_comments: bool,
}

pub const HEADER: [&str; 9] = ["Title", "Status", "Assignee", "Due date", "Tags", "Followers", "Created", "Updated", "Link"];

/// One cell of a CSV row.
pub fn cell(text: &str) -> String {
    let text = if text.starts_with(['=', '+', '-', '@', '\t', '\r']) { format!("'{text}") } else { text.to_string() };
    if text.contains([',', '"', '\n', '\r']) {
        format!("\"{}\"", text.replace('"', "\"\""))
    } else {
        text
    }
}

pub fn row(cells: &[String]) -> String {
    cells.iter().map(|c| cell(c)).collect::<Vec<_>>().join(",")
}

/// The text of a comment's or a title's content: blocks like `[":p", "text"]`.
pub fn plain_text(v: &Value) -> String {
    fn walk(v: &Value, out: &mut Vec<String>) {
        match v {
            Value::String(s) if !s.starts_with(':') => out.push(s.clone()),
            Value::Array(a) => a.iter().for_each(|x| walk(x, out)),
            Value::Object(o) => o.values().for_each(|x| walk(x, out)),
            _ => {}
        }
    }
    let mut parts = vec![];
    match v {
        Value::Array(blocks) if blocks.iter().all(Value::is_array) => {
            for b in blocks {
                let mut p = vec![];
                walk(b, &mut p);
                parts.push(p.concat());
            }
            parts.join("\n")
        }
        other => {
            walk(other, &mut parts);
            parts.concat()
        }
    }
}

fn data(item: &Item) -> Value {
    let v = transit::decode(&item.data);
    if v.is_object() { v } else { Value::Object(Default::default()) }
}

fn text_of(v: &Value) -> String {
    match v {
        Value::String(s) => s.trim_start_matches(':').to_string(),
        Value::Null => String::new(),
        Value::Number(n) => n.to_string(),
        Value::Bool(b) => b.to_string(),
        other => plain_text(other),
    }
}

/// The ids in `v` (a set, list or single id), as names from `names`.
fn people(v: &Value, names: &std::collections::HashMap<String, String>) -> String {
    let items: Vec<&Value> = match v {
        Value::Array(a) => a.iter().collect(),
        Value::Object(o) => match o.get("#set") {
            Some(Value::Array(a)) => a.iter().collect(),
            _ => vec![],
        },
        Value::Null => vec![],
        single => vec![single],
    };
    items.iter().filter_map(|i| i.as_str()).map(|id| names.get(id).cloned().unwrap_or_else(|| id.to_string())).collect::<Vec<_>>().join("; ")
}

/// The CSV for `tasks` (task items, in order) of the board `board`.
pub fn csv(
    base_url: &str,
    tasks: &[Item],
    names: &std::collections::HashMap<String, String>,
    comments: Option<&std::collections::HashMap<Uuid, Vec<String>>>,
    container: &Value,
) -> String {
    let labels = crate::task_config::status_labels(container);
    let mut head: Vec<String> = HEADER.iter().map(|s| s.to_string()).collect();
    if comments.is_some() {
        head.push("Comments".into());
    }
    let mut out = vec![row(&head)];
    for t in tasks {
        let d = data(t);
        let g = |k: &str| d.get(&format!(":{k}")).cloned().unwrap_or(Value::Null);
        let title = match g("title") {
            Value::String(s) if !s.is_empty() => s,
            _ => t.title.clone(),
        };
        let status = if g("archived?") == Value::Bool(true) {
            "Archived".to_string()
        } else if let Some(label) = crate::task_config::status_of(&d, container, &labels) {
            label
        } else if g("completed?") == Value::Bool(true) || g("done?") == Value::Bool(true) {
            "Done".to_string()
        } else {
            "Open".to_string()
        };
        let assignee = match (g("assignee-ids"), g("assigned-to")) {
            (Value::Null, other) => people(&other, names),
            (ids, _) => people(&ids, names),
        };
        let tags = match g("tags") {
            Value::Null => people(&g("tag-ids"), &Default::default()),
            tags => people(&tags, &Default::default()),
        };
        let mut cells = vec![
            title,
            status,
            assignee,
            text_of(&g("due-date")),
            tags,
            people(&g("follower-ids"), names),
            t.created.format("%Y-%m-%d %H:%M:%S").to_string(),
            t.updated.format("%Y-%m-%d %H:%M:%S").to_string(),
            format!("{base_url}/?item={}", t.item_id),
        ];
        if let Some(c) = comments {
            cells.push(c.get(&t.item_id).map(|l| l.join("\n")).unwrap_or_default());
        }
        out.push(row(&cells));
    }
    out.join("\r\n") + "\r\n"
}

pub async fn fetch(State(st): State<AppState>, Query(q): Query<Params>, user: CurrentUser) -> ApiResult<Response> {
    crate::visitors::require_account(&user)?;
    let db = &st.db;
    let board = items::get(db, q.project_id).await?;
    if board.workspace_id != q.workspace_id || board.item_type != "file" {
        return Err(ApiError::NotFound("board".into()));
    }
    crate::sharing::require_item(&st, &board, &user, Role::Viewer).await?;
    let container = data(&board).get(":task-container-id").and_then(|v| v.as_str()).and_then(|s| s.parse::<Uuid>().ok());
    let container_data = match container {
        Some(c) => items::get(db, c).await.map(|i| data(&i)).unwrap_or(Value::Null),
        None => Value::Null,
    };
    let tasks: Vec<Item> = match container {
        Some(c) => sqlx::query_as(
            "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
             FROM items WHERE parent_id = $1 AND item_type = 'task' AND deleted IS NULL
               AND workspace_id = (SELECT workspace_id FROM items WHERE item_id = $1)",
        )
        .bind(c)
        .fetch_all(db)
        .await?,
        None => vec![],
    };
    // The order of the cards (each task's `:order`, a list of sort keys).
    let mut tasks = tasks;
    let key = |t: &Item| {
        let d = data(t);
        let order = d.get(":order").map(plain_text).unwrap_or_default();
        (order, t.created, t.item_id)
    };
    tasks.sort_by_key(key);
    let rows: Vec<(Uuid, String)> = sqlx::query_as("SELECT u.user_id, u.name FROM members m JOIN users u USING (user_id) WHERE m.workspace_id = $1")
        .bind(board.workspace_id)
        .fetch_all(db)
        .await?;
    let names: std::collections::HashMap<String, String> = rows.into_iter().map(|(id, n)| (id.to_string(), n)).collect();
    let comments = if q.include_comments { Some(comments_by_task(&st, &board, &tasks, &names).await?) } else { None };
    let body = csv(&st.config.public_url, &tasks, &names, comments.as_ref(), &container_data);
    let name: String = board.title.chars().filter(|c| c.is_alphanumeric() || *c == ' ' || *c == '-' || *c == '_').collect();
    let name = if name.trim().is_empty() { "tasks".to_string() } else { format!("{} tasks", name.trim()) };
    let mut res = ([(header::CONTENT_TYPE, "text/csv; charset=utf-8")], body).into_response();
    res.headers_mut().insert(header::CONTENT_DISPOSITION, HeaderValue::from_str(&format!("attachment; filename=\"{name}.csv\"")).unwrap());
    res.headers_mut().insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    Ok(res)
}

/// For each task, its cards' comments (and replies) as `Name (date): text`.
async fn comments_by_task(
    st: &AppState,
    board: &Item,
    tasks: &[Item],
    names: &std::collections::HashMap<String, String>,
) -> ApiResult<std::collections::HashMap<Uuid, Vec<String>>> {
    let rows: Vec<Item> = sqlx::query_as(
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
         FROM items WHERE parent_id = $1 AND workspace_id = $2 AND item_type IN ('object', 'comment') AND deleted IS NULL",
    )
    .bind(board.item_id)
    .bind(board.workspace_id)
    .fetch_all(&st.db)
    .await?;
    let mut cards: std::collections::HashMap<String, Uuid> = Default::default(); // card object -> task
    let mut comments: Vec<(Item, Value)> = vec![];
    for r in rows {
        let d = data(&r);
        if r.item_type == "object" {
            if let Some(task) = d.get(":task-ref").and_then(|t| t.get(":item-id")).and_then(|v| v.as_str()).and_then(|s| s.parse::<Uuid>().ok()) {
                if tasks.iter().any(|t| t.item_id == task) {
                    cards.insert(r.item_id.to_string(), task);
                }
            }
        } else {
            comments.push((r, d));
        }
    }
    comments.sort_by(|a, b| a.0.created.cmp(&b.0.created));
    // A comment's thread is its first comment's card (replies are attached to comments).
    let mut owner: std::collections::HashMap<String, Uuid> = cards.clone();
    let mut out: std::collections::HashMap<Uuid, Vec<String>> = Default::default();
    for (c, d) in &comments {
        let Some(att) = d.get(":attached-to-id").and_then(|v| v.as_str()) else { continue };
        let Some(task) = owner.get(att).copied() else { continue };
        owner.insert(c.item_id.to_string(), task);
        let who = d.get(":user-id").and_then(|v| v.as_str()).and_then(|id| names.get(id)).cloned().unwrap_or_else(|| "Someone".into());
        let text = d.get(":content").map(plain_text).unwrap_or_default().replace('\n', " ");
        out.entry(task).or_default().push(format!("{who} ({}): {text}", c.created.format("%Y-%m-%d")));
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::TimeZone;

    fn task(title: &str, data: &str) -> Item {
        let t = chrono::Utc.with_ymd_and_hms(2026, 3, 4, 5, 6, 7).unwrap();
        Item {
            item_id: Uuid::nil(),
            workspace_id: Uuid::nil(),
            parent_id: None,
            item_type: "task".into(),
            data: data.into(),
            title: title.into(),
            stag: 1,
            updated_by: None,
            created: t,
            updated: t,
            deleted: None,
            merged: false,
        }
    }

    #[test]
    fn cells_are_quoted_and_formulas_defused() {
        assert_eq!(cell("plain"), "plain");
        assert_eq!(cell("a,b"), "\"a,b\"");
        assert_eq!(cell("say \"hi\""), "\"say \"\"hi\"\"\"");
        assert_eq!(cell("two\nlines"), "\"two\nlines\"");
        assert_eq!(cell("=SUM(A1)"), "'=SUM(A1)");
        assert_eq!(cell("@x"), "'@x");
    }

    #[test]
    fn the_file_has_a_header_and_a_row_per_task() {
        let names = std::collections::HashMap::new();
        let t = task("Ship it", r#"["^ ","~:title","Ship, now","~:archived?",false]"#);
        let out = csv("https://b.test", &[t], &names, None, &Value::Null);
        let lines: Vec<&str> = out.trim_end().split("\r\n").collect();
        assert_eq!(lines[0], "Title,Status,Assignee,Due date,Tags,Followers,Created,Updated,Link");
        assert!(lines[1].starts_with("\"Ship, now\",Open,,,,,2026-03-04 05:06:07,2026-03-04 05:06:07,https://b.test/?item="), "{}", lines[1]);
    }

    #[test]
    fn comments_add_a_column() {
        let t = task("T", r#"["^ ","~:archived?",true]"#);
        let mut c = std::collections::HashMap::new();
        c.insert(Uuid::nil(), vec!["Ann (2026-03-04): hi".to_string(), "Bo (2026-03-05): yo".to_string()]);
        let out = csv("https://b.test", &[t], &Default::default(), Some(&c), &Value::Null);
        assert!(out.starts_with("Title,Status,Assignee,Due date,Tags,Followers,Created,Updated,Link,Comments\r\n"));
        assert!(out.contains(",Archived,"));
        assert!(out.contains("\"Ann (2026-03-04): hi\nBo (2026-03-05): yo\""));
    }

    #[test]
    fn text_comes_out_of_blocks() {
        let v = serde_json::json!([[":p", "one"], [":p", "two"]]);
        assert_eq!(plain_text(&v), "one\ntwo");
    }
}
