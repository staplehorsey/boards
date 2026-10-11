//! Where an agent's objects are and how to place them well: the geometry of a
//! board as the server can tell it (stored rects, which the client writes back
//! once it has drawn them; for what no client has drawn yet, the sizes
//! agent_text measures and a connector's route estimated from its ends), the
//! layout report an agent reads after each write (objects on top of each
//! other, connector labels on labels or objects, connectors running through
//! objects, text out of its shape, objects out of their section, titles wider
//! than their section), and the layouts it can ask for:
//!
//! - `layered`: a layered (Sugiyama) layout of a connected graph, as dagre and
//!   ELK do it: cycles broken, nodes in layers by longest path, an edge's label
//!   a node of its own in the band between two layers (so labels take room and
//!   never sit on each other), crossings reduced by barycenter sweeps, places
//!   in each layer by isotonic regression towards the neighbours, and every
//!   connector routed orthogonally through the bands and the lanes kept for it
//!   (its runs pinned, as a person pins an elbow's runs), so it runs through
//!   no node, with its label on the stretch reserved for it.
//! - `rows`: rows (or a grid) of objects with even gaps, a text starting a row
//!   as its heading, inside a section that is fitted to them.
//! - `mindmap`: a mind map's nodes placed as the client places them
//!   (board.mindmap.layout), so what the server stores is what is drawn.

use std::collections::{HashMap, HashSet};

use serde_json::{json, Value};
use uuid::Uuid;

use crate::agent_text as tx;

/// How to lay a board out well, for the agent's instructions (MCP's and the
/// in-app agent's): sizes, spacing, the layout tools, and the report.
#[macro_export]
macro_rules! layout_guide {
    () => {
        "Layout: coordinates are board pixels, y down. Stickies are 240x240; shapes start at 192x96 (diamonds 192x144) \
and grow to fit their text: every answer gives each object's real box, so place the next things from those boxes, not from guesses. \
Leave 48-80px between shapes and 24px between stickies; keep connector labels to a few words. For anything with connectors use \
flowchart_create (Mermaid) or layout_objects mode graph: they lay shapes out in layers and route each connector around the shapes with \
room for its label; don't hand-place connected shapes. Put stickies and cards in rows or a grid (layout_objects rows/grid, within a section \
to fit the section around them). add_objects, update_objects and layout_objects answer a layout_report: when ok is false, fix what it \
lists (layout_objects tidy, or move and resize) before you finish. get_board answers the board's bounds and report: put new things \
beside the bounds, not on what is there."
    };
}
pub const GUIDE: &str = layout_guide!();

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Rect {
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
}

impl Rect {
    pub fn new(x: f64, y: f64, w: f64, h: f64) -> Rect {
        Rect { x, y, w, h }
    }
    pub fn right(&self) -> f64 {
        self.x + self.w
    }
    pub fn bottom(&self) -> f64 {
        self.y + self.h
    }
    #[allow(dead_code)]
    pub fn cx(&self) -> f64 {
        self.x + self.w / 2.0
    }
    #[allow(dead_code)]
    pub fn cy(&self) -> f64 {
        self.y + self.h / 2.0
    }
    pub fn inset(&self, d: f64) -> Rect {
        Rect::new(self.x + d, self.y + d, self.w - 2.0 * d, self.h - 2.0 * d)
    }
    pub fn intersect(&self, o: &Rect) -> Option<Rect> {
        let (x0, y0) = (self.x.max(o.x), self.y.max(o.y));
        let (x1, y1) = (self.right().min(o.right()), self.bottom().min(o.bottom()));
        (x1 > x0 && y1 > y0).then(|| Rect::new(x0, y0, x1 - x0, y1 - y0))
    }
    pub fn area(&self) -> f64 {
        self.w.max(0.0) * self.h.max(0.0)
    }
    pub fn contains(&self, o: &Rect, slack: f64) -> bool {
        o.x >= self.x - slack && o.y >= self.y - slack && o.right() <= self.right() + slack && o.bottom() <= self.bottom() + slack
    }
    pub fn union(&self, o: &Rect) -> Rect {
        let (x0, y0) = (self.x.min(o.x), self.y.min(o.y));
        Rect::new(x0, y0, self.right().max(o.right()) - x0, self.bottom().max(o.bottom()) - y0)
    }
    pub fn json(&self) -> Value {
        json!({ "x": r1(self.x), "y": r1(self.y), "width": r1(self.w), "height": r1(self.h) })
    }
}

fn r1(v: f64) -> f64 {
    (v * 10.0).round() / 10.0
}

pub fn rect_of(d: &Value) -> Option<Rect> {
    let r = &d[":rect"];
    Some(Rect::new(r[":x"].as_f64()?, r[":y"].as_f64()?, r[":width"].as_f64().unwrap_or(0.0), r[":height"].as_f64().unwrap_or(0.0)))
}

// ---------------------------------------------------------------------------
// The board's geometry

/// An object as the layout report sees it.
#[derive(Clone, Debug)]
pub struct Geo {
    pub id: Uuid,
    /// The object type, without its colon (`shape`, `simple-note`, ...).
    pub kind: String,
    pub shape: Option<String>,
    pub text: String,
    pub rect: Option<Rect>,
    pub parent: Option<Uuid>,
    /// A section or frame: it holds objects.
    pub container: bool,
    pub from: Option<Uuid>,
    pub to: Option<Uuid>,
    /// A connector's line, corner to corner.
    pub path: Vec<(f64, f64)>,
    pub label: Option<Rect>,
    /// A section's or frame's title, above its top edge.
    pub title: Option<Rect>,
}

impl Geo {
    /// What the report calls it: its type and the start of its text.
    pub fn name(&self) -> String {
        let kind = match self.kind.as_str() {
            "simple-note" => "sticky",
            "frame" if self.container && self.title.is_some() => "section",
            "mindmap" => "mind map node",
            "task" => "card",
            k => k,
        };
        let t: String = self.text.chars().take(32).collect();
        if t.is_empty() {
            kind.to_string()
        } else {
            format!("{kind} \"{t}{}\"", if self.text.chars().count() > 32 { "…" } else { "" })
        }
    }
    fn node(&self) -> bool {
        self.rect.is_some_and(|r| r.w > 0.0 && r.h > 0.0) && !self.container && !matches!(self.kind.as_str(), "connector" | "freehand" | "w-divider")
    }
}

fn plain_text(content: &Value) -> String {
    crate::agent::text_of(content)
}

/// The anchor points of a paper.js path the client stored (`#paper` JSON).
fn paper_points(v: &Value) -> Vec<(f64, f64)> {
    let Some(s) = v["#paper"].as_str() else { return vec![] };
    let Ok(p) = serde_json::from_str::<Value>(s) else { return vec![] };
    fn walk(p: &Value, out: &mut Vec<(f64, f64)>) {
        let props = &p[1];
        if let Some(kids) = props["children"].as_array() {
            for k in kids {
                walk(k, out);
            }
        }
        for seg in props["segments"].as_array().into_iter().flatten() {
            let pt = if seg[0].is_array() { &seg[0] } else { seg };
            if let (Some(x), Some(y)) = (pt[0].as_f64(), pt[1].as_f64()) {
                out.push((x, y));
            }
        }
    }
    let mut out = vec![];
    walk(&p, &mut out);
    out
}

/// Where a connector's end is: on its object at its rel, else its saved position.
fn end_point(d: &Value, which: &str, rects: &HashMap<Uuid, Rect>) -> Option<((f64, f64), Option<Rect>, Option<(f64, f64)>)> {
    let id = d[format!(":{which}-id").as_str()].as_str().and_then(|s| Uuid::parse_str(s).ok());
    let rel = &d[format!(":{which}-rel").as_str()];
    let pos = &d[format!(":{which}-pos").as_str()];
    if let Some(r) = id.and_then(|i| rects.get(&i)) {
        let (rx, ry) = (rel[":rx"].as_f64().unwrap_or(0.5), rel[":ry"].as_f64().unwrap_or(0.5));
        return Some(((r.x + rx * r.w, r.y + ry * r.h), Some(*r), Some((rx, ry))));
    }
    Some(((pos[":x"].as_f64()?, pos[":y"].as_f64()?), None, None))
}

/// The side an end at `rel` leaves its object by: (dx, dy) outwards.
fn side_dir(rel: Option<(f64, f64)>, here: (f64, f64), other: (f64, f64)) -> (f64, f64) {
    match rel {
        Some((rx, ry)) if (rx - 0.5).abs() > 1e-6 || (ry - 0.5).abs() > 1e-6 => {
            if (rx - 0.5).abs() * 1.0001 >= (ry - 0.5).abs() {
                (if rx < 0.5 { -1.0 } else { 1.0 }, 0.0)
            } else {
                (0.0, if ry < 0.5 { -1.0 } else { 1.0 })
            }
        }
        _ => {
            let (dx, dy) = (other.0 - here.0, other.1 - here.1);
            if dx.abs() >= dy.abs() { (dx.signum(), 0.0) } else { (0.0, dy.signum()) }
        }
    }
}

