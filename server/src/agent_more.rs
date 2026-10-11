//! The rest of what an agent can do over MCP (see `agent.rs` for objects):
//! reading and editing every kind of object, comments, voting, docs, tabbed
//! folders, templates and copies, sharing, and images by URL or data.

use std::collections::HashMap;

use base64::Engine;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::agent::{self, kw, Ctx, Made, Placed};
use crate::auth::CurrentUser;
use crate::billing;
use crate::doc;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, Item, ItemWrite};
use crate::mcp::{arg, item_for, opt_arg};
use crate::state::AppState;
use crate::transit;
use crate::workspaces::{self as ws, Role};

fn id_prop() -> Value {
    json!({"type": "string", "description": "a UUID"})
}

/// The schema of an object spec for add_objects.
fn object_schema() -> Value {
    let id = id_prop();
    json!({
        "type": "object",
        "properties": {
            "type": {"type": "string", "enum": ["sticky", "shape", "text", "section", "frame", "mindmap", "mindmap_node", "connector", "link", "stack", "card", "image", "freehand", "wireframe", "sequence_diagram"],
                     "description": "what to add. freehand: a pen stroke through points. wireframe: a component (element)"},
            "element": {"type": "string", "description": "wireframe: rect, ellipse, image, avatar, video, button, link, tag, input, textarea, dropdown, checkbox, radio-button, h-tabs, h-mobile-tabs, v-tabs, tooltip, toggle, slider, progress-bar, stars, divider, annotation, lorem-ipsum, block-font, overlay, map"},
            "points": {"type": "array", "description": "freehand: the stroke's points, each [x, y] or {x, y}"},
            "stroke": {"type": "string", "description": "freehand: pen or marker"},
            "x2": {"type": "number", "description": "wireframe divider: where the line ends"}, "y2": {"type": "number"},
            "pos": {"type": "number", "description": "wireframe slider, progress-bar, stars: how far, 0 to 1"},
            "ref": {"type": "string", "description": "a name later objects of this call (connectors, parents) can use for this one"},
            "x": {"type": "number"}, "y": {"type": "number"},
            "width": {"type": "number", "description": "default: the type's (sticky 240, shape 192 widened for long text), grown to fit the text"}, "height": {"type": "number"},
            "text": {"type": "string", "description": "text; newlines start paragraphs. A stack's or card's title; a mind map's root text"},
            "blocks": {"type": "array", "description": "rich text instead of text: strings, or {tag: p|ul|ol|checklist, text | runs: [string | {text, bold, italic, underline, strike, code, highlight, href}], checked}"},
            "color": {"type": "string", "description": "yellow, blue, green, orange, purple, red, white, silver, light-gray, default, ... (a card color for a stack's cards)"},
            "shape": {"type": "string", "description": "shape: rect, pill, ellipse, diamond, parallelogram, flipped-parallelogram, trapezoid, triangle, hexagon, cylinder, sd-actor, code, annotation, divider, cross, left-brace, cloud, star, table"},
            "deco": {"type": "string", "description": "shape: outline or fill"},
            "align": {"type": "string", "description": "text: left, center, right"},
            "frame_type": {"type": "string", "description": "frame: plain, desktop, iphone-14, iphone-x, iphone-8, android, android-tablet, ipad, apple-watch"},
            "parent": {"type": "string", "description": "a frame or section (id or ref) the object sits in"},
            "participants": {"type": "array", "description": "sequence_diagram: the participants, left to right, each a name or {name, color, type: actor|database|boundary|control|queue|collections}"},
            "events": {"type": "array", "description": "sequence_diagram: the messages, top to bottom, each {from, to, text, dashed, head: arrow|none|...}; from and to are participant names (or positions from 0)"},
            "children": {"type": "array", "description": "mindmap, mindmap_node: the branches, each {text, color?, children: [...]}"},
            "layout": {"type": "string", "description": "mindmap: horizontal or vertical"},
            "from": {"description": "connector: the object (id or ref) it starts at, or {x, y}"},
            "to": {"description": "connector: the object (id or ref) it ends at, or {x, y}"},
            "from_side": {"type": "string", "description": "connector: auto, left, right, top, bottom, center"},
            "to_side": {"type": "string"},
            "connector_type": {"type": "string", "description": "connector: elbow or straight"},
            "to_endpoint": {"type": "string", "description": "connector: arrow, none, ..."},
            "from_endpoint": {"type": "string"},
            "url": {"type": "string", "description": "link: the address (its page title and icon are read unless enrich is false); image: a public web address of a png, jpeg, gif or webp"},
            "title": {"type": "string", "description": "link: a title of your own; stack, card: the title"},
            "enrich": {"type": "boolean"},
            "cards": {"type": "array", "description": "stack: its cards, each a title or {title, color}"},
            "stack": {"type": "string", "description": "card: a stack (id or ref) to put it in"},
            "size": {"type": "string", "description": "stack, card: xs, s, m or l0"},
            "data_base64": {"type": "string", "description": "image: the file, base64-encoded"},
            "file_name": {"type": "string"},
            "crop": {"type": "object", "description": "image: the part shown, as fractions of the picture {x, y, width, height}"},
            "parent_id": id
        },
        "required": ["type"]
    })
}

fn update_schema() -> Value {
    let id = id_prop();
    json!({
        "type": "object",
        "properties": {
            "id": id, "x": {"type": "number"}, "y": {"type": "number"}, "width": {"type": "number"}, "height": {"type": "number"},
            "text": {"type": "string", "description": "new text (a card's or stack's title)"},
            "blocks": {"type": "array", "description": "new rich text, as in add_objects"},
            "color": {"type": "string"}, "shape": {"type": "string"}, "deco": {"type": "string"}, "align": {"type": "string"},
            "parent": {"description": "a frame or section the object sits in; null takes it out"},
            "from": {"description": "connector: a new start (id, or {x, y})"}, "to": {"description": "connector: a new end"},
            "from_side": {"type": "string"}, "to_side": {"type": "string"}, "connector_type": {"type": "string"},
            "to_endpoint": {"type": "string"}, "from_endpoint": {"type": "string"},
            "url": {"type": "string", "description": "link: a new address"}, "title": {"type": "string", "description": "link: its title"},
            "crop": {"description": "image: {x, y, width, height} as fractions of the picture; null shows all of it"},
            "patch": {"type": "object", "description": "anything else: keys of the object's data (as get_object shows them, without the colon) to set; null removes one"}
        },
        "required": ["id"]
    })
}

