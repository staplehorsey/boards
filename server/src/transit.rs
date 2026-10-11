//! Transit JSON, the encoding the client stores item data in, to and from
//! plain JSON for agents:
//!
//! - keywords become `":name"` strings, UUIDs plain strings, sets
//!   `{"#set": [...]}`, other tagged values `{"#tag": rep}`;
//! - maps with non-string keys keep the key's JSON text as the key.
//!
//! Decoding follows the reader's cache (`^0`, `^1`, … for repeated map keys,
//! keywords and symbols); encoding writes no cache, which readers accept.

use serde_json::{Map, Value};

const CACHE_BASE: u32 = 48; // '^0' is cache index 0: digits start at '0' (48).
const CACHE_DIGITS: u32 = 44;

fn cache_index(code: &str) -> Option<usize> {
    let mut chars = code.strip_prefix('^')?.chars();
    let a = chars.next()? as u32;
    match chars.next() {
        None => Some((a - CACHE_BASE) as usize),
        Some(b) => Some(((a - CACHE_BASE) * CACHE_DIGITS + (b as u32 - CACHE_BASE)) as usize),
    }
}

#[derive(Default)]
struct Reader {
    cache: Vec<Value>,
}

impl Reader {
    fn cacheable(s: &str, as_key: bool) -> bool {
        s.len() > 3 && (as_key || s.starts_with("~:") || s.starts_with("~$") || s.starts_with("~#"))
    }

    fn string(&mut self, s: &str, as_key: bool) -> Value {
        if s.starts_with('^') && s != "^ " && s.len() > 1 {
            if let Some(v) = cache_index(s).and_then(|i| self.cache.get(i)) {
                return v.clone();
            }
        }
        let v = Self::decode_str(s);
        if Self::cacheable(s, as_key) {
            if self.cache.len() == CACHE_DIGITS as usize * CACHE_DIGITS as usize {
                self.cache.clear();
            }
            self.cache.push(v.clone());
        }
        v
    }

    fn decode_str(s: &str) -> Value {
        match s.as_bytes() {
            [b'~', b':', ..] => Value::String(format!(":{}", &s[2..])),
            [b'~', b'$', ..] => Value::String(format!("'{}", &s[2..])),
            [b'~', b'u', ..] => Value::String(s[2..].to_string()),
            [b'~', b'i', ..] | [b'~', b'n', ..] => s[2..].parse::<i64>().map(Value::from).unwrap_or(Value::String(s[2..].into())),
            [b'~', b'd', ..] => s[2..].parse::<f64>().map(Value::from).unwrap_or(Value::Null),
            [b'~', b'~', ..] | [b'~', b'^', ..] | [b'~', b'`', ..] => Value::String(s[1..].to_string()),
            [b'~', b'#', ..] => Value::String(s.to_string()), // a tag, handled by the caller
            _ => Value::String(s.to_string()),
        }
    }

    fn read(&mut self, v: &Value, as_key: bool) -> Value {
        match v {
            Value::String(s) => self.string(s, as_key),
            Value::Array(a) if a.first().and_then(Value::as_str) == Some("^ ") => {
                let mut m = Map::new();
                let mut it = a[1..].iter();
                while let (Some(k), Some(val)) = (it.next(), it.next()) {
                    let key = match self.read(k, true) {
                        Value::String(s) => s,
                        other => other.to_string(),
                    };
                    let val = self.read(val, false);
                    m.insert(key, val);
                }
                Value::Object(m)
            }
            Value::Array(a) if a.len() == 2 && a[0].as_str().is_some_and(|s| s.starts_with("~#") || (s.starts_with('^') && s != "^ ")) => {
                let tag = match self.string(a[0].as_str().unwrap(), false) {
                    Value::String(s) => s,
                    _ => String::new(),
                };
                let rep = self.read(&a[1], false);
                match tag.strip_prefix("~#") {
                    Some("set") => serde_json::json!({ "#set": rep }),
                    Some("list") => rep,
                    Some("cmap") => {
                        let mut m = Map::new();
                        if let Value::Array(kv) = rep {
                            for pair in kv.chunks(2) {
                                if let [k, v] = pair {
                                    m.insert(k.to_string(), v.clone());
                                }
                            }
                        }
                        Value::Object(m)
                    }
                    Some(t) => serde_json::json!({ format!("#{t}"): rep }),
                    None => Value::Array(vec![Value::String(tag), rep]),
                }
            }
            Value::Array(a) => Value::Array(a.iter().map(|x| self.read(x, false)).collect()),
            Value::Object(o) => Value::Object(o.iter().map(|(k, x)| (k.clone(), self.read(x, false))).collect()),
            other => other.clone(),
        }
    }
}