/// A connector's line as the client will route it, roughly: through its
/// pinned runs; else an elbow leaving each end by its side (or a straight line).
pub fn estimate_path(d: &Value, rects: &HashMap<Uuid, Rect>) -> Vec<(f64, f64)> {
    let (Some((a, _, arel)), Some((b, _, brel))) = (end_point(d, "from", rects), end_point(d, "to", rects)) else { return vec![] };
    if let Some(runs) = d[":edges"].as_array().filter(|e| !e.is_empty()) {
        let mut pts = vec![a];
        let mut cur = a;
        for r in runs {
            if let Some(x) = r[":x"].as_f64() {
                cur = (x, cur.1);
            } else if let Some(y) = r[":y"].as_f64() {
                cur = (cur.0, y);
            }
            pts.push(cur);
        }
        pts.push(b);
        pts.dedup();
        return pts;
    }
    if d[":connector-type"].as_str() == Some(":straight") {
        return vec![a, b];
    }
    let (da, db) = (side_dir(arel, a, b), side_dir(brel, b, a));
    let stem = 24.0;
    let a1 = (a.0 + da.0 * stem, a.1 + da.1 * stem);
    let mut pts = vec![a];
    if da.1 != 0.0 && db.1 != 0.0 {
        let my = (a.1 + b.1) / 2.0;
        let my = if (da.1 > 0.0 && my < a1.1) || (da.1 < 0.0 && my > a1.1) { a1.1 } else { my };
        pts.extend([(a.0, my), (b.0, my)]);
    } else if da.0 != 0.0 && db.0 != 0.0 {
        let mx = (a.0 + b.0) / 2.0;
        let mx = if (da.0 > 0.0 && mx < a1.0) || (da.0 < 0.0 && mx > a1.0) { a1.0 } else { mx };
        pts.extend([(mx, a.1), (mx, b.1)]);
    } else if da.1 != 0.0 {
        pts.push((a.0, b.1));
    } else {
        pts.push((b.0, a.1));
    }
    pts.push(b);
    pts.dedup();
    pts
}

fn path_length(pts: &[(f64, f64)]) -> f64 {
    pts.windows(2).map(|w| ((w[1].0 - w[0].0).powi(2) + (w[1].1 - w[0].1).powi(2)).sqrt()).sum()
}

fn point_at(pts: &[(f64, f64)], at: f64) -> (f64, f64) {
    let mut left = at;
    for w in pts.windows(2) {
        let l = ((w[1].0 - w[0].0).powi(2) + (w[1].1 - w[0].1).powi(2)).sqrt();
        if left <= l && l > 0.0 {
            let t = left / l;
            return (w[0].0 + t * (w[1].0 - w[0].0), w[0].1 + t * (w[1].1 - w[0].1));
        }
        left -= l;
    }
    pts.last().copied().unwrap_or((0.0, 0.0))
}

/// The geometry of a board's objects (`(id, data)`, decoded).
pub fn geometry(objects: &[(Uuid, Value)]) -> Vec<Geo> {
    let rects: HashMap<Uuid, Rect> = objects.iter().filter_map(|(id, d)| Some((*id, rect_of(d)?))).collect();
    objects
        .iter()
        .map(|(id, d)| {
            let kind = d[":object-type"].as_str().unwrap_or("").trim_start_matches(':').to_string();
            let container = kind == "frame";
            let text = if container {
                d[":text"].as_str().unwrap_or("").to_string()
            } else if kind == "task" {
                d[":task-ref"][":title"].as_str().unwrap_or("").to_string()
            } else {
                plain_text(&d[":content"])
            };
            let uuid = |k: &str| d[k].as_str().and_then(|s| Uuid::parse_str(s).ok());
            let mut g = Geo {
                id: *id,
                kind: kind.clone(),
                shape: d[":shape-type"].as_str().map(|s| s.trim_start_matches(':').to_string()),
                text: text.clone(),
                rect: rects.get(id).copied(),
                parent: uuid(":parent-object-id"),
                container,
                from: uuid(":from-id"),
                to: uuid(":to-id"),
                path: vec![],
                label: None,
                title: None,
            };
            if kind == "connector" {
                let stored = paper_points(&d[":cont-path"]);
                g.path = if stored.len() >= 2 { stored } else { estimate_path(d, &rects) };
                g.rect = None;
                let r = &d[":text-rect"];
                g.label = match (r[":x"].as_f64(), r[":y"].as_f64(), r[":width"].as_f64(), r[":height"].as_f64()) {
                    (Some(x), Some(y), Some(w), Some(h)) if !text.is_empty() => Some(Rect::new(x, y, w, h)),
                    _ if !text.is_empty() && g.path.len() >= 2 => {
                        let rel = d[":text-anchor"][":rel"].as_f64().unwrap_or(0.5);
                        let (cx, cy) = point_at(&g.path, path_length(&g.path) * rel);
                        let (w, h) = tx::label_size(&text);
                        Some(Rect::new(cx - w / 2.0, cy - h / 2.0, w, h))
                    }
                    _ => None,
                };
            }
            if container && !text.is_empty() {
                if let Some(r) = g.rect {
                    g.title = Some(Rect::new(r.x, r.y - 16.0, tx::title_width(&text), 16.0));
                }
            }
            g
        })
        .collect()
}

// ---------------------------------------------------------------------------
// The layout report

/// Whether segment p-q passes through rect r (Liang-Barsky).
fn segment_hits(p: (f64, f64), q: (f64, f64), r: &Rect) -> bool {
    let (mut t0, mut t1) = (0.0f64, 1.0f64);
    let (dx, dy) = (q.0 - p.0, q.1 - p.1);
    for (pp, qq) in [(-dx, p.0 - r.x), (dx, r.right() - p.0), (-dy, p.1 - r.y), (dy, r.bottom() - p.1)] {
        if pp == 0.0 {
            if qq < 0.0 {
                return false;
            }
            continue;
        }
        let t = qq / pp;
        if pp < 0.0 {
            if t > t1 {
                return false;
            }
            t0 = t0.max(t);
        } else {
            if t < t0 {
                return false;
            }
            t1 = t1.min(t);
        }
    }
    t1 - t0 > 1e-6
}

/// Whether text `text` fits in shape `shape` of `r`, by its outline.
fn text_fits(shape: &str, text: &str, r: &Rect) -> bool {
    let (tw, th) = tx::text_size(text, 18.0, Some(tx::shape_text_width(shape, r.w, r.h).max(1.0)));
    match shape {
        "ellipse" => {
            let (a, b) = (r.w / 2.0, r.h / 2.0);
            (tw / 2.0 / a).powi(2) + (th / 2.0 / b).powi(2) <= 1.05
        }
        "hexagon" => tw <= r.w * 0.8 && th <= r.h - 8.0,
        _ => true,
    }
}

const MAX_LISTED: usize = 12;

