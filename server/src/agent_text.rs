//! Text measured as the client measures it, so the server sizes what an agent
//! makes to its text and can say where things are before any browser has drawn
//! them. The board font's advances and kerning (`text_metrics.json`, made by
//! `scripts/text-metrics.mjs` from the client's canvas) give each word's width
//! as board.text.layout/measure does (each word and run of spaces on its own,
//! in 1/64px steps); lines break as its break-ranges does (after the last word
//! that fits, inside a word too long for a line, after a newline).
//!
//! The sizes here are the client's: a shape's text at 18px with 24px lines,
//! 8px either side and 4 above and below (a diamond a quarter of its size), a
//! connector's label at 18px, a section's title at 13px, mind map nodes by
//! level (board.object.render, board.connector.model).

use std::collections::HashMap;
use std::sync::OnceLock;

use serde_json::Value;

struct Face {
    advance: HashMap<char, f64>,
    kern: HashMap<(char, char), f64>,
}

struct Metrics {
    size: f64,
    regular: Face,
    bold: Face,
}

fn metrics() -> &'static Metrics {
    static M: OnceLock<Metrics> = OnceLock::new();
    M.get_or_init(|| {
        let v: Value = serde_json::from_str(include_str!("text_metrics.json")).expect("text_metrics.json");
        let face = |f: &Value| Face {
            advance: f["advance"].as_object().map(|m| m.iter().filter_map(|(k, v)| Some((k.chars().next()?, v.as_f64()?))).collect()).unwrap_or_default(),
            kern: f["kern"]
                .as_object()
                .map(|m| {
                    m.iter()
                        .filter_map(|(k, v)| {
                            let mut c = k.chars();
                            Some(((c.next()?, c.next()?), v.as_f64()?))
                        })
                        .collect()
                })
                .unwrap_or_default(),
        };
        Metrics { size: v["size"].as_f64().unwrap_or(100.0), regular: face(&v["regular"]), bold: face(&v["bold"]) }
    })
}

/// The width of one word (or run of spaces) at `size`, in 1/64px.
fn token_width(t: &str, size: f64, bold: bool) -> f64 {
    let m = metrics();
    let f = if bold { &m.bold } else { &m.regular };
    let wide = f.advance.get(&'M').copied().unwrap_or(80.0);
    let mut w = 0.0;
    let mut prev: Option<char> = None;
    for c in t.chars() {
        w += match f.advance.get(&c) {
            Some(a) => *a,
            // Wide scripts (CJK, emoji) about a square; anything else unknown like an M.
            None if (c as u32) >= 0x2E80 => m.size,
            None => wide,
        };
        if let Some(p) = prev {
            w += f.kern.get(&(p, c)).copied().unwrap_or(0.0);
        }
        prev = Some(c);
    }
    (w * size / m.size * 64.0).round() / 64.0
}

fn tokens(text: &str) -> Vec<&str> {
    // \S+ | \s+
    let mut out = vec![];
    let mut start = 0;
    let mut space: Option<bool> = None;
    for (i, c) in text.char_indices() {
        let s = c.is_whitespace();
        if space.is_some_and(|p| p != s) {
            out.push(&text[start..i]);
            start = i;
        }
        space = Some(s);
    }
    if start < text.len() {
        out.push(&text[start..]);
    }
    out
}

/// The width of `text` at `size` (px), as the client measures it.
pub fn measure(text: &str, size: f64, bold: bool) -> f64 {
    tokens(text).iter().map(|t| token_width(t, size, bold)).sum()
}

/// The line height of text at `size` (board.text.layout's table).
pub fn line_height(size: f64) -> f64 {
    match size as i64 {
        13 => 16.0,
        15 => 20.0,
        18 => 24.0,
        21 => 28.0,
        27 => 36.0,
        36 => 48.0,
        60 => 72.0,
        _ => (size * 4.0 / 3.0).round(),
    }
}

/// The break tokens of a paragraph: a word with the spaces after it, a part
/// of a path ending in a slash, a run of spaces.
fn break_tokens(text: &str) -> Vec<&str> {
    let b = text.as_bytes();
    let mut out = vec![];
    let mut i = 0;
    let is_space = |c: char| c.is_whitespace() && c != '\n';
    while i < text.len() {
        let rest = &text[i..];
        let c = rest.chars().next().unwrap();
        let mut j = i;
        if c == '\n' {
            j += 1;
        } else if is_space(c) {
            for ch in rest.chars() {
                if !is_space(ch) {
                    break;
                }
                j += ch.len_utf8();
            }
        } else {
            // A word, up to and with its slashes, then the spaces after it.
            for ch in rest.chars() {
                if ch.is_whitespace() || ch == '/' {
                    break;
                }
                j += ch.len_utf8();
            }
            while j < text.len() && b[j] == b'/' {
                j += 1;
            }
            for ch in text[j..].chars() {
                if !is_space(ch) {
                    break;
                }
                j += ch.len_utf8();
            }
        }
        out.push(&text[i..j]);
        i = j;
    }
    out
}