/// Transit JSON text to plain JSON.
pub fn decode(text: &str) -> Value {
    match serde_json::from_str::<Value>(text) {
        Ok(v) => Reader::default().read(&v, false),
        Err(_) => Value::Null,
    }
}

/// Transit text `text` (a map) with its top-level key `key` (decoded, as
/// `":user-id"`) set to `raw` (transit JSON, e.g. `"~u…"`), everything else
/// as it was: the cache codes before and after it still read the same. A
/// key that is there must hold a plain value (nothing it holds is in the
/// cache); one that isn't goes last. None when `text` isn't a map.
pub fn set_top(text: &str, key: &str, raw: Value) -> Option<String> {
    let mut v: Value = serde_json::from_str(text).ok()?;
    let entries = match &mut v {
        Value::Array(a) if a.first().and_then(Value::as_str) == Some("^ ") => a,
        _ => return None,
    };
    let mut reader = Reader::default();
    let mut i = 1;
    let mut found = None;
    while i + 1 < entries.len() {
        let k = reader.read(&entries[i], true);
        if k.as_str() == Some(key) && found.is_none() {
            found = Some(i + 1);
        }
        reader.read(&entries[i + 1], false);
        i += 2;
    }
    match found {
        Some(at) => {
            if !matches!(&entries[at], Value::String(s) if !s.starts_with("~:") && !s.starts_with("~$") && !s.starts_with("~#")) && !entries[at].is_null() {
                return None;
            }
            entries[at] = raw;
        }
        None => {
            entries.push(Value::String(format!("~{key}")));
            entries.push(raw);
        }
    }
    serde_json::to_string(&v).ok()
}

/// Transit text `text` (a map) without its top-level keys `keys` (decoded, as
/// `":gfx"`), its cache references written out (`uncache`) so the rest still
/// reads the same. None when `text` isn't a map.
pub fn remove_top(text: &str, keys: &[&str]) -> Option<String> {
    let v: Value = serde_json::from_str(text).ok()?;
    let mut v = uncache(&v);
    let entries = match &mut v {
        Value::Array(a) if a.first().and_then(Value::as_str) == Some("^ ") => a,
        _ => return None,
    };
    let mut kept = vec![Value::String("^ ".into())];
    let mut i = 1;
    while i + 1 < entries.len() {
        let k = Reader::default().read(&entries[i], true);
        if !k.as_str().is_some_and(|k| keys.contains(&k)) {
            kept.push(entries[i].take());
            kept.push(entries[i + 1].take());
        }
        i += 2;
    }
    serde_json::to_string(&Value::Array(kept)).ok()
}

fn is_uuid(s: &str) -> bool {
    s.len() == 36 && uuid::Uuid::parse_str(s).is_ok()
}

/// Whether `s` (`:` and more, as `decode` gives keywords) is a keyword. A sort key (an item's or a
/// block's `:idx`, a doc node's key) may start with `:` too (the original's keys step characters up
/// by their codes, so `9` is followed by `:`), and always ends with its site suffix (`/srv1/`,
/// `/P3l=/`), a `/` that no keyword ends with: such a string stays a string.
pub fn is_keyword(s: &str) -> bool {
    s.len() > 1 && s.starts_with(':') && !s.ends_with('/')
}

