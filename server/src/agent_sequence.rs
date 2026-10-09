//! The agent's view of a sequence diagram, as the original's AI tools have it
//! (ai.mcp.ai-tools: sequence_diagram_read, sequence_diagram_edit; the
//! board's `compound->ednl` for a :sequence-diagram, Tqg/Lqg/Apg, and its
//! EDNL reader, Jpg). A diagram reads as EDNL, one EDN vector per line: its
//! participants left to right, then its messages (events) top to bottom.
//!
//! ```text
//! [:participant {:id "2b9f4c" :type :actor :color :blue} "Alice"]
//! [:participant {:id "7a01d3" :color :green} "API"]
//! [:message {:id "c4e810" :from "2b9f4c" :to "7a01d3"} "Login"]
//! [:message {:id "f3a2b7" :from "7a01d3" :to "2b9f4c" :deco :dashes} "OK"]
//! ```
//!
//! Ids are the shortest prefix (6 characters or more) of the parts' UUIDs
//! that tells them apart in the diagram; whole UUIDs are accepted too.
//!
//! - `sequence_diagram_read {sd_id}`: the diagram (sd_id: the diagram object).
//! - `sequence_diagram_edit {sd_id, delete?, update?, insert_after?, move_after?}`,
//!   applied in that order: `delete` [id…] (a participant takes its messages
//!   with it); `update` [[id, ednl]…] (a participant's label, :type, :color; a
//!   message's label, :from, :to, :deco, :head, :tail); `insert_after`
//!   {participants: [[anchor, [ednl…]]…], messages: [[anchor, [ednl…]]…]},
//!   new parts with temporary :ids the others may refer to, after the anchor
//!   (an id, a temporary id, a part just deleted to take its place, or null
//!   for the start); `move_after` [[id, anchor]…], the port's way to move a
//!   participant or message (the original moves them by pointer only).
//!
//! The client lays the diagram out again and draws it when it loads the
//! changed object (its drawing is dropped, as update_objects does).

use std::collections::{HashMap, HashSet};

use serde_json::{json, Map, Value};
use uuid::Uuid;

use crate::agent::{self, kw};
use crate::auth::CurrentUser;
use crate::billing;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, ItemWrite};
use crate::mcp::{arg, item_for};
use crate::state::AppState;
use crate::transit;
use crate::workspaces::Role;

fn bad(m: impl Into<String>) -> ApiError {
    ApiError::BadRequest(m.into())
}

/// Participant types (board.sequence-diagram.diagram/participant-types; a plain
/// :participant has none).
const TYPES: &[&str] = &["participant", "actor", "database", "boundary", "control", "queue", "collections"];
/// The most parts a diagram may have after an edit.
const MAX_PARTS: usize = 400;

// ---------------------------------------------------------------------------
// EDN, as much of it as EDNL lines use

#[derive(Debug, Clone, PartialEq)]
pub enum Edn {
    Nil,
    Bool(bool),
    Num(f64),
    Str(String),
    Kw(String),
    Sym(String),
    Vec(Vec<Edn>),
    Map(Vec<(Edn, Edn)>),
}

impl Edn {
    fn get(&self, key: &str) -> Option<&Edn> {
        match self {
            Edn::Map(kv) => kv.iter().find(|(k, _)| matches!(k, Edn::Kw(s) if s == key)).map(|(_, v)| v),
            _ => None,
        }
    }
    /// A string or keyword's text, a number as written.
    fn text(&self) -> Option<String> {
        match self {
            Edn::Str(s) | Edn::Kw(s) | Edn::Sym(s) => Some(s.clone()),
            Edn::Num(n) if n.fract() == 0.0 => Some(format!("{}", *n as i64)),
            Edn::Num(n) => Some(n.to_string()),
            _ => None,
        }
    }
}

pub fn read_edn(s: &str) -> Result<Edn, String> {
    let chars: Vec<char> = s.chars().collect();
    let mut i = 0;
    let v = read_form(&chars, &mut i)?;
    skip_ws(&chars, &mut i);
    if i < chars.len() {
        return Err(format!("unexpected {:?} after the form", chars[i]));
    }
    Ok(v)
}

fn skip_ws(c: &[char], i: &mut usize) {
    while *i < c.len() {
        if c[*i].is_whitespace() || c[*i] == ',' {
            *i += 1;
        } else if c[*i] == ';' {
            while *i < c.len() && c[*i] != '\n' {
                *i += 1;
            }
        } else {
            break;
        }
    }
}

