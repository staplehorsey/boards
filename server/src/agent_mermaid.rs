//! Agent tools that make diagrams from text, as the original's agent does
//! (ai.mcp.ai-tools: flowchart_create "Create a flowchart from Mermaid
//! syntax", sequence_diagram_create, mindmap_create "Create a mindmap from
//! indented text format"):
//!
//! - `flowchart_create {board_id, mermaid, x?, y?}`: a Mermaid flowchart
//!   (`graph`/`flowchart` and a direction, TD/TB/BT/LR/RL). Nodes become
//!   shapes by their brackets (`[rect]`, `{diamond}`, `([pill])`,
//!   `((ellipse))`, `{{hexagon}}`, `[(cylinder)]`, `[/parallelogram/]`,
//!   `[\flipped\]`, `(rounded)`), links connectors (`-->`, `---` without a
//!   head, `-.->` dotted, `==>` thick, `<-->` both ways, labels with `|text|`
//!   or `-- text -->`, chains and `&`), subgraphs sections around their nodes.
//!   Laid out in layers in the diagram's direction, around (x, y). Like the
//!   original, all nodes must be connected: one call per graph.
//! - `sequence_diagram_create {board_id, mermaid, x?, y?}`: `sequenceDiagram`
//!   with `participant`/`actor` (`as` names) and messages (`->>`, `-->>`,
//!   `->`, `-->`, `-x`, `--x`, `-)`, `--)` with `: text`).
//! - `mindmap_create {board_id, text, x?, y?, layout?}`: an indented outline,
//!   the first line the root; each deeper indent a branch (Mermaid's
//!   `mindmap` header and bullets are accepted).
//!
//! They answer what `add_objects` answers: the ids of what was made.

use std::collections::{BTreeMap, HashMap, HashSet};

use serde_json::{json, Value};

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

fn bad(m: impl Into<String>) -> ApiError {
    ApiError::BadRequest(m.into())
}

// ---------------------------------------------------------------------------
// Flowcharts

#[derive(Debug, Clone, PartialEq)]
pub struct Node {
    pub id: String,
    pub text: String,
    pub shape: &'static str,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Edge {
    pub from: String,
    pub to: String,
    pub text: String,
    pub head: bool,
    pub tail: bool,
    pub dotted: bool,
}

#[derive(Debug, Default, PartialEq)]
pub struct Flowchart {
    pub direction: String,
    pub nodes: Vec<Node>,
    pub edges: Vec<Edge>,
    /// Subgraphs: their title and the ids of their nodes.
    pub groups: Vec<(String, Vec<String>)>,
}

/// The brackets of a node and the shape they stand for, longest first.
const BRACKETS: &[(&str, &str, &str)] = &[
    ("([", "])", "pill"),
    ("((", "))", "ellipse"),
    ("{{", "}}", "hexagon"),
    ("[(", ")]", "cylinder"),
    ("[/", "/]", "parallelogram"),
    ("[\\", "\\]", "flipped-parallelogram"),
    ("[/", "\\]", "trapezoid"),
    ("[", "]", "rect"),
    ("{", "}", "diamond"),
    ("(", ")", "pill"),
    (">", "]", "rect"),
];

fn clean_label(s: &str) -> String {
    s.trim().trim_matches('"').replace("<br>", "\n").replace("<br/>", "\n").trim().to_string()
}