pub fn tools() -> Vec<Value> {
    let id = id_prop();
    let t = |name: &str, desc: &str, props: Value, req: &[&str]| {
        json!({ "name": name, "description": desc, "inputSchema": { "type": "object", "properties": props, "required": req } })
    };
    vec![
        t("add_objects", "Adds objects to a board: stickies, shapes, text (with lists, checklists and marks), sections and frames, mind maps (root and branches), connectors between objects (with labels), links (with their page's title and icon), card stacks and cards, images (by URL or data), freehand pen strokes (points), and wireframe components (element: buttons, inputs, tabs, sliders, shapes...). Objects may name themselves with `ref` so connectors and parents later in the list can use them. Shapes are sized to their text (give \
a width to keep one); a section made without a size around objects made in it fits them. Answers the ids, the refs, each object's box \
(its real size; a connector's line and label) and a layout_report of what overlaps: fix it before you finish.",
          json!({"board_id": id, "objects": {"type": "array", "items": object_schema()}}), &["board_id", "objects"]),
        t("update_objects", "Changes objects on a board: position, size, text, color, shape, a connector's ends, a link's address, an image's crop, which frame holds it, or any data key (patch). Answers their boxes and the layout_report for them.",
          json!({"board_id": id, "objects": {"type": "array", "items": update_schema()}}), &["board_id", "objects"]),
        t("get_board", "A board's objects with their position, size, text, style and what is particular to their type (shape, connector ends and box, mind map level, card title, link address, image crop, ...), the board's bounds and regions (sections, diagrams, mind maps, loose objects, each with its box), and its layout_report (objects on top of each other, labels on labels or objects, connectors through objects, text out of its shape, objects out of their section). Add details: true for each object's full data.",
          json!({"board_id": id, "details": {"type": "boolean"}}), &["board_id"]),
        t("get_object", "One object (or any item) with its full data, as the client stores it (keys have a colon).", json!({"item_id": id}), &["item_id"]),
        t("delete_objects", "Deletes objects from a board (a stack takes its cards, a mind map node its branches).",
          json!({"board_id": id, "ids": {"type": "array", "items": id}}), &["board_id", "ids"]),
        t("create_board", "Creates a board.", json!({"workspace_id": id, "parent_id": id, "title": {"type": "string"}}), &["workspace_id", "title"]),
        t("create_folder", "Creates a folder, or a tabbed folder (tabbed: true) whose boards are tabs.",
          json!({"workspace_id": id, "parent_id": id, "title": {"type": "string"}, "tabbed": {"type": "boolean"}}), &["workspace_id", "title"]),
        t("create_doc", "Creates a doc (a page): a title and blocks of text. Block tags: p, h1, h2, h3, ul, ol, checklist, code-block, callout, quote, togglelist; a block is a string or {tag, text | runs, checked}.",
          json!({"workspace_id": id, "parent_id": id, "title": {"type": "string"}, "blocks": {"type": "array"}}), &["workspace_id", "title"]),
        t("get_doc", "A doc's title and blocks.", json!({"doc_id": id}), &["doc_id"]),
        t("update_doc", "Changes a doc: its title, and its blocks (replaced, or appended with append: true).",
          json!({"doc_id": id, "title": {"type": "string"}, "blocks": {"type": "array"}, "append": {"type": "boolean"}}), &["doc_id"]),
        t("add_comment", "Comments on an object (object_id), or at a point of the board (x, y), or replies in a thread (thread_id, the first comment's id).",
          json!({"board_id": id, "text": {"type": "string"}, "object_id": id, "thread_id": id, "x": {"type": "number"}, "y": {"type": "number"}}), &["board_id", "text"]),
        t("list_comments", "A board's comment threads: the first comment, its object, replies, reactions, and whether it is resolved.", json!({"board_id": id}), &["board_id"]),
        t("resolve_thread", "Resolves a comment thread, or reopens it (resolved: false).", json!({"comment_id": id, "resolved": {"type": "boolean"}}), &["comment_id"]),
        t("react_to_comment", "Adds your emoji reaction to a comment, or takes it away (add: false).",
          json!({"comment_id": id, "emoji": {"type": "string"}, "add": {"type": "boolean"}}), &["comment_id", "emoji"]),
        t("delete_comment", "Deletes a comment (a first comment takes its replies).", json!({"comment_id": id}), &["comment_id"]),
        t("voting_start", "Starts a voting session on a board: votes_per_person (none: unlimited), duration_seconds (a timer).",
          json!({"board_id": id, "votes_per_person": {"type": "integer"}, "duration_seconds": {"type": "integer"}}), &["board_id"]),
        t("voting_vote", "Puts a vote on an object of a board being voted on (delta 1), or takes one of yours back (-1).",
          json!({"board_id": id, "object_id": id, "delta": {"type": "integer"}}), &["board_id", "object_id"]),
        t("voting_end", "Ends the board's voting session.", json!({"board_id": id}), &["board_id"]),
        t("voting_results", "The board's running voting session (your own votes) or the last that ended (totals and who voted what).", json!({"board_id": id}), &["board_id"]),
        t("copy_item", "Copies a board, doc or folder with everything in it into a folder (parent_id) or My boards.",
          json!({"item_id": id, "parent_id": id, "title": {"type": "string"}}), &["item_id"]),
        t("save_as_template", "Saves a copy of a board as a template (in the workspace's Templates folder).", json!({"board_id": id}), &["board_id"]),
        t("list_templates", "The workspace's templates.", json!({"workspace_id": id}), &["workspace_id"]),
        t("create_from_template", "Makes a new board from a template.",
          json!({"template_id": id, "parent_id": id, "title": {"type": "string"}}), &["template_id"]),
        t("share_item", "Shares a board or folder with a person (email), a team (team_id), or anyone with the link (neither: the item's public access), as viewer, commenter or editor. Answers the link when there is one.",
          json!({"item_id": id, "email": {"type": "string"}, "team_id": id, "role": {"type": "string", "enum": ["viewer", "editor"]}}), &["item_id"]),
        t("list_shares", "Who a board or folder is shared with.", json!({"item_id": id}), &["item_id"]),
        t("unshare_item", "Removes a share.", json!({"share_id": id}), &["share_id"]),
    ]
}

// ---------------------------------------------------------------------------

/// The `:order` a new tree item (board, folder, doc) gets among its siblings,
/// as the app does: after the last one. Items without it collide in the
/// client's tree index.
pub async fn next_order(st: &AppState, parent: Uuid) -> ApiResult<Value> {
    let n = items::children(&st.db, parent).await?.iter()
        .filter(|i| i.item_type != "object" && i.item_type != "comment")
        .map(|i| order_of(&transit::decode(&i.data))).max().unwrap_or(0);
    Ok(json!([n + 1]))
}

fn order_of(d: &Value) -> i64 {
    d[":order"][0].as_i64().unwrap_or(0)
}

/// Starts a context for editing `board`: the next z-order, the task container
/// and the other settings objects need.
async fn context(st: &AppState, user: &CurrentUser, board: Item) -> ApiResult<Ctx> {
    let existing = items::children(&st.db, board.item_id).await?;
    let order = existing.iter().filter(|i| i.item_type == "object").map(|i| order_of(&transit::decode(&i.data))).max().unwrap_or(0);
    let bd = transit::decode(&board.data);
    let container = bd[":task-container-id"].as_str().and_then(|s| Uuid::parse_str(s).ok());
    let task_order = match container {
        Some(c) => items::children(&st.db, c).await?.iter().filter_map(|t| transit::decode(&t.data)[":order"][0].as_i64()).max().unwrap_or(0),
        None => 0,
    };
    Ok(Ctx {
        workspace: board.workspace_id,
        user: user.user_id,
        order,
        refs: HashMap::new(),
        placed: HashMap::new(),
        extra: vec![],
        task_container: container,
        task_order,
        board_data_changed: None,
        allow_private_links: st.config.link_allow_private,
        board,
    })
}

/// Gives the board its task container (cards live in it) if it has none.
async fn ensure_container(st: &AppState, ctx: &mut Ctx) -> ApiResult<()> {
    let bd = transit::decode(&ctx.board.data);
    let id = match ctx.task_container {
        Some(id) => id,
        None => Uuid::new_v4(),
    };
    ctx.task_container = Some(id);
    let missing = items::get(&st.db, id).await.is_err();
    if bd[":task-container-id"].is_null() {
        let mut nd = bd.clone();
        nd[":task-container-id"] = json!(id);
        ctx.board_data_changed = Some(nd);
    }
    if missing {
        let data = crate::task_config::new_container_data(ctx.board.item_id, ctx.board.stag as i64);
        ctx.extra.push(ItemWrite { restore: false, item_id: id, parent_id: Some(ctx.board.item_id), item_type: "task-container".into(),
                                   data: transit::encode(&data), title: String::new(), deleted: false });
    }
    Ok(())
}

fn placed_of(d: &Value) -> Placed {
    let r = &d[":rect"];
    Placed {
        data: d.clone(),
        kind: d[":object-type"].as_str().unwrap_or(":shape").to_string(),
        rect: (r[":x"].as_f64().unwrap_or(0.0), r[":y"].as_f64().unwrap_or(0.0), r[":width"].as_f64().unwrap_or(0.0), r[":height"].as_f64().unwrap_or(0.0)),
    }
}