fn encode_str(s: &str, uuids: bool) -> Value {
    if let Some(k) = s.strip_prefix(':').filter(|_| is_keyword(s)) {
        Value::String(format!("~:{k}"))
    } else if uuids && is_uuid(s) {
        Value::String(format!("~u{s}"))
    } else if s.starts_with('~') || s.starts_with('^') || s.starts_with('`') {
        Value::String(format!("~{s}"))
    } else {
        Value::String(s.to_string())
    }
}

/// Plain JSON (as `decode` gives) to transit JSON. Strings that look like
/// UUIDs are written as UUIDs when `uuids` is set.
pub fn encode_value(v: &Value, uuids: bool) -> Value {
    match v {
        Value::String(s) => encode_str(s, uuids),
        Value::Array(a) => Value::Array(a.iter().map(|x| encode_value(x, uuids)).collect()),
        Value::Object(o) if o.len() == 1 && o.contains_key("#set") => {
            serde_json::json!(["~#set", encode_value(&o["#set"], uuids)])
        }
        // A string kept as text even if it looks like a keyword or a UUID.
        Value::Object(o) if o.len() == 1 && o.contains_key("#str") => {
            let s = o["#str"].as_str().unwrap_or_default();
            Value::String(if s.starts_with(['~', '^', '`']) { format!("~{s}") } else { s.to_string() })
        }
        // Any other tagged value ({"#DateTime": "2026-…Z"}), as decode gives it.
        Value::Object(o) if o.len() == 1 && o.keys().next().is_some_and(|k| k.len() > 1 && k.starts_with('#')) => {
            let (k, x) = o.iter().next().unwrap();
            serde_json::json!([format!("~{k}"), encode_value(x, uuids)])
        }
        Value::Object(o) => {
            let mut a = vec![Value::String("^ ".into())];
            for (k, x) in o {
                a.push(encode_str(k, true));
                a.push(encode_value(x, uuids));
            }
            Value::Array(a)
        }
        other => other.clone(),
    }
}

/// `text` with any sort key that was written as a keyword (`"~:4/srv1/"`, before `is_keyword`)
/// written as the string it is; None when there is none. A client can't compare such a key with
/// the others ("Cannot compare :4/srv1/ to 6k/srv1/").
pub fn repair_keyword_keys(text: &str) -> Option<String> {
    let bytes = text.as_bytes();
    let mut i = 0;
    let mut found = false;
    while let Some(at) = text[i..].find("\"~:") {
        let start = i + at + 1;
        let Some(len) = text[start..].find('"') else { break };
        if len > 3 && bytes[start + len - 1] == b'/' {
            found = true;
            break;
        }
        i = start + len;
    }
    if !found {
        return None;
    }
    let fixed = encode(&decode(text));
    (fixed != text).then_some(fixed)
}

pub fn encode(v: &Value) -> String {
    encode_value(v, true).to_string()
}