fn read_form(c: &[char], i: &mut usize) -> Result<Edn, String> {
    skip_ws(c, i);
    let Some(&ch) = c.get(*i) else { return Err("unexpected end".into()) };
    match ch {
        '[' | '(' => {
            let close = if ch == '[' { ']' } else { ')' };
            *i += 1;
            let mut out = vec![];
            loop {
                skip_ws(c, i);
                match c.get(*i) {
                    None => return Err(format!("missing {close}")),
                    Some(&x) if x == close => {
                        *i += 1;
                        return Ok(Edn::Vec(out));
                    }
                    _ => out.push(read_form(c, i)?),
                }
            }
        }
        '{' => {
            *i += 1;
            let mut out = vec![];
            loop {
                skip_ws(c, i);
                match c.get(*i) {
                    None => return Err("missing }".into()),
                    Some('}') => {
                        *i += 1;
                        return Ok(Edn::Map(out));
                    }
                    _ => {
                        let k = read_form(c, i)?;
                        skip_ws(c, i);
                        if c.get(*i) == Some(&'}') {
                            return Err("a map needs a value for every key".into());
                        }
                        out.push((k, read_form(c, i)?));
                    }
                }
            }
        }
        '"' => {
            *i += 1;
            let mut s = String::new();
            loop {
                match c.get(*i) {
                    None => return Err("unterminated string".into()),
                    Some('"') => {
                        *i += 1;
                        return Ok(Edn::Str(s));
                    }
                    Some('\\') => {
                        let e = c.get(*i + 1).copied().ok_or("unterminated string")?;
                        s.push(match e {
                            'n' => '\n',
                            't' => '\t',
                            'r' => '\r',
                            other => other,
                        });
                        *i += 2;
                    }
                    Some(&x) => {
                        s.push(x);
                        *i += 1;
                    }
                }
            }
        }
        ']' | ')' | '}' => Err(format!("unexpected {ch:?}")),
        _ => {
            let start = *i;
            while *i < c.len() && !c[*i].is_whitespace() && !"[](){},\";".contains(c[*i]) {
                *i += 1;
            }
            let tok: String = c[start..*i].iter().collect();
            Ok(if let Some(k) = tok.strip_prefix(':') {
                if k.is_empty() {
                    return Err("an empty keyword".into());
                }
                Edn::Kw(k.to_string())
            } else if tok == "nil" {
                Edn::Nil
            } else if tok == "true" || tok == "false" {
                Edn::Bool(tok == "true")
            } else if let Ok(n) = tok.parse::<f64>() {
                Edn::Num(n)
            } else {
                Edn::Sym(tok)
            })
        }
    }
}

fn edn_str(s: &str) -> String {
    let mut o = String::from("\"");
    for ch in s.chars() {
        match ch {
            '"' => o.push_str("\\\""),
            '\\' => o.push_str("\\\\"),
            '\n' => o.push_str("\\n"),
            c => o.push(c),
        }
    }
    o.push('"');
    o
}

/// One EDNL line: `[:participant {...} "label"]` or `[:message {...} "label"]`.
struct Line {
    kind: String,
    attrs: Edn,
    label: Option<String>,
}

fn read_line(s: &str) -> ApiResult<Line> {
    let v = read_edn(s.trim()).map_err(|e| {
        bad(format!("Invalid EDNL syntax ({e}). Each line must be valid EDN, e.g. [:participant {{:id \"A\" :type :actor}} \"Alice\"]: {s}"))
    })?;
    let Edn::Vec(parts) = v else { return Err(bad(format!("an EDNL line is a vector: {s}"))) };
    let kind = match parts.first() {
        Some(Edn::Kw(k)) if k == "participant" || k == "message" => k.clone(),
        _ => return Err(bad(format!("an EDNL line starts with :participant or :message: {s}"))),
    };
    let attrs = match parts.get(1) {
        Some(m @ Edn::Map(_)) => m.clone(),
        None => Edn::Map(vec![]),
        Some(Edn::Str(_)) => Edn::Map(vec![]),
        _ => return Err(bad(format!("{} missing attrs map: {s}", if kind == "participant" { "Participant" } else { "Message" }))),
    };
    let label = parts.iter().skip(1).find_map(|p| if let Edn::Str(t) = p { Some(t.clone()) } else { None });
    Ok(Line { kind, attrs, label })
}

// ---------------------------------------------------------------------------
// The diagram

/// A diagram's parts in order, as they are being edited.
struct Diagram {
    participants: Map<String, Value>,
    events: Map<String, Value>,
    p_order: Vec<String>,
    e_order: Vec<String>,
}

fn order_key(v: &Value) -> Vec<i64> {
    v[":order"].as_array().map(|a| a.iter().map(|n| n.as_i64().unwrap_or(0)).collect()).unwrap_or_default()
}

fn ordered(m: &Map<String, Value>) -> Vec<String> {
    let mut v: Vec<(&String, &Value)> = m.iter().collect();
    v.sort_by_key(|(_, x)| order_key(x));
    v.into_iter().map(|(k, _)| k.clone()).collect()
}

impl Diagram {
    fn of(d: &Value) -> Diagram {
        let participants = d[":diagram"][":participants"].as_object().cloned().unwrap_or_default();
        let events = d[":diagram"][":events"].as_object().cloned().unwrap_or_default();
        Diagram { p_order: ordered(&participants), e_order: ordered(&events), participants, events }
    }