async fn add_objects(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let board: Uuid = arg(a, "board_id")?;
    let b = item_for(st, user, board, Role::Member).await?;
    billing::check_writable(st, b.workspace_id).await?;
    let objs: Vec<Value> = arg(a, "objects")?;
    let mut ctx = context(st, user, b.clone()).await?;
    if objs.iter().any(|o| matches!(o["type"].as_str(), Some("card") | Some("stack"))) {
        ensure_container(st, &mut ctx).await?;
    }
    let mut made_all: Vec<(usize, Made)> = vec![];
    let mut made_ids = vec![];
    let mut refs = serde_json::Map::new();
    for (oi, o) in objs.iter().enumerate() {
        let made: Vec<Made> = agent::build(o, &mut ctx, st, user).await?;
        for (i, m) in made.iter().enumerate() {
            ctx.placed.insert(m.id, placed_of(&m.data));
            if i == 0 {
                if let Some(name) = o["ref"].as_str() {
                    ctx.refs.insert(name.to_string(), m.id);
                    refs.insert(name.to_string(), json!(m.id));
                }
            }
        }
        made_ids.push((oi, made.iter().map(|m| m.id).collect::<Vec<_>>()));
        made_all.extend(made.into_iter().map(|m| (oi, m)));
    }
    fit_sections(&objs, &mut made_all);
    let mut writes: Vec<ItemWrite> = made_all
        .iter()
        .map(|(_, m)| ItemWrite { restore: false, item_id: m.id, parent_id: Some(board), item_type: "object".into(), data: transit::encode(&m.data), title: String::new(), deleted: false })
        .collect();
    // Branches added to a mind map on the board: the map laid out again with them, as the client will.
    if made_all.iter().any(|(oi, _)| objs[*oi]["type"].as_str() == Some("mindmap_node")) {
        let children = items::children(&st.db, board).await?;
        let mut order: Vec<Uuid> = children.iter().filter(|i| i.item_type == "object").map(|i| i.item_id).collect();
        let mut data: HashMap<Uuid, Value> = children.iter().filter(|i| i.item_type == "object").map(|i| (i.item_id, transit::decode(&i.data))).collect();
        for (_, m) in &made_all {
            order.push(m.id);
            data.insert(m.id, m.data.clone());
        }
        let roots: std::collections::HashSet<Uuid> = made_all
            .iter()
            .filter(|(oi, _)| objs[*oi]["type"].as_str() == Some("mindmap_node"))
            .map(|(_, m)| crate::agent_arrange::mindmap_root(&data, m.id))
            .collect();
        for root in roots {
            for id in crate::agent_arrange::relayout_mindmap(&mut data, &order, root) {
                let mut d = data[&id].clone();
                if let Some(m) = d.as_object_mut() {
                    m.remove(":gfx");
                    m.remove(":rgfx");
                }
                match writes.iter_mut().find(|w| w.item_id == id) {
                    Some(w) => w.data = transit::encode(&d),
                    None => {
                        let item = children.iter().find(|i| i.item_id == id).unwrap();
                        writes.push(ItemWrite { restore: false, item_id: id, parent_id: item.parent_id, item_type: item.item_type.clone(), data: transit::encode(&d), title: item.title.clone(), deleted: false });
                    }
                }
            }
        }
    }
    let mut all: Vec<ItemWrite> = vec![];
    if let Some(nd) = ctx.board_data_changed.take() {
        all.push(ItemWrite { restore: false, item_id: b.item_id, parent_id: b.parent_id, item_type: b.item_type.clone(), data: transit::encode(&nd), title: b.title.clone(), deleted: false });
    }
    all.append(&mut ctx.extra);
    all.extend(writes);
    billing::check_object_limit(st, b.workspace_id, &all).await?;
    items::write(&st.db, &st.hub, b.workspace_id, user.user_id, all, None).await?;
    // What was made, where it is (sized to its text), and what of it collides with what.
    let existing: Vec<(Uuid, Value)> = items::children(&st.db, board).await?.into_iter().filter(|i| i.item_type == "object").map(|i| (i.item_id, transit::decode(&i.data))).collect();
    let geos = crate::agent_layout::geometry(&existing);
    let boxes: HashMap<Uuid, Value> = geos.iter().map(|g| (g.id, box_of(g))).collect();
    let focus: std::collections::HashSet<Uuid> = made_all.iter().map(|(_, m)| m.id).collect();
    let objects: Vec<Value> = made_ids
        .iter()
        .map(|(oi, ids)| {
            let mut v = json!({ "id": ids.first(), "type": objs[*oi]["type"], "ids": ids });
            if let Some(r) = objs[*oi]["ref"].as_str() {
                v["ref"] = json!(r);
            }
            if let Some(bx) = ids.first().and_then(|i| boxes.get(i)) {
                v["box"] = bx.clone();
            }
            if ids.len() > 1 {
                v["parts"] = json!(ids[1..].iter().filter_map(|i| boxes.get(i).map(|bx| json!({ "id": i, "box": bx }))).collect::<Vec<_>>());
            }
            v
        })
        .collect();
    Ok(json!({ "objects": objects, "ids": made_ids.iter().filter_map(|(_, ids)| ids.first().map(|i| json!(i))).collect::<Vec<_>>(), "refs": refs,
               "layout_report": crate::agent_layout::report(&geos, Some(&focus)), "board_bounds": crate::agent_layout::bounds(&geos) }))
}

/// An object's box as tools answer it: its rect, a connector's label and the
/// bounds of its line.
pub fn box_of(g: &crate::agent_layout::Geo) -> Value {
    match g.rect {
        Some(r) => r.json(),
        None if g.path.len() >= 2 => {
            let (mut x0, mut y0, mut x1, mut y1) = (f64::MAX, f64::MAX, f64::MIN, f64::MIN);
            for (x, y) in &g.path {
                x0 = x0.min(*x);
                y0 = y0.min(*y);
                x1 = x1.max(*x);
                y1 = y1.max(*y);
            }
            let mut v = crate::agent_layout::Rect::new(x0, y0, x1 - x0, y1 - y0).json();
            if let Some(l) = g.label {
                v["label"] = l.json();
            }
            v
        }
        None => Value::Null,
    }
}

/// A section made without a size, around objects made in it in the same call,
/// is fitted to them: 40 of room around them (and as wide as its title).
fn fit_sections(objs: &[Value], made: &mut [(usize, Made)]) {
    let sections: Vec<(usize, Uuid)> = made
        .iter()
        .enumerate()
        .filter(|(_, (oi, m))| m.data[":section"].as_bool() == Some(true) && objs[*oi]["width"].is_null() && objs[*oi]["height"].is_null())
        .map(|(i, (_, m))| (i, m.id))
        .collect();
    for (i, id) in sections {
        let me = id.to_string();
        let mut bbox: Option<crate::agent_layout::Rect> = None;
        for (_, m) in made.iter() {
            if m.data[":parent-object-id"].as_str() == Some(me.as_str()) {
                if let Some(r) = crate::agent_layout::rect_of(&m.data) {
                    bbox = Some(bbox.map_or(r, |b| b.union(&r)));
                }
            }
        }
        let Some(bb) = bbox else { continue };
        let d = &mut made[i].1.data;
        let title = d[":text"].as_str().map(crate::agent_text::title_width).unwrap_or(0.0);
        let pad = 40.0;
        d[":rect"] = json!({ ":x": bb.x - pad, ":y": bb.y - pad, ":width": (bb.w + 2.0 * pad).max(title + 16.0), ":height": bb.h + 2.0 * pad });
    }
}

// ---------------------------------------------------------------------------
// Updating

fn set_rect_fields(d: &mut Value, o: &Value) {
    for (k, key) in [("x", ":x"), ("y", ":y"), ("width", ":width"), ("height", ":height")] {
        if let Some(v) = o[k].as_f64() {
            d[":rect"][key] = json!(v);
        }
    }
}