/// Transit JSON with its cache references (`^0`, `^1`, …) written out in
/// full, so any part of it is valid transit on its own. Nothing else changes:
/// keywords, tags and strings stay as written.
pub fn uncache(v: &Value) -> Value {
    struct Expander {
        cache: Vec<String>,
    }
    impl Expander {
        fn string(&mut self, s: &str, as_key: bool) -> String {
            if s.starts_with('^') && s != "^ " && s.len() > 1 {
                if let Some(v) = cache_index(s).and_then(|i| self.cache.get(i)) {
                    return v.clone();
                }
            }
            if Reader::cacheable(s, as_key) {
                if self.cache.len() == CACHE_DIGITS as usize * CACHE_DIGITS as usize {
                    self.cache.clear();
                }
                self.cache.push(s.to_string());
            }
            s.to_string()
        }
        fn read(&mut self, v: &Value, as_key: bool) -> Value {
            match v {
                Value::String(s) => Value::String(self.string(s, as_key)),
                Value::Array(a) if a.first().and_then(Value::as_str) == Some("^ ") => {
                    let mut out = vec![Value::String("^ ".into())];
                    let mut it = a[1..].iter();
                    while let (Some(k), Some(val)) = (it.next(), it.next()) {
                        out.push(self.read(k, true));
                        out.push(self.read(val, false));
                    }
                    Value::Array(out)
                }
                Value::Array(a) if a.len() == 2 && a[0].as_str().is_some_and(|s| s.starts_with("~#") || (s.starts_with('^') && s != "^ ")) => {
                    let tag = self.string(a[0].as_str().unwrap(), false);
                    Value::Array(vec![Value::String(tag), self.read(&a[1], false)])
                }
                Value::Array(a) => Value::Array(a.iter().map(|x| self.read(x, false)).collect()),
                Value::Object(o) => Value::Object(o.iter().map(|(k, x)| (k.clone(), self.read(x, false))).collect()),
                other => other.clone(),
            }
        }
    }
    Expander { cache: vec![] }.read(v, false)
}

fn is_hex(b: u8) -> bool {
    b.is_ascii_hexdigit()
}

/// Whether `b` (36 bytes) is a UUID in 8-4-4-4-12 form.
fn uuid_at(b: &[u8]) -> bool {
    b.len() >= 36 && b[..36].iter().enumerate().all(|(i, &c)| if matches!(i, 8 | 13 | 18 | 23) { c == b'-' } else { is_hex(c) })
}

/// `s` with every UUID found in `map` (anywhere in it: alone, as `~u…`, in
/// a URL) replaced by its new id.
pub fn remap_str(s: &str, map: &std::collections::HashMap<uuid::Uuid, uuid::Uuid>) -> String {
    let b = s.as_bytes();
    if b.len() < 36 {
        return s.to_string();
    }
    let mut out = String::with_capacity(s.len());
    let mut i = 0;
    let mut last = 0;
    while i + 36 <= b.len() {
        if (i == 0 || !is_hex(b[i - 1])) && uuid_at(&b[i..]) && (i + 36 == b.len() || !is_hex(b[i + 36])) {
            if let Some(new) = uuid::Uuid::parse_str(&s[i..i + 36]).ok().and_then(|u| map.get(&u)) {
                out.push_str(&s[last..i]);
                out.push_str(&new.to_string());
                i += 36;
                last = i;
                continue;
            }
            i += 36;
            continue;
        }
        i += 1;
    }
    out.push_str(&s[last..]);
    out
}

/// Applies `f` to every string (and object key) in `v`.
pub fn map_strings(v: &mut Value, f: &mut impl FnMut(&str) -> Option<String>) {
    match v {
        Value::String(s) => {
            if let Some(n) = f(s) {
                *s = n;
            }
        }
        Value::Array(a) => a.iter_mut().for_each(|x| map_strings(x, f)),
        Value::Object(o) => {
            let old = std::mem::take(o);
            for (k, mut x) in old {
                map_strings(&mut x, f);
                o.insert(f(&k).unwrap_or(k), x);
            }
        }
        _ => {}
    }
}

#[cfg(test)]
mod remove_top_tests {
    use super::*;