    /// The short ids: the shortest prefix of the UUIDs' hex, 6 or more, unique here.
    fn short_ids(&self) -> HashMap<String, String> {
        let all: Vec<String> = self.p_order.iter().chain(self.e_order.iter()).cloned().collect();
        let hex = |s: &str| s.replace('-', "").to_lowercase();
        let mut len = 6;
        while len < 32 {
            let set: HashSet<String> = all.iter().map(|s| hex(s).chars().take(len).collect()).collect();
            if set.len() == all.len() {
                break;
            }
            len += 2;
        }
        all.iter().map(|s| (s.clone(), hex(s).chars().take(len).collect())).collect()
    }

    fn ednl(&self) -> String {
        let short = self.short_ids();
        let sid = |id: &str| short.get(id).cloned().unwrap_or_else(|| id.to_string());
        let mut lines = vec![];
        for id in &self.p_order {
            let p = &self.participants[id];
            let mut attrs = format!("{{:id {}", edn_str(&sid(id)));
            if let Some(t) = p[":type"].as_str() {
                attrs.push_str(&format!(" :type {t}"));
            }
            if let Some(c) = p[":style"][":color"].as_str() {
                attrs.push_str(&format!(" :color {c}"));
            }
            attrs.push('}');
            lines.push(format!("[:participant {attrs} {}]", edn_str(&agent::text_of(&p[":content"]))));
        }
        for id in &self.e_order {
            let e = &self.events[id];
            let end = |k: &str| e[k].as_str().map(|s| sid(s)).unwrap_or_default();
            let mut attrs = format!("{{:id {} :from {} :to {}", edn_str(&sid(id)), edn_str(&end(":from")), edn_str(&end(":to")));
            let style = &e[":style"];
            if style[":deco"].as_str() == Some(":dashes") {
                attrs.push_str(" :deco :dashes");
            }
            match style[":head"].as_str() {
                Some(":arrow") => {}
                Some(h) => attrs.push_str(&format!(" :head {h}")),
                None => attrs.push_str(" :head :none"),
            }
            if let Some(t) = style[":tail"].as_str().filter(|t| *t != ":none") {
                attrs.push_str(&format!(" :tail {t}"));
            }
            attrs.push('}');
            let label = agent::text_of(&e[":content"]);
            lines.push(if label.is_empty() { format!("[:message {attrs}]") } else { format!("[:message {attrs} {}]", edn_str(&label)) });
        }
        lines.join("\n")
    }

    /// The part an id (whole, or a short id's prefix) names.
    fn find(&self, id: &str) -> Option<String> {
        let all = self.p_order.iter().chain(self.e_order.iter());
        if let Ok(u) = Uuid::parse_str(id) {
            return all.into_iter().find(|s| Uuid::parse_str(s).ok() == Some(u)).cloned();
        }
        let want = id.replace('-', "").to_lowercase();
        if want.len() < 4 {
            return None;
        }
        let hits: Vec<&String> = all.filter(|s| s.replace('-', "").to_lowercase().starts_with(&want)).collect();
        (hits.len() == 1).then(|| hits[0].clone())
    }

    fn write_into(&self, d: &mut Value) {
        let mut ps = Map::new();
        for (i, id) in self.p_order.iter().enumerate() {
            let mut p = self.participants[id].clone();
            p[":order"] = json!([i + 1]);
            ps.insert(id.clone(), p);
        }
        let mut es = Map::new();
        for (i, id) in self.e_order.iter().enumerate() {
            let mut e = self.events[id].clone();
            e[":order"] = json!([i + 1]);
            es.insert(id.clone(), e);
        }
        d[":diagram"] = json!({ ":participants": ps, ":events": es });
        if let Some(m) = d.as_object_mut() {
            // The client lays the diagram out and draws it again.
            m.remove(":gfx");
            m.insert(":positions".into(), json!({}));
        }
    }
}

fn kw_of(v: Option<&Edn>, what: &str) -> ApiResult<Option<String>> {
    match v {
        None => Ok(None),
        Some(Edn::Nil) => Ok(Some(String::new())),
        Some(x) => x.text().map(|s| Some(s.trim_start_matches(':').to_string())).ok_or_else(|| bad(format!("{what}: a keyword"))),
    }
}

fn set_label(part: &mut Value, label: &str) -> ApiResult<()> {
    part[":content"] = agent::content_of(&json!(label), agent::OBJECT_TAGS)?;
    Ok(())
}

fn apply_participant(p: &mut Value, l: &Line) -> ApiResult<()> {
    if let Some(label) = &l.label {
        set_label(p, label)?;
    }
    if let Some(t) = kw_of(l.attrs.get("type"), ":type")? {
        if t.is_empty() || t == "participant" {
            p.as_object_mut().map(|m| m.remove(":type"));
        } else if TYPES.contains(&t.as_str()) {
            p[":type"] = json!(kw(&t));
        } else {
            return Err(bad(format!(":type {t}: one of :actor :database :boundary :control :collections :queue (or :participant for none)")));
        }
    }
    if let Some(c) = kw_of(l.attrs.get("color"), ":color")?.filter(|c| !c.is_empty()) {
        p[":style"][":color"] = json!(kw(&c));
    }
    Ok(())
}

