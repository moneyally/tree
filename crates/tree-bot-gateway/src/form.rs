//! Request bodies the Bot API accepts besides JSON (api.html "Making
//! requests": "application/x-www-form-urlencoded", "application/json" and
//! "multipart/form-data (use to upload files)"). Bot libraries send many
//! calls as forms; nested objects (reply_markup, scope, menu_button, ...)
//! then arrive as JSON strings, which the methods accept.

use std::collections::HashMap;

use serde_json::{Map, Value};

/// Text fields as parameters; parts with a file name as files (by field name).
pub type Files = HashMap<String, Vec<u8>>;

/// `a=1&b=x`: every pair as a string parameter.
pub fn urlencoded(body: &[u8], into: &mut Map<String, Value>) -> Result<(), String> {
    let pairs: Vec<(String, String)> = serde_urlencoded::from_bytes(body).map_err(|_| "the form body is not urlencoded".to_string())?;
    for (k, v) in pairs {
        into.insert(k, Value::String(v));
    }
    Ok(())
}

fn find(hay: &[u8], needle: &[u8], from: usize) -> Option<usize> {
    if needle.is_empty() || hay.len() < needle.len() {
        return None;
    }
    (from..=hay.len() - needle.len()).find(|&i| &hay[i..i + needle.len()] == needle)
}

/// The value of `key="..."` (or `key=...`) in a header line.
fn header_param(line: &str, key: &str) -> Option<String> {
    for part in line.split(';').map(str::trim) {
        if let Some((k, v)) = part.split_once('=') {
            if k.trim().eq_ignore_ascii_case(key) {
                return Some(v.trim().trim_matches('"').to_string());
            }
        }
    }
    None
}

/// The boundary of a `multipart/form-data` content type.
pub fn boundary(content_type: &str) -> Option<String> {
    content_type.to_ascii_lowercase().starts_with("multipart/form-data").then(|| header_param(content_type, "boundary")).flatten().filter(|b| !b.is_empty() && b.len() <= 200)
}

/// Splits a `multipart/form-data` body (RFC 7578).
pub fn multipart(body: &[u8], boundary: &str, into: &mut Map<String, Value>, files: &mut Files) -> Result<(), String> {
    let bad = || "the multipart body is malformed".to_string();
    let delim = format!("--{boundary}").into_bytes();
    let mut at = find(body, &delim, 0).ok_or_else(bad)? + delim.len();
    loop {
        // "--" after a delimiter ends the body.
        if body.get(at..at + 2) == Some(b"--") {
            return Ok(());
        }
        at = find(body, b"\r\n", at).ok_or_else(bad)? + 2;
        let head_end = find(body, b"\r\n\r\n", at).ok_or_else(bad)?;
        let head = String::from_utf8_lossy(&body[at..head_end]).to_string();
        let start = head_end + 4;
        let mut end_delim = b"\r\n".to_vec();
        end_delim.extend_from_slice(&delim);
        let end = find(body, &end_delim, start).ok_or_else(bad)?;
        let content = &body[start..end];
        let disposition = head.lines().find(|l| l.to_ascii_lowercase().starts_with("content-disposition:")).ok_or_else(bad)?;
        let name = header_param(disposition, "name").ok_or_else(bad)?;
        if let Some(fname) = header_param(disposition, "filename") {
            // The file's name and type, for sendDocument and friends.
            into.insert(format!("\u{0}name:{name}"), Value::String(fname));
            if let Some(ct) = head.lines().find(|l| l.to_ascii_lowercase().starts_with("content-type:")) {
                into.insert(format!("\u{0}type:{name}"), Value::String(ct[13..].trim().to_string()));
            }
            files.insert(name, content.to_vec());
        } else {
            into.insert(name, Value::String(String::from_utf8(content.to_vec()).map_err(|_| bad())?));
        }
        at = end + end_delim.len();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn forms_parse() {
        let mut m = Map::new();
        urlencoded(b"chat_id=ab01&text=hi%20there&reply_markup=%7B%7D", &mut m).unwrap();
        assert_eq!((m["chat_id"].as_str(), m["text"].as_str(), m["reply_markup"].as_str()), (Some("ab01"), Some("hi there"), Some("{}")));

        let ct = "multipart/form-data; boundary=XyZ";
        let b = boundary(ct).unwrap();
        let body = b"--XyZ\r\nContent-Disposition: form-data; name=\"photo\"\r\n\r\n{\"type\":\"static\",\"photo\":\"attach://pic\"}\r\n--XyZ\r\nContent-Disposition: form-data; name=\"pic\"; filename=\"a.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n\xff\xd8\xff\r\n\x00\r\n--XyZ--\r\n";
        let (mut m, mut f) = (Map::new(), Files::new());
        multipart(body, &b, &mut m, &mut f).unwrap();
        assert_eq!(m["photo"].as_str(), Some("{\"type\":\"static\",\"photo\":\"attach://pic\"}"));
        assert_eq!(f["pic"], b"\xff\xd8\xff\r\n\x00".to_vec());
        assert!(boundary("application/json").is_none());
        assert!(multipart(b"--XyZ\r\nno end", &b, &mut Map::new(), &mut Files::new()).is_err());
    }
}