/// The layout report: problems a person would see on the board, each naming
/// the objects (ids and names) and where. `focus`: only problems involving
/// these objects (what one call made or moved); the counts say how many
/// others the board has.
pub fn report(geos: &[Geo], focus: Option<&HashSet<Uuid>>) -> Value {
    let by: HashMap<Uuid, &Geo> = geos.iter().map(|g| (g.id, g)).collect();
    let involved = |ids: &[Uuid]| focus.is_none_or(|f| ids.iter().any(|i| f.contains(i)));
    let nodes: Vec<&Geo> = geos.iter().filter(|g| g.node()).collect();
    let ancestors = |id: Uuid| -> HashSet<Uuid> {
        let mut out = HashSet::new();
        let mut cur = by.get(&id).and_then(|g| g.parent);
        while let Some(p) = cur {
            if !out.insert(p) {
                break;
            }
            cur = by.get(&p).and_then(|g| g.parent);
        }
        out
    };
    let mut overlaps = vec![];
    let mut elsewhere = 0usize;
    for (i, a) in nodes.iter().enumerate() {
        for b in &nodes[i + 1..] {
            if a.parent == Some(b.id) || b.parent == Some(a.id) {
                continue;
            }
            // A sequence diagram's own parts, a stack's cards are its own.
            if let Some(x) = a.rect.unwrap().inset(1.0).intersect(&b.rect.unwrap().inset(1.0)).filter(|x| x.area() > 4.0) {
                if involved(&[a.id, b.id]) {
                    overlaps.push(json!({ "a": a.id, "b": b.id, "a_name": a.name(), "b_name": b.name(), "overlap": x.json() }));
                } else {
                    elsewhere += 1;
                }
            }
        }
    }
    let connectors: Vec<&Geo> = geos.iter().filter(|g| g.kind == "connector").collect();
    let mut through = vec![];
    for c in &connectors {
        if c.path.len() < 2 {
            continue;
        }
        let mut skip: HashSet<Uuid> = [c.from, c.to].into_iter().flatten().collect();
        for e in [c.from, c.to].into_iter().flatten() {
            skip.extend(ancestors(e));
        }
        for n in &nodes {
            if skip.contains(&n.id) || n.kind == "sequence-diagram" {
                continue;
            }
            let r = n.rect.unwrap().inset(3.0);
            if r.w <= 0.0 || r.h <= 0.0 {
                continue;
            }
            if c.path.windows(2).any(|w| segment_hits(w[0], w[1], &r)) {
                if involved(&[c.id, n.id]) {
                    through.push(json!({ "connector": c.id, "connector_name": format!("connector{}", if c.text.is_empty() { String::new() } else { format!(" \"{}\"", c.text) }),
                                         "from": c.from, "to": c.to, "through": n.id, "through_name": n.name() }));
                } else {
                    elsewhere += 1;
                }
            }
        }
    }
    let mut labels = vec![];
    let labeled: Vec<&&Geo> = connectors.iter().filter(|c| c.label.is_some()).collect();
    for (i, a) in labeled.iter().enumerate() {
        let la = a.label.unwrap();
        for b in &labeled[i + 1..] {
            if la.intersect(&b.label.unwrap()).is_some_and(|x| x.area() > 2.0) {
                if involved(&[a.id, b.id]) {
                    labels.push(json!({ "label_of": a.id, "label": a.text, "on": b.id, "on_name": format!("the label \"{}\"", b.text), "at": la.json() }));
                } else {
                    elsewhere += 1;
                }
            }
        }
        for n in &nodes {
            if la.intersect(&n.rect.unwrap().inset(2.0)).is_some_and(|x| x.area() > 2.0) {
                if involved(&[a.id, n.id]) {
                    labels.push(json!({ "label_of": a.id, "label": a.text, "on": n.id, "on_name": n.name(), "at": la.json() }));
                } else {
                    elsewhere += 1;
                }
            }
        }
        for f in geos.iter().filter(|g| g.title.is_some()) {
            if la.intersect(&f.title.unwrap()).is_some() && involved(&[a.id, f.id]) {
                labels.push(json!({ "label_of": a.id, "label": a.text, "on": f.id, "on_name": format!("the title of {}", f.name()), "at": la.json() }));
            }
        }
    }
    let mut overflow = vec![];
    for n in &nodes {
        if let (Some(s), Some(r)) = (&n.shape, n.rect) {
            if !n.text.is_empty() && !text_fits(s, &n.text, &r) && involved(&[n.id]) {
                overflow.push(json!({ "id": n.id, "name": n.name(), "hint": "the text runs out of the outline: make it bigger, or use a rect or pill" }));
            }
        }
    }
    for f in geos.iter().filter(|g| g.container) {
        if let (Some(t), Some(r)) = (f.title, f.rect) {
            if t.w > r.w + 1.0 && involved(&[f.id]) {
                overflow.push(json!({ "id": f.id, "name": f.name(), "title_width": t.w.ceil(), "width": r.w,
                                      "hint": "the title is cut short: make the section wider or the title shorter" }));
            }
        }
    }
    let mut outside = vec![];
    for n in &nodes {
        let Some(p) = n.parent.and_then(|p| by.get(&p)).filter(|p| p.container) else { continue };
        if let (Some(pr), Some(r)) = (p.rect, n.rect) {
            if !pr.contains(&r, 1.0) && involved(&[n.id, p.id]) {
                outside.push(json!({ "id": n.id, "name": n.name(), "section": p.id, "section_name": p.name(), "rect": r.json(), "section_rect": pr.json() }));
            }
        }
    }
    // Sections over objects that aren't theirs, and over each other.
    let mut sections = vec![];
    let containers: Vec<&Geo> = geos.iter().filter(|g| g.container && g.rect.is_some()).collect();
    for s in &containers {
        let sr = s.rect.unwrap();
        let mine = |g: &Geo| -> bool {
            let mut cur = g.parent;
            for _ in 0..50 {
                match cur {
                    Some(p) if p == s.id => return true,
                    Some(p) => cur = by.get(&p).and_then(|x| x.parent),
                    None => return false,
                }
            }
            false
        };
        for n in &nodes {
            let r = n.rect.unwrap();
            if mine(n) || sr.intersect(&r.inset(1.0)).is_none_or(|x| x.area() <= 4.0) || !involved(&[s.id, n.id]) {
                continue;
            }
            let how = if sr.contains(&r, 1.0) { "inside, but not in it (give it parent: the section, or move it out)" } else { "half over its edge" };
            sections.push(json!({ "section": s.id, "section_name": s.name(), "object": n.id, "object_name": n.name(), "how": how }));
        }
        for t in &containers {
            if t.id <= s.id || mine(t) || by.get(&s.id).is_some_and(|x| x.parent == Some(t.id)) {
                continue;
            }
            let tr = t.rect.unwrap();
            if sr.intersect(&tr).is_some_and(|x| x.area() > 4.0) && !sr.contains(&tr, 1.0) && !tr.contains(&sr, 1.0) && involved(&[s.id, t.id]) {
                sections.push(json!({ "section": s.id, "section_name": s.name(), "object": t.id, "object_name": t.name(), "how": "the two sections overlap" }));
            }
        }
    }
    let total = overlaps.len() + through.len() + labels.len() + overflow.len() + outside.len() + sections.len();
    let cap = |v: Vec<Value>| -> Value {
        let n = v.len();
        let mut v: Vec<Value> = v.into_iter().take(MAX_LISTED).collect();
        if n > MAX_LISTED {
            v.push(json!({ "more": n - MAX_LISTED }));
        }
        json!(v)
    };
    let mut out = json!({
        "ok": total == 0,
        "overlaps": cap(overlaps),
        "connectors_through_objects": cap(through),
        "label_collisions": cap(labels),
        "text_overflow": cap(overflow),
        "out_of_section": cap(outside),
        "section_overlaps": cap(sections),
    });
    if focus.is_some() && elsewhere > 0 {
        out["elsewhere_on_board"] = json!(elsewhere);
    }
    if total > 0 {
        out["hint"] = json!("Fix these before you finish: move or resize objects with update_objects, or lay them out with layout_objects (graph for connected shapes, rows/grid for stickies and cards, within a section to fit it).");
    }
    out
}

/// The extent of the board's objects, and of each section.
pub fn bounds(geos: &[Geo]) -> Value {
    let mut all: Option<Rect> = None;
    for g in geos {
        let r = g.rect.or_else(|| {
            let (mut x0, mut y0, mut x1, mut y1) = (f64::MAX, f64::MAX, f64::MIN, f64::MIN);
            for (x, y) in &g.path {
                x0 = x0.min(*x);
                y0 = y0.min(*y);
                x1 = x1.max(*x);
                y1 = y1.max(*y);
            }
            (x0 <= x1).then(|| Rect::new(x0, y0, x1 - x0, y1 - y0))
        });
        if let Some(r) = r {
            all = Some(all.map_or(r, |a| a.union(&r)));
        }
    }
    all.map(|r| r.json()).unwrap_or(Value::Null)
}

/// The board in a few regions, for an agent to see where things are and where
/// there is room: each section with what is in it, each connected diagram,
/// each mind map, and what is on its own; with its box and how many objects.
pub fn regions(geos: &[Geo]) -> Value {
    let by: HashMap<Uuid, &Geo> = geos.iter().map(|g| (g.id, g)).collect();
    let mut seen: HashSet<Uuid> = HashSet::new();
    let mut out = vec![];
    let boxed = |ids: &[Uuid]| -> Option<Rect> { ids.iter().filter_map(|i| by.get(i).and_then(|g| g.rect)).reduce(|a, b| a.union(&b)) };
    for s in geos.iter().filter(|g| g.container) {
        let inside: Vec<Uuid> = geos.iter().filter(|g| g.parent == Some(s.id)).map(|g| g.id).collect();
        seen.insert(s.id);
        seen.extend(inside.iter().copied());
        out.push(json!({ "kind": if s.title.is_some() || s.kind == "frame" { "section" } else { "frame" }, "id": s.id, "name": s.name(),
                         "box": s.rect.map(|r| r.json()), "objects": inside.len() }));
    }
    // Mind maps, by their roots.
    let root_of = |g: &Geo| -> Uuid {
        let mut cur = g;
        while let Some(p) = cur.parent.and_then(|p| by.get(&p)).filter(|p| p.kind == "mindmap") {
            cur = p;
        }
        cur.id
    };
    let mut maps: HashMap<Uuid, Vec<Uuid>> = HashMap::new();
    for g in geos.iter().filter(|g| g.kind == "mindmap" && !seen.contains(&g.id)) {
        maps.entry(root_of(g)).or_default().push(g.id);
    }
    for (root, ids) in &maps {
        seen.extend(ids.iter().copied());
        out.push(json!({ "kind": "mind map", "id": root, "name": by[root].name(), "box": boxed(ids).map(|r| r.json()), "objects": ids.len() }));
    }
    // Diagrams: objects joined by connectors.
    let mut adj: HashMap<Uuid, Vec<(Uuid, Uuid)>> = HashMap::new();
    for c in geos.iter().filter(|g| g.kind == "connector") {
        if let (Some(f), Some(t)) = (c.from, c.to) {
            adj.entry(f).or_default().push((t, c.id));
            adj.entry(t).or_default().push((f, c.id));
        }
    }
    for g in geos.iter().filter(|g| g.node() && adj.contains_key(&g.id)) {
        if seen.contains(&g.id) {
            continue;
        }
        let mut ids = vec![g.id];
        seen.insert(g.id);
        let mut k = 0;
        let mut connectors = 0;
        while k < ids.len() {
            for (n, c) in adj.get(&ids[k]).cloned().unwrap_or_default() {
                if seen.insert(c) {
                    connectors += 1;
                }
                if !seen.contains(&n) && by.get(&n).is_some_and(|x| x.node()) {
                    seen.insert(n);
                    ids.push(n);
                }
            }
            k += 1;
        }
        out.push(json!({ "kind": "diagram", "name": g.name(), "box": boxed(&ids).map(|r| r.json()), "objects": ids.len(), "connectors": connectors }));
    }
    let loose: Vec<Uuid> = geos.iter().filter(|g| g.node() && !seen.contains(&g.id)).map(|g| g.id).collect();
    if !loose.is_empty() {
        out.push(json!({ "kind": "loose objects", "box": boxed(&loose).map(|r| r.json()), "objects": loose.len() }));
    }
    json!(out)
}

