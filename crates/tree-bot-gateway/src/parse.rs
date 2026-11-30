//! Formatting options (api.html "Formatting options"): `parse_mode`
//! `HTML`, `MarkdownV2` and `Markdown`, or explicit `entities` /
//! `caption_entities`, onto the engine's entities (UTF-16 offsets, the
//! same names, `crates/tree-client/src/entities.rs`).

use serde_json::Value;
use tree_client::entities::{Entity, Kind};

use crate::{bad, json_param, str_param, ApiError};

fn u16len(s: &str) -> u32 {
    s.encode_utf16().count() as u32
}

/// An open tag or marker.
struct Open {
    kind: Kind,
    start: u32,
    url: Option<String>,
    language: Option<String>,
    unix: Option<i64>,
    format: Option<String>,
    /// The marker or tag name that closes it.
    close: String,
}

fn ent(o: Open, end: u32) -> Option<Entity> {
    (end > o.start).then(|| {
        let mut e = Entity::new(o.kind, o.start, end - o.start);
        e.url = o.url;
        e.language = o.language;
        e.unix_time = o.unix;
        e.date_time_format = o.format;
        e
    })
}

fn attr(tag: &str, name: &str) -> Option<String> {
    let i = tag.find(&format!("{name}="))? + name.len() + 1;
    let rest = &tag[i..];
    let (q, rest) = match rest.chars().next()? {
        '"' => ('"', &rest[1..]),
        '\'' => ('\'', &rest[1..]),
        _ => return Some(rest.split_whitespace().next().unwrap_or("").to_string()),
    };
    Some(unescape(&rest[..rest.find(q)?]))
}

fn unescape(s: &str) -> String {
    let mut out = String::new();
    let mut rest = s;
    while let Some(i) = rest.find('&') {
        out.push_str(&rest[..i]);
        rest = &rest[i..];
        let end = rest.find(';').filter(|e| *e <= 10);
        let decoded = end.and_then(|e| {
            let name = &rest[1..e];
            let c = match name {
                "lt" => Some('<'),
                "gt" => Some('>'),
                "amp" => Some('&'),
                "quot" => Some('"'),
                _ if name.starts_with("#x") => u32::from_str_radix(&name[2..], 16).ok().and_then(char::from_u32),
                _ if name.starts_with('#') => name[1..].parse().ok().and_then(char::from_u32),
                _ => None,
            };
            c.map(|c| (c, e))
        });
        match decoded {
            Some((c, e)) => {
                out.push(c);
                rest = &rest[e + 1..];
            }
            None => {
                out.push('&');
                rest = &rest[1..];
            }
        }
    }
    out.push_str(rest);
    out
}

/// `parse_mode=HTML`.
pub fn html(src: &str) -> Result<(String, Vec<Entity>), String> {
    let mut text = String::new();
    let mut ents = Vec::new();
    let mut stack: Vec<Open> = Vec::new();
    let mut rest = src;
    while let Some(i) = rest.find('<') {
        text.push_str(&unescape(&rest[..i]));
        let end = rest[i..].find('>').ok_or("Can't parse entities: unclosed start tag")? + i;
        let tag = rest[i + 1..end].trim();
        rest = &rest[end + 1..];
        if let Some(name) = tag.strip_prefix('/') {
            let name = name.trim().to_ascii_lowercase();
            let pos = stack.iter().rposition(|o| o.close == name).ok_or_else(|| format!("Can't parse entities: unmatched end tag </{name}>"))?;
            let o = stack.remove(pos);
            // <pre><code class="language-x">: the language goes onto the pre.
            if o.kind == Kind::Code && stack.last().is_some_and(|p| p.kind == Kind::Pre && p.start == o.start) {
                if let Some(l) = o.language {
                    stack.last_mut().expect("checked").language = Some(l);
                }
                continue;
            }
            ents.extend(ent(o, u16len(&text)));
            continue;
        }
        let name = tag.split_whitespace().next().unwrap_or("").to_ascii_lowercase();
        let start = u16len(&text);
        let mut o = Open { kind: Kind::Bold, start, url: None, language: None, unix: None, format: None, close: name.clone() };
        o.kind = match name.as_str() {
            "b" | "strong" => Kind::Bold,
            "i" | "em" => Kind::Italic,
            "u" | "ins" => Kind::Underline,
            "s" | "strike" | "del" => Kind::Strikethrough,
            "tg-spoiler" => Kind::Spoiler,
            "span" if attr(tag, "class").as_deref() == Some("tg-spoiler") => Kind::Spoiler,
            "a" => {
                let href = attr(tag, "href").ok_or("Can't parse entities: an <a> needs href")?;
                if let Some(id) = href.strip_prefix("tg://user?id=") {
                    o.url = None;
                    let mut e = Open { kind: Kind::TextMention, ..o };
                    e.url = Some(format!("member:{id}"));
                    stack.push(e);
                    continue;
                }
                o.url = Some(href);
                Kind::TextLink
            }
            "code" => {
                o.language = attr(tag, "class").and_then(|c| c.strip_prefix("language-").map(str::to_string));
                Kind::Code
            }
            "pre" => Kind::Pre,
            "blockquote" => {
                if tag.split_whitespace().any(|w| w.eq_ignore_ascii_case("expandable")) {
                    Kind::ExpandableBlockquote
                } else {
                    Kind::Blockquote
                }
            }
            "tg-time" => {
                o.unix = attr(tag, "unix").and_then(|u| u.parse().ok());
                o.format = attr(tag, "format");
                Kind::DateTime
            }
            // Custom emoji: Secretgram shows the plain emoji inside.
            "tg-emoji" => {
                o.kind = Kind::Unknown;
                o.close = name;
                stack.push(o);
                continue;
            }
            _ => return Err(format!("Can't parse entities: unsupported start tag \"{name}\"")),
        };
        stack.push(o);
    }
    text.push_str(&unescape(rest));
    if let Some(o) = stack.first() {
        return Err(format!("Can't parse entities: can't find end tag corresponding to start tag \"{}\"", o.close));
    }
    ents.retain(|e| e.kind != Kind::Unknown);
    tree_client::entities::sort(&mut ents);
    Ok((text, ents))
}

