//! Item data diffs: how a client writes a change to an item as what changed in its data,
//! and how the server applies it to the stored data (docs/EDITOR-MODEL.md).
//!
//! The original's client sends, for an `updated` item, the diff of its `:data` against the
//! version the server last had (`qw`, main.js:192117): a recursive map diff
//!
//!     {:nw {key nested-diff}   ; maps changed inside
//!      :ow {key value}         ; keys added or replaced
//!      :pw [key ...]}          ; keys removed
//!
//! and applies the diffs it hears the same way (`rw`). A doc block's text is a map of one
//! entry per character (`:nodes`), so two people typing in one paragraph change different
//! keys and both changes land. Here the server applies the diff to the stored data under
//! the workspace's write lock, so concurrent diffs to different keys all land; on a
//! conflict at one key the later write wins for that key only.
//!
//! The data is transit JSON; the diff is applied to the raw transit (its cache references
//! written out), so nothing is decoded or re-typed: values the server doesn't understand
//! (sorted maps, dates, sets) pass through untouched. A map is `["^ ", k, v, ...]`; a
//! sorted map (`["~#AVLMap", map]`) is looked through.
//!
//! On the wire inside the server a diff write is an `ItemWrite` whose `data` is `diff_marker`
//! (`"\u{1}diff <base-stag>\n<diff>"`): the client's `{"diff": …, "base": stag}`.

use serde_json::Value;

const MARKER: &str = "\u{1}diff ";

/// The data of a diff write: the diff's text and the stag of the version it is against.
pub fn marker(base: i64, diff: &str) -> String {
    format!("{MARKER}{base}\n{diff}")
}

/// Splits a diff write's data into (the stag it is against, the diff text); None for a whole item.
pub fn unmarker(data: &str) -> Option<(i64, &str)> {
    let rest = data.strip_prefix(MARKER)?;
    let (base, diff) = rest.split_once('\n')?;
    Some((base.parse().ok()?, diff))
}

fn is_map_head(v: &Value) -> bool {
    v.as_str() == Some("^ ")
}

/// The entries of a transit map (`["^ ", k, v, ...]`), looking through a tag (a sorted map).
fn entries(v: &mut Value) -> Option<&mut Vec<Value>> {
    let Value::Array(a) = v else { return None };
    let plain = a.first().is_some_and(is_map_head);
    let tagged = a.len() == 2 && a[0].as_str().is_some_and(|s| s.starts_with("~#"));
    if plain {
        Some(a)
    } else if tagged {
        entries(&mut a[1])
    } else {
        None
    }
}

fn entries_ref(v: &Value) -> Option<&Vec<Value>> {
    match v {
        Value::Array(a) if a.first().is_some_and(is_map_head) => Some(a),
        Value::Array(a) if a.len() == 2 && a[0].as_str().is_some_and(|s| s.starts_with("~#")) => entries_ref(&a[1]),
        _ => None,
    }
}

/// The value of `key` in a transit map.
fn get<'a>(map: &'a Value, key: &str) -> Option<&'a Value> {
    let e = entries_ref(map)?;
    (1..e.len()).step_by(2).find(|&i| e[i].as_str() == Some(key)).map(|i| &e[i + 1])
}

