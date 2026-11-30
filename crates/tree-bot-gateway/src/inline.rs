//! Inline mode (api.html "Inline mode"): `inline_query` and
//! `chosen_inline_result` updates, and answerInlineQuery.
//!
//! A query reaches the gateway end-to-end encrypted from the asker's
//! device (in a chat the bot is in, else in the asker's 1:1 chat with the
//! bot), and the answer goes back to that device only
//! (`tree_client::bot_kit`). Results that point at web addresses
//! (`photo_url`, `thumbnail_url`, ...) are fetched here, by the bot's own
//! gateway, and uploaded encrypted: the asker's device never contacts the
//! bot's servers, and the Secretgram server sees only ciphertext.

use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use tree_client::bot_kit::{InlineButton, InlineContent, InlineResult, Venue};
use tree_client::payload::{FileInfo, LocationInfo};
use tree_client::Session;

use crate::markup;
use crate::parse;
use crate::rich::{image_size, known, remember, Known};
use crate::{bad, bool_param, json_param, str_param, u64_param, ApiError, Shared};

/// Largest file fetched for one result.
const MAX_FETCH: usize = 10 * 1024 * 1024;
/// Largest thumbnail.
const MAX_THUMB: usize = 512 * 1024;

/// Fetches `url` once (cached by its address) and uploads it encrypted.
fn fetched(s: &Session, url: &str, max: usize, fallback_mime: &str) -> Result<(tree_client::payload::BlobRef, String, String, Option<(u32, u32)>), ApiError> {
    let key = format!("u/{}", hex::encode(Sha256::digest(url.as_bytes())));
    if let Some(v) = s.gateway_get(&key)? {
        if let Ok((r, mime, name, dims)) = serde_json::from_slice(&v) {
            return Ok((r, mime, name, dims));
        }
    }
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        return Err(bad("Bad Request: a result URL is an http(s) address"));
    }
    let r = reqwest::blocking::Client::builder().timeout(std::time::Duration::from_secs(20)).build().map_err(|e| ApiError(500, e.to_string()))?.get(url).send().map_err(|e| bad(&format!("Bad Request: failed to get {url}: {e}")))?;
    if !r.status().is_success() {
        return Err(bad(&format!("Bad Request: failed to get {url}: {}", r.status())));
    }
    let ct = r.headers().get("content-type").and_then(|c| c.to_str().ok()).unwrap_or("").split(';').next().unwrap_or("").trim().to_string();
    let bytes = r.bytes().map_err(|e| bad(&e.to_string()))?;
    if bytes.len() > max || bytes.is_empty() {
        return Err(bad("Bad Request: a result file is empty or too big"));
    }
    let dims = image_size(&bytes);
    let mime = if ct.is_empty() || ct == "application/octet-stream" { fallback_mime.to_string() } else { ct };
    let name = url.rsplit('/').next().unwrap_or("file").split('?').next().unwrap_or("file").chars().take(100).collect::<String>();
    let blob = s.upload_public_blob(&bytes)?;
    s.gateway_set(&key, Some(&serde_json::to_vec(&(&blob, &mime, &name, dims)).expect("JSON")))?;
    Ok((blob, mime, name, dims))
}

fn f64_of(v: &Value, k: &str) -> Result<f64, ApiError> {
    v.get(k).and_then(|x| x.as_f64().or_else(|| x.as_str().and_then(|s| s.parse().ok()))).ok_or_else(|| bad(&format!("{k} is required")))
}

/// InputMessageContent.
fn content(v: &Value) -> Result<InlineContent, ApiError> {
    if let Some(t) = v.get("message_text").and_then(Value::as_str) {
        let (text, ents) = parse::formatted(v, t, "entities")?;
        let no_preview = v["link_preview_options"]["is_disabled"].as_bool().unwrap_or(false) || bool_param(v, "disable_web_page_preview");
        return Ok(InlineContent::Text { text, ents, no_preview });
    }
    if v.get("latitude").is_some() {
        let (lat, lon) = (f64_of(v, "latitude")?, f64_of(v, "longitude")?);
        let venue = v.get("address").and_then(Value::as_str).map(|a| Venue {
            addr: a.to_string(),
            fsq_id: str_param(v, "foursquare_id").map(str::to_string),
            fsq_type: str_param(v, "foursquare_type").map(str::to_string),
            gp_id: str_param(v, "google_place_id").map(str::to_string),
            gp_type: str_param(v, "google_place_type").map(str::to_string),
        });
        return Ok(InlineContent::Location(LocationInfo {
            id: String::new(),
            lat_e7: (lat * 1e7).round() as i64,
            lon_e7: (lon * 1e7).round() as i64,
            accuracy_m: v["horizontal_accuracy"].as_f64().map(|a| a.round() as u32),
            label: str_param(v, "title").map(str::to_string),
            live_secs: None,
            venue,
            bx: None,
        }));
    }
    if v.get("phone_number").is_some() {
        return Err(bad("Bad Request: Secretgram has no phone numbers (InputContactMessageContent)"));
    }
    if v.get("payload").is_some() || v.get("currency").is_some() {
        return Err(ApiError(403, "NOT_DECIDED: payments are not built (money features need the owner's decision)".into()));
    }
    Err(bad("Bad Request: unknown InputMessageContent"))
}