fn apply_message(e: &mut Value, l: &Line, end: &dyn Fn(&str) -> ApiResult<String>) -> ApiResult<()> {
    if let Some(label) = &l.label {
        set_label(e, label)?;
    }
    for (k, key) in [("from", ":from"), ("to", ":to")] {
        if let Some(v) = l.attrs.get(k) {
            let id = v.text().ok_or_else(|| bad(format!(":{k}: a participant's id")))?;
            e[key] = json!(end(&id)?);
        }
    }
    if !e[":style"].is_object() {
        e[":style"] = json!({});
    }
    if let Some(d) = kw_of(l.attrs.get("deco"), ":deco")? {
        match d.as_str() {
            "dashes" | "dashed" => e[":style"][":deco"] = json!(":dashes"),
            "" | "solid" | "none" => {
                e[":style"].as_object_mut().map(|m| m.remove(":deco"));
            }
            other => return Err(bad(format!(":deco {other}: :dashes, or nil for a solid line"))),
        }
    }
    for (k, key) in [("head", ":head"), ("tail", ":tail")] {
        if let Some(h) = kw_of(l.attrs.get(k), k)? {
            if h.is_empty() || h == "none" {
                if k == "tail" {
                    e[":style"].as_object_mut().map(|m| m.remove(":tail"));
                } else {
                    e[":style"][":head"] = json!(":none");
                }
            } else {
                e[":style"][key] = json!(kw(&h));
            }
        }
    }
    Ok(())
}

/// Where an anchor puts what goes after it: the index in `order` to insert at.
fn after(order: &[String], anchor: Option<&str>, gone: &HashMap<String, Option<String>>) -> ApiResult<usize> {
    let mut a = anchor.map(str::to_string);
    // A part just deleted: where it was (after what was before it).
    while let Some(x) = a.clone() {
        if order.contains(&x) {
            break;
        }
        match gone.get(&x) {
            Some(prev) => a = prev.clone(),
            None => return Err(bad(format!("anchor {x}: not in the diagram"))),
        }
    }
    Ok(match a {
        None => 0,
        Some(x) => order.iter().position(|o| *o == x).map(|i| i + 1).unwrap_or(0),
    })
}

/// A list of [anchor, [ednl…]] pairs (or {anchor, items}).
fn groups(v: &Value, what: &str) -> ApiResult<Vec<(Option<String>, Vec<String>)>> {
    let Some(a) = v.as_array() else {
        return if v.is_null() { Ok(vec![]) } else { Err(bad(format!("insert_after.{what}: [[anchor_id, [ednl, …]], …]"))) };
    };
    a.iter()
        .map(|g| {
            let (anchor, lines) = match g {
                Value::Array(p) if p.len() == 2 => (&p[0], &p[1]),
                Value::Object(_) => (&g["anchor"], &g["items"]),
                _ => return Err(bad(format!("insert_after.{what}: each is [anchor_id, [ednl, …]]"))),
            };
            let anchor = anchor.as_str().filter(|s| !s.is_empty()).map(str::to_string);
            let lines: Vec<String> = match lines {
                Value::String(s) => s.lines().filter(|l| !l.trim().is_empty()).map(str::to_string).collect(),
                Value::Array(ls) => ls.iter().filter_map(|l| l.as_str().map(str::to_string)).collect(),
                _ => return Err(bad(format!("insert_after.{what}: the EDNL lines are strings"))),
            };
            Ok((anchor, lines))
        })
        .collect()
}

#[derive(Debug)]
pub struct Outcome {
    pub summary: String,
    pub created: Map<String, Value>,
}