/// Reads one node reference (`A`, `A[Text]`, …) at the start of `s`; answers
/// the node (shape and text when given) and the rest.
fn read_node(s: &str) -> Option<(String, Option<(String, &'static str)>, &str)> {
    let s = s.trim_start();
    let end = s.find(|c: char| !(c.is_alphanumeric() || c == '_' || c == '-' || c == '.')).unwrap_or(s.len());
    // An id stops before a link that starts with - (A-->B).
    let mut id_end = end;
    for pat in ["--", "-.", "==", "<-", "<="] {
        if let Some(i) = s[..end].find(pat) {
            id_end = id_end.min(i);
        }
    }
    let id = &s[..id_end];
    if id.is_empty() {
        return None;
    }
    let rest = &s[id_end..];
    for (open, close, shape) in BRACKETS {
        if let Some(inner) = rest.strip_prefix(open) {
            if let Some(i) = inner.find(close) {
                return Some((id.to_string(), Some((clean_label(&inner[..i]), shape)), &inner[i + close.len()..]));
            }
        }
    }
    Some((id.to_string(), None, rest))
}

/// Reads a link at the start of `s`: (head, tail, dotted, label, rest).
fn read_link(s: &str) -> Option<(bool, bool, bool, String, &str)> {
    let s = s.trim_start();
    let tail = s.starts_with('<');
    let body = s.trim_start_matches('<');
    // The arrow: a run of -, ., = and maybe a > or x or o at its end.
    let arrow_len = body.find(|c: char| !matches!(c, '-' | '.' | '=')).unwrap_or(body.len());
    if arrow_len < 2 {
        // `-- text -->`: a label inside the link.
        return None;
    }
    let arrow = &body[..arrow_len];
    let mut rest = &body[arrow_len..];
    let head = rest.starts_with('>');
    if head || rest.starts_with('x') || rest.starts_with('o') {
        rest = &rest[1..];
    }
    let dotted = arrow.contains('.');
    let mut label = String::new();
    let trimmed = rest.trim_start();
    if let Some(inner) = trimmed.strip_prefix('|') {
        if let Some(i) = inner.find('|') {
            label = clean_label(&inner[..i]);
            rest = &inner[i + 1..];
        }
    }
    Some((head, tail, dotted, label, rest))
}

/// A link written `A -- text --> B` or `A -. text .-> B`: answers the text and
/// the link after it.
fn read_text_link(s: &str) -> Option<(String, &str)> {
    let s = s.trim_start();
    for (open, closes) in [("--", ["-->", "---"]), ("-.", [".->", ".-"]), ("==", ["==>", "==="])] {
        if let Some(after) = s.strip_prefix(open) {
            if after.starts_with(|c: char| c == ' ') {
                for close in closes {
                    if let Some(i) = after.find(close) {
                        let text = clean_label(&after[..i]);
                        if !text.is_empty() {
                            // Leave the arrow for read_link.
                            return Some((text, &after[i..]));
                        }
                    }
                }
            }
        }
    }
    None
}

pub fn parse_flowchart(src: &str) -> ApiResult<Flowchart> {
    let mut fc = Flowchart::default();
    let mut nodes: BTreeMap<String, Node> = BTreeMap::new();
    let mut seen_order: Vec<String> = vec![];
    let mut groups: Vec<(String, Vec<String>)> = vec![];
    let mut open_groups: Vec<usize> = vec![];
    let mut header = false;
    let mut pending: Option<(bool, bool, bool, String)> = None;
    let touch = |id: &str, def: Option<(String, &'static str)>, nodes: &mut BTreeMap<String, Node>, order: &mut Vec<String>| {
        let n = nodes.entry(id.to_string()).or_insert_with(|| {
            order.push(id.to_string());
            Node { id: id.to_string(), text: id.to_string(), shape: "rect" }
        });
        if let Some((text, shape)) = def {
            n.text = text;
            n.shape = shape;
        }
    };
    for raw in src.lines() {
        let line = raw.split("%%").next().unwrap_or("").trim().trim_end_matches(';');
        if line.is_empty() {
            continue;
        }
        if !header {
            let mut words = line.split_whitespace();
            match words.next() {
                Some("graph") | Some("flowchart") => {
                    fc.direction = words.next().unwrap_or("TD").to_uppercase();
                    header = true;
                    continue;
                }
                _ => return Err(bad("a Mermaid flowchart starts with `graph TD` (or flowchart, and LR, RL, BT)")),
            }
        }
        let first = line.split_whitespace().next().unwrap_or("");
        match first {
            "subgraph" => {
                let title = line["subgraph".len()..].trim();
                let title = match read_node(title) {
                    Some((_, Some((t, _)), _)) => t,
                    _ => clean_label(title),
                };
                groups.push((title, vec![]));
                open_groups.push(groups.len() - 1);
                continue;
            }
            "end" => {
                open_groups.pop();
                continue;
            }
            "classDef" | "class" | "style" | "linkStyle" | "click" | "direction" => continue,
            _ => {}
        }
        // A chain: groups of nodes (`&`-joined) with links between them.
        let mut rest = line;
        let mut previous: Vec<String> = vec![];
        loop {
            let mut here: Vec<String> = vec![];
            loop {
                let Some((id, def, after)) = read_node(rest) else { return Err(bad(format!("can't read {line:?}"))) };
                touch(&id, def, &mut nodes, &mut seen_order);
                if let Some(&g) = open_groups.last() {
                    if !groups[g].1.contains(&id) {
                        groups[g].1.push(id.clone());
                    }
                }
                here.push(id);
                rest = after.trim_start();
                // A class shorthand (A:::name).
                if let Some(after) = rest.strip_prefix(":::") {
                    rest = after.trim_start_matches(|c: char| c.is_alphanumeric() || c == '_' || c == '-').trim_start();
                }
                match rest.strip_prefix('&') {
                    Some(r) => rest = r,
                    None => break,
                }
            }
            if let Some((head, tail, dotted, text)) = pending.take() {
                for f in &previous {
                    for t in &here {
                        fc.edges.push(Edge { from: f.clone(), to: t.clone(), text: text.clone(), head, tail, dotted });
                    }
                }
            }
            previous = here;
            if rest.is_empty() {
                break;
            }
            let (label, link_src) = match read_text_link(rest) {
                Some((t, r)) => (Some(t), r),
                None => (None, rest),
            };
            let Some((head, tail, dotted, inline, after)) = read_link(link_src) else {
                return Err(bad(format!("can't read the link in {line:?}")));
            };
            pending = Some((head, tail, dotted, label.unwrap_or(inline)));
            rest = after;
        }
        if pending.is_some() {
            return Err(bad(format!("a link needs a node after it in {line:?}")));
        }
    }
    if !header {
        return Err(bad("a Mermaid flowchart starts with `graph TD`"));
    }
    if nodes.is_empty() {
        return Err(bad("No shapes created from mermaid: Mermaid syntax must define at least one shape node"));
    }
    let mut seen = HashSet::new();
    fc.nodes = seen_order.into_iter().filter(|id| seen.insert(id.clone())).filter_map(|id| nodes.remove(&id)).collect();
    fc.groups = groups.into_iter().filter(|(_, ids)| !ids.is_empty()).collect();
    Ok(fc)
}

/// Whether all nodes are linked into one graph.
fn connected(fc: &Flowchart) -> bool {
    let Some(first) = fc.nodes.first() else { return true };
    let mut adj: HashMap<&str, Vec<&str>> = HashMap::new();
    for e in &fc.edges {
        adj.entry(&e.from).or_default().push(&e.to);
        adj.entry(&e.to).or_default().push(&e.from);
    }
    let mut seen = HashSet::from([first.id.as_str()]);
    let mut stack = vec![first.id.as_str()];
    while let Some(n) = stack.pop() {
        for m in adj.get(n).into_iter().flatten() {
            if seen.insert(m) {
                stack.push(m);
            }
        }
    }
    seen.len() == fc.nodes.len()
}

/// A node's size: wide enough for its text.
fn node_size(n: &Node) -> (f64, f64) {
    let longest = n.text.lines().map(|l| l.chars().count()).max().unwrap_or(1) as f64;
    let lines = n.text.lines().count().max(1) as f64;
    let w = (longest * 9.0 + 48.0).clamp(120.0, 360.0);
    let h = (lines * 22.0 + 36.0).max(64.0);
    match n.shape {
        "diamond" => (w * 1.35, h * 1.5),
        "ellipse" | "hexagon" => (w * 1.15, h * 1.2),
        _ => (w, h),
    }
}

/// Positions (top-left x, y, width, height) for each node: layers along the
/// direction by longest path from the starts (links back up a cycle don't
/// count), ordered in each layer by their neighbours' places.
pub fn layout(fc: &Flowchart) -> HashMap<String, (f64, f64, f64, f64)> {
    let ids: Vec<&str> = fc.nodes.iter().map(|n| n.id.as_str()).collect();
    let index: HashMap<&str, usize> = ids.iter().enumerate().map(|(i, id)| (*id, i)).collect();
    // Back edges by a depth-first walk in the written order.
    let mut out: Vec<Vec<usize>> = vec![vec![]; ids.len()];
    for e in &fc.edges {
        if let (Some(&a), Some(&b)) = (index.get(e.from.as_str()), index.get(e.to.as_str())) {
            if a != b {
                out[a].push(b);
            }
        }
    }
    let mut state = vec![0u8; ids.len()];
    let mut forward: Vec<(usize, usize)> = vec![];
    fn dfs(v: usize, out: &Vec<Vec<usize>>, state: &mut Vec<u8>, forward: &mut Vec<(usize, usize)>) {
        state[v] = 1;
        for &w in &out[v] {
            if state[w] == 1 {
                continue; // back edge
            }
            forward.push((v, w));
            if state[w] == 0 {
                dfs(w, out, state, forward);
            }
        }
        state[v] = 2;
    }
    for v in 0..ids.len() {
        if state[v] == 0 {
            dfs(v, &out, &mut state, &mut forward);
        }
    }
    // Longest path layers.
    let mut layer = vec![0usize; ids.len()];
    for _ in 0..ids.len() {
        let mut changed = false;
        for &(a, b) in &forward {
            if layer[b] < layer[a] + 1 {
                layer[b] = layer[a] + 1;
                changed = true;
            }
        }
        if !changed {
            break;
        }
    }
    let depth = layer.iter().copied().max().unwrap_or(0) + 1;
    let mut layers: Vec<Vec<usize>> = vec![vec![]; depth];
    for v in 0..ids.len() {
        layers[layer[v]].push(v);
    }
    // Order by the mean place of the neighbours in the layer before, a few sweeps.
    let mut pos = vec![0f64; ids.len()];
    for l in &layers {
        for (i, &v) in l.iter().enumerate() {
            pos[v] = i as f64;
        }
    }
    for _ in 0..4 {
        for l in 1..depth {
            let mut keyed: Vec<(f64, usize)> = layers[l]
                .iter()
                .map(|&v| {
                    let preds: Vec<f64> = forward.iter().filter(|(_, b)| *b == v).map(|(a, _)| pos[*a]).collect();
                    (if preds.is_empty() { pos[v] } else { preds.iter().sum::<f64>() / preds.len() as f64 }, v)
                })
                .collect();
            keyed.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal));
            layers[l] = keyed.into_iter().map(|(_, v)| v).collect();
            for (i, &v) in layers[l].iter().enumerate() {
                pos[v] = i as f64;
            }
        }
    }
    let sizes: Vec<(f64, f64)> = fc.nodes.iter().map(node_size).collect();
    let vertical = matches!(fc.direction.as_str(), "TD" | "TB" | "BT" | "");
    let (gap_along, gap_across) = (90.0, 60.0);
    let mut placed = HashMap::new();
    // Each layer's thickness along the flow, and the widest layer across it.
    let thickness: Vec<f64> = layers.iter().map(|l| l.iter().map(|&v| if vertical { sizes[v].1 } else { sizes[v].0 }).fold(0.0, f64::max)).collect();
    let spans: Vec<f64> = layers
        .iter()
        .map(|l| l.iter().map(|&v| if vertical { sizes[v].0 } else { sizes[v].1 }).sum::<f64>() + gap_across * (l.len().saturating_sub(1)) as f64)
        .collect();
    let widest = spans.iter().copied().fold(0.0, f64::max);
    let mut along = 0.0;
    for (li, l) in layers.iter().enumerate() {
        let mut across = (widest - spans[li]) / 2.0;
        for &v in l {
            let (w, h) = sizes[v];
            let (size_across, size_along) = if vertical { (w, h) } else { (h, w) };
            let offset_along = along + (thickness[li] - size_along) / 2.0;
            let (x, y) = if vertical { (across, offset_along) } else { (offset_along, across) };
            placed.insert(ids[v].to_string(), (x, y, w, h));
            across += size_across + gap_across;
        }
        along += thickness[li] + gap_along;
    }
    // BT and RL run the other way.
    let total_along = along - gap_along;
    if fc.direction == "BT" || fc.direction == "RL" {
        for r in placed.values_mut() {
            if fc.direction == "BT" {
                r.1 = total_along - r.1 - r.3;
            } else {
                r.0 = total_along - r.0 - r.2;
            }
        }
    }
    placed
}