// ---------------------------------------------------------------------------
// Layered layout

/// An edge of a graph to lay out: node indexes, and its label's size.
#[derive(Clone, Debug)]
pub struct LEdge {
    pub from: usize,
    pub to: usize,
    pub label: Option<(f64, f64)>,
}

/// How a connector runs: where it leaves and meets its objects (rels), its
/// runs (`('x', c)` a vertical run at x = c, `('y', c)` a horizontal one), and
/// where along it its label goes (a fraction of its length).
#[derive(Clone, Debug, Default)]
pub struct Route {
    pub from_rel: (f64, f64),
    pub to_rel: (f64, f64),
    pub runs: Vec<(char, f64)>,
    pub label_rel: Option<f64>,
    pub points: Vec<(f64, f64)>,
}

impl Route {
    /// The connector data keys of this route.
    pub fn data(&self) -> Value {
        let runs: Vec<Value> = self.runs.iter().map(|(a, c)| if *a == 'x' { json!({ ":x": r1(*c) }) } else { json!({ ":y": r1(*c) }) }).collect();
        let mut d = json!({
            ":from-rel": { ":rx": self.from_rel.0, ":ry": self.from_rel.1 },
            ":to-rel": { ":rx": self.to_rel.0, ":ry": self.to_rel.1 },
            ":edges": runs, ":connector-type": ":elbow",
        });
        if let Some(r) = self.label_rel {
            d[":text-anchor"] = json!({ ":rel": (r * 1000.0).round() / 1000.0 });
        }
        d
    }
}

#[derive(Clone, Debug, PartialEq)]
enum Kind {
    Real(usize),
    Label(usize),
    Lane(usize),
}

struct GNode {
    kind: Kind,
    cluster: Option<usize>,
    rank: usize,
    w: f64,
    h: f64,
    x: f64,
    up: Vec<usize>,
    down: Vec<usize>,
}

/// Gaps: between nodes in a layer, beside a lane or label, and the least
/// height of the band between two layers.
const NODE_GAP: f64 = 56.0;
const LANE_GAP: f64 = 24.0;
const BAND_MIN: f64 = 64.0;
const CHANNEL: f64 = 14.0;
const TRACK: f64 = 10.0;

/// Isotonic regression with separations: places `targets` (in order) as near
/// as they can be (least squares, by `weights`) with each at least `seps[i]`
/// after the one before.
fn place_in_order(targets: &[f64], weights: &[f64], seps: &[f64]) -> Vec<f64> {
    let n = targets.len();
    let mut off = vec![0.0; n];
    for i in 1..n {
        off[i] = off[i - 1] + seps[i - 1];
    }
    // Pool adjacent violators on t - off.
    let mut blocks: Vec<(f64, f64, usize)> = vec![]; // (weighted mean, weight, count)
    for i in 0..n {
        let mut b = (targets[i] - off[i], weights[i], 1usize);
        while let Some(&(m, w, c)) = blocks.last() {
            if m > b.0 {
                blocks.pop();
                b = ((m * w + b.0 * b.1) / (w + b.1), w + b.1, c + b.2);
            } else {
                break;
            }
        }
        blocks.push(b);
    }
    let mut out = Vec::with_capacity(n);
    for (m, _, c) in blocks {
        for _ in 0..c {
            let i = out.len();
            out.push(m + off[i]);
        }
    }
    out
}

/// A layer's order with each cluster's nodes together, where its nodes are on average.
fn regroup(rank: Vec<usize>, g: &[GNode]) -> Vec<usize> {
    let mut sum: HashMap<usize, (f64, f64)> = HashMap::new();
    for (i, &v) in rank.iter().enumerate() {
        if let Some(c) = g[v].cluster {
            let e = sum.entry(c).or_insert((0.0, 0.0));
            e.0 += i as f64;
            e.1 += 1.0;
        }
    }
    if sum.is_empty() {
        return rank;
    }
    let mut keyed: Vec<(f64, usize, usize, usize)> = rank
        .iter()
        .enumerate()
        .map(|(i, &v)| match g[v].cluster {
            Some(c) => (sum[&c].0 / sum[&c].1, c, i, v),
            None => (i as f64, usize::MAX, i, v),
        })
        .collect();
    keyed.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal).then(a.1.cmp(&b.1)).then(a.2.cmp(&b.2)));
    keyed.into_iter().map(|k| k.3).collect()
}

fn crossings(ranks: &[Vec<usize>], g: &[GNode]) -> usize {
    let mut pos = vec![0usize; g.len()];
    for r in ranks {
        for (i, &v) in r.iter().enumerate() {
            pos[v] = i;
        }
    }
    let mut n = 0;
    for r in ranks {
        let es: Vec<(usize, usize)> = r.iter().flat_map(|&u| g[u].down.iter().map(move |&v| (u, v))).map(|(u, v)| (pos[u], pos[v])).collect();
        for i in 0..es.len() {
            for j in i + 1..es.len() {
                let (a, b) = (es[i], es[j]);
                if (a.0 < b.0 && a.1 > b.1) || (a.0 > b.0 && a.1 < b.1) {
                    n += 1;
                }
            }
        }
    }
    n
}

/// Lays out a graph top to bottom (`dir` "TB"/"TD"; "LR" left to right,
/// "BT" and "RL" the other way): the top-left of each node (of `sizes`,
/// width and height), and a route for each edge. Self-loops get none.
#[cfg_attr(not(test), allow(dead_code))]
pub fn layered(sizes: &[(f64, f64)], edges: &[LEdge], dir: &str) -> (Vec<(f64, f64)>, Vec<Option<Route>>) {
    layered_with(sizes, &vec![false; sizes.len()], edges, dir)
}

/// `layered`, with the nodes whose connectors all leave and meet them at the
/// middle of their side (`tips`: diamonds, ellipses, whose outline has no
/// straight side to spread them along).
/// Whether a shape's connectors leave from the middle of its sides: an outline
/// with a point or a curve there.
pub fn tip_shape(shape: &str) -> bool {
    matches!(shape, "diamond" | "ellipse" | "hexagon" | "triangle" | "star" | "cloud")
}

pub fn layered_with(sizes: &[(f64, f64)], tips: &[bool], edges: &[LEdge], dir: &str) -> (Vec<(f64, f64)>, Vec<Option<Route>>) {
    layered_clustered(sizes, tips, &vec![None; sizes.len()], edges, dir)
}

/// Room between a cluster's nodes and the others in a layer (its section's
/// padding either side and a gap), and above and below it.
const CLUSTER_GAP: f64 = 96.0;
const CLUSTER_TOP: f64 = 64.0;
const CLUSTER_BOTTOM: f64 = 32.0;

