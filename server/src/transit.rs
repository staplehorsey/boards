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

fn is_uuid(s: &str) -> bool {
    s.len() == 36 && uuid::Uuid::parse_str(s).is_ok()
}

fn encode_str(s: &str, uuids: bool) -> Value {
    if let Some(k) = s.strip_prefix(':') {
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

pub fn encode(v: &Value) -> String {
    encode_value(v, true).to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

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
    fn round_trips() {
        let v = json!({":object-type": ":simple-note", ":rect": {":x": 1}, ":tags": {"#set": [":a"]},
                       ":parent": "3187f45f-1a1e-4de7-b22d-1c9c9c09cb73", ":text": "~hi"});
        assert_eq!(decode(&encode(&v)), v);
    }
}