/// The add_objects input for a flowchart centered on (cx, cy).
pub fn flowchart_objects(fc: &Flowchart, cx: f64, cy: f64) -> Vec<Value> {
    let placed = layout(fc);
    let (mut minx, mut miny, mut maxx, mut maxy) = (f64::MAX, f64::MAX, f64::MIN, f64::MIN);
    for (x, y, w, h) in placed.values() {
        minx = minx.min(*x);
        miny = miny.min(*y);
        maxx = maxx.max(x + w);
        maxy = maxy.max(y + h);
    }
    let (dx, dy) = (cx - (minx + maxx) / 2.0, cy - (miny + maxy) / 2.0);
    let r = |id: &str| format!("n:{id}");
    let mut objs = vec![];
    // Subgraphs first (sections), around their nodes.
    for (i, (title, members)) in fc.groups.iter().enumerate() {
        let rects: Vec<_> = members.iter().filter_map(|m| placed.get(m)).collect();
        if rects.is_empty() {
            continue;
        }
        let x0 = rects.iter().map(|r| r.0).fold(f64::MAX, f64::min) - 30.0;
        let y0 = rects.iter().map(|r| r.1).fold(f64::MAX, f64::min) - 60.0;
        let x1 = rects.iter().map(|r| r.0 + r.2).fold(f64::MIN, f64::max) + 30.0;
        let y1 = rects.iter().map(|r| r.1 + r.3).fold(f64::MIN, f64::max) + 30.0;
        objs.push(json!({ "type": "section", "ref": format!("g:{i}"), "text": title,
                          "x": x0 + dx, "y": y0 + dy, "width": x1 - x0, "height": y1 - y0 }));
    }
    for n in &fc.nodes {
        let (x, y, w, h) = placed[&n.id];
        let mut o = json!({ "type": "shape", "ref": r(&n.id), "shape": n.shape, "text": n.text,
                            "x": x + dx, "y": y + dy, "width": w, "height": h });
        if let Some(g) = fc.groups.iter().position(|(_, m)| m.contains(&n.id)) {
            o["parent"] = json!(format!("g:{g}"));
        }
        objs.push(o);
    }
    for e in &fc.edges {
        let mut o = json!({ "type": "connector", "from": r(&e.from), "to": r(&e.to),
                            "to_endpoint": if e.head { "arrow" } else { "none" } });
        if e.tail {
            o["from_endpoint"] = json!("arrow");
        }
        if !e.text.is_empty() {
            o["text"] = json!(e.text);
        }
        objs.push(o);
    }
    objs
}

