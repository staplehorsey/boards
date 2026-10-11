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
pub const OBJECT_TAGS: &[&str] = &["p", "ul", "ol", "checklist"];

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
pub(crate) fn shape_size(shape: &str) -> (f64, f64) {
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
        ":icon-name": ":todo", ":embeddable?": true, ":deleted?": false, ":archived?": false, ":description?": false, ":tags": [],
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
    // The card's text is its task item's title (:task-ref), not blocks of its own.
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
    ctx.extra.push(ItemWrite { restore: false, item_id: task, parent_id: Some(container), item_type: "task".into(),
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
        // The page lays the map out (the node places here are a first guess).
        ":needs-relayout?": true,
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

// ---------------------------------------------------------------------------
// Sequence diagrams

/// The colors new participants take in turn (board.sequence-diagram.diagram/participant-colors).
pub const PARTICIPANT_COLORS: [&str; 5] = ["dark-purple", "blue", "green", "orange", "red"];

/// A sequence diagram object as the client makes it
/// (board.sequence-diagram.compound.tool, diagram): its `:diagram` holds the
/// participants and the events, maps from identifier to `{:identifier :content
/// :style :order}` (events also `:from` and `:to`); the rect starts empty and
/// the client lays the parts out and draws them when it loads the object.
/// Spec: `participants` (names, or `{name, color}`) and `events` (`{from, to,
/// text, dashed, head}`, the ends being participant names or positions).
fn make_sequence_diagram(o: &Value, ctx: &mut Ctx) -> ApiResult<Made> {
    let specs = o["participants"].as_array().filter(|a| !a.is_empty()).cloned().unwrap_or_else(|| vec![json!("Participant 1")]);
    let mut participants = Map::new();
    let mut ids: Vec<(Uuid, String)> = vec![];
    for (i, p) in specs.iter().enumerate() {
        let (name, color, kind) = match p {
            Value::String(s) => (s.clone(), None, None),
            Value::Object(_) => (str_of(p, "name").or_else(|| str_of(p, "text")).unwrap_or("").to_string(), str_of(p, "color"), str_of(p, "type")),
            _ => return Err(ApiError::BadRequest("a participant is a name or {name, color, type}".into())),
        };
        let id = Uuid::new_v4();
        let color = color.unwrap_or(PARTICIPANT_COLORS[i % PARTICIPANT_COLORS.len()]);
        let mut part = json!({ ":identifier": id, ":content": content_of(&json!(name), OBJECT_TAGS)?, ":style": { ":color": kw(color) }, ":order": [i + 1] });
        // Its icon (board.sequence-diagram.diagram/participant-types); a plain one has none.
        match kind {
            None | Some("participant") => {}
            Some(t @ ("actor" | "database" | "boundary" | "control" | "queue" | "collections")) => part[":type"] = json!(kw(t)),
            Some(t) => return Err(ApiError::BadRequest(format!("participant type {t}: actor, database, boundary, control, queue or collections"))),
        }
        participants.insert(id.to_string(), part);
        ids.push((id, name));
    }
    let end = |v: &Value| -> ApiResult<Uuid> {
        match v {
            Value::String(s) => ids.iter().find(|(_, n)| n == s).map(|(i, _)| *i).ok_or_else(|| ApiError::BadRequest(format!("no participant named {s:?}"))),
            Value::Number(n) => n.as_u64().and_then(|i| ids.get(i as usize)).map(|(i, _)| *i).ok_or_else(|| ApiError::BadRequest("no participant at that position".into())),
            _ => Err(ApiError::BadRequest("an event goes from and to a participant (its name, or its position from 0)".into())),
        }
    };
    let mut events = Map::new();
    for (i, e) in o["events"].as_array().cloned().unwrap_or_default().iter().enumerate() {
        let id = Uuid::new_v4();
        let mut style = serde_json::Map::new();
        style.insert(":head".into(), json!(kw(str_of(e, "head").unwrap_or("arrow"))));
        if let Some(t) = str_of(e, "tail") {
            style.insert(":tail".into(), json!(kw(t)));
        }
        if e["dashed"].as_bool() == Some(true) {
            style.insert(":deco".into(), json!(":dashes"));
        }
        events.insert(
            id.to_string(),
            json!({ ":identifier": id, ":from": end(&e["from"])?, ":to": end(&e["to"])?,
                    ":content": content_of(&json!(e["text"].as_str().unwrap_or("")), OBJECT_TAGS)?, ":style": style, ":order": [i + 1] }),
        );
    }
    let order = ctx.next_order();
    let d = json!({
        ":object-type": ":sequence-diagram", ":diagram": { ":participants": participants, ":events": events },
        ":rect": rect_json(num(o, "x").unwrap_or(0.0), num(o, "y").unwrap_or(0.0), 0.0, 0.0), ":positions": {}, ":v": 91, ":order": [order],
    });
    Ok(Made { id: Uuid::new_v4(), data: d })
}

// ---------------------------------------------------------------------------
// Freehand and wireframe components

/// A stroke through `points` as the pen makes one (`board.freehand.model`
/// stroke-object-data): its style, its rect (the points' bounds and the
/// stroke's width) and its path as paper.js exports it. The client draws it
/// (its :gfx) when it loads.
fn make_freehand(o: &Value, ctx: &mut Ctx) -> ApiResult<Made> {
    let pts: Vec<(f64, f64)> = o["points"]
        .as_array()
        .map(|a| {
            a.iter()
                .filter_map(|p| match (p.get(0).and_then(Value::as_f64).or_else(|| p["x"].as_f64()), p.get(1).and_then(Value::as_f64).or_else(|| p["y"].as_f64())) {
                    (Some(x), Some(y)) => Some((x, y)),
                    _ => None,
                })
                .collect()
        })
        .unwrap_or_default();
    if pts.len() < 2 {
        return Err(ApiError::BadRequest("a freehand stroke needs points: at least two [x, y]".into()));
    }
    let marker = str_of(o, "stroke") == Some("marker");
    let deco = str_of(o, "deco").unwrap_or("outline");
    let w = if marker { 24.0 } else if deco == "fill" { 8.0 } else { 4.0 };
    let (minx, maxx) = pts.iter().fold((f64::MAX, f64::MIN), |(a, b), p| (a.min(p.0), b.max(p.0)));
    let (miny, maxy) = pts.iter().fold((f64::MAX, f64::MIN), |(a, b), p| (a.min(p.1), b.max(p.1)));
    let segments: Vec<Value> = pts.iter().map(|p| json!([[p.0, p.1], [0, 0], [0, 0]])).collect();
    let path = json!(["Path", { "applyMatrix": true, "segments": segments }]).to_string();
    let order = ctx.next_order();
    let d = json!({
        ":object-type": ":freehand",
        ":style": { ":type": if marker { ":marker" } else { ":pen" }, ":color": color_of(o, if marker { "yellow" } else { "blue" }), ":deco": kw(deco) },
        ":rect": rect_json(minx - w / 2.0, miny - w / 2.0, maxx - minx + w, maxy - miny + w),
        ":path": { "#paper": path },
        ":v": 91, ":order": [order],
    });
    Ok(Made { id: Uuid::new_v4(), data: d })
}

/// A block of a wireframe component's text, as `text-block` makes it
/// (`board.wireframe.element.objects`): the plain "12" sort key.
fn wf_block(text: Option<&str>) -> Value {
    let content: Vec<Value> = match text {
        Some(t) if !t.is_empty() => vec![text_value(t)],
        _ => vec![],
    };
    json!({ Uuid::new_v4().to_string(): { ":tag": ":p", ":idx": "12", ":content": content } })
}

pub const WIREFRAME_ELEMENTS: &[&str] = &[
    "rect", "ellipse", "image", "avatar", "video", "button", "link", "tag", "input", "textarea", "dropdown", "checkbox", "radio-button", "h-tabs",
    "h-mobile-tabs", "v-tabs", "tooltip", "toggle", "slider", "progress-bar", "stars", "divider", "annotation", "lorem-ipsum", "block-font", "overlay",
    "map",
];

/// A wireframe component as the Components tool places it: the new object of
/// each component in `board.wireframe.element.*`, which also marks it
/// `:visible? false`.
fn make_wireframe(o: &Value, ctx: &mut Ctx) -> ApiResult<Made> {
    let el = str_of(o, "element").unwrap_or("").trim_start_matches(':').replace('_', "-");
    if el == "table" {
        return Err(ApiError::BadRequest("a wireframe table is made of row items; draw it in the app".into()));
    }
    if !WIREFRAME_ELEMENTS.contains(&el.as_str()) {
        return Err(ApiError::BadRequest(format!("element is one of {}", WIREFRAME_ELEMENTS.join(", "))));
    }
    let text = str_of(o, "text");
    let order = ctx.next_order();
    let (mut d, (w, h)) = match el.as_str() {
        "rect" | "ellipse" | "image" | "avatar" | "video" => {
            let (shape, deco, color, size, icon) = match el.as_str() {
                "rect" => ("rect", "outline", "white", (240.0, 168.0), None),
                "ellipse" => ("ellipse", "outline", "white", (120.0, 120.0), None),
                "image" => ("rect", "fill", "silver", (240.0, 168.0), Some("image-02")),
                "avatar" => ("ellipse", "fill", "silver", (48.0, 48.0), Some("single-01")),
                _ => ("rect", "fill", "silver", (552.0, 312.0), Some("circle-right-09")),
            };
            let mut d = json!({ ":object-type": ":w-shape", ":shape-type": kw(shape), ":style": { ":deco": kw(deco), ":color": kw(color) }, ":v": 91 });
            if let Some(i) = icon {
                d[":icon-name"] = json!(i);
            }
            (d, size)
        }
        "button" | "link" => {
            let link = el == "link";
            let d = json!({
                ":object-type": ":w-button", ":autosize": true, ":content": wf_block(Some(text.unwrap_or(if link { "Link" } else { "Button" }))),
                ":icon-placement": ":left", ":state": ":normal", ":size": ":m",
                ":style": { ":color": ":default", ":deco": if link { ":underline" } else { ":fill" } },
                ":hitboxes": null, ":ref-item-deps": null, ":v": 91,
            });
            (d, if link { (33.0, 24.0) } else { (88.0, 40.0) })
        }
        "tag" => (
            json!({ ":object-type": ":w-tag", ":autosize": true, ":content": wf_block(Some(text.unwrap_or("Tag"))), ":icon-placement": ":left", ":state": ":normal",
                    ":style": { ":color": ":silver", ":deco": ":fill" }, ":hitboxes": null, ":ref-item-deps": null, ":v": 91 }),
            (47.0, 30.0),
        ),
        "input" | "textarea" => {
            let area = el == "textarea";
            let mut d = json!({
                ":object-type": ":w-input", ":content": wf_block(text), ":icon-placement": ":left", ":state": ":normal", ":size": ":m",
                ":hitboxes": null, ":ref-item-deps": null,
                ":ideal-size": if area { json!({ ":width": 192, ":height": 88 }) } else { json!({ ":width": 192 }) }, ":v": 91,
            });
            if area {
                d[":multiline"] = json!(true);
            }
            (d, if area { (192.0, 88.0) } else { (192.0, 40.0) })
        }
        "dropdown" => (
            json!({ ":object-type": ":w-dropdown", ":content": wf_block(text), ":filled": true, ":state": ":normal", ":size": ":m",
                    ":hitboxes": null, ":ref-item-deps": null, ":ideal-size": { ":width": 192 }, ":v": 91 }),
            (192.0, 40.0),
        ),
        "checkbox" | "radio-button" => {
            let cb = el == "checkbox";
            let mut d = json!({
                ":object-type": ":w-group", ":group-type": kw(&el), ":autosize": true,
                ":content": wf_block(Some(text.unwrap_or(if cb { "Checkbox" } else { "Radio Button" }))),
                ":size": ":m", ":style": { ":color": ":default" }, ":hitboxes": null, ":ref-item-deps": null, ":v": 91,
            });
            if !cb {
                d[":blocks"] = Value::Null;
            }
            (d, if cb { (102.0, 32.0) } else { (127.0, 32.0) })
        }
        "h-tabs" | "h-mobile-tabs" | "v-tabs" => {
            let mobile = el == "h-mobile-tabs";
            let vertical = el == "v-tabs";
            let mut content = wf_block(Some(text.unwrap_or("Tab")));
            if let Some(b) = content.as_object_mut().and_then(|m| m.values_mut().next()) {
                b[":icon-name"] = if mobile { json!("mug") } else { Value::Null };
                b[":state"] = json!(":selected");
            }
            let mut d = json!({
                ":object-type": ":w-tabs", ":autosize": true, ":cols": 1, ":rows": 1, ":direction": if vertical { ":vertical" } else { ":horizontal" },
                ":content": content, ":size": if mobile { ":s" } else { ":m" }, ":style": { ":color": ":default" },
                ":hitboxes": null, ":ref-item-deps": null, ":v": 91,
            });
            if !vertical {
                d[":icon-placement"] = json!(if mobile { ":top" } else { ":left" });
            }
            (d, if vertical { (56.0, 44.0) } else if mobile { (40.0, 58.0) } else { (47.0, 48.0) })
        }
        "tooltip" => (
            json!({ ":object-type": ":w-tooltip", ":autosize": true, ":arrow-dist": 16, ":arrow-placement": ":bottom", ":size": ":s",
                    ":content": wf_block(Some(text.unwrap_or("Tooltip"))), ":hitboxes": null, ":ref-item-deps": null, ":v": 91 }),
            (68.0, 38.0),
        ),
        "toggle" => (json!({ ":object-type": ":w-toggle", ":size": ":m", ":state": ":selected", ":style": { ":color": ":default" }, ":v": 91 }), (48.0, 28.0)),
        "slider" | "progress-bar" | "stars" => {
            let (kind, pos, size, ideal) = match el.as_str() {
                "progress-bar" => (":progress", 0.5, (192.0, 16.0), Some(192)),
                "slider" => (":slider", 0.5, (192.0, 18.0), Some(192)),
                _ => (":stars", 0.8, (96.0, 16.0), None),
            };
            let mut d = json!({ ":object-type": ":w-slider", ":slider-type": kind, ":pos": o["pos"].as_f64().unwrap_or(pos), ":size": ":m", ":style": { ":color": ":default" },
                                ":text-rect": null, ":v": 91 });
            if let Some(i) = ideal {
                d[":ideal-size"] = json!({ ":width": i });
            }
            (d, size)
        }
        "divider" => (
            json!({ ":object-type": ":w-divider", ":style": { ":deco": ":outline", ":color": ":silver" },
                    ":from-rel": { ":rx": 0, ":ry": 0 }, ":to-rel": { ":rx": 1, ":ry": 1 }, ":v": 91 }),
            (240.0, 0.0),
        ),
        "annotation" => (
            json!({ ":object-type": ":w-annotation", ":autosize": true, ":content": wf_block(text), ":style": { ":color": ":purple", ":deco": ":outline" },
                    ":hitboxes": null, ":ref-item-deps": null, ":v": 91 }),
            (50.0, 50.0),
        ),
        "lorem-ipsum" | "block-font" => {
            let mut d = json!({ ":object-type": ":w-lorem", ":style": { ":font-size": ":m", ":text-align": ":left", ":vertical-align": ":top" }, ":v": 91 });
            if el == "block-font" {
                d[":mode"] = json!(":block");
            }
            (d, (300.0, 100.0))
        }
        "overlay" => (json!({ ":object-type": ":w-overlay", ":original-rect": { ":width": 240, ":height": 168 }, ":v": 91 }), (240.0, 168.0)),
        _ => (json!({ ":object-type": ":w-pattern", ":v": 91 }), (240.0, 168.0)),
    };
    let (x, y) = (num(o, "x").unwrap_or(0.0), num(o, "y").unwrap_or(0.0));
    let (mut rw, mut rh) = (num(o, "width").unwrap_or(w), num(o, "height").unwrap_or(h));
    if el == "divider" {
        // A line from (x, y) to (x2, y2): the rect is their bounds, the ends are relative to it.
        let (x2, y2) = (num(o, "x2").unwrap_or(x + 240.0), num(o, "y2").unwrap_or(y));
        let (left, top) = (x.min(x2), y.min(y2));
        rw = (x - x2).abs();
        rh = (y - y2).abs();
        let rel = |v: f64, lo: f64, span: f64| if span > 0.0 { (v - lo) / span } else { 0.0 };
        d[":from-rel"] = json!({ ":rx": rel(x, left, rw), ":ry": rel(y, top, rh) });
        d[":to-rel"] = json!({ ":rx": rel(x2, left, rw), ":ry": rel(y2, top, rh) });
        d[":rect"] = rect_json(left, top, rw, rh);
    } else {
        d[":rect"] = rect_json(x, y, rw, rh);
        // A component given a width keeps it, as when it is resized.
        if num(o, "width").is_some() && matches!(el.as_str(), "button" | "link" | "dropdown" | "input" | "textarea") {
            d.as_object_mut().map(|m| m.remove(":autosize"));
            d[":ideal-size"][":width"] = json!(rw);
        }
    }
    if let Some(c) = str_of(o, "color") {
        if d[":style"].is_object() {
            d[":style"][":color"] = json!(kw(c));
        }
    }
    d[":visible?"] = json!(false);
    d[":order"] = json!([order]);
    if let Some(p) = o.get("parent").filter(|p| !p.is_null()) {
        d[":parent-object-id"] = json!(ctx.resolve(p)?);
    }
    Ok(Made { id: Uuid::new_v4(), data: d })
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
                let item = crate::mcp::lookup(st, ctx.workspace, ctx.user, id).await?;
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
    // A route a layout gave it (agent_layout::Route, from flowchart_create): where it
    // leaves and meets its objects, its runs pinned around the other shapes, its label's place.
    if let Some(r) = o.get("_route").filter(|r| r.is_object()) {
        for (i, (rel_key, pos_key, k)) in [(":from-rel", ":from-pos", "from_rel"), (":to-rel", ":to-pos", "to_rel")].into_iter().enumerate() {
            if let (Some((_, rect, _)), Some(rel)) = (&ends[i], r[k].as_array()) {
                let (rx, ry) = (rel[0].as_f64().unwrap_or(0.5), rel[1].as_f64().unwrap_or(0.5));
                d[rel_key] = json!({ ":rx": rx, ":ry": ry });
                pos[i] = (rect.0 + rx * rect.2, rect.1 + ry * rect.3);
                d[pos_key] = json!({ ":x": pos[i].0, ":y": pos[i].1 });
            }
        }
        if let Some(runs) = r["runs"].as_array() {
            d[":edges"] = json!(runs.iter().filter_map(|run| {
                let (a, v) = (run[0].as_str()?, run[1].as_f64()?);
                Some(if a == "x" { json!({ ":x": v }) } else { json!({ ":y": v }) })
            }).collect::<Vec<_>>());
            d[":connector-type"] = json!(":elbow");
        }
        if let Some(at) = r["label_at"].as_f64() {
            d[":text-anchor"] = json!({ ":rel": at });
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

fn png_has_alpha(b: &[u8]) -> bool {
    use std::io::Read;
    let (mut i, mut idat, mut trns) = (8, vec![], false);
    let (mut w, mut h, mut depth, mut ctype, mut interlaced) = (0usize, 0usize, 8u8, 6u8, false);
    while i + 8 <= b.len() {
        let len = u32::from_be_bytes([b[i], b[i + 1], b[i + 2], b[i + 3]]) as usize;
        let kind = &b[i + 4..i + 8];
        let body = &b[(i + 8).min(b.len())..(i + 8 + len).min(b.len())];
        match kind {
            b"IHDR" if body.len() >= 13 => {
                w = u32::from_be_bytes([body[0], body[1], body[2], body[3]]) as usize;
                h = u32::from_be_bytes([body[4], body[5], body[6], body[7]]) as usize;
                depth = body[8];
                ctype = body[9];
                interlaced = body[12] != 0;
            }
            b"tRNS" => trns = true,
            b"IDAT" => idat.extend_from_slice(body),
            _ => {}
        }
        i += 12 + len;
    }
    if ctype != 4 && ctype != 6 {
        return trns;
    }
    let channels = if ctype == 6 { 4 } else { 2 };
    let bpp = channels * (depth as usize / 8);
    if interlaced || depth < 8 || w == 0 {
        return true;
    }
    let mut raw = vec![];
    if flate2::read::ZlibDecoder::new(&idat[..]).read_to_end(&mut raw).is_err() {
        return true;
    }
    let stride = w * bpp;
    let mut prev = vec![0u8; stride];
    for y in 0..h {
        let start = y * (stride + 1);
        if start + 1 + stride > raw.len() {
            return true;
        }
        let ft = raw[start];
        let mut line = raw[start + 1..start + 1 + stride].to_vec();
        for x in 0..stride {
            let a = if x >= bpp { line[x - bpp] as i32 } else { 0 };
            let up = prev[x] as i32;
            let c = if x >= bpp { prev[x - bpp] as i32 } else { 0 };
            let add = match ft {
                1 => a,
                2 => up,
                3 => (a + up) / 2,
                4 => {
                    let pp = a + up - c;
                    let (pa, pb, pc) = ((pp - a).abs(), (pp - up).abs(), (pp - c).abs());
                    if pa <= pb && pa <= pc { a } else if pb <= pc { up } else { c }
                }
                _ => 0,
            };
            line[x] = (line[x] as i32 + add) as u8;
        }
        for px in line.chunks(bpp) {
            if px[bpp - (depth as usize / 8)] != 0xff {
                return true;
            }
        }
        prev = line;
    }
    false
}

/// Whether an image has see-through pixels, as the app decides when it
/// uploads one (`board.attachment.upload/image-info`).
pub fn has_alpha(bytes: &[u8], mime: &str) -> bool {
    match mime {
        "image/jpeg" => false,
        "image/png" => png_has_alpha(bytes),
        "image/gif" => bytes.windows(8).any(|w| w[0] == 0x21 && w[1] == 0xf9 && w[2] == 4 && w[3] & 1 == 1),
        "image/webp" => bytes.len() > 21 && ((&bytes[12..16] == b"VP8X" && bytes[20] & 0x10 != 0) || (&bytes[12..16] == b"VP8L" && bytes[24] & 0x10 != 0)),
        _ => false,
    }
}

/// An image attachment object from bytes already stored as asset `asset`.
pub fn image_object(ctx: &mut Ctx, o: &Value, asset: Uuid, mime: &str, name: &str, size: usize, natural: (u32, u32), url: &str, transparent: bool) -> Value {
    let max_w = num(o, "width");
    let (nw, nh) = (natural.0 as f64, natural.1 as f64);
    let scale = max_w.map(|m| (m / nw).min(1.0)).unwrap_or(1.0);
    let (w, h) = (nw * scale, nh * scale);
    let order = ctx.next_order();
    let mut d = json!({
        ":object-type": ":attachment",
        ":attachment": {
            ":attachment-id": asset, ":file-name": name, ":file-size": size, ":mime-type": mime, ":state": ":completed",
            ":metadata": { ":natural-size": { ":width": natural.0, ":height": natural.1 }, ":thumbnail-url": url, ":transparent?": transparent },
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
            let content = object_content(o)?;
            // Sized to its text as the client sizes it (agent_text): the size it is drawn at.
            let font = crate::agent_text::font_size_of(None);
            let (w, h) = crate::agent_text::fit_shape(&shape, &text_of(&content), font, num(o, "width"), num(o, "height"), shape_size(&shape));
            let mut d = base(o, ctx, &kind, "shape", w, h);
            d[":rect"][":width"] = json!(w);
            d[":rect"][":height"] = json!(h);
            d[":shape-type"] = json!(kw(&shape));
            d[":content"] = content;
            let mut style = json!({ ":color": color_of(o, if shape == "left-brace" { "silver" } else { "white" }), ":deco": kw(str_of(o, "deco").unwrap_or("outline")) });
            if shape == "triangle" {
                style[":vertical-align"] = json!(":bottom");
            }
            d[":style"] = style;
            // What the client grows it from as its text changes: the width it was given (or
            // widened to), the height it was given (or its default).
            d[":ideal-size"] = json!({ ":width": w, ":height": num(o, "height").unwrap_or(shape_size(&shape).1).min(h) });
            d[":hitboxes"] = Value::Null;
            d[":ref-item-deps"] = Value::Null;
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "text" => {
            let content = object_content(o)?;
            // As wide as its widest line (autosized), as the client draws it.
            let (w, h) = crate::agent_text::text_object_size(&text_of(&content), 18.0);
            let mut d = base(o, ctx, &kind, "text", w, h);
            d[":rect"][":width"] = json!(w);
            d[":rect"][":height"] = json!(h);
            d[":autosize"] = json!(true);
            d[":content"] = content;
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
            put_frame_text(&mut d, o)?;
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
            // As the frame picker makes them (board.frame.model/frame-types).
            if matches!(ft.as_str(), "iphone-14" | "iphone-x" | "iphone-8" | "android" | "ipad") {
                d[":status-bar"] = json!(":default");
            }
            if ft == "android-tablet" {
                d[":text"] = json!("Android Tablet");
            }
            put_frame_text(&mut d, o)?;
            out.push(Made { id: Uuid::new_v4(), data: d });
        }
        "freehand" => out.push(make_freehand(o, ctx)?),
        "wireframe" => out.push(make_wireframe(o, ctx)?),
        "mindmap" => {
            let (x, y) = (num(o, "x").unwrap_or(0.0), num(o, "y").unwrap_or(0.0));
            let order = ctx.next_order();
            let layout = if str_of(o, "layout") == Some("vertical") { ":vertical" } else { ":horizontal" };
            let root = json!({
                ":object-type": ":mindmap", ":autosize": true, ":content": content_of(&json!(str_of(o, "text").unwrap_or("Mind map")), OBJECT_TAGS)?,
                ":hitboxes": null, ":inherited-style": { ":deco": ":outline", ":layout": layout, ":lines": ":curvy" },
                ":is-root?": true, ":level": 0, ":ref-item-deps": null, ":style": null, ":url": null, ":v": 91,
                ":needs-relayout?": true,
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
            lay_out_mindmap(&mut out, x, y, layout == ":vertical");
        }
        "sequence_diagram" => out.push(make_sequence_diagram(o, ctx)?),
        "mindmap_node" => {
            let parent = ctx.resolve(&sd(o, "parent"))?;
            let pdata = match ctx.placed.get(&parent) {
                Some(_) => out.iter().find(|m| m.id == parent).map(|m| m.data.clone()),
                None => None,
            };
            let pdata = match pdata {
                Some(d) => d,
                None => {
                    let item = crate::mcp::lookup(st, ctx.workspace, ctx.user, parent).await?;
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
            d[":style"] = json!({ ":text-align": ":left", ":vertical-align": ":center" });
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
                        let item = crate::mcp::lookup(st, ctx.workspace, ctx.user, stack_id).await?;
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
            let (asset, mime, name, size, natural, url, transparent) = crate::agent_more::store_image(st, user, ctx.workspace, ctx.board.item_id, o).await?;
            let d = image_object(ctx, o, asset, &mime, &name, size, natural, &url, transparent);
            out.push(Made { id: asset_object_id(o), data: d });
        }
        other => {
            return Err(ApiError::BadRequest(format!(
                "can't add a {other}: sticky, shape, text, section, frame, mindmap, mindmap_node, connector, link, stack, card, image, freehand, wireframe"
            )))
        }
    }
    for m in out.iter_mut() {
        let t = m.data[":object-type"].as_str().unwrap_or("").to_string();
        let has_text = !text_of(&m.data[":content"]).is_empty();
        match t.as_str() {
            ":simple-note" if has_text => first_edit(&mut m.data, Some(ctx.user)),
            ":shape" | ":text" if has_text => first_edit(&mut m.data, None),
            ":mindmap" | ":stack" => first_edit(&mut m.data, None),
            _ => {}
        }
    }
    Ok(out)
}

/// Places the mind map nodes of `out` (the root first) as the client lays them
/// out (agent_layout::mindmap), sized to their text: the rects the server
/// keeps are the ones drawn. The client still lays the map out when it loads
/// it (:needs-relayout?).
fn lay_out_mindmap(out: &mut [Made], x: f64, y: f64, vertical: bool) {
    let index: HashMap<Uuid, usize> = out.iter().enumerate().map(|(i, m)| (m.id, i)).collect();
    let nodes: Vec<crate::agent_layout::MNode> = out
        .iter()
        .map(|m| {
            let level = m.data[":level"].as_i64().unwrap_or(0);
            let (w, h) = crate::agent_text::mindmap_node_size(&text_of(&m.data[":content"]), level);
            let parent = m.data[":parent-object-id"].as_str().and_then(|p| Uuid::parse_str(p).ok()).and_then(|p| index.get(&p).copied());
            crate::agent_layout::MNode { parent, w, h, level, before: false }
        })
        .collect();
    let rects = crate::agent_layout::mindmap(&nodes, x, y, vertical);
    for (m, r) in out.iter_mut().zip(rects) {
        m.data[":rect"] = rect_json(r.x.round(), r.y.round(), r.w, r.h);
    }
}

/// What the editor adds to an object once it has text (editor.core.views.input
/// first-edit): the tag its blocks share, its marks, and a sticky's author.
fn first_edit(d: &mut Value, author: Option<Uuid>) {
    let tags: std::collections::BTreeSet<String> =
        d[":content"].as_object().map(|m| m.values().map(|b| b[":tag"].as_str().unwrap_or(":p").to_string()).collect()).unwrap_or_default();
    let tag = if tags.len() == 1 { tags.iter().next().cloned().unwrap_or_default() } else { ":p".to_string() };
    if let Some(m) = d.as_object_mut() {
        m.entry(":only-block-tag").or_insert(json!(tag));
        m.entry(":marks").or_insert(json!({ "#set": [] }));
        if let Some(a) = author {
            m.entry(":author-id").or_insert(json!(a));
        }
    }
}

/// A section's or frame's name is its `:text`, a plain string (what the
/// frame label layer draws); a section nobody named keeps the empty block
/// the section tool makes.
fn put_frame_text(d: &mut Value, o: &Value) -> ApiResult<()> {
    let text = text_of(&object_content(o)?);
    if !text.is_empty() {
        d[":text"] = json!(text);
    } else if d[":section"].as_bool() == Some(true) {
        d[":content"] = content_of(&json!(""), OBJECT_TAGS)?;
    }
    Ok(())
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
