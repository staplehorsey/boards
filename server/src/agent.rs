//! What an AI agent can put on a board through MCP (`mcp.rs`): every kind of
//! object the client draws, written in the shape the client writes it (the
//! `new-object-data` of each tool in `src/cljs`), so a board an agent builds
//! renders, lays out and edits like one a person drew.
//!
//! Objects are described by plain JSON (`type`, `x`, `y`, `text`, ...). An
//! object may be given a `ref`, a name later objects in the same call (and
//! connectors) use for it. Rich text is `text` (paragraphs), or `blocks`
//! (paragraphs, lists, checklists, and in docs headings and code) of `runs`
//! (bold, italic, underline, strike, code, highlight, links).

use std::collections::HashMap;

use serde_json::{json, Map, Value};
use uuid::Uuid;

use crate::error::{ApiError, ApiResult};
use crate::items::{self, Item, ItemWrite};
use crate::transit;

const B36: &[u8] = b"0123456789abcdefghijklmnopqrstuvwxyz";

/// A sort key for position `i` (the `:idx` of a block, the keys of a title's
/// characters): two base-36 digits, so up to 1260 in order.
pub fn idx_key(i: usize) -> String {
    format!("{}{}", B36[(i / 36 + 1) % 36] as char, B36[i % 36] as char)
}

/// `s` as a transit string value that stays text: one that looks like a
/// keyword or a UUID is wrapped (`{"#str": s}`).
pub fn text_value(s: &str) -> Value {
    if s.starts_with([':', '~', '^', '`']) || (s.len() == 36 && Uuid::parse_str(s).is_ok()) {
        json!({ "#str": s })
    } else {
        json!(s)
    }
}

pub fn kw(s: &str) -> String {
    format!(":{}", s.trim_start_matches(':'))
}

fn num(v: &Value, key: &str) -> Option<f64> {
    v.get(key).and_then(Value::as_f64)
}

fn str_of<'a>(v: &'a Value, key: &str) -> Option<&'a str> {
    v.get(key).and_then(Value::as_str).filter(|s| !s.is_empty())
}

pub fn now_value() -> Value {
    json!({ "#DateTime": chrono::Utc::now().format("%Y-%m-%dT%H:%M:%S%.3fZ").to_string() })
}

// ---------------------------------------------------------------------------
// Rich text

/// One run of text with its marks: a string, or `{text, bold, italic,
/// underline, strike, code, highlight, href}`.
fn run_node(r: &Value) -> Value {
    let text = match r {
        Value::String(s) => return text_value(s),
        other => other["text"].as_str().unwrap_or_default().to_string(),
    };
    let mut node = text_value(&text);
    for (flag, tag) in [("code", ":code"), ("highlight", ":highlight"), ("strike", ":s"), ("underline", ":u"), ("italic", ":i"), ("bold", ":b")] {
        if r[flag].as_bool() == Some(true) {
            node = json!([tag, node]);
        }
    }
    if let Some(href) = r["href"].as_str() {
        node = json!([":a", { ":href": href, ":enrich-status": ":enriched" }, node]);
    }
    node
}

/// The block tags an object's text may have, and a doc's.
const OBJECT_TAGS: &[&str] = &["p", "ul", "ol", "checklist"];

fn block_of(spec: &Value, i: usize, allowed: &[&str]) -> ApiResult<(String, Value)> {
    let (tag, content, checked) = match spec {
        Value::String(s) => ("p".to_string(), if s.is_empty() { vec![] } else { vec![text_value(s)] }, None),
        Value::Object(_) => {
            let tag = str_of(spec, "tag").unwrap_or("p").trim_start_matches(':').to_string();
            let content: Vec<Value> = if let Some(runs) = spec["runs"].as_array() {
                runs.iter().map(run_node).collect()
            } else {
                match spec["text"].as_str() {
                    Some(t) if !t.is_empty() => vec![text_value(t)],
                    _ => vec![],
                }
            };
            (tag, content, spec["checked"].as_bool())
        }
        _ => return Err(ApiError::BadRequest("a block is a string or {tag, text | runs}".into())),
    };
    if !allowed.contains(&tag.as_str()) {
        return Err(ApiError::BadRequest(format!("a block can't be {tag} here (one of {})", allowed.join(", "))));
    }
    let mut b = json!({ ":tag": kw(&tag), ":idx": idx_key(i), ":content": content });
    if tag == "checklist" {
        b[":checked?"] = json!(checked.unwrap_or(false));
    }
    Ok((Uuid::new_v4().to_string(), b))
}

/// The `:content` of an object (or a doc): from a string (paragraphs), or an
/// array of blocks; none gives one empty paragraph.
pub fn content_of(v: &Value, allowed: &[&str]) -> ApiResult<Value> {
    let specs: Vec<Value> = match v {
        Value::Null => vec![json!("")],
        Value::String(s) => s.split('\n').map(|l| json!(l)).collect(),
        Value::Array(a) if !a.is_empty() => a.clone(),
        Value::Array(_) => vec![json!("")],
        other => vec![other.clone()],
    };
    let mut m = Map::new();
    for (i, s) in specs.iter().enumerate() {
        let (id, b) = block_of(s, i, allowed)?;
        m.insert(id, b);
    }
    Ok(Value::Object(m))
}