// ---------------------------------------------------------------------------
// Sequence diagrams

/// The add_objects spec of a Mermaid sequence diagram.
pub fn sequence_spec(src: &str) -> ApiResult<Value> {
    let mut lines = src.lines().map(|l| l.split("%%").next().unwrap_or("").trim()).filter(|l| !l.is_empty());
    if lines.next() != Some("sequenceDiagram") {
        return Err(bad("a Mermaid sequence diagram starts with `sequenceDiagram`"));
    }
    let mut participants: Vec<(String, String)> = vec![]; // (alias, name)
    let mut events = vec![];
    // Participants declared `actor`: a person icon (:type :actor), as the original's.
    let mut actors: HashSet<String> = HashSet::new();
    let add = |alias: &str, name: Option<&str>, ps: &mut Vec<(String, String)>| {
        let alias = alias.trim().to_string();
        match ps.iter_mut().find(|(a, _)| *a == alias) {
            Some(p) => {
                if let Some(n) = name {
                    p.1 = n.trim().to_string();
                }
            }
            None => ps.push((alias.clone(), name.map(|n| n.trim().to_string()).unwrap_or(alias))),
        }
    };
    // The arrows, longest first, and how they draw: (dashed, head).
    const ARROWS: &[(&str, bool, &str)] = &[
        ("-->>", true, "arrow"), ("->>", false, "arrow"), ("--x", true, "cross"), ("-x", false, "cross"),
        ("--)", true, "open-arrow"), ("-)", false, "open-arrow"), ("-->", true, "none"), ("->", false, "none"),
    ];
    for line in lines {
        let word = line.split_whitespace().next().unwrap_or("");
        if word == "participant" || word == "actor" {
            let rest = line[word.len()..].trim();
            if word == "actor" {
                actors.insert(rest.split_once(" as ").map(|(a, _)| a).unwrap_or(rest).trim().to_string());
            }
            match rest.split_once(" as ") {
                Some((alias, name)) => add(alias, Some(name), &mut participants),
                None => add(rest, None, &mut participants),
            }
            continue;
        }
        if matches!(word, "autonumber" | "activate" | "deactivate" | "loop" | "alt" | "else" | "opt" | "par" | "and" | "end" | "rect" | "critical" | "break")
            || word.starts_with("Note")
            || word.starts_with("note")
            || word == "title"
        {
            continue;
        }
        let Some((left, text)) = line.split_once(':').map(|(l, t)| (l, t.trim())).or(Some((line, ""))) else { continue };
        let Some((pos, arrow, dashed, head)) = ARROWS.iter().filter_map(|(a, d, h)| left.find(a).map(|p| (p, *a, *d, *h))).min_by_key(|(p, a, _, _)| (*p, std::cmp::Reverse(a.len()))) else {
            return Err(bad(format!("can't read {line:?}")));
        };
        let from = left[..pos].trim();
        let to = left[pos + arrow.len()..].trim().trim_start_matches(['+', '-']).trim();
        if from.is_empty() || to.is_empty() {
            return Err(bad(format!("a message goes from a participant to another: {line:?}")));
        }
        add(from, None, &mut participants);
        add(to, None, &mut participants);
        events.push((from.to_string(), to.to_string(), text.replace("<br>", "\n"), dashed, head));
    }
    if participants.is_empty() {
        return Err(bad("the sequence diagram has no participants"));
    }
    let name_of = |alias: &str| participants.iter().find(|(a, _)| a == alias).map(|(_, n)| n.clone()).unwrap_or_default();
    // Names must tell participants apart (add_objects finds them by name).
    let names: Vec<String> = participants.iter().map(|(_, n)| n.clone()).collect();
    let index_of = |alias: &str| participants.iter().position(|(a, _)| a == alias).unwrap_or(0);
    let unique = names.iter().collect::<HashSet<_>>().len() == names.len();
    Ok(json!({
        "type": "sequence_diagram",
        "participants": participants.iter().map(|(a, n)| if actors.contains(a) { json!({ "name": n, "type": "actor" }) } else { json!(n) }).collect::<Vec<_>>(),
        "events": events.iter().map(|(f, t, text, dashed, head)| json!({
            "from": if unique { json!(name_of(f)) } else { json!(index_of(f)) },
            "to": if unique { json!(name_of(t)) } else { json!(index_of(t)) },
            "text": text, "dashed": dashed, "head": head })).collect::<Vec<_>>(),
    }))
}