/// `layered_with`, with clusters (`clusters`: each node's, as a subgraph's
/// nodes are drawn in a section): a cluster's nodes stay side by side in each
/// layer, with room around them for the section, which the others keep out of.
pub fn layered_clustered(sizes: &[(f64, f64)], tips: &[bool], clusters: &[Option<usize>], edges: &[LEdge], dir: &str) -> (Vec<(f64, f64)>, Vec<Option<Route>>) {
    let horizontal = matches!(dir, "LR" | "RL");
    // Laid out top to bottom; a horizontal layout has its sizes turned.
    let sz: Vec<(f64, f64)> = sizes.iter().map(|&(w, h)| if horizontal { (h, w) } else { (w, h) }).collect();
    let n = sz.len();
    if n == 0 {
        return (vec![], vec![]);
    }
    // 1. Cycles broken: edges back up a depth-first walk turn around.
    let mut out_adj: Vec<Vec<usize>> = vec![vec![]; n];
    for (i, e) in edges.iter().enumerate() {
        if e.from != e.to && e.from < n && e.to < n {
            out_adj[e.from].push(i);
        }
    }
    let mut state = vec![0u8; n];
    let mut reversed = vec![false; edges.len()];
    fn dfs(v: usize, edges: &[LEdge], out_adj: &[Vec<usize>], state: &mut [u8], reversed: &mut [bool]) {
        state[v] = 1;
        for &i in &out_adj[v] {
            let w = edges[i].to;
            if state[w] == 1 {
                reversed[i] = true;
            } else if state[w] == 0 {
                dfs(w, edges, out_adj, state, reversed);
            }
        }
        state[v] = 2;
    }
    for v in 0..n {
        if state[v] == 0 {
            dfs(v, edges, &out_adj, &mut state, &mut reversed);
        }
    }
    let oriented: Vec<Option<(usize, usize)>> = edges
        .iter()
        .enumerate()
        .map(|(i, e)| (e.from != e.to && e.from < n && e.to < n).then(|| if reversed[i] { (e.to, e.from) } else { (e.from, e.to) }))
        .collect();
    // 2. Layers by longest path; then each node with no edge in comes down to just above its first successor.
    let mut layer = vec![0usize; n];
    for _ in 0..n {
        let mut changed = false;
        for &(a, b) in oriented.iter().flatten() {
            if layer[b] < layer[a] + 1 {
                layer[b] = layer[a] + 1;
                changed = true;
            }
        }
        if !changed {
            break;
        }
    }
    for v in 0..n {
        let has_in = oriented.iter().flatten().any(|&(_, b)| b == v);
        let succ: Vec<usize> = oriented.iter().flatten().filter(|&&(a, _)| a == v).map(|&(_, b)| layer[b]).collect();
        if !has_in && !succ.is_empty() {
            layer[v] = succ.iter().min().unwrap() - 1;
        }
    }
    let depth = layer.iter().max().copied().unwrap_or(0) + 1;
    // 3. Ranks: layers at even ranks, the bands between them at odd ones. Each edge
    //    is a chain through the ranks between its ends: its label (or a lane) in its
    //    middle band, lanes elsewhere.
    let cluster_of = |v: usize| clusters.get(v).copied().flatten();
    let mut g: Vec<GNode> = (0..n)
        .map(|v| GNode { kind: Kind::Real(v), cluster: cluster_of(v), rank: 2 * layer[v], w: sz[v].0, h: sz[v].1, x: 0.0, up: vec![], down: vec![] })
        .collect();
    let mut chains: Vec<Vec<usize>> = vec![vec![]; edges.len()];
    for (i, o) in oriented.iter().enumerate() {
        let Some((a, b)) = *o else { continue };
        let (ra, rb) = (2 * layer[a], 2 * layer[b]);
        let label_rank = {
            let bands = (rb - ra) / 2; // bands crossed
            ra + 2 * ((bands - 1) / 2) + 1
        };
        let mut chain = vec![a];
        for r in ra + 1..rb {
            let (kind, w, h) = if r == label_rank {
                match edges[i].label {
                    Some((lw, lh)) => (Kind::Label(i), if horizontal { lh } else { lw } + 8.0, if horizontal { lw } else { lh }),
                    None => (Kind::Lane(i), 0.0, 0.0),
                }
            } else {
                (Kind::Lane(i), 0.0, 0.0)
            };
            // A lane between two nodes of a cluster is in it.
            let cluster = if cluster_of(a) == cluster_of(b) { cluster_of(a) } else { None };
            g.push(GNode { kind, cluster, rank: r, w, h, x: 0.0, up: vec![], down: vec![] });
            chain.push(g.len() - 1);
        }
        chain.push(b);
        for w in chain.windows(2) {
            g[w[0]].down.push(w[1]);
            g[w[1]].up.push(w[0]);
        }
        chains[i] = chain;
    }
    let nranks = 2 * depth - 1;
    let mut ranks: Vec<Vec<usize>> = vec![vec![]; nranks];
    for (i, v) in g.iter().enumerate() {
        ranks[v.rank].push(i);
    }
    // 4. Order: barycenter sweeps down and up, the best kept.
    let mut best = ranks.clone();
    let mut best_c = crossings(&ranks, &g);
    for it in 0..12 {
        let mut pos = vec![0f64; g.len()];
        for r in &ranks {
            for (i, &v) in r.iter().enumerate() {
                pos[v] = i as f64;
            }
        }
        let down = it % 2 == 0;
        let order: Vec<usize> = if down { (1..nranks).collect() } else { (0..nranks.saturating_sub(1)).rev().collect() };
        for r in order {
            let mut keyed: Vec<(f64, usize)> = ranks[r]
                .iter()
                .map(|&v| {
                    let ns = if down { &g[v].up } else { &g[v].down };
                    let k = if ns.is_empty() { pos[v] } else { ns.iter().map(|&u| pos[u]).sum::<f64>() / ns.len() as f64 };
                    (k, v)
                })
                .collect();
            keyed.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal));
            ranks[r] = regroup(keyed.into_iter().map(|(_, v)| v).collect(), &g);
            for (i, &v) in ranks[r].iter().enumerate() {
                pos[v] = i as f64;
            }
        }
        let c = crossings(&ranks, &g);
        if c < best_c {
            best_c = c;
            best = ranks.clone();
        }
    }
    let ranks: Vec<Vec<usize>> = best.into_iter().map(|r| regroup(r, &g)).collect();
    // 5. Places across: packed, then pulled towards the neighbours (lanes harder, to run straight).
    let sep = |a: &GNode, b: &GNode| -> f64 {
        let gap = if matches!(a.kind, Kind::Real(_)) && matches!(b.kind, Kind::Real(_)) { NODE_GAP } else { LANE_GAP };
        let apart = if a.cluster != b.cluster && (a.cluster.is_some() || b.cluster.is_some()) { CLUSTER_GAP } else { 0.0 };
        (a.w + b.w) / 2.0 + gap + apart
    };
    for r in &ranks {
        let mut x = 0.0;
        for (i, &v) in r.iter().enumerate() {
            if i > 0 {
                x += sep(&g[r[i - 1]], &g[v]);
            }
            g[v].x = x;
        }
    }
    for it in 0..16 {
        let down = it % 2 == 0;
        let both = it >= 12;
        let order: Vec<usize> = if down { (0..nranks).collect() } else { (0..nranks).rev().collect() };
        for r in order {
            let rk = &ranks[r];
            if rk.is_empty() {
                continue;
            }
            let targets: Vec<f64> = rk
                .iter()
                .map(|&v| {
                    let mut ns: Vec<usize> = if both { g[v].up.iter().chain(g[v].down.iter()).copied().collect() } else if down { g[v].up.clone() } else { g[v].down.clone() };
                    if ns.is_empty() {
                        ns = g[v].up.iter().chain(g[v].down.iter()).copied().collect();
                    }
                    if ns.is_empty() { g[v].x } else { ns.iter().map(|&u| g[u].x).sum::<f64>() / ns.len() as f64 }
                })
                .collect();
            let weights: Vec<f64> = rk.iter().map(|&v| if matches!(g[v].kind, Kind::Real(_)) { 1.0 } else { 4.0 }).collect();
            let seps: Vec<f64> = rk.windows(2).map(|w| sep(&g[w[0]], &g[w[1]])).collect();
            let xs = place_in_order(&targets, &weights, &seps);
            for (i, &v) in rk.iter().enumerate() {
                g[v].x = xs[i];
            }
        }
    }
    // A cluster's section spans its nodes' places in all its layers: the others in those
    // layers move out of it, with what is beyond them on their side.
    for _ in 0..3 {
        let mut ext: HashMap<usize, (f64, f64, usize, usize)> = HashMap::new();
        for v in g.iter().filter(|v| matches!(v.kind, Kind::Real(_))) {
            if let Some(c) = v.cluster {
                let e = ext.entry(c).or_insert((f64::MAX, f64::MIN, v.rank, v.rank));
                *e = (e.0.min(v.x - v.w / 2.0), e.1.max(v.x + v.w / 2.0), e.2.min(v.rank), e.3.max(v.rank));
            }
        }
        let mut moved = false;
        for (c, (x0, x1, r0, r1)) in ext {
            let (x0, x1) = (x0 - CLUSTER_GAP / 2.0, x1 + CLUSTER_GAP / 2.0);
            let mid = (x0 + x1) / 2.0;
            for r in r0..=r1 {
                let rk = ranks[r].clone();
                for (i, &v) in rk.iter().enumerate() {
                    if g[v].cluster == Some(c) || matches!(g[v].kind, Kind::Lane(_)) {
                        continue;
                    }
                    let (l, rr) = (g[v].x - g[v].w / 2.0, g[v].x + g[v].w / 2.0);
                    if rr <= x0 || l >= x1 {
                        continue;
                    }
                    moved = true;
                    if g[v].x < mid {
                        let d = rr - x0;
                        for &u in &rk[..=i] {
                            g[u].x -= d;
                        }
                    } else {
                        let d = x1 - l;
                        for &u in &rk[i..] {
                            g[u].x += d;
                        }
                    }
                }
            }
        }
        if !moved {
            break;
        }
    }
    // Straight where they nearly are: a chain's step that would jog a few pixels
    // doesn't, when either end can move over within its layer.
    let mut slot = vec![0usize; g.len()];
    for r in &ranks {
        for (i, &v) in r.iter().enumerate() {
            slot[v] = i;
        }
    }
    for _ in 0..3 {
        for c in &chains {
            for w in c.windows(2) {
                let (p, q) = (w[0], w[1]);
                let dx = g[q].x - g[p].x;
                if dx.abs() < 0.5 || dx.abs() > 24.0 {
                    continue;
                }
                for (v, to) in [(q, g[p].x), (p, g[q].x)] {
                    let rk = &ranks[g[v].rank];
                    let i = slot[v];
                    let left_ok = i == 0 || to - g[rk[i - 1]].x >= sep(&g[rk[i - 1]], &g[v]) - 0.01;
                    let right_ok = i + 1 >= rk.len() || g[rk[i + 1]].x - to >= sep(&g[v], &g[rk[i + 1]]) - 0.01;
                    if left_ok && right_ok {
                        g[v].x = to;
                        break;
                    }
                }
            }
        }
    }
    // 6. Ports: where each chain leaves its first node and meets its last: over the
    //    lane it runs to where the side reaches (so it needn't jog), else spread along
    //    the side in the order of where they go; a tip's (diamond, ellipse) from its middle.
    let mut out_port: HashMap<usize, f64> = HashMap::new();
    let mut in_port: HashMap<usize, f64> = HashMap::new();
    for v in 0..n {
        let (left, w) = (g[v].x - g[v].w / 2.0, g[v].w.max(1.0));
        for (ports, side) in [(&mut out_port, true), (&mut in_port, false)] {
            let mut cs: Vec<(f64, usize)> = chains
                .iter()
                .enumerate()
                .filter(|(_, c)| c.len() >= 2 && (if side { c[0] } else { *c.last().unwrap() }) == v)
                .map(|(i, c)| (g[if side { c[1] } else { c[c.len() - 2] }].x, i))
                .collect();
            if tips.get(v).copied().unwrap_or(false) {
                for (_, i) in cs {
                    ports.insert(i, 0.5);
                }
                continue;
            }
            cs.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal));
            let (lo, hi) = (left + 0.15 * w, left + 0.85 * w);
            let k = cs.len();
            let step = if k > 1 { ((hi - lo) / (k - 1) as f64).min(24.0) } else { 0.0 };
            let mut xs: Vec<f64> = cs.iter().map(|(x, _)| x.clamp(lo, hi)).collect();
            if k == 1 && (cs[0].0 < lo || cs[0].0 > hi) {
                xs[0] = left + w / 2.0;
            }
            for j in 1..k {
                xs[j] = xs[j].max(xs[j - 1] + step);
            }
            for j in (0..k.saturating_sub(1)).rev() {
                if xs[j + 1] > hi {
                    xs[j + 1] = hi;
                }
                xs[j] = xs[j].min(xs[j + 1] - step);
            }
            for (j, (_, i)) in cs.into_iter().enumerate() {
                ports.insert(i, ((xs[j].clamp(lo, hi) - left) / w * 1000.0).round() / 1000.0);
            }
        }
    }
    let port_x = |v: usize, rx: f64| g[v].x - g[v].w / 2.0 + rx * g[v].w;
    // 7. Jogs: each change of place between ranks runs across a channel of a band, on a
    //    track of its own there.
    struct Jog {
        chain: usize,
        step: usize,
        band: usize,
        upper: bool,
        x0: f64,
        x1: f64,
    }
    let mut jogs: Vec<Jog> = vec![];
    let mut xs_of: Vec<Vec<f64>> = vec![vec![]; chains.len()];
    for (ci, c) in chains.iter().enumerate() {
        if c.len() < 2 {
            continue;
        }
        let mut xs: Vec<f64> = c.iter().map(|&v| g[v].x).collect();
        xs[0] = port_x(c[0], out_port[&ci]);
        let last = c.len() - 1;
        xs[last] = port_x(c[last], in_port[&ci]);
        for s in 0..last {
            if (xs[s] - xs[s + 1]).abs() > 0.5 {
                let r = g[c[s]].rank;
                let (band, upper) = if r % 2 == 0 { (r + 1, true) } else { (r, false) };
                jogs.push(Jog { chain: ci, step: s, band, upper, x0: xs[s].min(xs[s + 1]), x1: xs[s].max(xs[s + 1]) });
            }
        }
        xs_of[ci] = xs;
    }
    let mut tracks: HashMap<(usize, usize), usize> = HashMap::new(); // (chain, step) -> track
    let mut ntracks: HashMap<(usize, bool), usize> = HashMap::new();
    let mut by_channel: HashMap<(usize, bool), Vec<&Jog>> = HashMap::new();
    for j in &jogs {
        by_channel.entry((j.band, j.upper)).or_default().push(j);
    }
    for (key, mut js) in by_channel {
        js.sort_by(|a, b| a.x0.partial_cmp(&b.x0).unwrap_or(std::cmp::Ordering::Equal));
        let mut ends: Vec<f64> = vec![];
        for j in js {
            let t = match ends.iter().position(|&e| e + 12.0 < j.x0) {
                Some(t) => t,
                None => {
                    ends.push(f64::MIN);
                    ends.len() - 1
                }
            };
            ends[t] = j.x1;
            tracks.insert((j.chain, j.step), t);
        }
        ntracks.insert(key, ends.len());
    }
    // 8. Places down: each layer as tall as its tallest node, each band as its channels and labels.
    let mut top = vec![0f64; nranks];
    let mut height = vec![0f64; nranks];
    let channel_h = |band: usize, upper: bool| -> f64 {
        let t = ntracks.get(&(band, upper)).copied().unwrap_or(0);
        if t == 0 { CHANNEL } else { CHANNEL + TRACK * t as f64 }
    };
    // The layers where each cluster starts and ends: room above for its section's title, below for its edge.
    let mut first_rank: HashMap<usize, usize> = HashMap::new();
    let mut last_rank: HashMap<usize, usize> = HashMap::new();
    for v in g.iter().filter(|v| matches!(v.kind, Kind::Real(_))) {
        if let Some(c) = v.cluster {
            let f = first_rank.entry(c).or_insert(v.rank);
            *f = (*f).min(v.rank);
            let l = last_rank.entry(c).or_insert(v.rank);
            *l = (*l).max(v.rank);
        }
    }
    let mut y = 0.0;
    for r in 0..nranks {
        top[r] = y;
        height[r] = if r % 2 == 0 {
            ranks[r].iter().map(|&v| g[v].h).fold(0.0, f64::max)
        } else {
            let lh = ranks[r].iter().map(|&v| g[v].h).fold(0.0, f64::max);
            let starts = first_rank.values().any(|&f| f == r + 1);
            let ends = last_rank.values().any(|&l| l + 1 == r);
            (channel_h(r, true) + lh + channel_h(r, false)).max(BAND_MIN)
                + if starts { CLUSTER_TOP } else { 0.0 }
                + if ends { CLUSTER_BOTTOM } else { 0.0 }
        };
        y += height[r];
    }
    let total_h = y;
    let node_y = |v: usize| -> f64 {
        let r = g[v].rank;
        if r % 2 == 0 { top[r] + (height[r] - g[v].h) / 2.0 } else { top[r] + height[r] / 2.0 }
    };
    let jog_y = |band: usize, upper: bool, t: usize| -> f64 {
        if upper {
            top[band] + CHANNEL / 2.0 + 4.0 + TRACK * t as f64
        } else {
            top[band] + height[band] - CHANNEL / 2.0 - 4.0 - TRACK * t as f64
        }
    };
    let min_x = g.iter().filter(|v| matches!(v.kind, Kind::Real(_))).map(|v| v.x - v.w / 2.0).fold(f64::MAX, f64::min);
    let flip_y = dir == "BT" || dir == "RL";
    // Back to the caller's axes.
    let turn = |x: f64, y: f64| -> (f64, f64) {
        let x = x - min_x;
        let y = if flip_y { total_h - y } else { y };
        if horizontal { (y, x) } else { (x, y) }
    };
    let positions: Vec<(f64, f64)> = (0..n)
        .map(|v| {
            let (x, y) = (g[v].x - g[v].w / 2.0, node_y(v));
            let (x, y) = if flip_y { (x, y + g[v].h) } else { (x, y) };
            let (px, py) = turn(x, y);
            (px.round(), py.round())
        })
        .collect();
    // 9. Routes.
    let mut routes: Vec<Option<Route>> = vec![None; edges.len()];
    for (ci, c) in chains.iter().enumerate() {
        if c.len() < 2 {
            continue;
        }
        let xs = &xs_of[ci];
        let (a, b) = (c[0], *c.last().unwrap());
        let start = (xs[0], node_y(a) + g[a].h);
        let end = (*xs.last().unwrap(), node_y(b));
        let mut pts = vec![start];
        let mut label_at: Option<(f64, f64)> = None;
        for s in 0..c.len() - 1 {
            if let Some(&t) = tracks.get(&(ci, s)) {
                let r = g[c[s]].rank;
                let (band, upper) = if r % 2 == 0 { (r + 1, true) } else { (r, false) };
                let jy = jog_y(band, upper, t);
                pts.push((xs[s], jy));
                pts.push((xs[s + 1], jy));
            }
            if matches!(g[c[s + 1]].kind, Kind::Label(_)) {
                label_at = Some((xs[s + 1], node_y(c[s + 1])));
            }
        }
        pts.push(end);
        pts.dedup_by(|p, q| (p.0 - q.0).abs() < 0.01 && (p.1 - q.1).abs() < 0.01);
        // The label's place along the line; a label with no band of its own (an edge
        // between neighbouring layers with no label room) goes mid-way.
        let total = path_length(&pts);
        let label_rel = edges[ci].label.map(|_| match label_at {
            Some(p) => {
                let mut len = 0.0;
                let mut found = total / 2.0;
                for w in pts.windows(2) {
                    let seg = ((w[1].0 - w[0].0).powi(2) + (w[1].1 - w[0].1).powi(2)).sqrt();
                    let on = (w[0].0 - p.0).abs() < 0.5 && (w[1].0 - p.0).abs() < 0.5 && p.1 >= w[0].1.min(w[1].1) - 0.5 && p.1 <= w[0].1.max(w[1].1) + 0.5;
                    if on {
                        found = len + (p.1 - w[0].1).abs();
                        break;
                    }
                    len += seg;
                }
                if total > 0.0 { found / total } else { 0.5 }
            }
            None => 0.5,
        });
        // Runs between the corners (in the layout's axes: x across, y down).
        let mut runs: Vec<(char, f64)> = vec![];
        for w in pts.windows(2) {
            let run = if (w[0].0 - w[1].0).abs() < 0.01 { ('x', w[0].0) } else { ('y', w[0].1) };
            if runs.last() != Some(&run) {
                runs.push(run);
            }
        }
        let (fa, fb) = (out_port[&ci], in_port[&ci]);
        let mut route = Route { from_rel: (fa, 1.0), to_rel: (fb, 0.0), runs, label_rel, points: pts.clone() };
        // Back to the caller's axes.
        let turn_run = |(a, v): (char, f64)| -> (char, f64) {
            let (a, v) = match a {
                'x' => ('x', v - min_x),
                _ => ('y', if flip_y { total_h - v } else { v }),
            };
            if horizontal { (if a == 'x' { 'y' } else { 'x' }, v) } else { (a, v) }
        };
        let turn_rel = |(rx, ry): (f64, f64)| -> (f64, f64) {
            let ry = if flip_y { 1.0 - ry } else { ry };
            if horizontal { (ry, rx) } else { (rx, ry) }
        };
        route.runs = route.runs.into_iter().map(turn_run).collect();
        route.from_rel = turn_rel(route.from_rel);
        route.to_rel = turn_rel(route.to_rel);
        route.points = route.points.into_iter().map(|(x, y)| turn(x, y)).collect();
        if reversed[ci] {
            route.runs.reverse();
            route.points.reverse();
            std::mem::swap(&mut route.from_rel, &mut route.to_rel);
            route.label_rel = route.label_rel.map(|r| 1.0 - r);
        }
        routes[ci] = Some(route);
    }
    (positions, routes)
}