/// Applies an edit to diagram data `d` (as the client stores it).
pub fn edit(d: &mut Value, a: &Value) -> ApiResult<Outcome> {
    let mut g = Diagram::of(d);
    let (mut p_counts, mut e_counts) = ([0usize; 3], [0usize; 3]); // created, updated, deleted
    // Temporary ids of new parts → their identifiers.
    let mut temp: HashMap<String, String> = HashMap::new();
    // Deleted parts → the part before them then.
    let mut gone: HashMap<String, Option<String>> = HashMap::new();

    if a["delete"].is_null() && a["update"].is_null() && a["insert_after"].is_null() && a["move_after"].is_null() {
        return Err(bad("give at least one of delete, update, insert_after or move_after"));
    }

    // delete
    for id in a["delete"].as_array().cloned().unwrap_or_default() {
        let id = id.as_str().ok_or_else(|| bad("delete: ids"))?;
        let Some(x) = g.find(id) else { return Err(bad(format!("delete: no participant or message {id}. Use sequence_diagram_read for the ids."))) };
        if let Some(i) = g.p_order.iter().position(|o| *o == x) {
            gone.insert(id.to_string(), (i > 0).then(|| g.p_order[i - 1].clone()));
            gone.insert(x.clone(), (i > 0).then(|| g.p_order[i - 1].clone()));
            g.p_order.remove(i);
            g.participants.remove(&x);
            p_counts[2] += 1;
            // Its messages go with it.
            let theirs: Vec<String> = g.e_order.iter().filter(|e| g.events[*e][":from"] == json!(x) || g.events[*e][":to"] == json!(x)).cloned().collect();
            for e in theirs {
                let i = g.e_order.iter().position(|o| *o == e).unwrap();
                gone.insert(e.clone(), (i > 0).then(|| g.e_order[i - 1].clone()));
                g.e_order.remove(i);
                g.events.remove(&e);
                e_counts[2] += 1;
            }
        } else if let Some(i) = g.e_order.iter().position(|o| *o == x) {
            gone.insert(id.to_string(), (i > 0).then(|| g.e_order[i - 1].clone()));
            gone.insert(x.clone(), (i > 0).then(|| g.e_order[i - 1].clone()));
            g.e_order.remove(i);
            g.events.remove(&x);
            e_counts[2] += 1;
        }
    }

    // The participant an id names: an existing one or a new one's temporary id.
    let participant_of = |g: &Diagram, temp: &HashMap<String, String>, id: &str| -> ApiResult<String> {
        if let Some(t) = temp.get(id) {
            return Ok(t.clone());
        }
        match g.find(id) {
            Some(x) if g.participants.contains_key(&x) => Ok(x),
            _ => Err(bad(format!("Participant not found: {id}. Use sequence_diagram_read for the participants' ids, or give a new one an :id in insert_after."))),
        }
    };

    // update
    for u in a["update"].as_array().cloned().unwrap_or_default() {
        let (id, line) = match &u {
            Value::Array(p) if p.len() == 2 => (p[0].as_str(), p[1].as_str()),
            Value::Object(_) => (u["id"].as_str(), u["ednl"].as_str()),
            _ => (None, None),
        };
        let (Some(id), Some(line)) = (id, line) else { return Err(bad("update: [[id, ednl], …]")) };
        let l = read_line(line)?;
        let Some(x) = g.find(id) else { return Err(bad(format!("update: no participant or message {id}. Use sequence_diagram_read for the ids."))) };
        if l.kind == "participant" {
            let Some(p) = g.participants.get_mut(&x) else { return Err(bad(format!("update: {id} is a message; update it with [:message …]"))) };
            apply_participant(p, &l)?;
            p_counts[1] += 1;
        } else {
            if !g.events.contains_key(&x) {
                return Err(bad(format!("update: {id} is a participant; update it with [:participant …]")));
            }
            let snapshot = Diagram { participants: g.participants.clone(), events: Map::new(), p_order: g.p_order.clone(), e_order: vec![] };
            let end = |s: &str| participant_of(&snapshot, &temp, s);
            apply_message(g.events.get_mut(&x).unwrap(), &l, &end)?;
            e_counts[1] += 1;
        }
    }

    // insert_after: participants first, so messages can go to them.
    let ins = &a["insert_after"];
    let mut last_after: HashMap<Option<String>, String> = HashMap::new();
    for (anchor, lines) in groups(&ins["participants"], "participants")? {
        let anchor = match &anchor {
            Some(x) => Some(temp.get(x).cloned().or_else(|| g.find(x)).unwrap_or_else(|| x.clone())),
            None => None,
        };
        for line in lines {
            let l = read_line(&line)?;
            if l.kind != "participant" {
                return Err(bad("insert_after.participants: [:participant …] lines"));
            }
            let Some(tid) = l.attrs.get("id").and_then(Edn::text) else {
                return Err(bad("Participant missing :id. New participants need a placeholder ID so messages can reference them. Any string works, e.g. A, B, C."));
            };
            if temp.contains_key(&tid) || g.find(&tid).is_some() {
                return Err(bad(format!("temporary id {tid}: already used; give each new part its own")));
            }
            let at = match last_after.get(&anchor) {
                Some(prev) => g.p_order.iter().position(|o| o == prev).map(|i| i + 1).unwrap_or(0),
                None => after(&g.p_order, anchor.as_deref(), &gone)?,
            };
            let id = Uuid::new_v4().to_string();
            let color = agent::PARTICIPANT_COLORS[g.p_order.len() % agent::PARTICIPANT_COLORS.len()];
            let mut p = json!({ ":identifier": id, ":style": { ":color": kw(color) } });
            set_label(&mut p, l.label.as_deref().unwrap_or(""))?;
            apply_participant(&mut p, &l)?;
            g.participants.insert(id.clone(), p);
            g.p_order.insert(at, id.clone());
            last_after.insert(anchor.clone(), id.clone());
            temp.insert(tid, id);
            p_counts[0] += 1;
        }
    }
    let mut last_after: HashMap<Option<String>, String> = HashMap::new();
    for (anchor, lines) in groups(&ins["messages"], "messages")? {
        let anchor = match &anchor {
            Some(x) => Some(temp.get(x).cloned().or_else(|| g.find(x)).unwrap_or_else(|| x.clone())),
            None => None,
        };
        for line in lines {
            let l = read_line(&line)?;
            if l.kind != "message" {
                return Err(bad("insert_after.messages: [:message …] lines"));
            }
            let tid = l.attrs.get("id").and_then(Edn::text);
            if l.attrs.get("from").is_none() || l.attrs.get("to").is_none() {
                return Err(bad("Message missing :from or :to"));
            }
            if let Some(t) = &tid {
                if temp.contains_key(t) || g.find(t).is_some() {
                    return Err(bad(format!("temporary id {t}: already used; give each new part its own")));
                }
            }
            let at = match last_after.get(&anchor) {
                Some(prev) => g.e_order.iter().position(|o| o == prev).map(|i| i + 1).unwrap_or(0),
                None => after(&g.e_order, anchor.as_deref(), &gone)?,
            };
            let id = Uuid::new_v4().to_string();
            let mut e = json!({ ":identifier": id, ":style": { ":head": ":arrow" } });
            set_label(&mut e, "")?;
            let snapshot = Diagram { participants: g.participants.clone(), events: Map::new(), p_order: g.p_order.clone(), e_order: vec![] };
            let end = |s: &str| participant_of(&snapshot, &temp, s);
            apply_message(&mut e, &l, &end)?;
            g.events.insert(id.clone(), e);
            g.e_order.insert(at, id.clone());
            last_after.insert(anchor.clone(), id.clone());
            if let Some(t) = tid {
                temp.insert(t, id);
            }
            e_counts[0] += 1;
        }
    }

    // move_after
    for m in a["move_after"].as_array().cloned().unwrap_or_default() {
        let (id, anchor) = match &m {
            Value::Array(p) if p.len() == 2 => (p[0].as_str(), p[1].as_str().filter(|s| !s.is_empty())),
            Value::Object(_) => (m["id"].as_str(), m["anchor"].as_str().filter(|s| !s.is_empty())),
            _ => (None, None),
        };
        let Some(id) = id else { return Err(bad("move_after: [[id, anchor_id or null], …]")) };
        let resolve = |s: &str| temp.get(s).cloned().or_else(|| g.find(s));
        let Some(x) = resolve(id) else { return Err(bad(format!("move_after: no participant or message {id}"))) };
        let anchor = match anchor {
            Some(s) => Some(resolve(s).ok_or_else(|| bad(format!("move_after: no anchor {s}")))?),
            None => None,
        };
        let order = if g.participants.contains_key(&x) { &mut g.p_order } else { &mut g.e_order };
        if anchor.as_ref().is_some_and(|a| !order.contains(a)) {
            return Err(bad("move_after: a participant moves after a participant, a message after a message"));
        }
        if anchor.as_deref() == Some(x.as_str()) {
            continue;
        }
        order.retain(|o| *o != x);
        let at = anchor.and_then(|a| order.iter().position(|o| *o == a).map(|i| i + 1)).unwrap_or(0);
        order.insert(at, x.clone());
        if g.participants.contains_key(&x) {
            p_counts[1] += 1;
        } else {
            e_counts[1] += 1;
        }
    }

    // Every message between participants that are there.
    for e in g.events.values() {
        for k in [":from", ":to"] {
            if !e[k].as_str().is_some_and(|p| g.participants.contains_key(p)) {
                return Err(bad("a message would go to a participant that isn't there"));
            }
        }
    }
    if g.participants.is_empty() {
        return Err(bad("a sequence diagram keeps at least one participant; delete the diagram with delete_objects instead"));
    }
    if g.p_order.len() + g.e_order.len() > MAX_PARTS {
        return Err(bad(format!("a diagram has at most {MAX_PARTS} participants and messages")));
    }
    g.write_into(d);
    let short = Diagram::of(d).short_ids();
    let created: Map<String, Value> = temp.into_iter().map(|(t, id)| (t, json!(short.get(&id).cloned().unwrap_or(id)))).collect();
    let part = |c: [usize; 3]| {
        let s: Vec<String> = [(c[0], "created"), (c[1], "updated"), (c[2], "deleted")].iter().filter(|(n, _)| *n > 0).map(|(n, w)| format!("{n} {w}")).collect();
        if s.is_empty() { "0 changed".to_string() } else { s.join(", ") }
    };
    Ok(Outcome { summary: format!("Participants: {} | Messages: {}", part(p_counts), part(e_counts)), created })
}