async fn update_objects(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let board: Uuid = arg(a, "board_id")?;
    let b = item_for(st, user, board, Role::Member).await?;
    billing::check_writable(st, b.workspace_id).await?;
    let objs: Vec<Value> = arg(a, "objects")?;
    let mut ctx = context(st, user, b.clone()).await?;
    let mut writes = vec![];
    let mut updated: std::collections::HashSet<Uuid> = std::collections::HashSet::new();
    for o in &objs {
        let id: Uuid = arg(o, "id")?;
        let item = crate::mcp::lookup(st, b.workspace_id, user.user_id, id).await?;
        if item.parent_id != Some(board) {
            return Err(ApiError::BadRequest(format!("{id} isn't on this board")));
        }
        let mut d = transit::decode(&item.data);
        let kind = d[":object-type"].as_str().unwrap_or("").trim_start_matches(':').to_string();
        set_rect_fields(&mut d, o);
        if !o["blocks"].is_null() || o["text"].is_string() {
            let spec = if !o["blocks"].is_null() { &o["blocks"] } else { &o["text"] };
            d[":content"] = agent::content_of(spec, &["p", "ul", "ol", "checklist"])?;
            if kind == "frame" {
                // A section's or frame's name is a plain string, its :text.
                let text = agent::text_of(&d[":content"]);
                d.as_object_mut().map(|m| m.remove(":content"));
                if text.is_empty() {
                    d.as_object_mut().map(|m| m.remove(":text"));
                } else {
                    d[":text"] = json!(text);
                }
            }
            if kind == "task" {
                // A card's text is its task item's title; it has no blocks.
                let title = agent::text_of(&d[":content"]);
                d.as_object_mut().map(|m| m.remove(":content"));
                update_task_title(st, b.workspace_id, user.user_id, &mut d, &title, &mut writes).await?;
            }
        }
        if let Some(c) = o["color"].as_str() {
            if kind == "stack" {
                d[":card-color"] = json!(kw(c));
            } else {
                d[":style"][":color"] = json!(kw(c));
            }
        }
        if let Some(s) = o["shape"].as_str() {
            d[":shape-type"] = json!(kw(s));
        }
        if let Some(s) = o["deco"].as_str() {
            d[":style"][":deco"] = json!(kw(s));
        }
        if let Some(s) = o["align"].as_str() {
            d[":style"][":text-align"] = json!(kw(s));
        }
        if o.get("parent").is_some() {
            if o["parent"].is_null() {
                d.as_object_mut().map(|m| m.remove(":parent-object-id"));
            } else {
                d[":parent-object-id"] = json!(ctx.resolve(&o["parent"])?);
            }
        }
        for (k, key) in [("connector_type", ":connector-type"), ("to_endpoint", ":to-endpoint"), ("from_endpoint", ":from-endpoint")] {
            if let Some(s) = o[k].as_str() {
                d[key] = json!(kw(s));
            }
        }
        if kind == "connector" && (o.get("from").is_some() || o.get("to").is_some() || o["from_side"].is_string() || o["to_side"].is_string()) {
            // The ends again: the new ones, else the ones it has.
            let mut spec = o.clone();
            for (k, idk) in [("from", ":from-id"), ("to", ":to-id")] {
                if spec.get(k).is_none() {
                    spec[k] = if d[idk].is_null() {
                        json!({ "x": d[if k == "from" { ":from-pos" } else { ":to-pos" }][":x"], "y": d[if k == "from" { ":from-pos" } else { ":to-pos" }][":y"] })
                    } else {
                        d[idk].clone()
                    };
                }
            }
            spec["type"] = json!("connector");
            let made = agent::build(&spec, &mut ctx, st, user).await?;
            let m = &made[0].data;
            for key in [":from-id", ":from-rel", ":from-object-type", ":from-pos", ":to-id", ":to-rel", ":to-object-type", ":to-pos", ":rect"] {
                match m.get(key) {
                    Some(v) => d[key] = v.clone(),
                    None => {
                        d.as_object_mut().map(|mm| mm.remove(key));
                    }
                }
            }
        }
        if kind == "link" {
            if let Some(u) = o["url"].as_str() {
                d[":url"] = json!(agent::normalize_url(u));
            }
            if let Some(t) = o["title"].as_str() {
                d[":enrich-title"] = json!(t);
            }
        }
        if kind == "attachment" && o.get("crop").is_some() {
            if o["crop"].is_null() {
                d.as_object_mut().map(|m| m.remove(":crop"));
            } else {
                let c = agent::crop_value(&o["crop"]);
                // The rect is the cropped part: it keeps its width and takes the crop's shape.
                let nat = &d[":attachment"][":metadata"][":natural-size"];
                if let (Some(nw), Some(nh)) = (nat[":width"].as_f64(), nat[":height"].as_f64()) {
                    let w = d[":rect"][":width"].as_f64().unwrap_or(nw);
                    let h = w * (c[":height"].as_f64().unwrap() * nh) / (c[":width"].as_f64().unwrap() * nw);
                    d[":rect"][":height"] = json!(h);
                    d[":size"] = json!({ ":width": w, ":height": h });
                }
                d[":crop"] = c;
            }
        }
        if let Some(p) = o["patch"].as_object() {
            for (k, v) in p {
                if v.is_null() {
                    d.as_object_mut().map(|m| m.remove(&kw(k)));
                } else {
                    d[&kw(k)] = v.clone();
                }
            }
        }
        // A shape resized is drawn at that size from now on (its ideal size); one whose text
        // changed grows to fit it, as the client grows it.
        if kind == "shape" {
            let shape = d[":shape-type"].as_str().unwrap_or(":rect").trim_start_matches(':').to_string();
            if o["width"].is_number() || o["height"].is_number() {
                d[":ideal-size"] = json!({ ":width": d[":rect"][":width"], ":height": d[":rect"][":height"] });
            }
            let ideal_h = d[":ideal-size"][":height"].as_f64().or(d[":rect"][":height"].as_f64()).unwrap_or(96.0);
            let w = d[":rect"][":width"].as_f64().unwrap_or(192.0);
            let font = crate::agent_text::font_size_of(d[":style"][":font-size"].as_str());
            let (fw, fh) = crate::agent_text::fit_shape(&shape, &agent::text_of(&d[":content"]), font, Some(w), Some(ideal_h), (w, ideal_h));
            d[":rect"][":width"] = json!(fw);
            d[":rect"][":height"] = json!(fh);
        }
        if kind == "text" && (!o["blocks"].is_null() || o["text"].is_string()) && d[":autosize"].as_bool() == Some(true) {
            let (w, h) = crate::agent_text::text_object_size(&agent::text_of(&d[":content"]), crate::agent_text::font_size_of(d[":style"][":font-size"].as_str()));
            d[":rect"][":width"] = json!(w);
            d[":rect"][":height"] = json!(h);
        }
        // The client draws an object whose drawing is gone.
        if let Some(m) = d.as_object_mut() {
            m.remove(":gfx");
        }
        updated.insert(id);
        writes.push(ItemWrite { restore: false, item_id: id, parent_id: item.parent_id, item_type: item.item_type, data: transit::encode(&d), title: item.title, deleted: false });
    }
    // A mind map node moved or retitled: its map laid out again from its root, as the client
    // will (the nodes following the root).
    let maps: Vec<Uuid> = writes.iter().filter(|w| transit::decode(&w.data)[":object-type"].as_str() == Some(":mindmap")).map(|w| w.item_id).collect();
    if !maps.is_empty() {
        let children = items::children(&st.db, board).await?;
        let order: Vec<Uuid> = children.iter().filter(|i| i.item_type == "object").map(|i| i.item_id).collect();
        let mut data: HashMap<Uuid, Value> = children.iter().filter(|i| i.item_type == "object").map(|i| (i.item_id, transit::decode(&i.data))).collect();
        for w in &writes {
            data.insert(w.item_id, transit::decode(&w.data));
        }
        let roots: std::collections::HashSet<Uuid> = maps.iter().map(|m| crate::agent_arrange::mindmap_root(&data, *m)).collect();
        for root in roots {
            for id in crate::agent_arrange::relayout_mindmap(&mut data, &order, root) {
                let item = children.iter().find(|i| i.item_id == id).unwrap();
                let mut d = data[&id].clone();
                if let Some(m) = d.as_object_mut() {
                    m.remove(":gfx");
                    m.remove(":rgfx");
                }
                writes.retain(|w| w.item_id != id);
                writes.push(ItemWrite { restore: false, item_id: id, parent_id: item.parent_id, item_type: item.item_type.clone(), data: transit::encode(&d), title: item.title.clone(), deleted: false });
                updated.insert(id);
            }
        }
    }
    writes.append(&mut ctx.extra);
    items::write(&st.db, &st.hub, b.workspace_id, user.user_id, writes, None).await?;
    // Where they are now, and what of them collides with what (the connectors at them routed
    // again: until a client draws them, an estimate).
    let all: Vec<(Uuid, Value)> = items::children(&st.db, board)
        .await?
        .into_iter()
        .filter(|i| i.item_type == "object")
        .map(|i| {
            let mut d = transit::decode(&i.data);
            let at = [":from-id", ":to-id"].iter().any(|k| d[*k].as_str().and_then(|s| Uuid::parse_str(s).ok()).is_some_and(|e| updated.contains(&e)));
            if d[":object-type"].as_str() == Some(":connector") && (at || updated.contains(&i.item_id)) {
                if let Some(m) = d.as_object_mut() {
                    m.remove(":cont-path");
                    m.remove(":text-rect");
                }
            }
            (i.item_id, d)
        })
        .collect();
    let geos = crate::agent_layout::geometry(&all);
    let boxes: Vec<Value> = geos.iter().filter(|g| updated.contains(&g.id)).map(|g| json!({ "id": g.id, "box": box_of(g) })).collect();
    Ok(json!({ "ok": true, "objects": boxes, "layout_report": crate::agent_layout::report(&geos, Some(&updated)) }))
}

/// A card's new title goes to its task item and the card's reference to it.
async fn update_task_title(st: &AppState, workspace: Uuid, user: Uuid, d: &mut Value, title: &str, writes: &mut Vec<ItemWrite>) -> ApiResult<()> {
    let Some(task_id) = d[":task-ref"][":item-id"].as_str().and_then(|s| Uuid::parse_str(s).ok()) else { return Ok(()) };
    let task = crate::mcp::lookup(st, workspace, user, task_id).await?;
    let mut td = transit::decode(&task.data);
    td[":title"] = json!(title);
    td[":nodes"] = title_nodes(title);
    writes.push(ItemWrite { restore: false, item_id: task_id, parent_id: task.parent_id, item_type: task.item_type, data: transit::encode(&td), title: title.to_string(), deleted: false });
    d[":task-ref"][":title"] = json!(title);
    d[":task-ref"][":nodes"] = title_nodes(title);
    d[":task-ref"][":item-slug"] = json!(agent::item_slug(title, task_id));
    Ok(())
}

fn title_nodes(title: &str) -> Value {
    if title.is_empty() {
        return Value::Null;
    }
    let mut m = serde_json::Map::new();
    for (i, ch) in title.chars().enumerate() {
        m.insert(agent::idx_key(i), json!(ch.to_string()));
    }
    json!({ "#AVLMap": Value::Object(m) })
}

// ---------------------------------------------------------------------------
// Reading

fn plain(v: &Value) -> Value {
    json!(v.as_str().map(|s| s.trim_start_matches(':')))
}

/// The entries of a map of `{:order …}` values, in order (an order is a vector
/// of integers, compared as the client's index keys are).
fn in_order(m: &Value) -> Vec<Value> {
    let mut v: Vec<Value> = m.as_object().map(|o| o.values().cloned().collect()).unwrap_or_default();
    v.sort_by_key(|e| e[":order"].as_array().map(|a| a.iter().map(|n| n.as_i64().unwrap_or(0)).collect::<Vec<_>>()).unwrap_or_default());
    v
}