/// `parse_mode=MarkdownV2` (`v2`) or the legacy `Markdown`.
pub fn markdown(src: &str, v2: bool) -> Result<(String, Vec<Entity>), String> {
    let chars: Vec<char> = src.chars().collect();
    let mut text = String::new();
    let mut ents = Vec::new();
    let mut stack: Vec<Open> = Vec::new();
    let mut i = 0;
    let at_line_start = |text: &str| text.is_empty() || text.ends_with('\n');
    let mut quote: Option<(u32, bool)> = None;
    while i < chars.len() {
        let c = chars[i];
        let in_code = stack.last().is_some_and(|o| matches!(o.kind, Kind::Code | Kind::Pre));
        if v2 && c == '>' && at_line_start(&text) && !in_code {
            let expandable = text.is_empty() && false;
            let _ = expandable;
            if quote.is_none() {
                quote = Some((u16len(&text), false));
            }
            i += 1;
            continue;
        }
        if v2 && c == '*' && chars.get(i + 1) == Some(&'*') && chars.get(i + 2) == Some(&'>') && at_line_start(&text) && !in_code {
            if quote.is_none() {
                quote = Some((u16len(&text), true));
            }
            i += 3;
            continue;
        }
        if c == '\n' {
            if let Some((start, exp)) = quote {
                if chars.get(i + 1) != Some(&'>') {
                    let mut e = Entity::new(if exp { Kind::ExpandableBlockquote } else { Kind::Blockquote }, start, u16len(&text) - start);
                    e.url = None;
                    if e.length > 0 {
                        ents.push(e);
                    }
                    quote = None;
                }
            }
        }
        if c == '\\' && v2 {
            if let Some(n) = chars.get(i + 1) {
                text.push(*n);
                i += 2;
                continue;
            }
        }
        if in_code {
            let o = stack.last().expect("checked");
            let marker: Vec<char> = o.close.chars().collect();
            if chars[i..].starts_with(&marker) {
                let o = stack.pop().expect("checked");
                ents.extend(ent(o, u16len(&text)));
                i += marker.len();
            } else {
                text.push(c);
                i += 1;
            }
            continue;
        }
        if c == '`' {
            if chars[i..].starts_with(&['`', '`', '`']) {
                i += 3;
                let mut lang = String::new();
                let mut j = i;
                while j < chars.len() && chars[j] != '\n' && chars[j] != '`' {
                    lang.push(chars[j]);
                    j += 1;
                }
                let language = if j < chars.len() && chars[j] == '\n' && !lang.trim().is_empty() && !lang.contains(' ') {
                    i = j + 1;
                    Some(lang.trim().to_string())
                } else {
                    if j < chars.len() && chars[j] == '\n' {
                        i = j + 1;
                    }
                    None
                };
                stack.push(Open { kind: Kind::Pre, start: u16len(&text), url: None, language, unix: None, format: None, close: "```".into() });
            } else {
                i += 1;
                stack.push(Open { kind: Kind::Code, start: u16len(&text), url: None, language: None, unix: None, format: None, close: "`".into() });
            }
            continue;
        }
        if c == '[' || (v2 && c == '!' && chars.get(i + 1) == Some(&'[')) {
            let emoji = c == '!';
            let open = if emoji { i + 1 } else { i };
            let mut depth = 0;
            let mut j = open;
            while j < chars.len() {
                if chars[j] == '\\' && v2 {
                    j += 2;
                    continue;
                }
                if chars[j] == '[' {
                    depth += 1;
                }
                if chars[j] == ']' {
                    depth -= 1;
                    if depth == 0 {
                        break;
                    }
                }
                j += 1;
            }
            if j + 1 < chars.len() && chars[j + 1] == '(' {
                let close = chars[j + 2..].iter().position(|c| *c == ')').ok_or("Can't parse entities: can't find end of a URL")? + j + 2;
                let url: String = chars[j + 2..close].iter().collect::<String>().replace("\\)", ")").replace("\\\\", "\\");
                let label: String = chars[open + 1..j].iter().collect();
                let (inner, inner_ents) = markdown(&label, v2)?;
                let start = u16len(&text);
                text.push_str(&inner);
                for mut e in inner_ents {
                    e.offset += start;
                    ents.push(e);
                }
                if !emoji {
                    let (kind, url) = match url.strip_prefix("tg://user?id=") {
                        Some(id) => (Kind::TextMention, format!("member:{id}")),
                        None => (Kind::TextLink, url),
                    };
                    let mut e = Entity::new(kind, start, u16len(&text) - start);
                    e.url = Some(url);
                    if e.length > 0 {
                        ents.push(e);
                    }
                }
                i = close + 1;
                continue;
            }
            if v2 {
                return Err("Can't parse entities: character '[' is reserved and must be escaped with the preceding '\\'".into());
            }
        }
        let markers: &[(&str, Kind)] = if v2 {
            &[("__", Kind::Underline), ("||", Kind::Spoiler), ("*", Kind::Bold), ("_", Kind::Italic), ("~", Kind::Strikethrough)]
        } else {
            &[("*", Kind::Bold), ("_", Kind::Italic)]
        };
        if let Some((m, kind)) = markers.iter().find(|(m, _)| chars[i..].starts_with(&m.chars().collect::<Vec<_>>())) {
            if let Some(pos) = stack.iter().rposition(|o| o.close == *m) {
                let o = stack.remove(pos);
                ents.extend(ent(o, u16len(&text)));
            } else {
                stack.push(Open { kind: *kind, start: u16len(&text), url: None, language: None, unix: None, format: None, close: m.to_string() });
            }
            i += m.chars().count();
            continue;
        }
        if v2 && "_*[]()~`>#+-=|{}.!".contains(c) {
            return Err(format!("Can't parse entities: character '{c}' is reserved and must be escaped with the preceding '\\'"));
        }
        text.push(c);
        i += 1;
    }
    if let Some((start, exp)) = quote {
        let e = Entity::new(if exp { Kind::ExpandableBlockquote } else { Kind::Blockquote }, start, u16len(&text) - start);
        if e.length > 0 {
            ents.push(e);
        }
    }
    if let Some(o) = stack.first() {
        return Err(format!("Can't parse entities: can't find end of the entity starting at byte offset {}", o.start));
    }
    tree_client::entities::sort(&mut ents);
    Ok((text, ents))
}