/// Applies `diff` (a diff map) to `base` (a transit map), in place. A map that is not one is
/// replaced by what the diff makes of an empty one.
pub fn apply(base: &mut Value, diff: &Value) {
    if entries(base).is_none() {
        *base = Value::Array(vec![Value::String("^ ".into())]);
    }
    let map = entries(base).unwrap();
    // The index of each key, for the many an edit of a long text may touch.
    let mut index: std::collections::HashMap<String, usize> = (1..map.len()).step_by(2).map(|i| (map[i].to_string(), i)).collect();
    let mut removed: Vec<usize> = vec![];
    if let Some(Value::Array(ow)) = get(diff, "~:ow") {
        for kv in ow.get(1..).unwrap_or_default().chunks(2) {
            if let [k, v] = kv {
                match index.get(&k.to_string()) {
                    Some(&i) => map[i + 1] = v.clone(),
                    None => {
                        index.insert(k.to_string(), map.len());
                        map.push(k.clone());
                        map.push(v.clone());
                    }
                }
            }
        }
    }
    if let Some(nw) = get(diff, "~:nw").and_then(entries_ref) {
        for kv in nw.get(1..).unwrap_or_default().chunks(2) {
            if let [k, sub] = kv {
                match index.get(&k.to_string()) {
                    Some(&i) => apply(&mut map[i + 1], sub),
                    None => {
                        let mut fresh = Value::Array(vec![Value::String("^ ".into())]);
                        apply(&mut fresh, sub);
                        index.insert(k.to_string(), map.len());
                        map.push(k.clone());
                        map.push(fresh);
                    }
                }
            }
        }
    }
    if let Some(Value::Array(pw)) = get(diff, "~:pw") {
        for k in pw.iter().filter(|k| !is_map_head(k)) {
            if let Some(&i) = index.get(&k.to_string()) {
                removed.push(i);
            }
        }
    }
    if !removed.is_empty() {
        removed.sort_unstable();
        removed.dedup();
        let mut out = Vec::with_capacity(map.len());
        let mut skip = removed.into_iter().peekable();
        let mut i = 0;
        out.push(map[0].clone());
        i += 1;
        while i < map.len() {
            if skip.peek() == Some(&i) {
                skip.next();
            } else {
                out.push(map[i].clone());
                out.push(map[i + 1].clone());
            }
            i += 2;
        }
        *map = out;
    }
}

/// The stored data text with `diff` (transit JSON text; several, one to a line, are applied in order)
/// applied: transit JSON text.
pub fn merge(stored: &str, diff: &str) -> Result<String, String> {
    // (Data stored before half characters were repaired on the way in may still have one.)
    let stored = crate::transit::repair_lone_surrogates(stored).unwrap_or_else(|| stored.to_string());
    let base: Value = serde_json::from_str(&stored).map_err(|e| format!("stored data is not JSON: {e}"))?;
    if entries_ref(&base).is_none() {
        return Err("stored data is not a transit map".into());
    }
    let mut base = crate::transit::uncache(&base);
    for line in diff.lines().filter(|l| !l.is_empty()) {
        let line = crate::transit::repair_lone_surrogates(line).unwrap_or_else(|| line.to_string());
        let d: Value = serde_json::from_str(&line).map_err(|e| format!("the diff is not JSON: {e}"))?;
        apply(&mut base, &crate::transit::uncache(&d));
    }
    Ok(base.to_string())
}

/// Two writes of one item in a batch as one: two diffs become one write with both, in order (its base
/// the older); a whole item followed by a diff becomes the whole item with the diff applied. None when
/// the later write simply replaces the earlier (a whole item, a deletion).
pub fn compose(earlier: &str, later: &str) -> Option<String> {
    let (lb, ld) = unmarker(later)?;
    match unmarker(earlier) {
        Some((eb, ed)) => Some(marker(eb.min(lb), &format!("{ed}\n{ld}"))),
        None => merge(earlier, ld).ok(),
    }
}