/// A sequence diagram described as one: its participants in order (left to
/// right), then its events in order (top to bottom), each with the names of its
/// ends and its label, dashed or not. `text` is the diagram as the client's
/// plain text has it: the participants, then `from -> to: label` per event.
fn describe_sequence_diagram(d: &Value) -> Value {
    let diagram = &d[":diagram"];
    let participants = in_order(&diagram[":participants"]);
    let name_of = |id: &Value| -> String {
        participants.iter().find(|p| p[":identifier"] == *id).map(|p| agent::text_of(&p[":content"])).unwrap_or_default()
    };
    let ps: Vec<Value> = participants
        .iter()
        .enumerate()
        .map(|(i, p)| json!({ "id": p[":identifier"], "position": i, "name": agent::text_of(&p[":content"]),
                              "color": p[":style"][":color"].as_str().map(|c| c.trim_start_matches(':')) }))
        .collect();
    let es: Vec<Value> = in_order(&diagram[":events"])
        .iter()
        .enumerate()
        .map(|(i, e)| {
            let style = &e[":style"];
            let mut o = json!({ "id": e[":identifier"], "position": i, "from": e[":from"], "to": e[":to"],
                                "from_name": name_of(&e[":from"]), "to_name": name_of(&e[":to"]),
                                "label": agent::text_of(&e[":content"]), "dashed": style[":deco"].as_str() == Some(":dashes") });
            if let Some(h) = style[":head"].as_str() {
                o["head"] = json!(h.trim_start_matches(':'));
            }
            if let Some(t) = style[":tail"].as_str() {
                o["tail"] = json!(t.trim_start_matches(':'));
            }
            o
        })
        .collect();
    let mut lines: Vec<String> = ps.iter().map(|p| p["name"].as_str().unwrap_or("").to_string()).collect();
    for e in &es {
        let label = e["label"].as_str().unwrap_or("");
        lines.push(format!("{} {} {}{}", e["from_name"].as_str().unwrap_or(""), if e["dashed"] == json!(true) { "-->" } else { "->" },
                           e["to_name"].as_str().unwrap_or(""), if label.is_empty() { String::new() } else { format!(": {label}") }));
    }
    json!({ "participants": ps, "events": es, "text": lines.join("\n") })
}

pub fn summarize(item: &Item, details: bool) -> Value {
    let d = transit::decode(&item.data);
    let raw_kind = d[":object-type"].as_str().unwrap_or(&item.item_type).trim_start_matches(':').to_string();
    let kind = match raw_kind.as_str() {
        "simple-note" => "sticky".to_string(),
        "task" => "card".to_string(),
        "attachment" if d[":attachment"][":mime-type"].as_str().is_some_and(|m| m.starts_with("image/")) => "image".to_string(),
        "attachment" => "file".to_string(),
        "frame" if d[":section"].as_bool() == Some(true) => "section".to_string(),
        "sequence-diagram" => "sequence_diagram".to_string(),
        "mindmap" if d[":is-root?"].as_bool() == Some(true) => "mindmap".to_string(),
        "mindmap" => "mindmap_node".to_string(),
        other => other.to_string(),
    };
    let r = &d[":rect"];
    let diagram = (raw_kind == "sequence-diagram").then(|| describe_sequence_diagram(&d));
    let mut o = json!({ "id": item.item_id, "type": kind, "text": if let Some(t) = diagram.as_ref().map(|x| x["text"].as_str().unwrap_or("").to_string()) { t } else if d[":object-type"].as_str() == Some(":frame") { d[":text"].as_str().unwrap_or("").to_string() } else if d[":object-type"].as_str() == Some(":task") { d[":task-ref"][":title"].as_str().unwrap_or("").to_string() } else { agent::text_of(&d[":content"]) },
                        "x": r[":x"], "y": r[":y"], "width": r[":width"], "height": r[":height"] });
    if let Some(c) = d[":style"][":color"].as_str() {
        o["color"] = json!(c.trim_start_matches(':'));
    }
    if !d[":shape-type"].is_null() {
        o["shape"] = plain(&d[":shape-type"]);
    }
    if !d[":style"][":deco"].is_null() {
        o["deco"] = plain(&d[":style"][":deco"]);
    }
    if !d[":parent-object-id"].is_null() {
        o["parent_object"] = d[":parent-object-id"].clone();
    }
    if let Some(x) = diagram {
        o["participants"] = x["participants"].clone();
        o["events"] = x["events"].clone();
    }
    match raw_kind.as_str() {
        "connector" => {
            o["from"] = d[":from-id"].clone();
            o["to"] = d[":to-id"].clone();
            o["connector_type"] = plain(&d[":connector-type"]);
            o["to_endpoint"] = plain(&d[":to-endpoint"]);
            if !d[":from-endpoint"].is_null() {
                o["from_endpoint"] = plain(&d[":from-endpoint"]);
            }
            if !d[":from-pos"].is_null() {
                o["from_pos"] = json!({ "x": d[":from-pos"][":x"], "y": d[":from-pos"][":y"] });
                o["to_pos"] = json!({ "x": d[":to-pos"][":x"], "y": d[":to-pos"][":y"] });
            }
        }
        "mindmap" => {
            o["level"] = d[":level"].clone();
            o["parent"] = d[":parent-object-id"].clone();
        }
        "task" => {
            o["title"] = d[":task-ref"][":title"].clone();
            o["size"] = plain(&d[":size"]);
            o["task_item"] = d[":task-ref"][":item-id"].clone();
            if d[":group-type"].as_str() == Some(":stack") {
                o["stack"] = d[":parent-object-id"].clone();
            }
        }
        "stack" => {
            o["size"] = plain(&d[":size"]);
            if !d[":card-color"].is_null() {
                o["card_color"] = plain(&d[":card-color"]);
            }
        }
        "link" => {
            o["url"] = d[":url"].clone();
            o["title"] = d[":enrich-title"].clone();
            o["has_icon"] = json!(!d[":icon-url"].is_null());
            o["has_image"] = json!(!d[":enrich-image"].is_null());
        }
        "attachment" => {
            let at = &d[":attachment"];
            o["file_name"] = at[":file-name"].clone();
            o["mime_type"] = at[":mime-type"].clone();
            o["natural_size"] = json!({ "width": at[":metadata"][":natural-size"][":width"], "height": at[":metadata"][":natural-size"][":height"] });
            o["url"] = at[":metadata"][":thumbnail-url"].clone();
            if !d[":crop"].is_null() {
                o["crop"] = json!({ "x": d[":crop"][":x"], "y": d[":crop"][":y"], "width": d[":crop"][":width"], "height": d[":crop"][":height"] });
            }
        }
        "frame" => {
            o["frame_type"] = plain(&d[":frame-type"]);
        }
        _ => {}
    }
    if details {
        o["data"] = d;
    }
    o
}

async fn get_board(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let board: Uuid = arg(a, "board_id")?;
    let item = item_for(st, user, board, Role::Viewer).await?;
    let details = opt_arg::<bool>(a, "details")?.unwrap_or(false);
    let mut objects: Vec<Item> = items::children(&st.db, board).await?.into_iter().filter(|i| i.item_type == "object").collect();
    objects.sort_by_key(|i| order_of(&transit::decode(&i.data)));
    let decoded: Vec<(Uuid, Value)> = objects.iter().map(|i| (i.item_id, transit::decode(&i.data))).collect();
    let geos = crate::agent_layout::geometry(&decoded);
    let by_id: HashMap<Uuid, &crate::agent_layout::Geo> = geos.iter().map(|g| (g.id, g)).collect();
    let list: Vec<Value> = objects
        .iter()
        .map(|i| {
            let mut o = summarize(i, details);
            // A connector's line and label, where they are drawn (or will be).
            if let Some(g) = by_id.get(&i.item_id).filter(|g| g.kind == "connector") {
                o["box"] = box_of(g);
            }
            o
        })
        .collect();
    Ok(json!({ "id": board, "title": item.title, "objects": list, "bounds": crate::agent_layout::bounds(&geos),
               "regions": crate::agent_layout::regions(&geos), "layout_report": crate::agent_layout::report(&geos, None) }))
}

async fn get_object(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let id: Uuid = arg(a, "item_id")?;
    let item = item_for(st, user, id, Role::Viewer).await?;
    Ok(json!({ "id": item.item_id, "parent_id": item.parent_id, "item_type": item.item_type, "title": item.title,
               "deleted": item.deleted.is_some(), "data": transit::decode(&item.data) }))
}

async fn delete_objects(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let board: Uuid = arg(a, "board_id")?;
    let b = item_for(st, user, board, Role::Member).await?;
    billing::check_writable(st, b.workspace_id).await?;
    let ids: Vec<Uuid> = arg(a, "ids")?;
    let all = items::children(&st.db, board).await?;
    let mut doomed: Vec<Uuid> = ids.clone();
    for id in &ids {
        let item = crate::mcp::lookup(st, b.workspace_id, user.user_id, *id).await?;
        if item.parent_id != Some(board) {
            return Err(ApiError::BadRequest(format!("{id} isn't on this board")));
        }
    }
    // What hangs from them: a stack's cards, a node's branches, what a frame holds.
    let mut i = 0;
    while i < doomed.len() {
        let me = doomed[i].to_string();
        for c in &all {
            if transit::decode(&c.data)[":parent-object-id"].as_str() == Some(&me) && !doomed.contains(&c.item_id) {
                doomed.push(c.item_id);
            }
        }
        i += 1;
    }
    let mut writes = vec![];
    for id in &doomed {
        let Some(item) = all.iter().find(|c| c.item_id == *id) else { continue };
        let d = transit::decode(&item.data);
        // A card's task item goes with it.
        if let Some(t) = d[":task-ref"][":item-id"].as_str().and_then(|s| Uuid::parse_str(s).ok()) {
            if let Ok(task) = crate::mcp::lookup(st, b.workspace_id, user.user_id, t).await {
                writes.push(ItemWrite { restore: false, item_id: t, parent_id: task.parent_id, item_type: task.item_type, data: task.data, title: task.title, deleted: true });
            }
        }
        writes.push(ItemWrite { restore: false, item_id: *id, parent_id: item.parent_id, item_type: item.item_type.clone(), data: item.data.clone(), title: item.title.clone(), deleted: true });
    }
    items::write(&st.db, &st.hub, b.workspace_id, user.user_id, writes, None).await?;
    Ok(json!({ "ok": true, "deleted": doomed }))
}