// ---------------------------------------------------------------------------
// Mind maps from an outline

/// The add_objects spec of an indented outline: the first line is the root.
pub fn mindmap_spec(src: &str) -> ApiResult<Value> {
    let mut lines: Vec<(usize, String)> = vec![];
    for raw in src.lines() {
        if raw.trim().is_empty() || raw.trim() == "mindmap" {
            continue;
        }
        let indent = raw.chars().take_while(|c| c.is_whitespace()).map(|c| if c == '\t' { 4 } else { 1 }).sum();
        let text = raw.trim().trim_start_matches(['-', '*', '+']).trim();
        // Mermaid's root((text)) and node shapes.
        let text = match read_node(text) {
            Some((_, Some((t, _)), rest)) if rest.trim().is_empty() => t,
            _ => text.to_string(),
        };
        lines.push((indent, text));
    }
    let Some((root_indent, root)) = lines.first().cloned() else { return Err(bad("the outline is empty")) };
    fn build(lines: &[(usize, String)], i: &mut usize, parent_indent: usize) -> Vec<Value> {
        let mut out = vec![];
        while *i < lines.len() && lines[*i].0 > parent_indent {
            let (indent, text) = lines[*i].clone();
            *i += 1;
            let children = build(lines, i, indent);
            out.push(json!({ "text": text, "children": children }));
        }
        out
    }
    let mut i = 1;
    let children = build(&lines, &mut i, root_indent);
    if i < lines.len() {
        return Err(bad("only one root: the lines after the first are indented under it"));
    }
    Ok(json!({ "type": "mindmap", "text": root, "children": children }))
}