// ---------------------------------------------------------------------------
// Rows and grids

/// Places rows of objects (sizes; `heading`: a text that heads its row, above
/// it) from (0, 0) with `gap` between them: the top-left of each, and the
/// size of the whole.
pub fn rows(rows: &[Vec<((f64, f64), bool)>], gap: f64) -> (Vec<Vec<(f64, f64)>>, (f64, f64)) {
    let mut out = vec![];
    let mut y = 0.0;
    let mut width: f64 = 0.0;
    for row in rows {
        let mut placed = vec![];
        let mut x = 0.0;
        let mut row_h: f64 = 0.0;
        let heading = row.first().is_some_and(|(_, h)| *h);
        if heading {
            let ((w, h), _) = row[0];
            placed.push((0.0, y));
            y += h + 12.0;
            width = width.max(w);
        }
        for ((w, h), _) in row.iter().skip(heading as usize) {
            placed.push((x, y));
            x += w + gap;
            row_h = row_h.max(*h);
        }
        width = width.max(x - gap);
        y += row_h + gap * 2.0;
        out.push(placed);
    }
    (out, (width, (y - gap * 2.0).max(0.0)))
}

// ---------------------------------------------------------------------------
// Mind maps

/// A mind map node to place: its parent's index (none for the root), size,
/// level and side (left of the root, or above in a vertical map).
#[derive(Clone, Debug)]
pub struct MNode {
    pub parent: Option<usize>,
    pub w: f64,
    pub h: f64,
    pub level: i64,
    pub before: bool,
}