    #[test]
    fn keys_go_and_the_rest_reads_the_same() {
        let text = encode(&serde_json::json!({ ":rect": { ":x": 1 }, ":gfx": [":g", { ":x": 1 }], ":style": { ":x": 2 } }));
        let out = remove_top(&text, &[":gfx"]).unwrap();
        assert_eq!(decode(&out), serde_json::json!({ ":rect": { ":x": 1 }, ":style": { ":x": 2 } }));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn set_top_replaces_a_key_without_disturbing_the_cache() {
        // :user-id first appears inside the content (a mention), so the top-level key is a cache code.
        let text = r#"["^ ","~:content",[["~:p",["~:ref",["^ ","~:user-id","~u11111111-1111-4111-8111-111111111111"],"@A"]]],"^2","~u22222222-2222-4222-8222-222222222222","~:attached-to-id","~u33333333-3333-4333-8333-333333333333"]"#;
        let out = set_top(text, ":user-id", json!("~u44444444-4444-4444-8444-444444444444")).unwrap();
        let d = decode(&out);
        assert_eq!(decode(text)[":user-id"], "22222222-2222-4222-8222-222222222222", "the test's key is the cache code");
        assert_eq!(out.matches("user-id").count(), 1, "replaced where it was, not added: {out}");
        assert_eq!(d[":user-id"], "44444444-4444-4444-8444-444444444444");
        assert_eq!(d[":attached-to-id"], "33333333-3333-4333-8333-333333333333");
        assert_eq!(d[":content"][0][1][1][":user-id"], "11111111-1111-4111-8111-111111111111", "the mention is untouched");
        // A key that isn't there goes last; something that isn't a map isn't changed.
        let added = decode(&set_top(r#"["^ ","~:content",[]]"#, ":user-id", json!("~u44444444-4444-4444-8444-444444444444")).unwrap());
        assert_eq!(added[":user-id"], "44444444-4444-4444-8444-444444444444");
        assert!(set_top("[1,2]", ":user-id", json!("x")).is_none());
    }

    #[test]
    fn decodes_cached_keys_and_keywords() {
        let t = r#"["^ ","~:object-type","~:simple-note","~:rect",["^ ","~:x",1,"~:y",2],"~:style",["^ ","~:color","~:yellow"],"~:order",[1],"~:extra",["^ ","^0","~:text"]]"#;
        let v = decode(t);
        assert_eq!(v[":object-type"], json!(":simple-note"));
        assert_eq!(v[":rect"][":x"], json!(1));
        assert_eq!(v[":style"][":color"], json!(":yellow"));
        // ^0 is the first cached key, :object-type.
        assert_eq!(v[":extra"][":object-type"], json!(":text"));
    }

    #[test]
    fn uncaches_and_remaps() {
        let t = r#"[["^ ","~:item-id","~u11111111-1111-4111-8111-111111111111","~:data",["^ ","~:from-id","~u22222222-2222-4222-8222-222222222222"]],["^ ","^0","~u33333333-3333-4333-8333-333333333333","^1",["^ ","^2","x"]]]"#;
        let raw: Value = serde_json::from_str(t).unwrap();
        let full = uncache(&raw);
        // The second item's data stands alone now.
        assert_eq!(full[1][4], json!(["^ ", "~:from-id", "x"]));
        assert_eq!(decode(&full.to_string()), decode(t));
        let mut map = std::collections::HashMap::new();
        let new = uuid::Uuid::new_v4();
        map.insert(uuid::Uuid::parse_str("22222222-2222-4222-8222-222222222222").unwrap(), new);
        let mut v = full.clone();
        map_strings(&mut v, &mut |s| Some(remap_str(s, &map)));
        assert_eq!(v[0][4][2], json!(format!("~u{new}")));
        assert_eq!(remap_str("/assets/22222222-2222-4222-8222-222222222222.thumbnail", &map), format!("/assets/{new}.thumbnail"));
        // Not inside a longer hex run.
        assert_eq!(remap_str("a22222222-2222-4222-8222-222222222222", &map), "a22222222-2222-4222-8222-222222222222");
    }

    #[test]
    fn sort_keys_stay_strings() {
        // A sort key starting with ':' is a string, not a keyword; real keywords are unchanged.
        assert_eq!(encode(&json!({":idx": ":4/srv1/", ":tag": ":p"})), r#"["^ ","~:idx",":4/srv1/","~:tag","~:p"]"#);
        assert_eq!(decode(r#"["^ ","~:idx",":4/srv1/"]"#)[":idx"], json!(":4/srv1/"));
        // Stored as a keyword (before the fix): repaired to a string, and nothing else changes.
        let bad = r#"["^ ","~:idx","~:4/srv1/","~:tag","~:p"]"#;
        assert_eq!(repair_keyword_keys(bad).as_deref(), Some(r#"["^ ","~:idx",":4/srv1/","~:tag","~:p"]"#));
        assert_eq!(repair_keyword_keys(r#"["^ ","~:idx","6k/srv1/","~:tag","~:p"]"#), None);
    }

    #[test]
    fn round_trips() {
        let v = json!({":object-type": ":simple-note", ":rect": {":x": 1}, ":tags": {"#set": [":a"]},
                       ":parent": "3187f45f-1a1e-4de7-b22d-1c9c9c09cb73", ":text": "~hi"});
        assert_eq!(decode(&encode(&v)), v);
    }
}

/// `text` (JSON) with every `\u` escape of a lone UTF-16 surrogate (half of a character)
/// replaced by `\ufffd`; None when it has none. Rust strings can't hold half a character, so JSON with
/// one doesn't parse: a client's text that has one (an emoji cut in half) is read with U+FFFD.
pub fn repair_lone_surrogates(text: &str) -> Option<String> {
    let b = text.as_bytes();
    let hex = |i: usize| -> Option<u16> {
        let s = text.get(i..i + 4)?;
        u16::from_str_radix(s, 16).ok()
    };
    // The code unit of a `\\uXXXX` escape at byte `i`, if there is one.
    let escape_at = |i: usize| -> Option<u16> {
        if b.get(i) == Some(&b'\\') && b.get(i + 1) == Some(&b'u') { hex(i + 2) } else { None }
    };
    let mut out = String::with_capacity(text.len());
    let mut changed = false;
    let mut last = 0;
    let mut i = 0;
    while i < b.len() {
        if b[i] != b'\\' {
            i += 1;
            continue;
        }
        match escape_at(i) {
            Some(0xD800..=0xDBFF) => {
                if matches!(escape_at(i + 6), Some(0xDC00..=0xDFFF)) {
                    i += 12;
                } else {
                    out.push_str(&text[last..i]);
                    out.push_str("\\ufffd");
                    changed = true;
                    i += 6;
                    last = i;
                }
            }
            Some(0xDC00..=0xDFFF) => {
                out.push_str(&text[last..i]);
                out.push_str("\\ufffd");
                changed = true;
                i += 6;
                last = i;
            }
            Some(_) => i += 6,
            // Any other escape (an escaped backslash among them) is two bytes.
            None => i += 2,
        }
    }
    if !changed {
        return None;
    }
    out.push_str(&text[last..]);
    Some(out)
}

#[cfg(test)]
mod surrogate_tests {
    use super::repair_lone_surrogates;

    #[test]
    fn repairs_only_lone_halves() {
        assert_eq!(repair_lone_surrogates(r#"{"a":"x\ud83d\ude00y"}"#), None);
        assert_eq!(repair_lone_surrogates(r#"{"a":"x\ud83dy"}"#).as_deref(), Some(r#"{"a":"x\ufffdy"}"#));
        assert_eq!(repair_lone_surrogates(r#"{"a":"\ude00"}"#).as_deref(), Some(r#"{"a":"\ufffd"}"#));
        assert_eq!(repair_lone_surrogates(r#"{"a":"\ud83d"}"#).as_deref(), Some(r#"{"a":"\ufffd"}"#));
        // An escaped backslash before "ud83d" is text, not an escape.
        assert_eq!(repair_lone_surrogates(r#"{"a":"\\ud83d"}"#), None);
        let fixed = repair_lone_surrogates(r#"{"a":"x\ud83d"}"#).unwrap();
        assert_eq!(serde_json::from_str::<serde_json::Value>(&fixed).unwrap()["a"], "x\u{fffd}");
    }
}
