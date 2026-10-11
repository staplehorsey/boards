//! The `layout_objects` tool: lays objects of a board out with the layouts of
//! agent_layout (a layered graph with routed connectors, rows and grids,
//! mind maps), puts them in a section fitted around them, and answers their
//! new boxes and the layout report.

use std::collections::{HashMap, HashSet};

use serde_json::{json, Value};
use uuid::Uuid;

use crate::agent_layout::{bounds, geometry, layered_with, mindmap, rect_of, report, rows, LEdge, MNode, Rect};
use crate::agent_text as tx;
use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, ItemWrite};
use crate::mcp::{arg, item_for, opt_arg};
use crate::state::AppState;
use crate::transit;
use crate::workspaces::Role;

pub fn tools() -> Vec<Value> {
    let id = json!({"type": "string", "description": "a UUID"});
    vec![json!({
        "name": "layout_objects",
        "description": "Lays objects of a board out for you, so they don't overlap and connectors don't cross shapes or each other's labels. \
mode graph: the shapes (ids, or all the board's) and the connectors between them in layers (direction TB top to bottom, or LR), each \
connector routed around the shapes with room for its label (as Mermaid/dagre lay flowcharts out). rows: rows of objects (rows: [[ids], ...]) \
with even gaps; a text first in a row is its heading, above it. grid: objects (ids) in columns. column / row: one line of them. tidy: every \
connected group of shapes laid out as a graph where it is, and mind maps laid out. within: a section to put them in, fitted around them. \
x, y: where the top-left goes (default: where they are). Answers each object's new box and the layout report.",
        "inputSchema": { "type": "object", "properties": {
            "board_id": id,
            "mode": {"type": "string", "enum": ["graph", "rows", "grid", "row", "column", "tidy"]},
            "ids": {"type": "array", "items": id},
            "rows": {"type": "array", "items": {"type": "array", "items": id}},
            "direction": {"type": "string", "enum": ["TB", "LR", "BT", "RL"]},
            "columns": {"type": "integer"},
            "gap": {"type": "number", "description": "between objects in rows, grids, rows and columns (default 24)"},
            "within": {"type": "string", "description": "a section (id) to place them in; it is fitted around them"},
            "x": {"type": "number"}, "y": {"type": "number"}
        }, "required": ["board_id", "mode"] }
    })]
}

fn is_shape_like(d: &Value) -> bool {
    matches!(d[":object-type"].as_str(), Some(":shape" | ":simple-note" | ":text" | ":task" | ":stack" | ":link" | ":attachment" | ":code" | ":icon" | ":w-shape"))
}

fn r1(v: f64) -> f64 {
    (v * 10.0).round() / 10.0
}

fn uuid_at(d: &Value, k: &str) -> Option<Uuid> {
    d[k].as_str().and_then(|s| Uuid::parse_str(s).ok())
}

/// The root of the mind map node `id` is in.
pub fn mindmap_root(data: &HashMap<Uuid, Value>, id: Uuid) -> Uuid {
    let mut cur = id;
    for _ in 0..1000 {
        match uuid_at(&data[&cur], ":parent-object-id").filter(|p| data.get(p).is_some_and(|d| d[":object-type"].as_str() == Some(":mindmap"))) {
            Some(p) => cur = p,
            None => break,
        }
    }
    cur
}

