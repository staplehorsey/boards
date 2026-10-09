//! A doc as the client stores it (src/cljs/page/model.cljs): the doc's file
//! item has its title as `:title` and as `:nodes` (a map of one entry per
//! character), and every other block is an item of its own (type `block`,
//! parent the doc) whose data has the block's `:tag`, `:idx` and attributes
//! and its text as `:nodes`, an AVLMap of one entry per character under a sort
//! key. A mark is a pair of entries, `{:tag :b :dep id}` before the text it
//! marks and `{:tag :b :dep id :close id}` after it.
//!
//! This builds those for the docs an agent writes, and reads their text.

use serde_json::{json, Map, Value};
use uuid::Uuid;

use crate::agent::text_value;
use crate::items::{Item, ItemWrite};
use crate::transit;

const START: &str = "11";
/// The site suffix of the keys the server makes (the client's is a random
/// one per browser tab: "/P3l=/").
const SITE: &str = "/srv1/";

fn strip(key: &str) -> &str {
    key.strip_suffix(SITE).unwrap_or(key)
}

/// A key between `before` and `after` (either None for the ends), ending with
/// the server's site suffix. Original: ql (main.js:174401), as in
/// uni.core.str-index/key-between.
pub fn key_between(before: Option<&str>, after: Option<&str>) -> String {
    let after = after.map(strip);
    let mut before: Option<String> = before.map(String::from);
    loop {
        let g: String = match &before {
            Some(b) => strip(b).to_string(),
            None => if after.is_some() { "0".into() } else { START.into() },
        };
        let k: String = match after {
            Some(a) if a > g.as_str() => a.to_string(),
            _ => "{".into(),
        };
        let m: String = if k.starts_with(&format!("{g}/")) { before.clone().unwrap_or_else(|| g.clone()) } else { g.clone() };
        // Bump the last character that can be bumped, padding with 1s.
        let chars: Vec<char> = m.chars().collect();
        let mut bumped: Option<String> = None;
        let mut i = chars.len() as isize - 1;
        while i >= 0 {
            let c = chars[i as usize] as u32;
            if c == 47 {
                break;
            }
            let candidate = format!(
                "{}{}{}",
                chars[..i as usize].iter().collect::<String>(),
                char::from_u32(c + 1).unwrap_or('1'),
                "1".repeat(chars.len() - i as usize - 1)
            );
            if c < 122 && k.as_str() > candidate.as_str() {
                bumped = Some(candidate);
                break;
            }
            if i > 0 {
                i -= 1;
            } else {
                break;
            }
        }
        let d = format!("{}{}", bumped.unwrap_or_else(|| format!("{m}{START}")), SITE);
        if k.as_str() > d.as_str() {
            return d;
        }
        before = Some(format!("{m}0"));
    }
}

/// `n` keys in order from `after` `before`.
pub fn keys_between(before: Option<&str>, after: Option<&str>, n: usize) -> Vec<String> {
    let mut out: Vec<String> = Vec::with_capacity(n);
    for _ in 0..n {
        let k = key_between(out.last().map(String::as_str).or(before), after);
        out.push(k);
    }
    out
}

fn chars_of(s: &str) -> impl Iterator<Item = Value> + '_ {
    s.chars().map(|c| text_value(&c.to_string()))
}

/// The tokens of inline `runs` (a string per character, a map per opening and
/// closing of a mark): the runs are strings and elements `[":b", child…]`,
/// `[":a", {attrs}, child…]`.
fn tokens(runs: &[Value], out: &mut Vec<Value>) {
    for r in runs {
        match r {
            Value::String(s) => out.extend(chars_of(s)),
            Value::Object(o) if o.contains_key("#str") => out.extend(chars_of(o["#str"].as_str().unwrap_or_default())),
            Value::Array(a) => {
                let Some(tag) = a.first().and_then(Value::as_str) else { continue };
                // A line break is one entry, without an id.
                if tag == ":soft-return" {
                    out.push(json!({ ":tag": tag }));
                    continue;
                }
                let attrs = a.get(1).filter(|v| v.is_object());
                let children = &a[if attrs.is_some() { 2 } else { 1 }..];
                let dep = Uuid::new_v4().to_string();
                let mut open = Map::new();
                if let Some(Value::Object(at)) = attrs {
                    for (k, v) in at {
                        open.insert(k.clone(), v.clone());
                    }
                }
                open.insert(":tag".into(), json!(tag));
                open.insert(":dep".into(), json!(dep));
                let mut close = open.clone();
                close.insert(":close".into(), json!(dep));
                out.push(Value::Object(open));
                tokens(children, out);
                out.push(Value::Object(close));
            }
            _ => {}
        }
    }
}

/// The nodes of inline `runs`, a map of sort key to token, keys from `from`
/// on (up to `before`).
pub fn nodes_of(runs: &[Value]) -> Map<String, Value> {
    let mut toks = vec![];
    tokens(runs, &mut toks);
    let mut nodes = Map::new();
    let mut prev: Option<String> = None;
    for t in toks {
        let k = key_between(prev.as_deref(), None);
        nodes.insert(k.clone(), t);
        prev = Some(k);
    }
    nodes
}