/// Explicit entities (MessageEntity JSON): `text_mention` names the
/// member by `user.id` (hex).
pub fn entities_param(p: &Value, key: &str) -> Result<Option<Vec<Entity>>, ApiError> {
    let Some(v) = json_param(p, key)? else { return Ok(None) };
    let list = v.as_array().ok_or_else(|| bad(&format!("{key} is an Array of MessageEntity")))?;
    let mut out = Vec::new();
    for e in list {
        let kind = Kind::parse(e["type"].as_str().unwrap_or(""));
        if kind == Kind::Unknown {
            // custom_emoji and types Secretgram does not draw: the text stays.
            continue;
        }
        let mut x = Entity::new(kind, e["offset"].as_u64().ok_or_else(|| bad("an entity needs offset"))? as u32, e["length"].as_u64().ok_or_else(|| bad("an entity needs length"))? as u32);
        x.url = e["url"].as_str().map(str::to_string);
        x.language = e["language"].as_str().map(str::to_string);
        x.user = e["user"]["id"].as_str().map(str::to_string);
        x.unix_time = e["unix_time"].as_i64();
        x.date_time_format = e["date_time_format"].as_str().map(str::to_string);
        out.push(x);
    }
    Ok(Some(out))
}

/// The text and its entities from `text_key` with `parse_mode` or
/// `entities_key` (one of them).
pub fn formatted(p: &Value, text: &str, entities_key: &str) -> Result<(String, Vec<Entity>), ApiError> {
    let explicit = entities_param(p, entities_key)?;
    let mode = str_param(p, "parse_mode").filter(|m| !m.is_empty());
    let (text, mut ents) = match (mode, explicit) {
        (Some(_), Some(_)) => return Err(bad(&format!("parse_mode can't be used together with {entities_key}"))),
        (None, Some(e)) => (text.to_string(), e),
        (None, None) => (text.to_string(), Vec::new()),
        (Some(m), None) => match m {
            "HTML" => html(text),
            "MarkdownV2" => markdown(text, true),
            "Markdown" => markdown(text, false),
            _ => return Err(bad("Bad Request: unsupported parse_mode")),
        }
        .map_err(|e| bad(&format!("Bad Request: {e}")))?,
    };
    // text_mention from a tg://user?id= link: the member's hex id.
    for e in ents.iter_mut() {
        if e.kind == Kind::TextMention {
            if let Some(id) = e.url.take().and_then(|u| u.strip_prefix("member:").map(str::to_string)) {
                e.user = Some(id);
            }
        }
    }
    let ents = if ents.is_empty() { ents } else { tree_client::entities::validate(&text, &ents).map_err(|e| bad(&format!("Bad Request: can't parse entities: {e}")))? };
    Ok((text, ents))
}