/// The content an object spec gives: `blocks`, else `text`.
fn object_content(o: &Value) -> ApiResult<Value> {
    if !o["blocks"].is_null() {
        content_of(&o["blocks"], OBJECT_TAGS)
    } else {
        content_of(&o["text"], OBJECT_TAGS)
    }
}

/// The plain text of a content map, a line per block.
pub fn text_of(content: &Value) -> String {
    let mut blocks: Vec<(String, String)> = content
        .as_object()
        .map(|m| {
            m.values()
                .map(|b| {
                    let idx = b[":idx"].as_str().unwrap_or_default().to_string();
                    let text = b[":content"].as_array().map(|c| c.iter().map(run_text).collect::<String>()).unwrap_or_default();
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
        Value::Object(o) if o.len() == 1 && o.contains_key("#str") => o["#str"].as_str().unwrap_or_default().to_string(),
        Value::Array(a) => a.iter().skip(1).map(run_text).collect(),
        Value::Object(_) => String::new(),
        _ => String::new(),
    }
}

// ---------------------------------------------------------------------------
// Objects

/// Where an object may be and how big: the rect of an object already on the
/// board or just made.
#[derive(Clone, Debug)]
pub struct Placed {
    pub kind: String,
    pub rect: (f64, f64, f64, f64),
    pub data: Value,
}

pub struct Ctx {
    pub board: Item,
    pub user: Uuid,
    pub workspace: Uuid,
    pub order: i64,
    /// Name → id of the objects made in this call, and the ones on the board.
    pub refs: HashMap<String, Uuid>,
    pub placed: HashMap<Uuid, Placed>,
    /// Items made along with the objects (task items, the task container).
    pub extra: Vec<ItemWrite>,
    pub task_container: Option<Uuid>,
    pub task_order: i64,
    pub board_data_changed: Option<Value>,
    pub allow_private_links: bool,
}

impl Ctx {
    pub fn resolve(&self, v: &Value) -> ApiResult<Uuid> {
        let s = v.as_str().ok_or_else(|| ApiError::BadRequest("expected an object id or ref".into()))?;
        if let Some(id) = self.refs.get(s) {
            return Ok(*id);
        }
        Uuid::parse_str(s).map_err(|_| ApiError::BadRequest(format!("no object called {s}")))
    }

    fn next_order(&mut self) -> i64 {
        self.order += 1;
        self.order
    }
}

fn rect_json(x: f64, y: f64, w: f64, h: f64) -> Value {
    json!({ ":x": x, ":y": y, ":width": w, ":height": h })
}

fn rect_of(d: &Value) -> (f64, f64, f64, f64) {
    let r = &d[":rect"];
    (r[":x"].as_f64().unwrap_or(0.0), r[":y"].as_f64().unwrap_or(0.0), r[":width"].as_f64().unwrap_or(0.0), r[":height"].as_f64().unwrap_or(0.0))
}

fn color_of(o: &Value, default: &str) -> String {
    kw(str_of(o, "color").unwrap_or(default))
}

pub struct Made {
    pub id: Uuid,
    pub data: Value,
}

fn base(o: &Value, ctx: &mut Ctx, kind: &str, object_type: &str, w: f64, h: f64) -> Value {
    let order = ctx.next_order();
    let mut d = json!({
        ":object-type": kw(object_type),
        ":rect": rect_json(num(o, "x").unwrap_or(0.0), num(o, "y").unwrap_or(0.0), num(o, "width").unwrap_or(w), num(o, "height").unwrap_or(h)),
        ":order": [order],
        ":v": 91,
    });
    let _ = kind;
    if let Some(p) = o.get("parent").filter(|p| !p.is_null()) {
        if let Ok(id) = ctx.resolve(p) {
            d[":parent-object-id"] = json!(id);
        }
    }
    d
}

/// The sizes new shapes take. Original: Tsf.
fn shape_size(shape: &str) -> (f64, f64) {
    match shape {
        "left-brace" => (240.0, 168.0),
        "trapezoid" => (240.0, 96.0),
        "triangle" => (192.0, 144.0),
        "flipped-parallelogram" | "parallelogram" => (240.0, 96.0),
        "cloud" | "star" => (240.0, 168.0),
        "hexagon" => (192.0, 168.0),
        "diamond" => (192.0, 144.0),
        "cylinder" => (192.0, 120.0),
        "ellipse" => (144.0, 144.0),
        _ => (192.0, 96.0),
    }
}

const SHAPES: &[&str] = &[
    "rect", "pill", "ellipse", "diamond", "parallelogram", "flipped-parallelogram", "trapezoid", "triangle", "hexagon", "cylinder",
    "sd-actor", "code", "annotation", "divider", "cross", "left-brace", "cloud", "star", "table",
];

fn shape_name(s: &str) -> ApiResult<String> {
    let s = s.trim_start_matches(':').replace('_', "-");
    let s = match s.as_str() {
        "rectangle" | "square" | "box" => "rect",
        "rounded" | "rounded-rectangle" => "pill",
        "oval" | "circle" => "ellipse",
        other => other,
    };
    if SHAPES.contains(&s) {
        Ok(s.to_string())
    } else {
        Err(ApiError::BadRequest(format!("shape is one of {}", SHAPES.join(", "))))
    }
}

const FRAME_TYPES: &[&str] = &["plain", "desktop", "iphone-14", "iphone-x", "iphone-8", "android", "android-tablet", "ipad", "apple-watch"];

fn frame_size(t: &str) -> (f64, f64) {
    match t {
        "desktop" => (1080.0, 960.0),
        "iphone-14" => (432.0, 892.0),
        "iphone-x" => (424.0, 860.0),
        "iphone-8" => (424.0, 888.0),
        "ipad" => (880.0, 1248.0),
        "android" => (400.0, 832.0),
        "android-tablet" => (864.0, 1284.0),
        "apple-watch" => (240.0, 432.0),
        _ => (960.0, 600.0),
    }
}

/// The colors level-1 branches of a mind map take in turn. Original: c5f.
const BRANCH_COLORS: &[&str] =
    &["purple", "blue", "green", "orange", "yellow", "red", "dark-purple", "whimsy-blue", "dark-green", "brown", "pale-red", "default", "silver", "light-gray"];

/// The card sizes (width, height) in a stack by size. Original: MUc.
fn card_height_in_stack(size: &str) -> f64 {
    match size {
        "xs" => 44.0,
        "s" => 48.0,
        "l0" => 228.0,
        _ => 108.0,
    }
}

/// A card's own height, by size. Original: Mrf with the paddings.
fn card_height(size: &str) -> f64 {
    let (top, lines, line, bottom) = match size {
        "xs" => (4.0, 1.0, 16.0, 24.0),
        "s" => (4.0, 1.0, 20.0, 24.0),
        "l0" => (13.0, 6.0, 28.0, 47.0),
        _ => (5.0, 3.0, 24.0, 31.0),
    };
    top + lines * line + bottom
}

pub fn base58(bytes: &[u8]) -> String {
    const ALPHABET: &[u8] = b"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    let zeros = bytes.iter().take_while(|b| **b == 0).count();
    let mut digits: Vec<u8> = vec![];
    for &b in bytes {
        let mut carry = b as u32;
        for d in digits.iter_mut() {
            carry += (*d as u32) << 8;
            *d = (carry % 58) as u8;
            carry /= 58;
        }
        while carry > 0 {
            digits.push((carry % 58) as u8);
            carry /= 58;
        }
    }
    let mut out = String::new();
    out.extend(std::iter::repeat(ALPHABET[0] as char).take(zeros));
    out.extend(digits.iter().rev().map(|d| ALPHABET[*d as usize] as char));
    out
}

pub fn short_id(id: Uuid) -> String {
    base58(id.as_bytes())
}

/// The URL segment of an item: its title as words, then its short id.
/// Original: items.model/item-slug.
pub fn item_slug(title: &str, id: Uuid) -> String {
    let t = title.replace('&', " and ").replace('@', " at ").to_lowercase();
    let words: Vec<&str> = t.split(|c: char| !c.is_ascii_alphanumeric()).filter(|w| !w.is_empty()).collect();
    if words.is_empty() {
        short_id(id)
    } else {
        let slug = words.join("-");
        let cut: String = slug.chars().take(64).collect();
        format!("{cut}-{}", short_id(id))
    }
}

fn title_nodes(title: &str) -> Value {
    if title.is_empty() {
        return Value::Null;
    }
    let mut m = Map::new();
    for (i, ch) in title.chars().enumerate() {
        m.insert(idx_key(i), json!(ch.to_string()));
    }
    json!({ "#AVLMap": Value::Object(m) })
}

/// What a card object keeps of its task item. Original: task-ref.
fn task_ref(task: Uuid, container: Uuid, title: &str, color: &str, user: Uuid) -> Value {
    json!({
        ":item-id": task, ":parent-id": container, ":ref-type": ":task",
        ":item-slug": item_slug(title, task), ":title": title, ":card-color": color, ":icon-color": ":silver",
        ":icon-name": ":todo", ":embeddable?": true, ":deleted?": false, ":archived?": false, ":description?": false,
        ":followers": { "#set": [user] }, ":comments": null, ":assigned-to": null, ":completion": null, ":status": {},
        ":updated-from": null, ":stag": null, ":nodes": title_nodes(title), ":created": now_value(),
        ":thumbnail-path": format!("/thumbnail?item-id={}&version-id=", short_id(task)),
    })
}

/// Makes a card: its object and its task item in the board's task container.
fn make_card(o: &Value, ctx: &mut Ctx, stack: Option<(Uuid, &Value)>, index: usize) -> ApiResult<Made> {
    let title = str_of(o, "title").or_else(|| str_of(o, "text")).unwrap_or("").to_string();
    let container = ctx.task_container.ok_or_else(|| ApiError::BadRequest("this board has no task container".into()))?;
    let size = str_of(o, "size").unwrap_or("m").to_string();
    let (size, color) = match &stack {
        Some((_, s)) => (s[":size"].as_str().map(|v| v.trim_start_matches(':').to_string()).unwrap_or_else(|| "m".into()),
                         kw(str_of(o, "color").unwrap_or_else(|| s[":card-color"].as_str().map(|c| c.trim_start_matches(':')).unwrap_or("blue")))),
        None => (size, color_of(o, "blue")),
    };
    let mut d = base(o, ctx, "card", "task", 288.0, card_height(&size));
    d[":autosize"] = json!(true);
    d[":size"] = json!(kw(&size));
    d[":style"] = json!({ ":color": color });
    d[":group-type"] = Value::Null;
    d[":content"] = content_of(&json!(title), OBJECT_TAGS)?;
    let id = Uuid::new_v4();
    if let Some((stack_id, s)) = stack {
        d[":group-type"] = json!(":stack");
        d[":stack-size"] = json!(kw(&size));
        d[":parent-object-id"] = json!(stack_id);
        let sr = rect_of(s);
        let (cw, ch) = (sr.2 - 12.0, card_height_in_stack(&size) );
        let (ax, ay) = (sr.0 + 12.0, sr.1 + 60.0);
        d[":rect"] = rect_json(ax, ay + index as f64 * (ch + 12.0), cw.round(), ch);
    }
    let task = Uuid::new_v4();
    ctx.task_order += 1;
    let task_data = json!({
        ":archived?": false, ":title": title, ":nodes": title_nodes(&title), ":card-color": color,
        ":description?": false, ":follower-ids": { "#set": [ctx.user] }, ":order": [ctx.task_order],
    });
    ctx.extra.push(ItemWrite { item_id: task, parent_id: Some(container), item_type: "task".into(),
                               data: transit::encode(&task_data), title: title.clone(), deleted: false });
    d[":task-ref"] = task_ref(task, container, &title, &color, ctx.user);
    d[":task-container-ref"] = json!({
        ":item-id": container, ":parent-id": ctx.board.item_id, ":title": null, ":nodes": null, ":ref-type": ":task-container",
        ":statuses": null, ":icon-name": null, ":icon-color": ":dark-purple", ":item-slug": short_id(container),
    });
    Ok(Made { id, data: d })
}

/// A mind map node under `parent` (a made or existing node's data), and its children.
#[allow(clippy::too_many_arguments)]
fn make_mind_nodes(
    spec: &Value, ctx: &mut Ctx, parent_id: Uuid, parent: &Value, level: i64, siblings_used: &mut Vec<String>, at: (f64, f64), out: &mut Vec<Made>,
) -> ApiResult<f64> {
    // The next free y for the subtree: nodes stack down the page.
    let mut y = at.1;
    let children: Vec<Value> = spec["children"].as_array().cloned().unwrap_or_default();
    let id = Uuid::new_v4();
    let vertical = parent[":inherited-style"][":layout"].as_str() == Some(":vertical");
    let mut inherited = json!({});
    // What the parent passes down: its inherited style and its own.
    for src in [&parent[":inherited-style"], &parent[":style"]] {
        if let Some(m) = src.as_object() {
            for (k, v) in m {
                if k != ":collapsed?" {
                    inherited[k] = v.clone();
                }
            }
        }
    }
    if level == 1 {
        let color = match str_of(spec, "color") {
            Some(c) => c.to_string(),
            None => {
                let mut best = BRANCH_COLORS[0];
                let mut best_n = usize::MAX;
                for c in BRANCH_COLORS {
                    let n = siblings_used.iter().filter(|u| u == c).count();
                    if n < best_n {
                        best = c;
                        best_n = n;
                    }
                }
                best.to_string()
            }
        };
        siblings_used.push(color.clone());
        inherited[":color"] = json!(kw(&color));
        inherited[":side"] = json!(if vertical { ":bottom" } else { ":right" });
    }
    let order = ctx.next_order();
    let d = json!({
        ":object-type": ":mindmap", ":content": content_of(&spec["text"], OBJECT_TAGS)?, ":autosize": true,
        ":level": level, ":rect": rect_json(at.0, y, 40.0, 72.0), ":inherited-style": inherited,
        ":url": null, ":is-root?": false, ":parent-object-id": parent_id, ":only-block-tag": ":p", ":marks": { "#set": [] },
        ":hitboxes": null, ":ref-item-deps": null, ":style": null, ":v": 91, ":order": [order],
    });
    let this = d.clone();
    out.push(Made { id, data: d });
    let mut used: Vec<String> = vec![];
    let mut cy = y;
    for c in &children {
        cy = make_mind_nodes(c, ctx, id, &this, level + 1, &mut used, (at.0 + 300.0, cy), out)?;
    }
    y = if children.is_empty() { y + 96.0 } else { cy };
    Ok(y)
}

fn sd(v: &Value, k: &str) -> Value {
    v.get(k).cloned().unwrap_or(Value::Null)
}

/// Where an end of a connector sits on `rect` for a side name or by facing the other end.
fn side_rel(side: Option<&str>, from: (f64, f64, f64, f64), to: (f64, f64, f64, f64), is_from: bool) -> (f64, f64) {
    let (me, other) = if is_from { (from, to) } else { (to, from) };
    let side = match side {
        Some(s) if s != "auto" => s.to_string(),
        _ => {
            let (cx, cy) = (me.0 + me.2 / 2.0, me.1 + me.3 / 2.0);
            let (ox, oy) = (other.0 + other.2 / 2.0, other.1 + other.3 / 2.0);
            let (dx, dy) = (ox - cx, oy - cy);
            if dx.abs() * me.3.max(1.0) >= dy.abs() * me.2.max(1.0) {
                if dx >= 0.0 { "right" } else { "left" }.to_string()
            } else if dy >= 0.0 {
                "bottom".to_string()
            } else {
                "top".to_string()
            }
        }
    };
    match side.as_str() {
        "left" => (0.0, 0.5),
        "top" => (0.5, 0.0),
        "bottom" => (0.5, 1.0),
        "center" => (0.5, 0.5),
        _ => (1.0, 0.5),
    }
}

fn endpoint(o: &Value, key: &str, default: &str) -> Value {
    json!(kw(str_of(o, key).unwrap_or(default)))
}

async fn make_connector(o: &Value, ctx: &mut Ctx, st: &crate::state::AppState) -> ApiResult<Made> {
    let mut d = base(o, ctx, "connector", "connector", 0.0, 0.0);
    d.as_object_mut().unwrap().remove(":rect");
    let label = object_content(o)?;
    d[":connector-type"] = json!(kw(str_of(o, "connector_type").unwrap_or("elbow")));
    d[":to-endpoint"] = endpoint(o, "to_endpoint", "arrow");
    if str_of(o, "from_endpoint").is_some() {
        d[":from-endpoint"] = endpoint(o, "from_endpoint", "none");
    }
    d[":style"] = json!({ ":color": color_of(o, "silver") });
    d[":points"] = json!([]);
    d[":text-rect"] = Value::Null;
    d[":content"] = label;
    d[":hitboxes"] = Value::Null;
    d[":ref-item-deps"] = Value::Null;
    let mut ends: [Option<(Uuid, (f64, f64, f64, f64), String)>; 2] = [None, None];
    for (i, key) in ["from", "to"].iter().enumerate() {
        if o[*key].is_null() {
            continue;
        }
        if let Some(pos) = o[*key].as_object().filter(|m| m.contains_key("x")) {
            let _ = pos;
            continue;
        }
        let id = ctx.resolve(&o[*key])?;
        let p = match ctx.placed.get(&id) {
            Some(p) => p.clone(),
            None => {
                let item = items::get(&st.db, id).await?;
                if item.parent_id != Some(ctx.board.item_id) {
                    return Err(ApiError::BadRequest(format!("{id} isn't on this board")));
                }
                let dd = transit::decode(&item.data);
                let p = Placed { kind: dd[":object-type"].as_str().unwrap_or(":shape").to_string(), rect: rect_of(&dd), data: dd.clone() };
                ctx.placed.insert(id, p.clone());
                p
            }
        };
        ends[i] = Some((id, p.rect, p.kind));
    }
    let mut pos = [(0.0, 0.0), (0.0, 0.0)];
    for (i, key) in ["from", "to"].iter().enumerate() {
        let (side_key, id_key, rel_key, pos_key, type_key) =
            if i == 0 { ("from_side", ":from-id", ":from-rel", ":from-pos", ":from-object-type") } else { ("to_side", ":to-id", ":to-rel", ":to-pos", ":to-object-type") };
        if let Some((id, rect, kind)) = &ends[i] {
            let other = ends[1 - i].as_ref().map(|e| e.1).unwrap_or(*rect);
            let (from_r, to_r) = if i == 0 { (*rect, other) } else { (other, *rect) };
            let (rx, ry) = side_rel(str_of(o, side_key), from_r, to_r, i == 0);
            d[id_key] = json!(id);
            d[rel_key] = json!({ ":rx": rx, ":ry": ry });
            d[type_key] = json!(kind);
            let p = (rect.0 + rx * rect.2, rect.1 + ry * rect.3);
            d[pos_key] = json!({ ":x": p.0, ":y": p.1 });
            pos[i] = p;
        } else if let Some(p) = o[*key].as_object() {
            let (x, y) = (p.get("x").and_then(Value::as_f64).unwrap_or(0.0), p.get("y").and_then(Value::as_f64).unwrap_or(0.0));
            d[pos_key] = json!({ ":x": x, ":y": y });
            pos[i] = (x, y);
        } else {
            return Err(ApiError::BadRequest(format!("a connector needs {key}: an object id or ref, or {{x, y}}")));
        }
    }
    // The client routes the line; the rect is where its ends are.
    let (x0, y0) = (pos[0].0.min(pos[1].0), pos[0].1.min(pos[1].1));
    d[":rect"] = rect_json(x0, y0, (pos[0].0 - pos[1].0).abs(), (pos[0].1 - pos[1].1).abs());
    let id = Uuid::new_v4();
    Ok(Made { id, data: d })
}

/// Reads an image's size from its first bytes (png, gif, jpeg, webp).
pub fn image_size(b: &[u8]) -> Option<(u32, u32)> {
    if b.len() > 24 && &b[..8] == b"\x89PNG\r\n\x1a\n" {
        return Some((u32::from_be_bytes(b[16..20].try_into().ok()?), u32::from_be_bytes(b[20..24].try_into().ok()?)));
    }
    if b.len() > 10 && (&b[..6] == b"GIF87a" || &b[..6] == b"GIF89a") {
        return Some((u16::from_le_bytes([b[6], b[7]]) as u32, u16::from_le_bytes([b[8], b[9]]) as u32));
    }
    if b.len() > 30 && &b[..4] == b"RIFF" && &b[8..12] == b"WEBP" {
        return match &b[12..16] {
            b"VP8 " => Some(((u16::from_le_bytes([b[26], b[27]]) & 0x3fff) as u32, (u16::from_le_bytes([b[28], b[29]]) & 0x3fff) as u32)),
            b"VP8L" => {
                let v = u32::from_le_bytes([b[21], b[22], b[23], b[24]]);
                Some(((v & 0x3fff) + 1, ((v >> 14) & 0x3fff) + 1))
            }
            b"VP8X" => Some((u32::from_le_bytes([b[24], b[25], b[26], 0]) + 1, u32::from_le_bytes([b[27], b[28], b[29], 0]) + 1)),
            _ => None,
        };
    }
    if b.len() > 4 && b[0] == 0xff && b[1] == 0xd8 {
        let mut i = 2;
        while i + 9 < b.len() {
            if b[i] != 0xff {
                i += 1;
                continue;
            }
            let m = b[i + 1];
            if (0xc0..=0xcf).contains(&m) && ![0xc4, 0xc8, 0xcc].contains(&m) {
                return Some((u16::from_be_bytes([b[i + 7], b[i + 8]]) as u32, u16::from_be_bytes([b[i + 5], b[i + 6]]) as u32));
            }
            i += 2 + u16::from_be_bytes([b[i + 2], b[i + 3]]) as usize;
        }
    }
    None
}

/// An image attachment object from bytes already stored as asset `asset`.
pub fn image_object(ctx: &mut Ctx, o: &Value, asset: Uuid, mime: &str, name: &str, size: usize, natural: (u32, u32), url: &str) -> Value {
    let max_w = num(o, "width");
    let (nw, nh) = (natural.0 as f64, natural.1 as f64);
    let scale = max_w.map(|m| (m / nw).min(1.0)).unwrap_or(1.0);
    let (w, h) = (nw * scale, nh * scale);
    let order = ctx.next_order();
    let mut d = json!({
        ":object-type": ":attachment",
        ":attachment": {
            ":attachment-id": asset, ":file-name": name, ":file-size": size, ":mime-type": mime, ":state": ":completed",
            ":metadata": { ":natural-size": { ":width": natural.0, ":height": natural.1 }, ":thumbnail-url": url },
        },
        ":rect": rect_json(num(o, "x").unwrap_or(0.0), num(o, "y").unwrap_or(0.0), w, h),
        ":v": 91, ":order": [order],
        ":size": { ":width": w, ":height": h }, ":text-anchor": null, ":text-rect": null, ":hitboxes": null, ":ref-item-deps": null,
    });
    if let Some(c) = o.get("crop").filter(|c| c.is_object()) {
        d[":crop"] = crop_value(c);
    }
    d
}

/// A crop as the client keeps it: fractions of the picture.
pub fn crop_value(c: &Value) -> Value {
    let f = |k: &str, d: f64| c.get(k).and_then(Value::as_f64).unwrap_or(d).clamp(0.0, 1.0);
    let (x, y) = (f("x", 0.0), f("y", 0.0));
    let (w, h) = (f("width", 1.0 - x).min(1.0 - x).max(0.01), f("height", 1.0 - y).min(1.0 - y).max(0.01));
    json!({ ":x": x, ":y": y, ":width": w, ":height": h })
}

/// What `build` made: the objects (id, data), in order.
pub async fn build(o: &Value, ctx: &mut Ctx, st: &crate::state::AppState, user: &crate::auth::CurrentUser) -> ApiResult<Vec<Made>> {
    let kind = str_of(o, "type").unwrap_or("sticky").to_string();
    let mut out = vec![];
    match kind.as_str() {
        "sticky" => {
            let mut d = base(o, ctx, &kind, "simple-note", 240.0, 240.0);
            d[":content"] = object_content(o)?;
            d[":style"] = json!({ ":color": color_of(o, "yellow"), ":autosize-text?": true, ":show-author?": true, ":font-size": ":l1" });
            d[":autosize"] = json!(true);
            d[":follower-ids"] = json!({ "#set": [ctx.user] });
            d[":hitboxes"] = Value::Null;
            d[":ref-item-deps"] = Value::Null;
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "shape" => {
            let shape = shape_name(str_of(o, "shape").unwrap_or("rect"))?;
            let (w, h) = shape_size(&shape);
            let mut d = base(o, ctx, &kind, "shape", w, h);
            d[":shape-type"] = json!(kw(&shape));
            d[":content"] = object_content(o)?;
            let mut style = json!({ ":color": color_of(o, if shape == "left-brace" { "silver" } else { "white" }), ":deco": kw(str_of(o, "deco").unwrap_or("outline")) });
            if shape == "triangle" {
                style[":vertical-align"] = json!(":bottom");
            }
            d[":style"] = style;
            d[":ideal-size"] = json!({ ":width": w, ":height": h });
            d[":hitboxes"] = Value::Null;
            d[":ref-item-deps"] = Value::Null;
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "text" => {
            let mut d = base(o, ctx, &kind, "text", 0.0, 24.0);
            d[":autosize"] = json!(true);
            d[":content"] = object_content(o)?;
            d[":style"] = json!({ ":color": color_of(o, "default"), ":text-align": kw(str_of(o, "align").unwrap_or("left")) });
            d[":hitboxes"] = Value::Null;
            d[":ref-item-deps"] = Value::Null;
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "section" => {
            let mut d = base(o, ctx, &kind, "frame", 1344.0, 756.0);
            d[":section"] = json!(true);
            d[":frame-type"] = json!(":plain");
            d[":clip-content"] = json!(false);
            d[":style"] = json!({ ":color": color_of(o, "light-gray"), ":deco": ":outline" });
            d[":content"] = object_content(o)?;
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "frame" => {
            let ft = str_of(o, "frame_type").unwrap_or("plain").trim_start_matches(':').replace('_', "-");
            if !FRAME_TYPES.contains(&ft.as_str()) {
                return Err(ApiError::BadRequest(format!("frame_type is one of {}", FRAME_TYPES.join(", "))));
            }
            let (w, h) = frame_size(&ft);
            let mut d = base(o, ctx, &kind, "frame", w, h);
            d[":frame-type"] = json!(kw(&ft));
            if ft != "plain" && ft != "desktop" && ft != "apple-watch" && ft != "android-tablet" {
                d[":status-bar"] = json!(":default");
            }
            d[":content"] = object_content(o)?;
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "mindmap" => {
            let (x, y) = (num(o, "x").unwrap_or(0.0), num(o, "y").unwrap_or(0.0));
            let order = ctx.next_order();
            let layout = if str_of(o, "layout") == Some("vertical") { ":vertical" } else { ":horizontal" };
            let root = json!({
                ":object-type": ":mindmap", ":autosize": true, ":content": content_of(&json!(str_of(o, "text").unwrap_or("Mind map")), OBJECT_TAGS)?,
                ":hitboxes": null, ":inherited-style": { ":deco": ":outline", ":layout": layout, ":lines": ":curvy" },
                ":is-root?": true, ":level": 0, ":ref-item-deps": null, ":style": null, ":url": null, ":v": 91,
                ":rect": rect_json(x, y, 40.0, 72.0), ":order": [order],
            });
            let root_id = Uuid::new_v4();
            let root_copy = root.clone();
            out.push(Made { id: root_id, data: root });
            let mut used = vec![];
            let mut cy = y;
            for c in o["children"].as_array().cloned().unwrap_or_default() {
                cy = make_mind_nodes(&c, ctx, root_id, &root_copy, 1, &mut used, (x + 300.0, cy), &mut out)?;
            }
        }
        "mindmap_node" => {
            let parent = ctx.resolve(&sd(o, "parent"))?;
            let pdata = match ctx.placed.get(&parent) {
                Some(_) => out.iter().find(|m| m.id == parent).map(|m| m.data.clone()),
                None => None,
            };
            let pdata = match pdata {
                Some(d) => d,
                None => {
                    let item = items::get(&st.db, parent).await?;
                    if item.parent_id != Some(ctx.board.item_id) {
                        return Err(ApiError::BadRequest(format!("{parent} isn't on this board")));
                    }
                    transit::decode(&item.data)
                }
            };
            if pdata[":object-type"].as_str() != Some(":mindmap") {
                return Err(ApiError::BadRequest("a mindmap_node's parent is a mind map node".into()));
            }
            let level = pdata[":level"].as_i64().unwrap_or(0) + 1;
            let siblings: Vec<Item> = items::children(&st.db, ctx.board.item_id).await?;
            let mut used: Vec<String> = siblings
                .iter()
                .filter_map(|i| {
                    let d = transit::decode(&i.data);
                    (d[":parent-object-id"].as_str() == Some(&parent.to_string()))
                        .then(|| d[":inherited-style"][":color"].as_str().map(|c| c.trim_start_matches(':').to_string()))
                        .flatten()
                })
                .collect();
            let (px, py, _, ph) = rect_of(&pdata);
            make_mind_nodes(o, ctx, parent, &pdata, level, &mut used, (px + 300.0, py + ph), &mut out)?;
        }
        "connector" => out.push(make_connector(o, ctx, st).await?),
        "link" => {
            let url = str_of(o, "url").ok_or_else(|| ApiError::BadRequest("a link needs a url".into()))?;
            let url = normalize_url(url);
            let mut d = base(o, ctx, &kind, "link", 24.0, 24.0);
            d[":rect"] = rect_json(num(o, "x").unwrap_or(0.0), num(o, "y").unwrap_or(0.0), 24.0, 24.0);
            d[":link-type"] = json!(":web");
            d[":url"] = json!(url);
            d[":enrich-title"] = str_of(o, "title").map(Value::from).unwrap_or(Value::Null);
            d[":icon-url"] = Value::Null;
            if o["enrich"].as_bool() != Some(false) && url.starts_with("http") {
                if let Ok(e) = crate::links::enrich(&url, true, ctx.allow_private_links).await {
                    if d[":enrich-title"].is_null() {
                        d[":enrich-title"] = e["title"].clone();
                    }
                    d[":icon-url"] = e["icon"].clone();
                    if !e["image"].is_null() {
                        d[":enrich-image"] = e["image"].clone();
                    }
                }
            }
            if !d[":enrich-image"].is_null() {
                d[":rect"][":width"] = json!(280);
                d[":rect"][":height"] = json!(191);
            }
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "stack" => {
            let n = o["cards"].as_array().map(|a| a.len()).unwrap_or(0).max(4);
            let size = str_of(o, "size").unwrap_or("m");
            let slot_h = card_height_in_stack(size) + 12.0;
            let mut d = base(o, ctx, &kind, "stack", 240.0, 60.0 + n as f64 * slot_h + 48.0);
            d[":size"] = json!(kw(size));
            d[":content"] = content_of(&json!(str_of(o, "title").or_else(|| str_of(o, "text")).unwrap_or("")), OBJECT_TAGS)?;
            if str_of(o, "color").is_some() {
                d[":card-color"] = json!(color_of(o, "blue"));
            }
            d[":hitboxes"] = Value::Null;
            d[":ref-item-deps"] = Value::Null;
            let stack_id = Uuid::new_v4();
            let stack_data = d.clone();
            out.push(Made { id: stack_id, data: d });
            for (i, c) in o["cards"].as_array().cloned().unwrap_or_default().iter().enumerate() {
                let c = if c.is_string() { json!({ "title": c }) } else { c.clone() };
                out.push(make_card(&c, ctx, Some((stack_id, &stack_data)), i)?);
            }
        }
        "card" => {
            if let Some(stack) = o.get("stack").filter(|s| !s.is_null()) {
                let stack_id = ctx.resolve(stack)?;
                let sd_ = match ctx.placed.get(&stack_id) {
                    Some(p) => p.data.clone(),
                    None => {
                        let item = items::get(&st.db, stack_id).await?;
                        if item.parent_id != Some(ctx.board.item_id) {
                            return Err(ApiError::BadRequest(format!("{stack_id} isn't on this board")));
                        }
                        transit::decode(&item.data)
                    }
                };
                if sd_[":object-type"].as_str() != Some(":stack") {
                    return Err(ApiError::BadRequest("stack is the id or ref of a stack".into()));
                }
                let me = stack_id.to_string();
                let existing = items::children(&st.db, ctx.board.item_id).await?;
                let in_db = existing.iter().filter(|i| {
                    let d = transit::decode(&i.data);
                    d[":parent-object-id"].as_str() == Some(&me) && d[":object-type"].as_str() == Some(":task")
                }).count();
                let in_call = ctx.placed.iter().filter(|(id, p)| p.data[":parent-object-id"].as_str() == Some(&me) && p.data[":object-type"].as_str() == Some(":task") && !existing.iter().any(|e| e.item_id == **id)).count();
                out.push(make_card(o, ctx, Some((stack_id, &sd_)), in_db + in_call)?);
            } else {
                out.push(make_card(o, ctx, None, 0)?);
            }
        }
        "image" => {
            let (asset, mime, name, size, natural, url) = crate::agent_more::store_image(st, user, ctx.workspace, o).await?;
            let d = image_object(ctx, o, asset, &mime, &name, size, natural, &url);
            out.push(Made { id: asset_object_id(o), data: d });
        }
        other => {
            return Err(ApiError::BadRequest(format!(
                "can't add a {other}: sticky, shape, text, section, frame, mindmap, mindmap_node, connector, link, stack, card, image"
            )))
        }
    }
    Ok(out)
}

fn asset_object_id(_o: &Value) -> Uuid {
    Uuid::new_v4()
}

pub fn normalize_url(s: &str) -> String {
    let t = s.trim();
    let low = t.to_lowercase();
    if low.starts_with("http://") || low.starts_with("https://") || low.starts_with("mailto:") {
        t.to_string()
    } else if low.starts_with("javascript:") {
        "#".to_string()
    } else if t.contains('@') && !t.contains('/') {
        format!("mailto:{t}")
    } else {
        format!("http://{t}")
    }
}