const MM_GAP: f64 = 96.0;

fn vmargin(level: i64) -> f64 {
    match level {
        0 => 0.0,
        1 => 18.0,
        _ => 12.0,
    }
}

/// The rects of a mind map's nodes, the root at (x, y), as
/// board.mindmap.layout places them (horizontal: children beside their
/// parent, centred on it; vertical: below).
pub fn mindmap(nodes: &[MNode], x: f64, y: f64, vertical: bool) -> Vec<Rect> {
    let kids: Vec<Vec<usize>> = (0..nodes.len()).map(|i| (0..nodes.len()).filter(|&j| nodes[j].parent == Some(i)).collect()).collect();
    let along = |i: usize| if vertical { (nodes[i].h, nodes[i].w) } else { (nodes[i].w, nodes[i].h) };
    let across = |i: usize| along(i).1;
    fn extent(i: usize, nodes: &[MNode], kids: &[Vec<usize>], across: &dyn Fn(usize) -> f64) -> f64 {
        let own = across(i) + 2.0 * vmargin(nodes[i].level);
        let mut best = own;
        for side in [false, true] {
            let ks: Vec<usize> = kids[i].iter().copied().filter(|&k| nodes[i].level != 0 || nodes[k].before == side).collect();
            if ks.is_empty() || (nodes[i].level != 0 && side) {
                continue;
            }
            let col: f64 = ks.iter().map(|&k| extent(k, nodes, kids, across)).sum::<f64>()
                + 2.0 * (vmargin(nodes[i].level) - vmargin(nodes[i].level + 1)).max(0.0);
            best = best.max(col);
        }
        best
    }
    let mut out = vec![Rect::new(0.0, 0.0, 0.0, 0.0); nodes.len()];
    #[allow(clippy::too_many_arguments)]
    fn place(i: usize, pos: f64, center: f64, nodes: &[MNode], kids: &[Vec<usize>], along: &dyn Fn(usize) -> (f64, f64), across: &dyn Fn(usize) -> f64, out: &mut [Rect], vertical: bool, before_side: bool) {
        let (al, ac) = along(i);
        // pos: where the node starts along the map (its left, or its top); its right/left for nodes before the root.
        let start = if before_side { pos - al } else { pos };
        out[i] = if vertical { Rect::new(center - ac / 2.0, start, ac, al) } else { Rect::new(start, center - ac / 2.0, al, ac) };
        for side in [false, true] {
            let ks: Vec<usize> = kids[i]
                .iter()
                .copied()
                .filter(|&k| if nodes[i].level == 0 { nodes[k].before == side } else { side == before_side })
                .collect();
            if ks.is_empty() {
                continue;
            }
            let hs: Vec<f64> = ks.iter().map(|&k| extent(k, nodes, kids, across)).collect();
            let total: f64 = hs.iter().sum();
            let mut top = center - total / 2.0;
            for (k, h) in ks.iter().zip(hs) {
                let next = if side { start - MM_GAP } else { start + al + MM_GAP };
                place(*k, next, top + h / 2.0, nodes, kids, along, across, out, vertical, side);
                top += h;
            }
        }
    }
    if let Some(root) = nodes.iter().position(|n| n.parent.is_none()) {
        let (al, ac) = along(root);
        let center = if vertical { x + ac / 2.0 } else { y + ac / 2.0 };
        let pos = if vertical { y } else { x };
        let _ = al;
        place(root, pos, center, nodes, &kids, &along, &across, &mut out, vertical, false);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn no_overlaps(ps: &[(f64, f64)], sizes: &[(f64, f64)]) {
        for i in 0..ps.len() {
            for j in i + 1..ps.len() {
                let a = Rect::new(ps[i].0, ps[i].1, sizes[i].0, sizes[i].1);
                let b = Rect::new(ps[j].0, ps[j].1, sizes[j].0, sizes[j].1);
                assert!(a.intersect(&b).is_none(), "{i} and {j} overlap: {a:?} {b:?}");
            }
        }
    }

    fn through_nothing(ps: &[(f64, f64)], sizes: &[(f64, f64)], edges: &[LEdge], routes: &[Option<Route>]) {
        for (i, r) in routes.iter().enumerate() {
            let Some(r) = r else { continue };
            for v in 0..ps.len() {
                if v == edges[i].from || v == edges[i].to {
                    continue;
                }
                let rect = Rect::new(ps[v].0, ps[v].1, sizes[v].0, sizes[v].1).inset(2.0);
                assert!(!r.points.windows(2).any(|w| segment_hits(w[0], w[1], &rect)), "edge {i} runs through node {v}: {:?}", r.points);
            }
        }
    }

    fn obj(kind: &str, x: f64, y: f64, w: f64, h: f64) -> (Uuid, Value) {
        (Uuid::new_v4(), json!({ ":object-type": format!(":{kind}"), ":rect": { ":x": x, ":y": y, ":width": w, ":height": h },
                                 ":content": { "b": { ":tag": ":p", ":idx": "10", ":content": [kind] } } }))
    }

    #[test]
    fn the_report_names_what_collides() {
        let a = obj("shape", 0.0, 0.0, 192.0, 96.0);
        let b = obj("shape", 100.0, 50.0, 192.0, 96.0);
        let c = obj("shape", 0.0, 400.0, 192.0, 96.0);
        let d = obj("shape", 0.0, 200.0, 192.0, 96.0);
        // a -> c straight down, through d; its label "go" on d too.
        let conn = (Uuid::new_v4(), json!({ ":object-type": ":connector", ":from-id": a.0.to_string(), ":to-id": c.0.to_string(),
            ":from-rel": { ":rx": 0.5, ":ry": 1 }, ":to-rel": { ":rx": 0.5, ":ry": 0 }, ":connector-type": ":straight",
            ":content": { "b": { ":tag": ":p", ":idx": "10", ":content": ["go"] } } }));
        let geos = geometry(&[a.clone(), b.clone(), c.clone(), d.clone(), conn.clone()]);
        let r = report(&geos, None);
        assert_eq!(r["ok"], json!(false));
        assert_eq!(r["overlaps"].as_array().unwrap().len(), 1);
        assert_eq!(r["overlaps"][0]["a"], json!(a.0));
        assert_eq!(r["connectors_through_objects"][0]["through"], json!(d.0));
        assert!(r["label_collisions"].as_array().unwrap().iter().any(|l| l["on"] == json!(d.0)));
        // Only what one call made: the others are counted, not listed.
        let only_c: HashSet<Uuid> = [c.0].into();
        let r = report(&geos, Some(&only_c));
        assert_eq!(r["overlaps"].as_array().unwrap().len(), 0);
        assert!(r["elsewhere_on_board"].as_u64().unwrap() >= 1);
        let rs = regions(&geos);
        assert!(rs.as_array().unwrap().iter().any(|r| r["kind"] == "diagram"));
    }

    #[test]
    fn regression_keeps_order_and_gaps() {
        assert_eq!(place_in_order(&[0.0, 0.0], &[1.0, 1.0], &[10.0]), vec![-5.0, 5.0]);
        assert_eq!(place_in_order(&[0.0, 100.0], &[1.0, 1.0], &[10.0]), vec![0.0, 100.0]);
    }

    #[test]
    fn layered_graphs_overlap_nothing_and_route_around_nodes() {
        let sizes = vec![(192.0, 96.0); 6];
        let e = |a, b, l: bool| LEdge { from: a, to: b, label: l.then_some((60.0, 28.0)) };
        // A long edge (0 -> 4) past the middle layers, a cycle back (4 -> 1), labels.
        let edges = vec![e(0, 1, true), e(0, 2, true), e(1, 3, false), e(2, 3, true), e(3, 4, false), e(0, 4, true), e(4, 1, true), e(2, 5, false)];
        for dir in ["TB", "LR", "BT"] {
            let (ps, routes) = layered(&sizes, &edges, dir);
            no_overlaps(&ps, &sizes);
            through_nothing(&ps, &sizes, &edges, &routes);
            assert!(routes.iter().all(|r| r.is_some()));
        }
        let (ps, _) = layered(&sizes, &edges, "TB");
        assert!(ps[0].1 < ps[1].1 && ps[1].1 < ps[3].1 && ps[3].1 < ps[4].1, "down the layers");
        let (ps, _) = layered(&sizes, &edges, "LR");
        assert!(ps[0].0 < ps[1].0 && ps[3].0 < ps[4].0, "left to right");
    }

    #[test]
    fn clusters_keep_others_out_of_their_sections() {
        let sizes = vec![(160.0, 80.0); 7];
        let e = |a, b| LEdge { from: a, to: b, label: None };
        // 0 -> 1, 2 (cluster 0: 1, 3, 4), 2 (cluster 1: 2, 5), 6 out of both.
        let edges = vec![e(0, 1), e(0, 2), e(1, 3), e(1, 4), e(2, 5), e(0, 6), e(6, 4)];
        let clusters = vec![None, Some(0), Some(1), Some(0), Some(0), Some(1), None];
        let (ps, _) = layered_clustered(&sizes, &[false; 7], &clusters, &edges, "TB");
        for c in [0usize, 1] {
            let members: Vec<usize> = (0..7).filter(|&v| clusters[v] == Some(c)).collect();
            let r = members.iter().map(|&v| Rect::new(ps[v].0, ps[v].1, 160.0, 80.0)).reduce(|a, b| a.union(&b)).unwrap();
            let section = Rect::new(r.x - 30.0, r.y - 60.0, r.w + 60.0, r.h + 90.0);
            for v in (0..7).filter(|&v| clusters[v] != Some(c)) {
                assert!(section.intersect(&Rect::new(ps[v].0, ps[v].1, 160.0, 80.0)).is_none(), "node {v} in cluster {c}'s section");
            }
        }
    }

    #[test]
    fn labels_have_room_of_their_own() {
        let sizes = vec![(120.0, 60.0); 4];
        let e = |a, b| LEdge { from: a, to: b, label: Some((100.0, 28.0)) };
        let edges = vec![e(0, 1), e(0, 2), e(0, 3)];
        let (ps, routes) = layered(&sizes, &edges, "TB");
        let labels: Vec<Rect> = routes
            .iter()
            .map(|r| {
                let r = r.as_ref().unwrap();
                let (cx, cy) = point_at(&r.points, path_length(&r.points) * r.label_rel.unwrap());
                Rect::new(cx - 50.0, cy - 14.0, 100.0, 28.0)
            })
            .collect();
        for i in 0..labels.len() {
            for j in i + 1..labels.len() {
                assert!(labels[i].intersect(&labels[j]).is_none(), "labels {i} {j}");
            }
            for (k, p) in ps.iter().enumerate() {
                assert!(labels[i].intersect(&Rect::new(p.0, p.1, 120.0, 60.0)).is_none(), "label {i} on node {k}");
            }
        }
    }

    #[test]
    fn rows_head_with_their_text() {
        let (ps, (w, h)) = rows(&[vec![((300.0, 24.0), true), ((240.0, 240.0), false), ((240.0, 240.0), false)]], 24.0);
        assert_eq!(ps[0], vec![(0.0, 0.0), (0.0, 36.0), (264.0, 36.0)]);
        assert_eq!((w, h), (504.0, 276.0));
    }

    #[test]
    fn mind_maps_stack_their_branches() {
        let n = |p: Option<usize>, level| MNode { parent: p, w: 100.0, h: 40.0, level, before: false };
        let nodes = vec![n(None, 0), n(Some(0), 1), n(Some(0), 1), n(Some(1), 2), n(Some(1), 2)];
        let r = mindmap(&nodes, 0.0, 0.0, false);
        assert_eq!(r[0].x, 0.0);
        assert_eq!(r[1].x, 196.0);
        assert!(r[1].bottom() <= r[2].y, "branches don't overlap");
        assert!(r[3].bottom() <= r[4].y);
        // The root in the middle of its branches' column.
        assert!(r[1].y < r[0].cy() && r[0].cy() < r[2].bottom());
    }
}