// ---------------------------------------------------------------------------
// The tools

pub fn tools() -> Vec<Value> {
    let id = json!({"type": "string", "description": "a UUID"});
    let t = |name: &str, desc: &str, props: Value, req: &[&str]| json!({ "name": name, "description": desc,
        "inputSchema": { "type": "object", "properties": props, "required": req } });
    vec![
        t("flowchart_create", "Create one flowchart on a board from Mermaid syntax (graph TD | LR | RL | BT). Shapes: [rect] {diamond} ([pill]) ((ellipse)) {{hexagon}} [(cylinder)] [/parallelogram/]; links: --> (arrow), --- (line), -.-> (dotted), ==> (thick), <--> (both ends), -->|label| or -- label -->; subgraph … end makes a section. All nodes must be connected in a single graph: call once per graph. Laid out around x, y. Answers the created ids.",
          json!({"board_id": id, "mermaid": {"type": "string"}, "x": {"type": "number"}, "y": {"type": "number"}}), &["board_id", "mermaid"]),
        t("sequence_diagram_create", "Create a sequence diagram on a board from Mermaid syntax: sequenceDiagram, participant/actor A as Name, messages A->>B: text (->> arrow, -->> dashed, -x cross, -) async, -> line). Notes and blocks (loop, alt) are left out. Answers the created id.",
          json!({"board_id": id, "mermaid": {"type": "string"}, "x": {"type": "number"}, "y": {"type": "number"}}), &["board_id", "mermaid"]),
        t("mindmap_create", "Create a mindmap from indented text format: the first line is the root, each line indented under another is its branch (two spaces or a tab per level; bullets are fine). layout: horizontal or vertical.",
          json!({"board_id": id, "text": {"type": "string"}, "x": {"type": "number"}, "y": {"type": "number"}, "layout": {"type": "string", "enum": ["horizontal", "vertical"]}}), &["board_id", "text"]),
    ]
}