/// Lays the mind map of `root` out again where its root is (as the client
/// will: agent_layout::mindmap), its nodes sized to their text; answers the
/// nodes it placed.
pub fn relayout_mindmap(data: &mut HashMap<Uuid, Value>, order: &[Uuid], root: Uuid) -> Vec<Uuid> {
    let mut members = vec![root];
    let mut k = 0;
    while k < members.len() {
        let p = members[k].to_string();
        for i in order {
            if data[i][":object-type"].as_str() == Some(":mindmap") && data[i][":parent-object-id"].as_str() == Some(p.as_str()) {
                members.push(*i);
            }
        }
        k += 1;
    }
    let index: HashMap<Uuid, usize> = members.iter().enumerate().map(|(i, id)| (*id, i)).collect();
    let nodes: Vec<MNode> = members
        .iter()
        .map(|id| {
            let d = &data[id];
            let level = d[":level"].as_i64().unwrap_or(0);
            let (w, h) = tx::mindmap_node_size(&crate::agent::text_of(&d[":content"]), level);
            let side = d[":style"][":side"].as_str().or(d[":inherited-style"][":side"].as_str());
            MNode { parent: uuid_at(d, ":parent-object-id").and_then(|p| index.get(&p).copied()), w, h, level, before: matches!(side, Some(":left" | ":top")) }
        })
        .collect();
    let Some(r0) = rect_of(&data[&root]) else { return vec![] };
    let vertical = data[&root][":inherited-style"][":layout"].as_str() == Some(":vertical");
    for (id, r) in members.iter().zip(mindmap(&nodes, r0.x, r0.y, vertical)) {
        let d = data.get_mut(id).unwrap();
        d[":rect"] = json!({ ":x": r.x.round(), ":y": r.y.round(), ":width": r.w, ":height": r.h });
        d[":needs-relayout?"] = json!(true);
    }
    members
}