// ---------------------------------------------------------------------------
// Images

/// The bytes of an image from a URL or base64 data, stored as an asset in
/// the workspace: its id, type, name, size, natural size and URL.
pub async fn store_image(st: &AppState, user: &CurrentUser, workspace: Uuid, board: Uuid, o: &Value) -> ApiResult<(Uuid, String, String, usize, (u32, u32), String, bool)> {
    let (bytes, name) = if let Some(url) = o["url"].as_str() {
        let (_, bytes) = crate::links::fetch_bytes(url, 20 * 1024 * 1024, st.config.link_allow_private).await?;
        let name = o["file_name"].as_str().map(String::from).unwrap_or_else(|| url.rsplit('/').next().filter(|s| !s.is_empty()).unwrap_or("image").split('?').next().unwrap_or("image").to_string());
        (bytes, name)
    } else if let Some(data) = o["data_base64"].as_str() {
        let data = data.split_once(',').filter(|(h, _)| h.starts_with("data:")).map(|(_, d)| d).unwrap_or(data);
        let bytes = base64::engine::general_purpose::STANDARD.decode(data.trim()).map_err(|e| ApiError::BadRequest(format!("data_base64: {e}")))?;
        (bytes, o["file_name"].as_str().unwrap_or("image").to_string())
    } else {
        return Err(ApiError::BadRequest("an image needs a url or data_base64".into()));
    };
    let natural = agent::image_size(&bytes).ok_or_else(|| ApiError::BadRequest("that isn't a png, jpeg, gif or webp image".into()))?;
    if natural.0 > 8192 || natural.1 > 8192 || natural.0 == 0 || natural.1 == 0 {
        return Err(ApiError::BadRequest("images up to 8192 px a side are supported".into()));
    }
    let mime = match &bytes[..4.min(bytes.len())] {
        [0x89, b'P', b'N', b'G'] => "image/png",
        [0xff, 0xd8, ..] => "image/jpeg",
        [b'G', b'I', b'F', _] => "image/gif",
        _ => "image/webp",
    };
    let ext = mime.trim_start_matches("image/");
    let name = if name.contains('.') { name } else { format!("{name}.{ext}") };
    let asset = crate::assets::store(st, user, workspace, Some(board), mime, &name, &bytes).await?;
    let url = format!("{}/assets/{asset}", st.config.public_url);
    Ok((asset, mime.to_string(), name, bytes.len(), natural, url, agent::has_alpha(&bytes, mime)))
}

// ---------------------------------------------------------------------------
// Docs, folders

async fn parent_or_section(st: &AppState, w: Uuid, a: &Value) -> ApiResult<Uuid> {
    Ok(match opt_arg::<Uuid>(a, "parent_id")? {
        Some(p) => p,
        None => sqlx::query_scalar("SELECT item_id FROM items WHERE workspace_id = $1 AND item_type = 'section' ORDER BY created LIMIT 1")
            .bind(w)
            .fetch_one(&st.db)
            .await?,
    })
}

const DOC_TAGS: &[&str] = &["p", "h1", "h2", "h3", "ul", "ol", "checklist", "code-block", "callout", "quote", "togglelist"];

/// The blocks `blocks` (an agent's specs) make, in the editor's shape (without
/// their sort keys).
fn doc_blocks(blocks: &Value) -> ApiResult<Vec<(Uuid, Value)>> {
    let mut out = vec![];
    for spec in blocks.as_array().cloned().unwrap_or_default() {
        let c = agent::content_of(&json!([spec]), DOC_TAGS)?;
        let (k, b) = c.as_object().and_then(|o| o.iter().next().map(|(k, v)| (k.clone(), v.clone()))).unwrap();
        out.push((Uuid::parse_str(&k).unwrap_or_else(|_| Uuid::new_v4()), b));
    }
    Ok(out)
}

/// The writes of `blocks` as items of doc `file`, with sort keys between
/// `before` and `after`.
fn block_writes(file: Uuid, blocks: &[(Uuid, Value)], before: Option<&str>, after: Option<&str>) -> Vec<ItemWrite> {
    let keys = doc::keys_between(before, after, blocks.len());
    blocks.iter().zip(keys).map(|((id, b), k)| doc::block_write(file, *id, &doc::block_data(b, &k), false)).collect()
}

/// The sort key of the empty paragraph a doc ends with.
const TAIL_IDX: &str = "1/srv1/";

fn tail_write(file: Uuid) -> ItemWrite {
    doc::block_write(file, Uuid::new_v4(), &doc::block_data(&json!({ ":tag": ":p", ":content": [] }), TAIL_IDX), false)
}

async fn create_doc(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let w: Uuid = arg(a, "workspace_id")?;
    ws::require(&st.db, w, user, Role::Member).await?;
    billing::check_writable(st, w).await?;
    let title: String = arg(a, "title")?;
    let parent = match opt_arg::<Uuid>(a, "parent_id")? {
        Some(p) => crate::mcp::lookup(st, w, user.user_id, p).await?.item_id,
        None => parent_or_section(st, w, &json!({})).await?,
    };
    let blocks = doc_blocks(a.get("blocks").unwrap_or(&json!([])))?;
    let id = Uuid::new_v4();
    let mut data = json!({ ":file-type": ":page", ":order": next_order(st, parent).await? });
    doc::set_title(&mut data, &title);
    // The doc is its file and a block item for each block, and ends with an empty paragraph.
    let mut writes = vec![ItemWrite { restore: false, item_id: id, parent_id: Some(parent), item_type: "file".into(),
        data: transit::encode(&data), title: title.clone(), deleted: false }];
    writes.extend(block_writes(id, &blocks, None, Some(TAIL_IDX)));
    writes.push(tail_write(id));
    items::write(&st.db, &st.hub, w, user.user_id, writes, None).await?;
    Ok(json!({ "id": id, "title": title }))
}

/// The blocks of a doc as an agent reads them: the title (with the doc's id),
/// then each block.
fn doc_blocks_json(file: Uuid, title: &str, blocks: &[doc::DocBlock]) -> Vec<Value> {
    let mut out = vec![json!({ "id": file, "tag": "title", "text": title })];
    for b in blocks {
        let mut o = json!({ "id": b.id, "tag": b.tag.trim_start_matches(':'), "text": b.text });
        if !b.data[":checked?"].is_null() {
            o["checked"] = b.data[":checked?"].clone();
        }
        out.push(o);
    }
    out
}

/// The title and the blocks of doc `item` (its data `d`).
async fn read_doc(st: &AppState, item: &Item, d: &Value) -> ApiResult<(String, Vec<doc::DocBlock>)> {
    Ok((doc::title_of(d), doc::blocks_of(&items::children(&st.db, item.item_id).await?)))
}

async fn get_doc(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let id: Uuid = arg(a, "doc_id")?;
    let item = item_for(st, user, id, Role::Viewer).await?;
    let d = transit::decode(&item.data);
    if d[":file-type"].as_str() != Some(":page") {
        return Err(ApiError::BadRequest("that isn't a doc".into()));
    }
    let (title, blocks) = read_doc(st, &item, &d).await?;
    Ok(json!({ "id": id, "title": title, "blocks": doc_blocks_json(id, &title, &blocks) }))
}

async fn update_doc(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let id: Uuid = arg(a, "doc_id")?;
    let item = item_for(st, user, id, Role::Member).await?;
    billing::check_writable(st, item.workspace_id).await?;
    let mut d = transit::decode(&item.data);
    if d[":file-type"].as_str() != Some(":page") {
        return Err(ApiError::BadRequest("that isn't a doc".into()));
    }
    let (old_title, existing) = read_doc(st, &item, &d).await?;
    let title = opt_arg::<String>(a, "title")?.unwrap_or(old_title);
    let append = opt_arg::<bool>(a, "append")?.unwrap_or(false);
    let new_blocks = a.get("blocks").filter(|b| !b.is_null()).map(doc_blocks).transpose()?;
    let replace = new_blocks.is_some() && !append;
    let mut writes: Vec<ItemWrite> = vec![];
    if replace {
        for i in items::children(&st.db, id).await?.into_iter().filter(|i| i.item_type == "block") {
            writes.push(ItemWrite { restore: false, item_id: i.item_id, parent_id: i.parent_id, item_type: i.item_type, data: i.data, title: String::new(), deleted: true });
        }
    }
    if let Some(blocks) = new_blocks {
        if replace {
            writes.extend(block_writes(id, &blocks, None, Some(TAIL_IDX)));
            writes.push(tail_write(id));
        } else {
            // New blocks go before the trailing empty paragraph, which stays the last.
            let tail = existing.last().filter(|b| b.text.is_empty());
            let body = &existing[..existing.len() - usize::from(tail.is_some())];
            writes.extend(block_writes(id, &blocks, body.last().map(|b| b.idx.as_str()), tail.map(|b| b.idx.as_str()).or(Some(TAIL_IDX))));
            if tail.is_none() {
                writes.push(tail_write(id));
            }
        }
    }
    doc::set_title(&mut d, &title);
    writes.push(ItemWrite { restore: false, item_id: id, parent_id: item.parent_id, item_type: item.item_type, data: transit::encode(&d), title: title.clone(), deleted: false });
    items::write(&st.db, &st.hub, item.workspace_id, user.user_id, writes, None).await?;
    let blocks = doc::blocks_of(&items::children(&st.db, id).await?);
    Ok(json!({ "ok": true, "blocks": blocks.len() + 1 }))
}