/// The text of `nodes` (an AVLMap or a plain map): its characters in key
/// order.
pub fn nodes_text(nodes: &Value) -> String {
    let Some(m) = nodes.get("#AVLMap").unwrap_or(nodes).as_object() else { return String::new() };
    let mut entries: Vec<(&String, &Value)> = m.iter().collect();
    entries.sort_by(|a, b| a.0.cmp(b.0));
    entries
        .into_iter()
        .map(|(_, v)| match v {
            Value::String(s) => s.clone(),
            Value::Object(o) if o.contains_key("#str") => o["#str"].as_str().unwrap_or_default().to_string(),
            Value::Object(o) if o.get(":tag").and_then(Value::as_str) == Some(":soft-return") => "\n".to_string(),
            _ => String::new(),
        })
        .collect()
}

/// The `:data` of the item of an editor block `block` (as the agent builds
/// them: `:tag`, `:content` runs, attributes), with sort key `idx`.
pub fn block_data(block: &Value, idx: &str) -> Value {
    let mut data = Map::new();
    if let Some(o) = block.as_object() {
        for (k, v) in o {
            if k != ":content" && k != ":idx" {
                data.insert(k.clone(), v.clone());
            }
        }
    }
    data.insert(":idx".into(), json!(idx));
    let runs = block[":content"].as_array().cloned().unwrap_or_default();
    data.insert(":nodes".into(), json!({ "#AVLMap": nodes_of(&runs) }));
    Value::Object(data)
}

/// The title entries of a doc's file: its characters, a plain map.
pub fn title_nodes(title: &str) -> Value {
    let mut m = Map::new();
    let mut prev: Option<String> = None;
    for c in title.chars() {
        let k = key_between(prev.as_deref(), None);
        m.insert(k.clone(), text_value(&c.to_string()));
        prev = Some(k);
    }
    Value::Object(m)
}

/// `data` (a doc file's) with its title set to `title`, as `:title` and `:nodes`.
pub fn set_title(data: &mut Value, title: &str) {
    data[":title"] = json!(title);
    if title.is_empty() {
        data.as_object_mut().map(|m| m.remove(":nodes"));
    } else {
        data[":nodes"] = title_nodes(title);
    }
}

/// The write of block `id` of doc `file`.
pub fn block_write(file: Uuid, id: Uuid, data: &Value, deleted: bool) -> ItemWrite {
    ItemWrite { restore: false, item_id: id, parent_id: Some(file), item_type: "block".into(), data: transit::encode(data), title: String::new(), deleted }
}

/// A block of a doc as an agent reads it.
pub struct DocBlock {
    pub id: Uuid,
    pub idx: String,
    pub tag: String,
    pub text: String,
    pub data: Value,
}

/// The blocks among `children` of a doc, in order.
pub fn blocks_of(children: &[Item]) -> Vec<DocBlock> {
    let mut v: Vec<DocBlock> = children
        .iter()
        .filter(|i| i.item_type == "block" && i.deleted.is_none())
        .map(|i| {
            let data = transit::decode(&i.data);
            DocBlock {
                id: i.item_id,
                idx: data[":idx"].as_str().unwrap_or_default().to_string(),
                tag: data[":tag"].as_str().unwrap_or(":p").to_string(),
                text: nodes_text(&data[":nodes"]),
                data,
            }
        })
        .collect();
    v.sort_by(|a, b| a.idx.cmp(&b.idx));
    v
}

/// A doc file's title: its :title, else its :nodes.
pub fn title_of(data: &Value) -> String {
    data[":title"].as_str().map(String::from).unwrap_or_else(|| nodes_text(&data[":nodes"]))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keys_follow_the_clients() {
        assert_eq!(key_between(None, None), "12/srv1/");
        assert_eq!(key_between(Some("12/srv1/"), None), "13/srv1/");
        assert_eq!(key_between(None, Some("1/srv1/")), "011/srv1/");
        let k = key_between(Some("17/x/"), Some("18/x/"));
        assert!("17/x/" < k.as_str() && k.as_str() < "18/x/", "{k}");
    }

    #[test]
    fn keys_in_a_row_sort() {
        let ks = keys_between(None, None, 200);
        let mut sorted = ks.clone();
        sorted.sort();
        assert_eq!(ks, sorted);
        sorted.dedup();
        assert_eq!(ks.len(), sorted.len());
    }

    #[test]
    fn marks_are_pairs_of_nodes() {
        let runs = vec![json!("a "), json!([":b", "bo"]), json!("!")];
        let nodes = nodes_of(&runs);
        let values: Vec<&Value> = nodes.values().collect();
        assert_eq!(values.len(), 7);
        assert_eq!(values[2][":tag"], ":b");
        assert!(values[2].get(":close").is_none());
        assert_eq!(values[5][":close"], values[2][":dep"]);
        assert_eq!(nodes_text(&json!({ "#AVLMap": nodes })), "a bo!");
    }

    #[test]
    fn a_colon_is_text_not_a_keyword() {
        let runs = vec![json!(":)")];
        let nodes = json!({ "#AVLMap": nodes_of(&runs) });
        let wire = transit::encode(&json!({ ":nodes": nodes }));
        let back = transit::decode(&wire);
        assert_eq!(nodes_text(&back[":nodes"]), ":)");
    }
}