pub async fn call(st: &AppState, user: &CurrentUser, name: &str, a: &Value) -> ApiResult<Option<Value>> {
    if name != "layout_objects" {
        return Ok(None);
    }
    let board: Uuid = arg(a, "board_id")?;
    let b = item_for(st, user, board, Role::Member).await?;
    crate::billing::check_writable(st, b.workspace_id).await?;
    let mode: String = arg(a, "mode")?;
    let gap = opt_arg::<f64>(a, "gap")?.unwrap_or(24.0);
    let given = (opt_arg::<f64>(a, "x")?, opt_arg::<f64>(a, "y")?);
    let children: Vec<crate::items::Item> = items::children(&st.db, board).await?.into_iter().filter(|i| i.item_type == "object").collect();
    let order: Vec<Uuid> = children.iter().map(|i| i.item_id).collect();
    let mut data: HashMap<Uuid, Value> = children.iter().map(|i| (i.item_id, transit::decode(&i.data))).collect();
    let known = |data: &HashMap<Uuid, Value>, id: &Uuid| -> ApiResult<()> {
        if data.contains_key(id) { Ok(()) } else { Err(ApiError::BadRequest(format!("{id} isn't on this board"))) }
    };
    let ids: Option<Vec<Uuid>> = opt_arg(a, "ids")?;
    for id in ids.iter().flatten() {
        known(&data, id)?;
    }
    let within: Option<Uuid> = opt_arg(a, "within")?;
    if let Some(w) = within {
        known(&data, &w)?;
        if data[&w][":object-type"].as_str() != Some(":frame") {
            return Err(ApiError::BadRequest("within is a section or frame".into()));
        }
    }
    let rect = |data: &HashMap<Uuid, Value>, id: &Uuid| rect_of(&data[id]).unwrap_or(Rect::new(0.0, 0.0, 0.0, 0.0));
    // Where the arrangement's top-left goes: asked, else inside the section, else where they are.
    let origin = |data: &HashMap<Uuid, Value>, ids: &[Uuid]| -> (f64, f64) {
        let rs: Vec<Rect> = ids.iter().map(|i| rect(data, i)).collect();
        let (ax, ay) = (rs.iter().map(|r| r.x).fold(f64::MAX, f64::min), rs.iter().map(|r| r.y).fold(f64::MAX, f64::min));
        match (within, given) {
            (_, (Some(x), Some(y))) => (x, y),
            (Some(w), _) => {
                let r = rect(data, &w);
                (r.x + 40.0, r.y + 40.0)
            }
            _ => (if ax.is_finite() { ax } else { 0.0 }, if ay.is_finite() { ay } else { 0.0 }),
        }
    };
    let mut changed: HashSet<Uuid> = HashSet::new();
    let set_xy = |data: &mut HashMap<Uuid, Value>, changed: &mut HashSet<Uuid>, id: Uuid, x: f64, y: f64| {
        let d = data.get_mut(&id).unwrap();
        d[":rect"][":x"] = json!(x.round());
        d[":rect"][":y"] = json!(y.round());
        if let Some(w) = within {
            if w != id {
                d[":parent-object-id"] = json!(w);
            }
        }
        changed.insert(id);
    };
    let size = |data: &HashMap<Uuid, Value>, id: &Uuid| {
        let r = rect(data, id);
        (r.w, r.h)
    };
    match mode.as_str() {
        "rows" | "grid" | "row" | "column" => {
            let rows_of: Vec<Vec<Uuid>> = match mode.as_str() {
                "rows" => {
                    let rs: Vec<Vec<Uuid>> = arg(a, "rows")?;
                    for id in rs.iter().flatten() {
                        known(&data, id)?;
                    }
                    rs
                }
                _ => {
                    let ids = ids.clone().ok_or_else(|| ApiError::BadRequest("ids: the objects to lay out".into()))?;
                    let cols = match mode.as_str() {
                        "row" => ids.len().max(1),
                        "column" => 1,
                        _ => opt_arg::<usize>(a, "columns")?.unwrap_or_else(|| (ids.len() as f64).sqrt().ceil() as usize).max(1),
                    };
                    ids.chunks(cols).map(|c| c.to_vec()).collect()
                }
            };
            let all: Vec<Uuid> = rows_of.iter().flatten().copied().collect();
            let (ox, oy) = origin(&data, &all);
            let spec: Vec<Vec<((f64, f64), bool)>> = rows_of
                .iter()
                .map(|r| r.iter().enumerate().map(|(i, id)| (size(&data, id), i == 0 && r.len() > 1 && data[id][":object-type"].as_str() == Some(":text"))).collect())
                .collect();
            let (placed, _) = rows(&spec, gap);
            for (r, ps) in rows_of.iter().zip(placed) {
                for (id, (x, y)) in r.iter().zip(ps) {
                    set_xy(&mut data, &mut changed, *id, ox + x, oy + y);
                }
            }
        }
        "graph" | "tidy" => {
            // The shapes to lay out: those named (or all), in connected groups by their connectors.
            let pool: Vec<Uuid> = match &ids {
                Some(ids) => ids.iter().copied().filter(|i| is_shape_like(&data[i])).collect(),
                None => order.iter().copied().filter(|i| is_shape_like(&data[i])).collect(),
            };
            let pool_set: HashSet<Uuid> = pool.iter().copied().collect();
            let connectors: Vec<(Uuid, Uuid, Uuid)> = order
                .iter()
                .filter(|i| data[*i][":object-type"].as_str() == Some(":connector"))
                .filter_map(|c| {
                    let (f, t) = (uuid_at(&data[c], ":from-id")?, uuid_at(&data[c], ":to-id")?);
                    (pool_set.contains(&f) && pool_set.contains(&t)).then_some((*c, f, t))
                })
                .collect();
            let mut group: HashMap<Uuid, usize> = HashMap::new();
            let mut groups: Vec<Vec<Uuid>> = vec![];
            for &s in &pool {
                if group.contains_key(&s) {
                    continue;
                }
                let gi = groups.len();
                let mut members = vec![s];
                group.insert(s, gi);
                let mut k = 0;
                while k < members.len() {
                    let v = members[k];
                    for (_, f, t) in &connectors {
                        for (p, q) in [(*f, *t), (*t, *f)] {
                            if p == v && !group.contains_key(&q) {
                                group.insert(q, gi);
                                members.push(q);
                            }
                        }
                    }
                    k += 1;
                }
                groups.push(members);
            }
            if mode == "graph" && groups.len() > 1 {
                groups = vec![groups.concat()];
            }
            let dir = opt_arg::<String>(a, "direction")?.unwrap_or_else(|| "TB".into()).to_uppercase();
            let mut placed_groups: Vec<Rect> = vec![];
            for members in groups.iter().filter(|m| mode == "graph" || m.len() > 1) {
                let index: HashMap<Uuid, usize> = members.iter().enumerate().map(|(i, id)| (*id, i)).collect();
                let sizes: Vec<(f64, f64)> = members.iter().map(|id| size(&data, id)).collect();
                let cs: Vec<(Uuid, Uuid, Uuid)> = connectors.iter().copied().filter(|(_, f, _)| index.contains_key(f)).collect();
                let edges: Vec<LEdge> = cs
                    .iter()
                    .map(|(c, f, t)| {
                        let text = crate::agent::text_of(&data[c][":content"]);
                        LEdge { from: index[f], to: index[t], label: (!text.trim().is_empty()).then(|| tx::label_size(&text)) }
                    })
                    .collect();
                let tips: Vec<bool> = members.iter().map(|id| data[id][":shape-type"].as_str().is_some_and(|s| crate::agent_layout::tip_shape(s.trim_start_matches(':')))).collect();
                let (ps, routes) = layered_with(&sizes, &tips, &edges, &dir);
                let (mut ox, oy) = origin(&data, members);
                let w = ps.iter().zip(&sizes).map(|(p, s)| p.0 + s.0).fold(0.0, f64::max);
                let h = ps.iter().zip(&sizes).map(|(p, s)| p.1 + s.1).fold(0.0, f64::max);
                // Clear of the groups already laid out here.
                for _ in 0..=placed_groups.len() {
                    let me = Rect::new(ox, oy, w, h);
                    match placed_groups.iter().find(|r| r.inset(-60.0).intersect(&me).is_some()) {
                        Some(o) => ox = o.right() + 120.0,
                        None => break,
                    }
                }
                placed_groups.push(Rect::new(ox, oy, w, h));
                for (id, (x, y)) in members.iter().zip(&ps) {
                    set_xy(&mut data, &mut changed, *id, ox + x, oy + y);
                }
                for ((c, _, _), r) in cs.iter().zip(routes) {
                    let Some(r) = r else { continue };
                    let d = data.get_mut(c).unwrap();
                    if let Some(m) = r.data().as_object() {
                        for (k, v) in m {
                            d[k.as_str()] = v.clone();
                        }
                    }
                    // Its runs where the shapes went.
                    d[":edges"] = json!(r.runs.iter().map(|(ax, v)| if *ax == 'x' { json!({ ":x": r1(v + ox) }) } else { json!({ ":y": r1(v + oy) }) }).collect::<Vec<_>>());
                    changed.insert(*c);
                }
            }
            if mode == "tidy" {
                // Mind maps laid out again, from their roots.
                let roots: Vec<Uuid> = order
                    .iter()
                    .copied()
                    .filter(|i| data[i][":is-root?"].as_bool() == Some(true) && data[i][":object-type"].as_str() == Some(":mindmap"))
                    .filter(|i| ids.as_ref().is_none_or(|s| s.contains(i)))
                    .collect();
                for root in roots {
                    changed.extend(relayout_mindmap(&mut data, &order, root));
                }
            }
        }
        other => return Err(ApiError::BadRequest(format!("mode {other}: graph, rows, grid, row, column or tidy"))),
    }
    if mode == "tidy" {
        // What is still on top of something: moved off it, the least way, those laid out above staying put.
        let pool: Vec<Uuid> = order
            .iter()
            .copied()
            .filter(|i| ids.as_ref().is_none_or(|s| s.contains(i)))
            .filter(|i| is_shape_like(&data[i]) || data[i][":object-type"].as_str() == Some(":mindmap"))
            .collect();
        let fixed: HashSet<Uuid> = changed.clone();
        let movable: Vec<Uuid> = pool.iter().copied().filter(|i| !fixed.contains(i) && data[i][":object-type"].as_str() != Some(":mindmap")).collect();
        for _ in 0..60 {
            let mut moved_any = false;
            for &m in &movable {
                let me = rect(&data, &m);
                let hit = pool.iter().filter(|o| **o != m).map(|o| (o, rect(&data, o))).find(|(o, r)| {
                    uuid_at(&data[&m], ":parent-object-id") != Some(**o) && uuid_at(&data[*o], ":parent-object-id") != Some(m) && r.inset(-gap / 2.0).intersect(&me.inset(1.0)).is_some()
                });
                if let Some((_, r)) = hit {
                    // Out the side it is least into.
                    let dx_right = r.right() + gap - me.x;
                    let dy_down = r.bottom() + gap - me.y;
                    let (nx, ny) = if dx_right <= dy_down { (me.x + dx_right, me.y) } else { (me.x, me.y + dy_down) };
                    let d = data.get_mut(&m).unwrap();
                    d[":rect"][":x"] = json!(nx.round());
                    d[":rect"][":y"] = json!(ny.round());
                    changed.insert(m);
                    moved_any = true;
                }
            }
            if !moved_any {
                break;
            }
        }
        // A section grows around what is in it.
        let parents: HashSet<Uuid> = changed.iter().filter_map(|i| uuid_at(&data[i], ":parent-object-id")).filter(|p| data.get(p).is_some_and(|d| d[":object-type"].as_str() == Some(":frame"))).collect();
        for p in parents {
            let me = p.to_string();
            let inside = data.values().filter(|d| d[":parent-object-id"].as_str() == Some(me.as_str())).filter_map(rect_of).reduce(|a, b| a.union(&b));
            if let Some(bb) = inside {
                let r = rect(&data, &p);
                let grown = r.union(&bb.inset(-40.0));
                if grown != r {
                    data.get_mut(&p).unwrap()[":rect"] = json!({ ":x": grown.x, ":y": grown.y, ":width": grown.w, ":height": grown.h });
                    changed.insert(p);
                }
            }
        }
    }
    // A section asked for is fitted around what is in it.
    if let Some(w) = within {
        let me = w.to_string();
        let inside = data.values().filter(|d| d[":parent-object-id"].as_str() == Some(me.as_str())).filter_map(rect_of).reduce(|a, b| a.union(&b));
        if let Some(bb) = inside {
            let d = data.get_mut(&w).unwrap();
            let title = d[":text"].as_str().map(tx::title_width).unwrap_or(0.0);
            d[":rect"] = json!({ ":x": bb.x - 40.0, ":y": bb.y - 40.0, ":width": (bb.w + 80.0).max(title + 16.0), ":height": bb.h + 80.0 });
            changed.insert(w);
        }
    }
    // The client draws again what moved (its drawing gone), and routes again the connectors at it.
    let mut writes = vec![];
    for i in &children {
        if !changed.contains(&i.item_id) {
            continue;
        }
        let d = data.get_mut(&i.item_id).unwrap();
        if let Some(m) = d.as_object_mut() {
            m.remove(":gfx");
            m.remove(":rgfx");
            if m.get(":object-type").and_then(Value::as_str) == Some(":connector") {
                m.remove(":cont-path");
                m.remove(":text-rect");
            }
        }
        writes.push(ItemWrite { restore: false, item_id: i.item_id, parent_id: i.parent_id, item_type: i.item_type.clone(), data: transit::encode(d), title: i.title.clone(), deleted: false });
    }
    items::write(&st.db, &st.hub, b.workspace_id, user.user_id, writes, None).await?;
    // The connectors at what moved are routed again (until a client draws them, an estimate).
    let all: Vec<(Uuid, Value)> = order
        .iter()
        .map(|id| {
            let mut d = data[id].clone();
            let at_moved = [":from-id", ":to-id"].iter().any(|k| uuid_at(&d, k).is_some_and(|e| changed.contains(&e)));
            if d[":object-type"].as_str() == Some(":connector") && at_moved {
                if let Some(m) = d.as_object_mut() {
                    m.remove(":cont-path");
                    m.remove(":text-rect");
                }
            }
            (*id, d)
        })
        .collect();
    let geos = geometry(&all);
    let objects: Vec<Value> = geos.iter().filter(|g| changed.contains(&g.id)).map(|g| json!({ "id": g.id, "box": crate::agent_more::box_of(g) })).collect();
    Ok(Some(json!({ "moved": changed.len(), "objects": objects, "layout_report": report(&geos, Some(&changed)), "board_bounds": bounds(&geos) })))
}