/// One InlineQueryResult.
fn result(s: &Session, r: &Value) -> Result<InlineResult, ApiError> {
    let kind = r["type"].as_str().ok_or_else(|| bad("a result needs type"))?.to_string();
    let id = r["id"].as_str().map(str::to_string).or_else(|| r["id"].as_i64().map(|n| n.to_string())).ok_or_else(|| bad("a result needs id"))?;
    let kb = match r.get("reply_markup").filter(|v| !v.is_null()) {
        Some(m) => markup::parse_value(m)?.inline,
        None => Vec::new(),
    };
    if kb.iter().flatten().any(|b| b.kind() == "callback" || b.kind() == "game") {
        // A result is sent by the person: a press could not reach the bot
        // in a chat it is not in.
        return Err(bad("Bad Request: callback buttons in inline results are not supported: use url, switch_inline_query or copy_text buttons"));
    }
    let title = str_param(r, "title").map(str::to_string);
    let desc = str_param(r, "description").map(str::to_string);
    let thumb = match str_param(r, "thumbnail_url") {
        Some(u) => Some(fetched(s, u, MAX_THUMB, "image/jpeg")?.0),
        None => None,
    };
    let override_msg = match r.get("input_message_content").filter(|v| !v.is_null()) {
        Some(c) => Some(content(c)?),
        None => None,
    };
    let caption = |f: FileInfo| -> Result<FileInfo, ApiError> {
        match r.get("caption").and_then(Value::as_str) {
            Some(c) => {
                let (c, ents) = parse::formatted(r, c, "caption_entities")?;
                Ok(FileInfo { caption: Some(c), cents: ents, ..f })
            }
            None => Ok(f),
        }
    };
    let from_url = |url_key: &str, mime: &str, gif: bool, voice: bool| -> Result<(FileInfo, Option<(u32, u32)>), ApiError> {
        let url = str_param(r, url_key).ok_or_else(|| bad(&format!("{url_key} is required")))?;
        let (blob, m, name, dims) = fetched(s, url, MAX_FETCH, str_param(r, "mime_type").unwrap_or(mime))?;
        let mut f = blob.file(&name, &m);
        f.gif = gif;
        f.voice = voice;
        if let Some((w, h)) = dims {
            f.width = Some(w);
            f.height = Some(h);
        }
        Ok((f, dims))
    };
    let cached = |key: &str| -> Result<InlineContent, ApiError> {
        let fid = str_param(r, key).ok_or_else(|| bad(&format!("{key} is required")))?;
        match known(s, fid)?.ok_or_else(|| bad("Bad Request: wrong file identifier"))? {
            Known::File { f, .. } => Ok(InlineContent::File(caption(f)?)),
            Known::Blob { r: b, mime, name } => Ok(InlineContent::File(caption(b.file(&name, &mime))?)),
            Known::Sticker { pack, index, emoji } => Ok(InlineContent::Sticker { pack, index, emoji }),
        }
    };
    let (msg, w, h, url) = match kind.as_str() {
        "article" => (override_msg.clone().ok_or_else(|| bad("an article needs input_message_content"))?, None, None, if bool_param(r, "hide_url") { None } else { str_param(r, "url").map(str::to_string) }),
        "photo" => {
            let (f, d) = from_url("photo_url", "image/jpeg", false, false)?;
            let f = FileInfo { width: u64_param(r, "photo_width").map(|n| n as u32).or(f.width), height: u64_param(r, "photo_height").map(|n| n as u32).or(f.height), ..f };
            (InlineContent::File(caption(f)?), d.map(|x| x.0), d.map(|x| x.1), None)
        }
        "gif" => {
            let (f, d) = from_url("gif_url", "image/gif", true, false)?;
            (InlineContent::File(caption(f)?), d.map(|x| x.0), d.map(|x| x.1), None)
        }
        "mpeg4_gif" => {
            let (f, d) = from_url("mpeg4_url", "video/mp4", true, false)?;
            (InlineContent::File(caption(f)?), d.map(|x| x.0), d.map(|x| x.1), None)
        }
        "video" if str_param(r, "mime_type") == Some("text/html") => (override_msg.clone().ok_or_else(|| bad("an embedded video needs input_message_content"))?, None, None, str_param(r, "video_url").map(str::to_string)),
        "video" => (InlineContent::File(caption(from_url("video_url", "video/mp4", false, false)?.0)?), None, None, None),
        "audio" => (InlineContent::File(caption(from_url("audio_url", "audio/mpeg", false, false)?.0)?), None, None, None),
        "voice" => (InlineContent::File(caption(from_url("voice_url", "audio/ogg", false, true)?.0)?), None, None, None),
        "document" => (InlineContent::File(caption(from_url("document_url", "application/pdf", false, false)?.0)?), None, None, None),
        "location" | "venue" => (content(r)?, None, None, None),
        "cached_photo" => (cached("photo_file_id")?, None, None, None),
        "cached_gif" => (cached("gif_file_id")?, None, None, None),
        "cached_mpeg4_gif" => (cached("mpeg4_file_id")?, None, None, None),
        "cached_sticker" => (cached("sticker_file_id")?, None, None, None),
        "cached_document" => (cached("document_file_id")?, None, None, None),
        "cached_video" => (cached("video_file_id")?, None, None, None),
        "cached_voice" => (cached("voice_file_id")?, None, None, None),
        "cached_audio" => (cached("audio_file_id")?, None, None, None),
        "contact" => return Err(bad("Bad Request: Secretgram has no phone numbers (InlineQueryResultContact)")),
        "game" => return Err(bad("Bad Request: games are sent with sendGame (a game sent by a person could not reach the bot)")),
        _ => return Err(bad("Bad Request: unknown inline result type")),
    };
    // input_message_content replaces what is sent; the result still shows as its type.
    let msg = override_msg.unwrap_or(msg);
    let thumb = thumb.or_else(|| match &msg {
        InlineContent::File(f) if f.mime.starts_with("image/") && f.size as usize <= MAX_THUMB => {
            Some(tree_client::payload::BlobRef { id: f.id.clone(), key: f.key.clone(), size: f.size, pt_sha256: f.pt_sha256.clone(), v: f.v })
        }
        _ => None,
    });
    Ok(InlineResult { id, kind, title, desc, thumb, url, w, h, msg, kb })
}