/// The widths of the lines `text` (one paragraph) breaks into at `size`, no
/// wider than `max` (none: no limit).
pub fn line_widths(text: &str, size: f64, max: Option<f64>) -> Vec<f64> {
    let fit = |s: &str| measure(s.trim_end(), size, false);
    let fits = |s: &str| max.is_none_or(|m| fit(s) <= m);
    let mut lines: Vec<String> = vec![];
    let mut cur = String::new();
    for tok in break_tokens(text) {
        if tok == "\n" {
            lines.push(std::mem::take(&mut cur));
            continue;
        }
        let with = format!("{cur}{tok}");
        if fits(&with) {
            cur = with;
        } else if !cur.is_empty() && fits(tok) {
            lines.push(std::mem::replace(&mut cur, tok.to_string()));
        } else {
            // Too long for any line: it breaks after the last letter that fits.
            if !cur.is_empty() {
                lines.push(std::mem::take(&mut cur));
            }
            for ch in tok.chars() {
                let next = format!("{cur}{ch}");
                if cur.is_empty() || fits(&next) {
                    cur = next;
                } else {
                    lines.push(std::mem::replace(&mut cur, ch.to_string()));
                }
            }
        }
    }
    lines.push(cur);
    lines.iter().map(|l| fit(l)).collect()
}

/// The size of a text of paragraphs (`\n` between them) at `size`, no wider
/// than `max`: (widest line, rounded up; height of all lines).
pub fn text_size(text: &str, size: f64, max: Option<f64>) -> (f64, f64) {
    let mut w: f64 = 0.0;
    let mut n = 0usize;
    for para in text.split('\n') {
        let ls = line_widths(para, size, max);
        n += ls.len();
        w = ls.into_iter().fold(w, f64::max);
    }
    (w.ceil(), n.max(1) as f64 * line_height(size))
}

/// The font size of a shape's text, by its :font-size (render/text-font-sizes).
pub fn font_size_of(key: Option<&str>) -> f64 {
    match key.map(|k| k.trim_start_matches(':')) {
        Some("xs") => 13.0,
        Some("s") => 15.0,
        Some("l0") => 21.0,
        Some("l1") => 27.0,
        Some("l2") => 36.0,
        Some("l3") => 60.0,
        _ => 18.0,
    }
}

const SHAPE_PADDING: f64 = 8.0;

/// The width a shape of `shape` `w` wide (and `h` high) gives its text.
pub fn shape_text_width(shape: &str, w: f64, h: f64) -> f64 {
    match shape {
        "diamond" => w - 2.0 * (w / 4.0).round(),
        "parallelogram" | "flipped-parallelogram" => w - 2.0 * (h / 3.0),
        _ => w - 2.0 * SHAPE_PADDING,
    }
}

/// How high the text may be in a shape `h` high.
pub fn shape_text_height(shape: &str, h: f64) -> f64 {
    match shape {
        "diamond" => h - 2.0 * (h / 4.0).round(),
        _ => h - 8.0,
    }
}

/// The smallest `v` from `from` up for which `ok`.
fn grow(from: f64, ok: impl Fn(f64) -> bool) -> f64 {
    let mut v = from.ceil();
    let end = from * 4.0 + 800.0;
    while v < end && !ok(v) {
        v += 1.0;
    }
    v
}

/// The size a shape takes for `text`: what the agent gave (`width`,
/// `height`), else its default (`default`), grown to fit its text as the
/// client grows it (render/grown-to-text). Without a width given, a shape whose
/// text would run over three lines (two in a diamond) is made wider first, up
/// to about twice its default, so text reads in a few lines rather than a tall
/// column. Ellipses and hexagons keep their text inside their outline (the
/// client only keeps it inside the rect).
pub fn fit_shape(shape: &str, text: &str, font: f64, width: Option<f64>, height: Option<f64>, default: (f64, f64)) -> (f64, f64) {
    let (dw, dh) = default;
    if text.trim().is_empty() {
        return (width.unwrap_or(dw), height.unwrap_or(dh));
    }
    let lh = line_height(font);
    let lines_at = |w: f64| -> f64 {
        let (_, th) = text_size(text, font, Some(shape_text_width(shape, w, height.unwrap_or(dh)).max(1.0)));
        th / lh
    };
    let round_factor = match shape {
        "ellipse" => std::f64::consts::SQRT_2,
        "hexagon" | "cloud" | "star" => 1.2,
        _ => 1.0,
    };
    let w = match width {
        Some(w) => w,
        None => {
            let natural = text_size(text, font, None).0;
            let max_lines = if shape == "diamond" { 2.0 } else { 3.0 };
            let cap = (dw * 2.2).max(400.0);
            let mut w = dw;
            if round_factor > 1.0 {
                // Room for the widest line inside the outline.
                w = w.max(((natural.min(cap - 2.0 * SHAPE_PADDING) + 2.0 * SHAPE_PADDING) * round_factor / 1.6).ceil());
            }
            while w < cap && lines_at(w) > max_lines {
                w += 8.0;
            }
            // A long word fits its box.
            let longest = text.split_whitespace().map(|t| measure(t, font, false)).fold(0.0, f64::max);
            grow(w, |w| shape_text_width(shape, w, height.unwrap_or(dh)) >= longest.min(cap))
        }
    };
    let (tw, th) = text_size(text, font, Some(shape_text_width(shape, w, height.unwrap_or(dh)).max(1.0)));
    let w = if round_factor > 1.0 && width.is_none() { w.max(((tw + 2.0 * SHAPE_PADDING) * round_factor).ceil()) } else { w };
    let h0 = height.unwrap_or(dh);
    let h = if round_factor > 1.0 {
        grow(h0, |h| h >= th * round_factor + 8.0)
    } else {
        grow(h0, |h| shape_text_height(shape, h) >= th)
    };
    (w, h)
}