// ---------------------------------------------------------------------------
// Comments

fn comment_content(text: &str) -> Value {
    json!(text.split('\n').map(|l| if l.is_empty() { json!([":p"]) } else { json!([":p", agent::text_value(l)]) }).collect::<Vec<_>>())
}

fn comment_text(content: &Value) -> String {
    content.as_array().map(|ps| ps.iter().map(|p| p.as_array().map(|n| n.iter().skip(1).map(|x| x.as_str().map(String::from).or_else(|| x["#str"].as_str().map(String::from)).unwrap_or_default()).collect::<String>()).unwrap_or_default()).collect::<Vec<_>>().join("\n")).unwrap_or_default()
}

async fn comment_item(st: &AppState, user: &CurrentUser, id: Uuid, min: Role) -> ApiResult<Item> {
    let item = item_for(st, user, id, min).await?;
    if item.item_type != "comment" {
        return Err(ApiError::BadRequest("that isn't a comment".into()));
    }
    Ok(item)
}

async fn write_one(st: &AppState, user: &CurrentUser, item: &Item, d: &Value, deleted: bool) -> ApiResult<()> {
    items::write(&st.db, &st.hub, item.workspace_id, user.user_id, vec![ItemWrite { restore: false, item_id: item.item_id, parent_id: item.parent_id,
        item_type: item.item_type.clone(), data: transit::encode(d), title: item.title.clone(), deleted }], None).await?;
    Ok(())
}

async fn add_comment(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let board: Uuid = arg(a, "board_id")?;
    let b = item_for(st, user, board, Role::Member).await?;
    billing::check_writable(st, b.workspace_id).await?;
    let text: String = arg(a, "text")?;
    let mut d = json!({ ":content": comment_content(&text), ":draft-content": null, ":published": agent::now_value(), ":user-id": user.user_id });
    if let Some(thread) = opt_arg::<Uuid>(a, "thread_id")? {
        let root = crate::mcp::lookup(st, b.workspace_id, user.user_id, thread).await?;
        if root.item_type != "comment" || root.parent_id != Some(board) {
            return Err(ApiError::BadRequest("thread_id is the first comment of a thread on this board".into()));
        }
        d[":attached-to-id"] = json!(thread);
    } else if let Some(obj) = opt_arg::<Uuid>(a, "object_id")? {
        let o = crate::mcp::lookup(st, b.workspace_id, user.user_id, obj).await?;
        if o.parent_id != Some(board) || o.item_type != "object" {
            return Err(ApiError::BadRequest("object_id isn't an object of this board".into()));
        }
        d[":attached-to-id"] = json!(obj);
        d[":rpos"] = Value::Null;
    } else {
        d[":pos"] = json!({ ":x": a["x"].as_f64().unwrap_or(0.0), ":y": a["y"].as_f64().unwrap_or(0.0) });
    }
    let id = Uuid::new_v4();
    items::write(&st.db, &st.hub, b.workspace_id, user.user_id, vec![ItemWrite { restore: false, item_id: id, parent_id: Some(board), item_type: "comment".into(),
        data: transit::encode(&d), title: String::new(), deleted: false }], None).await?;
    Ok(json!({ "id": id }))
}

fn reactions_json(d: &Value) -> Value {
    let mut out = vec![];
    if let Some(m) = d[":reactions"][":user-reactions"].as_object() {
        let mut counts: std::collections::BTreeMap<String, Vec<String>> = Default::default();
        for (u, set) in m {
            let emojis = set["#set"].as_array().cloned().unwrap_or_default();
            for e in emojis {
                if let Some(e) = e.as_str() {
                    counts.entry(e.to_string()).or_default().push(u.clone());
                }
            }
        }
        for (e, users) in counts {
            out.push(json!({ "emoji": e, "count": users.len(), "users": users }));
        }
    }
    json!(out)
}

async fn list_comments(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let board: Uuid = arg(a, "board_id")?;
    item_for(st, user, board, Role::Viewer).await?;
    let all: Vec<Item> = items::children(&st.db, board).await?.into_iter().filter(|i| i.item_type == "comment").collect();
    let decoded: Vec<(Item, Value)> = all.into_iter().map(|i| { let d = transit::decode(&i.data); (i, d) }).collect();
    let ids: Vec<String> = decoded.iter().map(|(i, _)| i.item_id.to_string()).collect();
    let one = |i: &Item, d: &Value| json!({ "id": i.item_id, "text": comment_text(&d[":content"]), "user_id": d[":user-id"],
                                             "published": d[":published"]["#DateTime"], "reactions": reactions_json(d) });
    let mut threads = vec![];
    for (i, d) in &decoded {
        let attached = d[":attached-to-id"].as_str();
        if attached.is_some_and(|a| ids.contains(&a.to_string())) {
            continue;
        }
        let mut t = one(i, d);
        t["object_id"] = d[":attached-to-id"].clone();
        if !d[":pos"].is_null() {
            t["pos"] = json!({ "x": d[":pos"][":x"], "y": d[":pos"][":y"] });
        }
        t["resolved"] = json!(!d[":resolved"].is_null());
        let me = i.item_id.to_string();
        let mut replies: Vec<&(Item, Value)> = decoded.iter().filter(|(_, rd)| rd[":attached-to-id"].as_str() == Some(&me)).collect();
        replies.sort_by(|x, y| x.1[":published"]["#DateTime"].as_str().cmp(&y.1[":published"]["#DateTime"].as_str()));
        t["replies"] = json!(replies.iter().map(|(ri, rd)| one(ri, rd)).collect::<Vec<_>>());
        threads.push(t);
    }
    Ok(json!({ "threads": threads }))
}

async fn resolve_thread(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let id: Uuid = arg(a, "comment_id")?;
    let item = comment_item(st, user, id, Role::Member).await?;
    let mut d = transit::decode(&item.data);
    if opt_arg::<bool>(a, "resolved")?.unwrap_or(true) {
        d[":resolved"] = agent::now_value();
    } else {
        d.as_object_mut().map(|m| m.remove(":resolved"));
    }
    write_one(st, user, &item, &d, false).await?;
    Ok(json!({ "ok": true }))
}

async fn react(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let id: Uuid = arg(a, "comment_id")?;
    let emoji: String = arg(a, "emoji")?;
    let add = opt_arg::<bool>(a, "add")?.unwrap_or(true);
    let item = comment_item(st, user, id, Role::Member).await?;
    let mut d = transit::decode(&item.data);
    let me = user.user_id.to_string();
    let mut mine: Vec<Value> = d[":reactions"][":user-reactions"][&me]["#set"].as_array().cloned().unwrap_or_default();
    mine.retain(|e| e.as_str() != Some(&emoji));
    if add {
        mine.push(json!(emoji));
    }
    if mine.is_empty() {
        if let Some(m) = d[":reactions"][":user-reactions"].as_object_mut() {
            m.remove(&me);
        }
    } else {
        d[":reactions"][":user-reactions"][&me] = json!({ "#set": mine });
    }
    let any = d[":reactions"][":user-reactions"].as_object().is_some_and(|m| m.values().any(|s| s["#set"].as_array().is_some_and(|a| a.iter().any(|e| e.as_str() == Some(&emoji)))));
    if any {
        if d[":reactions"][":reacted-at"][&emoji].is_null() {
            d[":reactions"][":reacted-at"][&emoji] = agent::now_value();
        }
    } else if let Some(m) = d[":reactions"][":reacted-at"].as_object_mut() {
        m.remove(&emoji);
    }
    write_one(st, user, &item, &d, false).await?;
    Ok(json!({ "reactions": reactions_json(&d) }))
}

async fn delete_comment(st: &AppState, user: &CurrentUser, a: &Value) -> ApiResult<Value> {
    let id: Uuid = arg(a, "comment_id")?;
    let item = comment_item(st, user, id, Role::Member).await?;
    let me = id.to_string();
    let mut writes = vec![ItemWrite { restore: false, item_id: id, parent_id: item.parent_id, item_type: "comment".into(), data: item.data.clone(), title: item.title.clone(), deleted: true }];
    for r in items::children(&st.db, item.parent_id.unwrap_or(id)).await? {
        if r.item_type == "comment" && transit::decode(&r.data)[":attached-to-id"].as_str() == Some(&me) {
            writes.push(ItemWrite { restore: false, item_id: r.item_id, parent_id: r.parent_id, item_type: "comment".into(), data: r.data, title: r.title, deleted: true });
        }
    }
    items::write(&st.db, &st.hub, item.workspace_id, user.user_id, writes, None).await?;
    Ok(json!({ "ok": true }))
}