/// answerInlineQuery.
pub(crate) fn answer(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let id = str_param(p, "inline_query_id").ok_or_else(|| bad("inline_query_id is required"))?.to_string();
    let list = json_param(p, "results")?.and_then(|v| v.as_array().cloned()).ok_or_else(|| bad("results is required"))?;
    let mut s = shared.s();
    let results = list.iter().map(|r| result(&s, r)).collect::<Result<Vec<_>, _>>()?;
    let button = match json_param(p, "button")? {
        Some(b) => Some(InlineButton {
            text: b["text"].as_str().ok_or_else(|| bad("button needs text"))?.to_string(),
            start: b["start_parameter"].as_str().map(str::to_string),
            web_app: b["web_app"]["url"].as_str().map(str::to_string),
        }),
        None => None,
    };
    if button.as_ref().is_some_and(|b| b.start.as_ref().is_some_and(|sp| sp.is_empty() || sp.len() > 64 || !sp.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'_' || c == b'-'))) {
        return Err(bad("start_parameter: 1-64 of A-Z, a-z, 0-9, _ and -"));
    }
    let next = str_param(p, "next_offset").filter(|n| !n.is_empty()).map(str::to_string);
    let cache = u64_param(p, "cache_time").map(|c| c.min(86_400) as u32);
    s.answer_inline(&id, results, next, button, cache.or(Some(300)), bool_param(p, "is_personal"))?;
    // The uploaded files can be named by file_id later.
    let _ = remember;
    Ok(json!(true))
}

/// The `inline_query` update.
pub(crate) fn query_update(from: Value, id: &str, query: &str, offset: &str, chat_type: &str, location: Option<(i64, i64)>) -> Value {
    let mut q = json!({ "id": id, "from": from, "query": query, "offset": offset });
    if !chat_type.is_empty() {
        q["chat_type"] = json!(chat_type);
    }
    if let Some((a, b)) = location {
        q["location"] = json!({ "latitude": a as f64 / 1e7, "longitude": b as f64 / 1e7 });
    }
    json!({ "inline_query": q })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn contents_parse() {
        match content(&json!({ "message_text": "<b>hi</b>", "parse_mode": "HTML" })).unwrap() {
            InlineContent::Text { text, ents, .. } => assert_eq!((text.as_str(), ents.len()), ("hi", 1)),
            _ => panic!(),
        }
        match content(&json!({ "latitude": 37.5, "longitude": 127.0, "title": "Seoul", "address": "Jung-gu" })).unwrap() {
            InlineContent::Location(l) => assert_eq!((l.lat_e7, l.venue.unwrap().addr.as_str()), (375_000_000, "Jung-gu")),
            _ => panic!(),
        }
        assert!(content(&json!({ "phone_number": "+1", "first_name": "x" })).is_err());
        assert!(content(&json!({ "payload": "x", "currency": "XTR" })).is_err());
    }
}