/// The size of a text object (autosized: as wide as its widest line).
pub fn text_object_size(text: &str, font: f64) -> (f64, f64) {
    text_size(text, font, None)
}

/// A mind map node's size at `level` (render :mindmap with mindmap-level-style).
pub fn mindmap_node_size(text: &str, level: i64) -> (f64, f64) {
    let (font, px, py) = match level {
        0 => (27.0, 20.0, 18.0),
        1 => (21.0, 9.0, 4.0),
        _ => (18.0, 9.0, 0.0),
    };
    let (tw, th) = text_size(text, font, None);
    (tw + 2.0 * px, th.max(line_height(font)) + 2.0 * py)
}

/// The box of a connector's label (18px text) with the room kept clear around it.
pub fn label_size(text: &str) -> (f64, f64) {
    let (w, h) = text_size(text, 18.0, None);
    (w + 8.0, h + 4.0)
}

/// The width of a section's or frame's title (13px).
pub fn title_width(text: &str) -> f64 {
    measure(text, 13.0, false).ceil().max(16.0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn words_measure_as_the_client_measures_them() {
        // The client's canvas: "Hello" at 18px is about 42px; a space about 4.
        let w = measure("Hello", 18.0, false);
        assert!((38.0..48.0).contains(&w), "{w}");
        assert!(measure("Hello world", 18.0, false) > measure("Hello", 18.0, false) + measure("world", 18.0, false));
        assert!(measure("Hello", 18.0, true) > w, "bold is wider");
        assert_eq!(measure("", 18.0, false), 0.0);
        // In 1/64px steps.
        assert_eq!((w * 64.0).fract(), 0.0);
    }

    #[test]
    fn lines_break_after_the_last_word_that_fits() {
        let one = measure("aaaa", 18.0, false);
        let ls = line_widths("aaaa aaaa aaaa", 18.0, Some(one * 2.0 + measure(" ", 18.0, false) + 1.0));
        assert_eq!(ls.len(), 2);
        assert_eq!(line_widths("aaaa\naaaa", 18.0, None).len(), 2);
        // A word longer than the line breaks inside.
        assert!(line_widths("aaaaaaaaaaaaaaaaaaaa", 18.0, Some(one)).len() >= 5);
        assert_eq!(text_size("one\ntwo", 18.0, None).1, 48.0);
    }

    #[test]
    fn shapes_grow_to_their_text() {
        // A short text keeps the default size.
        assert_eq!(fit_shape("rect", "Start", 18.0, None, None, (192.0, 96.0)), (192.0, 96.0));
        // A long one widens to three lines or fewer, and its box holds it.
        let t = "HTTP API (axum handlers, auth middleware and the rest of the request pipeline)";
        let (w, h) = fit_shape("rect", t, 18.0, None, None, (192.0, 96.0));
        let (_, th) = text_size(t, 18.0, Some(w - 16.0));
        assert!(w > 192.0 && th <= 72.0 && h >= th + 8.0, "{w} {h} {th}");
        // A diamond: its box is half of it, its text within the quarter insets.
        let q = "Is the session token valid and not expired?";
        let (w, h) = fit_shape("diamond", q, 18.0, None, None, (192.0, 144.0));
        let (tw, th) = text_size(q, 18.0, Some(shape_text_width("diamond", w, h)));
        assert!(tw <= shape_text_width("diamond", w, h) && th <= shape_text_height("diamond", h), "{w} {h}");
        // A width given is kept; the height grows.
        let (w, h) = fit_shape("diamond", q, 18.0, Some(192.0), Some(144.0), (192.0, 144.0));
        assert_eq!(w, 192.0);
        assert!(h >= 240.0, "{h}");
    }
}