// ---------------------------------------------------------------------------
// Copies and templates

/// Copies `root` and everything under it into `parent`, with new ids (every
/// reference to an item inside the copy follows). `edit` changes the copy's root data.
async fn copy_tree(st: &AppState, user: &CurrentUser, root: &Item, parent: Uuid, title: Option<&str>, template: Option<bool>) -> ApiResult<Uuid> {
    let mut all = vec![root.clone()];
    let mut i = 0;
    while i < all.len() {
        let kids = items::children(&st.db, all[i].item_id).await?;
        all.extend(kids);
        i += 1;
    }
    let map: HashMap<Uuid, Uuid> = all.iter().map(|i| (i.item_id, Uuid::new_v4())).collect();
    let mut writes = vec![];
    for it in &all {
        let remapped = transit::remap_str(&it.data, &map);
        let is_root = it.item_id == root.item_id;
        let mut data = remapped;
        let mut item_title = it.title.clone();
        if is_root {
            let mut d = transit::decode(&data);
            if let Some(t) = title {
                let key = if it.item_type == "file" { ":title" } else { ":name" };
                d[key] = json!(t);
                item_title = t.to_string();
            }
            match template {
                Some(true) => d[":template?"] = json!(true),
                Some(false) => {
                    d.as_object_mut().map(|m| m.remove(":template?"));
                }
                None => {}
            }
            d.as_object_mut().map(|m| m.remove(":password"));
            d[":order"] = next_order(st, parent).await?;
            data = transit::encode(&d);
        }
        writes.push(ItemWrite { restore: false, item_id: map[&it.item_id], parent_id: if is_root { Some(parent) } else { it.parent_id.and_then(|p| map.get(&p).copied()) },
            item_type: it.item_type.clone(), data, title: item_title, deleted: false });
    }
    billing::check_object_limit(st, root.workspace_id, &writes).await?;
    // Batches, so a big board is not one huge write.
    for chunk in writes.chunks(500) {
        items::write(&st.db, &st.hub, root.workspace_id, user.user_id, chunk.to_vec(), None).await?;
    }
    Ok(map[&root.item_id])
}

async fn templates_folder(st: &AppState, user: &CurrentUser, w: Uuid) -> ApiResult<Uuid> {
    let section = parent_or_section(st, w, &json!({})).await?;
    for f in items::children(&st.db, section).await? {
        if f.item_type == "folder" && transit::decode(&f.data)[":templates-folder?"].as_bool() == Some(true) {
            return Ok(f.item_id);
        }
    }
    let id = Uuid::new_v4();
    let data = json!({ ":name": "Templates", ":templates-folder?": true, ":order": next_order(st, section).await? });
    items::write(&st.db, &st.hub, w, user.user_id, vec![ItemWrite { restore: false, item_id: id, parent_id: Some(section), item_type: "folder".into(),
        data: transit::encode(&data), title: "Templates".into(), deleted: false }], None).await?;
    Ok(id)
}

// ---------------------------------------------------------------------------

pub async fn call(st: &AppState, user: &CurrentUser, name: &str, a: &Value) -> ApiResult<Option<Value>> {
    Ok(Some(match name {
        "add_objects" => add_objects(st, user, a).await?,
        "update_objects" => update_objects(st, user, a).await?,
        "get_board" => get_board(st, user, a).await?,
        "get_object" => get_object(st, user, a).await?,
        "delete_objects" => delete_objects(st, user, a).await?,
        "create_doc" => create_doc(st, user, a).await?,
        "get_doc" => get_doc(st, user, a).await?,
        "update_doc" => update_doc(st, user, a).await?,
        "add_comment" => add_comment(st, user, a).await?,
        "list_comments" => list_comments(st, user, a).await?,
        "resolve_thread" => resolve_thread(st, user, a).await?,
        "react_to_comment" => react(st, user, a).await?,
        "delete_comment" => delete_comment(st, user, a).await?,
        "voting_start" | "voting_vote" | "voting_end" | "voting_results" => {
            let board: Uuid = arg(a, "board_id")?;
            let action = match name { "voting_start" => "voting.start", "voting_vote" => "voting.vote", "voting_end" => "voting.end", _ => "voting.get" };
            let mut p = json!({ "board-id": board });
            for (k, key) in [("votes_per_person", "votes-per-person"), ("duration_seconds", "duration-seconds"), ("object_id", "object-id")] {
                if !a[k].is_null() {
                    p[key] = a[k].clone();
                }
            }
            if name == "voting_vote" {
                p["delta"] = a["delta"].clone();
                if p["delta"].is_null() {
                    p["delta"] = json!(1);
                }
            }
            crate::voting::call(st, user, action, &p).await?
        }
        "copy_item" => {
            let id: Uuid = arg(a, "item_id")?;
            let item = item_for(st, user, id, Role::Member).await?;
            billing::check_writable(st, item.workspace_id).await?;
            let parent = match opt_arg::<Uuid>(a, "parent_id")? {
                Some(p) => {
                    let pi = item_for(st, user, p, Role::Member).await?;
                    if pi.workspace_id != item.workspace_id {
                        return Err(ApiError::BadRequest("can't copy between workspaces".into()));
                    }
                    p
                }
                None => parent_or_section(st, item.workspace_id, &json!({})).await?,
            };
            let title = opt_arg::<String>(a, "title")?;
            let copy = copy_tree(st, user, &item, parent, title.as_deref(), None).await?;
            json!({ "id": copy })
        }
        "save_as_template" => {
            let id: Uuid = arg(a, "board_id")?;
            let item = item_for(st, user, id, Role::Member).await?;
            if transit::decode(&item.data)[":file-type"].as_str() != Some(":board") {
                return Err(ApiError::BadRequest("only boards can be templates".into()));
            }
            billing::check_writable(st, item.workspace_id).await?;
            let folder = templates_folder(st, user, item.workspace_id).await?;
            let copy = copy_tree(st, user, &item, folder, None, Some(true)).await?;
            json!({ "id": copy, "folder_id": folder })
        }
        "list_templates" => {
            let w: Uuid = arg(a, "workspace_id")?;
            ws::require(&st.db, w, user, Role::Viewer).await?;
            let rows: Vec<Item> = sqlx::query_as(
                "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
                 FROM items WHERE workspace_id = $1 AND item_type = 'file' AND deleted IS NULL AND data LIKE '%template?%' ORDER BY title",
            )
            .bind(w)
            .fetch_all(&st.db)
            .await?;
            let hidden = crate::teams::hidden_items(&st.db, w, user.user_id).await?;
            let rows: Vec<Item> = rows.into_iter().filter(|i| !hidden.contains(&i.item_id)).collect();
            json!(rows.iter().filter(|i| transit::decode(&i.data)[":template?"].as_bool() == Some(true)).map(|i| json!({ "id": i.item_id, "title": i.title })).collect::<Vec<_>>())
        }
        "create_from_template" => {
            let id: Uuid = arg(a, "template_id")?;
            let item = item_for(st, user, id, Role::Member).await?;
            if transit::decode(&item.data)[":template?"].as_bool() != Some(true) {
                return Err(ApiError::BadRequest("that isn't a template".into()));
            }
            billing::check_writable(st, item.workspace_id).await?;
            let parent = match opt_arg::<Uuid>(a, "parent_id")? {
                Some(p) => crate::mcp::lookup(st, item.workspace_id, user.user_id, p).await?.item_id,
                None => parent_or_section(st, item.workspace_id, &json!({})).await?,
            };
            let title = opt_arg::<String>(a, "title")?;
            let copy = copy_tree(st, user, &item, parent, title.as_deref(), Some(false)).await?;
            json!({ "id": copy })
        }
        "share_item" => {
            let mut p = json!({ "item-id": a["item_id"] });
            if !a["email"].is_null() {
                p["email"] = a["email"].clone();
            }
            if !a["team_id"].is_null() {
                p["team-id"] = a["team_id"].clone();
            }
            p["role"] = a.get("role").cloned().unwrap_or(json!("viewer"));
            if a["email"].is_null() && a["team_id"].is_null() {
                // Anyone with the link: the item's public access.
                let access = match p["role"].as_str() { Some("editor" | "member") => "readwrite", Some("commenter") => "comment", _ => "view" };
                crate::sharing::call(st, user, "items.set-public-access", &json!({ "item-id": a["item_id"], "access": access })).await?;
                crate::sharing::call(st, user, "items.get-public-access", &json!({ "item-id": a["item_id"] })).await?
            } else {
                crate::sharing::call(st, user, "items.share", &p).await?
            }
        }
        "list_shares" => crate::sharing::call(st, user, "items.list-shares", &json!({ "item-id": a["item_id"] })).await?,
        "unshare_item" => crate::sharing::call(st, user, "items.unshare", &json!({ "share-id": a["share_id"] })).await?,
        _ => return Ok(None),
    }))
}

/// Folders and boards for create_*: a tabbed folder is a :multipage item.
pub fn tabbed_folder(title: &str) -> (&'static str, Value) {
    ("multipage", json!({ ":name": title }))
}
