//! Rewrites items (and the versions in their history) whose data has a sort key written as a transit keyword (`"~:4/srv1/"`) with
//! that key as the string it is (`":4/srv1/"`). See README.md.
//!
//! stdin: one JSON object per line, `{"table", "key", "workspace", "data"}` (select.sql).
//! stdout: CSV `table,key,workspace,data` of the rows that change, for apply.sql.
//! stderr: how many were read and changed.

use std::io::{BufRead, Write};

// The server's own transit reader and writer, which writes such a key as a string.
#[allow(dead_code)]
#[path = "../../../../server/src/transit.rs"]
mod transit;

/// Whether `text` has a keyword ending with `/`: every sort key ends with its site suffix
/// (`/srv1/`), and no keyword does.
fn has_keyword_key(text: &str) -> bool {
    let mut rest = text;
    while let Some(at) = rest.find("\"~:") {
        let start = at + 1;
        let Some(len) = rest[start..].find('"') else { return false };
        if len > 3 && rest[start..start + len].ends_with('/') {
            return true;
        }
        rest = &rest[start + len..];
    }
    false
}

fn csv(field: &str) -> String {
    format!("\"{}\"", field.replace('"', "\"\""))
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let (mut read, mut changed) = (0, 0);
    let mut out = std::io::BufWriter::new(std::io::stdout().lock());
    for line in std::io::stdin().lock().lines() {
        let line = line?;
        if line.trim().is_empty() {
            continue;
        }
        let row: serde_json::Value = serde_json::from_str(&line)?;
        read += 1;
        // (The key: an item's id, or a version's ktag, a number.)
        let key = match &row["key"] {
            serde_json::Value::String(s) => s.clone(),
            serde_json::Value::Number(n) => n.to_string(),
            _ => return Err(format!("unexpected row: {line}").into()),
        };
        let (Some(table), Some(workspace), Some(data)) = (row["table"].as_str(), row["workspace"].as_str(), row["data"].as_str()) else {
            return Err(format!("unexpected row: {line}").into());
        };
        if !has_keyword_key(data) {
            continue;
        }
        let fixed = transit::encode(&transit::decode(data));
        if fixed != data {
            writeln!(out, "{},{},{},{}", csv(table), csv(&key), csv(workspace), csv(&fixed))?;
            changed += 1;
        }
    }
    out.flush()?;
    eprintln!("{read} rows read, {changed} to repair");
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn repairs_keys_only() {
        let bad = r#"["^ ","~:idx","~:4/srv1/","~:tag","~:p"]"#;
        assert!(has_keyword_key(bad));
        assert_eq!(transit::encode(&transit::decode(bad)), r#"["^ ","~:idx",":4/srv1/","~:tag","~:p"]"#);
        assert!(!has_keyword_key(r#"["^ ","~:idx","6k/srv1/","~:tag","~:p"]"#));
    }
}