/// Entities as MessageEntity JSON.
pub fn entities_json(ents: &[Entity]) -> Value {
    Value::Array(
        ents.iter()
            .map(|e| {
                let mut v = serde_json::json!({ "type": e.kind.as_str(), "offset": e.offset, "length": e.length });
                if let Some(u) = &e.url {
                    v["url"] = serde_json::json!(u);
                }
                if let Some(l) = &e.language {
                    v["language"] = serde_json::json!(l);
                }
                if let Some(u) = &e.user {
                    v["user"] = serde_json::json!({ "id": u, "is_bot": false, "first_name": "member" });
                }
                if let Some(t) = e.unix_time {
                    v["unix_time"] = serde_json::json!(t);
                }
                if let Some(f) = &e.date_time_format {
                    v["date_time_format"] = serde_json::json!(f);
                }
                v
            })
            .collect(),
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn kinds(e: &[Entity]) -> Vec<(&'static str, u32, u32)> {
        e.iter().map(|e| (e.kind.as_str(), e.offset, e.length)).collect()
    }

    #[test]
    fn html_parses() {
        let (t, e) = html("<b>bold</b>, <i>it &amp; <u>u</u></i> <a href=\"https://x.io\">link</a> <code>c</code> <pre><code class=\"language-rust\">fn</code></pre> <tg-spoiler>s</tg-spoiler>").unwrap();
        assert_eq!(t, "bold, it & u link c fn s");
        assert_eq!(kinds(&e), vec![("bold", 0, 4), ("italic", 6, 6), ("underline", 11, 1), ("text_link", 13, 4), ("code", 18, 1), ("pre", 20, 2), ("spoiler", 23, 1)]);
        assert_eq!(e.iter().find(|x| x.kind == Kind::Pre).unwrap().language.as_deref(), Some("rust"));
        assert!(html("<b>open").is_err());
        assert!(html("<marquee>x</marquee>").is_err());
        let (t, e) = html("<blockquote expandable>q</blockquote>😀<b>x</b>").unwrap();
        assert_eq!((t.as_str(), kinds(&e)), ("q😀x", vec![("expandable_blockquote", 0, 1), ("bold", 3, 1)]), "UTF-16 offsets");
    }

    #[test]
    fn markdown_parses() {
        let (t, e) = markdown("*bold* _it_ __u__ ~s~ ||sp|| [l](https://x.io) `c` ```py\nx```", true).unwrap();
        assert_eq!(t, "bold it u s sp l c x");
        assert_eq!(kinds(&e), vec![("bold", 0, 4), ("italic", 5, 2), ("underline", 8, 1), ("strikethrough", 10, 1), ("spoiler", 12, 2), ("text_link", 15, 1), ("code", 17, 1), ("pre", 19, 1)]);
        assert!(markdown("a.b", true).is_err(), "reserved character");
        assert_eq!(markdown("a\\.b", true).unwrap().0, "a.b");
        let (t, e) = markdown(">quote\nline", true).unwrap();
        assert_eq!((t.as_str(), kinds(&e)), ("quote\nline", vec![("blockquote", 0, 5)]));
        let (t, e) = markdown("*b* _i_ a.b", false).unwrap();
        assert_eq!((t.as_str(), kinds(&e)), ("b i a.b", vec![("bold", 0, 1), ("italic", 2, 1)]));
    }
}