// ---------------------------------------------------------------------------
// The tools

pub fn tools() -> Vec<Value> {
    let t = |name: &str, desc: &str, props: Value, req: &[&str]| json!({ "name": name, "description": desc,
        "inputSchema": { "type": "object", "properties": props, "required": req } });
    let sd = json!({"type": "string", "description": "the sequence diagram object's id (a UUID)"});
    vec![
        t("sequence_diagram_read", "Read a sequence diagram in EDNL (one EDN vector per line): participants left to right, then messages top to bottom.\n\
[:participant {:id \"2b9f4c\" :type :actor :color :blue} \"Alice\"] (:type one of :actor :database :boundary :control :collections :queue; omitted when plain)\n\
[:message {:id \"c4e810\" :from \"2b9f4c\" :to \"7a01d3\" :deco :dashes :head :none} \"Login\"] (:deco :dashes when dashed; :head when not an arrow)",
          json!({"sd_id": sd}), &["sd_id"]),
        t("sequence_diagram_edit", "Edit a sequence diagram with targeted operations, applied in order: delete → update → insert_after → move_after. Batch changes in one call.\n\
- delete: [id, …] participants (their messages go with them) or messages.\n\
- update: [[id, ednl], …] e.g. [\"2b9f4c\", \"[:participant {:type :database} \\\"User DB\\\"]\"] (label, :type, :color; :type :participant clears the icon) or [\"c4e810\", \"[:message {:deco :dashes :head :none :from \\\"7a01d3\\\" :to \\\"2b9f4c\\\"} \\\"Done\\\"]\"] (label, :from, :to, :deco :dashes or nil, :head :arrow/:none).\n\
- insert_after: {participants: [[anchor_id, [ednl, …]], …], messages: [[anchor_id, [ednl, …]], …]}: new parts after the anchor (null: at the start; a just-deleted id: in its place). New participants need an :id (any placeholder, e.g. \"new1\") that messages and later anchors may use; messages need :from and :to.\n\
- move_after: [[id, anchor_id or null], …] moves a participant after another (left to right) or a message after another (top to bottom); null moves it first.\n\
Answers the diagram in EDNL with the new ids, and which placeholder became which id.",
          json!({"sd_id": sd,
                 "delete": {"type": "array", "items": {"type": "string"}},
                 "update": {"type": "array", "items": {"type": "array", "items": {"type": "string"}}, "description": "[[id, ednl], …]"},
                 "insert_after": {"type": "object", "properties": {
                     "participants": {"type": "array", "description": "[[anchor_id or null, [ednl, …]], …]"},
                     "messages": {"type": "array", "description": "[[anchor_id or null, [ednl, …]], …]"}}},
                 "move_after": {"type": "array", "description": "[[id, anchor_id or null], …]"}}),
          &["sd_id"]),
    ]
}