/// What the item's title is in transit data text: its `:title`, else its `:name` (the client's
/// `item-title`).
pub fn title_of(data: &str) -> String {
    let data = crate::transit::repair_lone_surrogates(data).unwrap_or_else(|| data.to_string());
    let Ok(v) = serde_json::from_str::<Value>(&data) else { return String::new() };
    let v = crate::transit::uncache(&v);
    for key in ["~:title", "~:name"] {
        if let Some(s) = get(&v, key).and_then(Value::as_str) {
            return s.to_string();
        }
    }
    String::new()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn merged(stored: Value, diff: Value) -> Value {
        serde_json::from_str(&merge(&stored.to_string(), &diff.to_string()).unwrap()).unwrap()
    }

    #[test]
    fn keys_are_added_replaced_and_removed() {
        let stored = json!(["^ ", "~:a", 1, "~:b", 2, "~:c", 3]);
        let diff = json!(["^ ", "~:ow", ["^ ", "~:b", 20, "~:d", 4], "~:pw", ["~:c"]]);
        assert_eq!(merged(stored, diff), json!(["^ ", "~:a", 1, "~:b", 20, "~:d", 4]));
    }

    #[test]
    fn nested_maps_are_merged_and_sorted_maps_looked_through() {
        let stored = json!(["^ ", "~:tag", "~:p", "~:nodes", ["~#AVLMap", ["^ ", "12/a/", "H", "13/a/", "i"]]]);
        let diff = json!(["^ ", "~:nw", ["^ ", "~:nodes", ["^ ", "~:ow", ["^ ", "125/b/", "!"], "~:pw", ["13/a/"]]]]);
        let out = merged(stored, diff);
        assert_eq!(out, json!(["^ ", "~:tag", "~:p", "~:nodes", ["~#AVLMap", ["^ ", "12/a/", "H", "125/b/", "!"]]]));
    }

    #[test]
    fn two_diffs_to_different_keys_both_land() {
        let stored = json!(["^ ", "~:nodes", ["~#AVLMap", ["^ ", "12/a/", "H"]]]).to_string();
        let a = json!(["^ ", "~:nw", ["^ ", "~:nodes", ["^ ", "~:ow", ["^ ", "11/a/", "A"]]]]).to_string();
        let b = json!(["^ ", "~:nw", ["^ ", "~:nodes", ["^ ", "~:ow", ["^ ", "13/b/", "B"]]]]).to_string();
        let once = merge(&stored, &a).unwrap();
        let twice = merge(&once, &b).unwrap();
        let v: Value = serde_json::from_str(&twice).unwrap();
        let nodes = get(&v, "~:nodes").unwrap();
        let keys: Vec<&str> = entries_ref(nodes).unwrap()[1..].chunks(2).map(|kv| kv[0].as_str().unwrap()).collect();
        assert_eq!(keys, vec!["12/a/", "11/a/", "13/b/"]);
    }

    #[test]
    fn the_later_write_wins_a_key_it_shares() {
        let stored = json!(["^ ", "~:color", "~:red", "~:x", 1]);
        let diff = json!(["^ ", "~:ow", ["^ ", "~:color", "~:blue"]]);
        assert_eq!(merged(stored, diff), json!(["^ ", "~:color", "~:blue", "~:x", 1]));
    }

    #[test]
    fn cache_references_are_expanded_before_keys_are_compared() {
        // "~:title" is cached as ^0 in the stored text and written in full in the diff.
        let stored = json!(["^ ", "~:title", "Old", "~:other", ["^ ", "^0", "x"]]);
        let diff = json!(["^ ", "~:ow", ["^ ", "~:title", "New"]]);
        let out = merged(stored, diff);
        assert_eq!(get(&out, "~:title"), Some(&json!("New")));
        assert_eq!(title_of(&out.to_string()), "New");
    }

    #[test]
    fn diffs_compose_in_order() {
        let stored = json!(["^ ", "~:nodes", ["~#AVLMap", ["^ ", "12/a/", "H"]]]).to_string();
        let a = json!(["^ ", "~:nw", ["^ ", "~:nodes", ["^ ", "~:ow", ["^ ", "13/b/", "i"]]]]).to_string();
        let b = json!(["^ ", "~:nw", ["^ ", "~:nodes", ["^ ", "~:ow", ["^ ", "14/c/", "!"], "~:pw", ["13/b/"]]]]).to_string();
        let both = compose(&marker(5, &a), &marker(7, &b)).unwrap();
        assert_eq!(unmarker(&both).map(|(base, _)| base), Some(5));
        let (_, diffs) = unmarker(&both).unwrap();
        let out = merge(&stored, diffs).unwrap();
        assert!(out.contains("14/c/") && !out.contains("13/b/"), "{out}");
        // A whole item then a diff: the item with the diff applied.
        let full = compose(&stored, &marker(5, &a)).unwrap();
        assert!(full.contains("13/b/") && unmarker(&full).is_none());
        // A diff then a whole item: the later replaces.
        assert!(compose(&marker(5, &a), &stored).is_none());
    }

    #[test]
    fn a_diff_write_is_marked() {
        let m = marker(41, "[\"^ \"]");
        assert_eq!(unmarker(&m), Some((41, "[\"^ \"]")));
        assert_eq!(unmarker("[\"^ \"]"), None);
    }
}