pub async fn call(st: &AppState, user: &CurrentUser, name: &str, a: &Value) -> ApiResult<Option<Value>> {
    let source = |key: &str| a[key].as_str().map(str::to_string).ok_or_else(|| bad(format!("{key}: the text")));
    let (x, y) = (a["x"].as_f64().unwrap_or(0.0), a["y"].as_f64().unwrap_or(0.0));
    let objects = match name {
        "flowchart_create" => {
            let fc = parse_flowchart(&source("mermaid")?)?;
            if !connected(&fc) {
                return Err(bad("All nodes must be connected in a single graph — disconnected subgraphs are rejected. Call flowchart_create once per graph."));
            }
            flowchart_objects(&fc, x, y)
        }
        "sequence_diagram_create" => {
            let mut spec = sequence_spec(&source("mermaid")?)?;
            spec["x"] = json!(x);
            spec["y"] = json!(y);
            vec![spec]
        }
        "mindmap_create" => {
            let mut spec = mindmap_spec(&source("text")?)?;
            spec["x"] = json!(x);
            spec["y"] = json!(y);
            if let Some(l) = a["layout"].as_str() {
                spec["layout"] = json!(l);
            }
            vec![spec]
        }
        _ => return Ok(None),
    };
    let input = json!({ "board_id": a["board_id"], "objects": objects });
    crate::agent_more::call(st, user, "add_objects", &input).await
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn flowcharts_read_shapes_links_labels_and_chains() {
        let fc = parse_flowchart("graph LR\n  A[Start] --> B{Ok?}\n  B -->|Yes| C([Done])\n  B -- No --> D((Retry)) --> A\n  E & F --- C\n").unwrap();
        assert_eq!(fc.direction, "LR");
        let shape = |id: &str| fc.nodes.iter().find(|n| n.id == id).map(|n| (n.text.clone(), n.shape)).unwrap();
        assert_eq!(shape("A"), ("Start".into(), "rect"));
        assert_eq!(shape("B"), ("Ok?".into(), "diamond"));
        assert_eq!(shape("C"), ("Done".into(), "pill"));
        assert_eq!(shape("D"), ("Retry".into(), "ellipse"));
        let e = |f: &str, t: &str| fc.edges.iter().find(|e| e.from == f && e.to == t).cloned().unwrap();
        assert_eq!(e("B", "C").text, "Yes");
        assert_eq!(e("B", "D").text, "No");
        assert!(e("D", "A").head);
        assert!(!e("E", "C").head);
        assert!(!e("F", "C").head);
        assert!(connected(&fc));
        assert!(!connected(&parse_flowchart("graph TD\nA-->B\nC-->D").unwrap()));
        assert!(parse_flowchart("A --> B").is_err());
    }

    #[test]
    fn flowcharts_lay_out_in_layers_without_overlaps() {
        let fc = parse_flowchart("graph TD\nA-->B\nA-->C\nB-->D\nC-->D\nD-->A").unwrap();
        let p = layout(&fc);
        assert!(p["A"].1 < p["B"].1 && p["B"].1 < p["D"].1, "down the layers, the cycle back left out");
        assert!((p["B"].1 - p["C"].1).abs() < 1.0);
        let (b, c) = (p["B"], p["C"]);
        assert!(b.0 + b.2 <= c.0 || c.0 + c.2 <= b.0, "side by side");
        let objs = flowchart_objects(&parse_flowchart("graph TD\nsubgraph One\nA-->B\nend").unwrap(), 0.0, 0.0);
        assert_eq!(objs[0]["type"], "section");
        assert_eq!(objs[1]["parent"], "g:0");
    }

    #[test]
    fn sequence_diagrams() {
        let s = sequence_spec("sequenceDiagram\n participant A as Alice\n actor B\n A->>B: Hello\n B-->>A: Hi back\n A-xB: gone\n Note over A: x\n").unwrap();
        assert_eq!(s["participants"], json!(["Alice", {"name": "B", "type": "actor"}]), "an actor has the person icon");
        assert_eq!(s["events"][0], json!({"from": "Alice", "to": "B", "text": "Hello", "dashed": false, "head": "arrow"}));
        assert_eq!(s["events"][1]["dashed"], json!(true));
        assert_eq!(s["events"][2]["head"], json!("cross"));
        assert!(sequence_spec("graph TD").is_err());
    }

    #[test]
    fn mindmaps_from_outlines() {
        assert!(mindmap_spec("Trip\n  Where\nAnother root").is_err());
        let m = mindmap_spec("mindmap\n  root((Trip))\n    Where\n      Lisbon\n    When").unwrap();
        assert_eq!(m["text"], "Trip");
        assert_eq!(m["children"][0]["text"], "Where");
        assert_eq!(m["children"][0]["children"][0]["text"], "Lisbon");
        assert_eq!(m["children"][1]["text"], "When");
    }
}