async fn diagram_item(st: &AppState, user: &CurrentUser, a: &Value, role: Role) -> ApiResult<(items::Item, Value)> {
    let id: Uuid = arg(a, "sd_id")?;
    let item = item_for(st, user, id, role).await?;
    let d = transit::decode(&item.data);
    if item.item_type != "object" || d[":object-type"].as_str() != Some(":sequence-diagram") || item.deleted.is_some() {
        return Err(bad(format!("{id} isn't a sequence diagram. Use get_board to find one (type sequence_diagram).")));
    }
    Ok((item, d))
}

pub async fn call(st: &AppState, user: &CurrentUser, name: &str, a: &Value) -> ApiResult<Option<Value>> {
    match name {
        "sequence_diagram_read" => {
            let (item, d) = diagram_item(st, user, a, Role::Viewer).await?;
            Ok(Some(json!({ "id": item.item_id, "board_id": item.parent_id, "ednl": Diagram::of(&d).ednl() })))
        }
        "sequence_diagram_edit" => {
            let (item, mut d) = diagram_item(st, user, a, Role::Member).await?;
            billing::check_writable(st, item.workspace_id).await?;
            let out = edit(&mut d, a)?;
            items::write(&st.db, &st.hub, item.workspace_id, user.user_id, vec![ItemWrite { restore: false, item_id: item.item_id, parent_id: item.parent_id,
                item_type: item.item_type.clone(), data: transit::encode(&d), title: item.title.clone(), deleted: false }], None).await?;
            Ok(Some(json!({ "id": item.item_id, "summary": out.summary, "created": out.created, "ednl": Diagram::of(&d).ednl() })))
        }
        _ => Ok(None),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn diagram() -> Value {
        let p = |id: &str, name: &str, o: i64| json!({ ":identifier": id, ":content": agent::content_of(&json!(name), agent::OBJECT_TAGS).unwrap(), ":style": {":color": ":blue"}, ":order": [o] });
        let e = |id: &str, f: &str, t: &str, text: &str, o: i64| json!({ ":identifier": id, ":from": f, ":to": t,
            ":content": agent::content_of(&json!(text), agent::OBJECT_TAGS).unwrap(), ":style": {":head": ":arrow"}, ":order": [o] });
        let (a, b) = ("aaaaaaaa-0000-4000-8000-000000000001", "bbbbbbbb-0000-4000-8000-000000000002");
        let (m1, m2) = ("cccccccc-0000-4000-8000-000000000003", "dddddddd-0000-4000-8000-000000000004");
        json!({ ":object-type": ":sequence-diagram", ":gfx": ["g"], ":diagram": {
            ":participants": { a: p(a, "Alice", 1), b: p(b, "Bob", 2) },
            ":events": { m1: e(m1, a, b, "Hello", 1), m2: e(m2, b, a, "Hi", 2) } } })
    }

    #[test]
    fn reads_edn_lines() {
        let v = read_edn(r#"[:participant {:id "A" :type :actor} "Al \"x\""]"#).unwrap();
        let Edn::Vec(p) = v else { panic!() };
        assert_eq!(p[0], Edn::Kw("participant".into()));
        assert_eq!(p[1].get("type"), Some(&Edn::Kw("actor".into())));
        assert_eq!(p[2], Edn::Str("Al \"x\"".into()));
        assert!(read_edn("[:message {:id}").is_err());
        assert!(read_line("[:note {}]").is_err());
    }

    #[test]
    fn reads_a_diagram_as_ednl() {
        let text = Diagram::of(&diagram()).ednl();
        assert_eq!(text, "[:participant {:id \"aaaaaa\" :color :blue} \"Alice\"]\n[:participant {:id \"bbbbbb\" :color :blue} \"Bob\"]\n\
[:message {:id \"cccccc\" :from \"aaaaaa\" :to \"bbbbbb\"} \"Hello\"]\n[:message {:id \"dddddd\" :from \"bbbbbb\" :to \"aaaaaa\"} \"Hi\"]");
    }

    #[test]
    fn edits_rename_type_insert_move_and_delete() {
        let mut d = diagram();
        let out = edit(&mut d, &json!({
            "update": [["aaaaaa", "[:participant {:type :actor} \"Alicia\"]"], ["dddddd", "[:message {:deco :dashes :head :none} \"Bye\"]"]],
            "insert_after": {
                "participants": [["aaaaaa", ["[:participant {:id \"new1\" :type :database} \"Cache\"]"]]],
                "messages": [["cccccc", ["[:message {:id \"m1\" :from \"aaaaaa\" :to \"new1\"} \"Look up\"]"]]]},
            "move_after": [["dddddd", null]],
        })).unwrap();
        assert_eq!(out.summary, "Participants: 1 created, 1 updated | Messages: 1 created, 2 updated");
        assert!(d.get(":gfx").is_none(), "drawn again by the client");
        let g = Diagram::of(&d);
        let names: Vec<String> = g.p_order.iter().map(|i| agent::text_of(&g.participants[i][":content"])).collect();
        assert_eq!(names, ["Alicia", "Cache", "Bob"]);
        assert_eq!(g.participants[&g.p_order[0]][":type"], ":actor");
        assert_eq!(g.participants[&g.p_order[1]][":type"], ":database");
        let labels: Vec<String> = g.e_order.iter().map(|i| agent::text_of(&g.events[i][":content"])).collect();
        assert_eq!(labels, ["Bye", "Hello", "Look up"]);
        let bye = &g.events[&g.e_order[0]];
        assert_eq!(bye[":style"][":deco"], ":dashes");
        assert_eq!(bye[":style"][":head"], ":none");
        assert_eq!(g.events[&g.e_order[2]][":to"], json!(g.p_order[1]));
        assert!(out.created.contains_key("new1") && out.created.contains_key("m1"));
        assert_eq!(g.participants[&g.p_order[2]][":order"], json!([3]));

        // Deleting a participant takes its messages; a new one takes its place.
        let mut d = diagram();
        edit(&mut d, &json!({ "delete": ["bbbbbb"], "insert_after": { "participants": [["bbbbbb", ["[:participant {:id \"n\"} \"Carol\"]"]]],
                                                                  "messages": [[null, ["[:message {:from \"n\" :to \"aaaaaa\"} \"Yo\"]"]]] } })).unwrap();
        let g = Diagram::of(&d);
        assert_eq!(g.p_order.len(), 2);
        assert_eq!(agent::text_of(&g.participants[&g.p_order[1]][":content"]), "Carol");
        assert_eq!(g.e_order.len(), 1);
        assert_eq!(agent::text_of(&g.events[&g.e_order[0]][":content"]), "Yo");

        // Errors that say what to do.
        let mut d = diagram();
        let e = edit(&mut d, &json!({ "insert_after": { "messages": [[null, ["[:message {:from \"zz\" :to \"aaaaaa\"}]"]]] } })).unwrap_err();
        assert!(format!("{e:?}").contains("Participant not found"));
        assert!(edit(&mut d, &json!({ "update": [["aaaaaa", "[:message {} \"x\"]"]] })).is_err());
        assert!(edit(&mut d, &json!({ "insert_after": { "participants": [[null, ["[:participant {} \"x\"]"]]] } })).is_err());
        assert!(edit(&mut d, &json!({})).is_err());
    }
}
