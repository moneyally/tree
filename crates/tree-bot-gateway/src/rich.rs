//! Messages beyond text: the Message object for every kind the engine
//! holds, files (send*, getFile, `/file/bot<token>/<path>`), forwards and
//! copies, venues, contacts (our contact card), dice and games.
//!
//! | Method | Engine |
//! |---|---|
//! | sendPhoto, sendDocument, sendVideo, sendAnimation, sendVoice, sendAudio, sendVideoNote | `send_media` (multipart upload, a URL the gateway fetches, or a `file_id`: `send_file_ref`) |
//! | sendMediaGroup | `send_media` with one album id |
//! | sendSticker | `send_sticker_ref` (a sticker's `file_id`) |
//! | getFile | the file's reference; `GET /file/bot<token>/<file_path>` downloads and decrypts it |
//! | forwardMessage(s), copyMessage(s) | `forward`, `send_file_ref`, `send_bot_text`, `send_place_with`, `send_sticker_ref` |
//! | sendVenue | `send_place_with` (`Location.venue`) |
//! | sendContact | `send_contact`: Secretgram has no phone numbers, so `phone_number` must name a Secretgram account (id or @username) |
//! | sendDice | `send_dice` (the face drawn and signed by the server) |
//! | sendGame, setGameScore, getGameHighScores | `send_game`, `set_game_score`, `game_scores` |
//!
//! A `file_id` is the SHA-256 of the file's secret (never the secret);
//! the gateway keeps what it names in its encrypted profile (`gw/f/`).

use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use tree_client::bot_kit::{BotExtra, Venue};
use tree_client::payload::{BlobRef, FileInfo};
use tree_client::{MediaMeta, SendOptions, Session, Source};

use crate::form::Files;
use crate::markup::{self, Markup};
use crate::messages::msg_id;
use crate::parse;
use crate::{bad, bool_param, chat, chat_json, json_param, str_param, u64_param, user_json, ApiError, Shared};

/// Largest file a bot sends (api.html sendDocument: "Bots can currently send files of any type of up to 50 MB").
pub const MAX_UPLOAD: usize = 50 * 1024 * 1024;
/// Largest photo (api.html sendPhoto: "The photo must be at most 10 MB").
pub const MAX_PHOTO: usize = 10 * 1024 * 1024;
/// Largest file getFile hands out (api.html getFile: "up to 20MB in size").
pub const MAX_DOWNLOAD: u64 = 20 * 1024 * 1024;

/// What a `file_id` names.
#[derive(serde::Serialize, serde::Deserialize, Clone)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Known {
    File { f: FileInfo, gid: String, msg: String },
    Sticker { pack: BlobRef, index: u32, emoji: String },
    Blob { r: BlobRef, mime: String, name: String },
}

pub(crate) fn file_id_of(key: &str) -> String {
    hex::encode(&Sha256::digest(format!("tree/file_id/{key}").as_bytes())[..16])
}

fn unique_of(sha: &str) -> String {
    sha.chars().take(16).collect()
}

pub(crate) fn remember(s: &Session, id: &str, k: &Known) -> Result<(), ApiError> {
    s.gateway_set(&format!("f/{id}"), Some(&serde_json::to_vec(k).expect("JSON")))?;
    Ok(())
}

pub(crate) fn known(s: &Session, id: &str) -> Result<Option<Known>, ApiError> {
    if id.len() != 32 || !id.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Ok(None);
    }
    let k: Option<Known> = s.gateway_get(&format!("f/{id}"))?.and_then(|v| serde_json::from_slice(&v).ok());
    // A file still uploading when it was named: its server id is in the message now.
    Ok(match k {
        Some(Known::File { f, gid, msg }) if f.id.is_empty() => {
            let g = hex::decode(&gid).unwrap_or_default();
            let fresh = s.stored_message(&g, &msg)?.and_then(|m| m.data).and_then(|d| serde_json::from_slice::<FileInfo>(&d).ok()).unwrap_or(f);
            Some(Known::File { f: fresh, gid, msg })
        }
        other => other,
    })
}

/// The bot as a User (from the session: never locks it again).
pub(crate) fn bot_user(s: &Session) -> Value {
    let account = s.bot_self().ok().flatten().unwrap_or_else(|| s.account_id().to_string());
    match s.cached_bot(&account).ok().flatten() {
        Some(i) => json!({ "id": i.account, "is_bot": true, "first_name": i.display_name(), "username": i.username }),
        None => json!({ "id": account, "is_bot": true, "first_name": "bot" }),
    }
}

/// The file object fields of a FileInfo, remembering its `file_id`.
fn file_fields(s: &Session, f: &FileInfo, gid: &[u8], msg: &str) -> Result<(String, Value), ApiError> {
    let id = file_id_of(&f.key);
    remember(s, &id, &Known::File { f: f.clone(), gid: hex::encode(gid), msg: msg.to_string() })?;
    let mut v = json!({ "file_id": id, "file_unique_id": unique_of(&f.pt_sha256), "file_size": f.size });
    let kind = if f.voice {
        "voice"
    } else if f.video_note {
        v["length"] = json!(f.width.unwrap_or(0));
        "video_note"
    } else if f.gif {
        "animation"
    } else if f.mime.starts_with("image/") && f.width.is_some() && !f.mime.contains("gif") {
        "photo"
    } else if f.mime.starts_with("video/") {
        "video"
    } else if f.mime.starts_with("audio/") {
        "audio"
    } else {
        "document"
    };
    if let (Some(w), Some(h)) = (f.width, f.height) {
        if kind != "video_note" {
            v["width"] = json!(w);
            v["height"] = json!(h);
        }
    }
    if let Some(d) = f.duration_ms {
        v["duration"] = json!(d / 1000);
    }
    if kind != "photo" {
        v["mime_type"] = json!(f.mime);
        if !matches!(kind, "voice" | "video_note") {
            v["file_name"] = json!(f.name);
        }
    }
    Ok((kind.to_string(), v))
}

/// A Message (api.html Message) of every kind this device holds.
pub(crate) fn message_json(_shared: &Shared, s: &mut Session, gid: &[u8], id: &str) -> Result<Value, ApiError> {
    message_json_plain(s, gid, id)
}

/// [`message_json`] without the gateway's state (updates).
pub(crate) fn message_json_plain(s: &mut Session, gid: &[u8], id: &str) -> Result<Value, ApiError> {
    let m = s.stored_message(gid, id)?.ok_or_else(|| bad("message not found"))?;
    let from = if m.sender == s.member_id().to_hex() {
        bot_user(s)
    } else {
        match tree_client::MemberId::from_hex(&m.sender) {
            Some(mid) => user_json(s, gid, &mid)?,
            None => Value::Null,
        }
    };
    let data: Value = m.data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).unwrap_or(Value::Null);
    let mut v = json!({ "message_id": m.id, "from": from, "chat": chat_json(s, gid)?, "date": m.received_at });
    if let Some(t) = m.edited_at {
        v["edit_date"] = json!(t);
    }
    if let Some(r) = tree_client::channel::message_re(&m).or_else(|| data["re"].as_str().map(str::to_string)) {
        v["reply_to_message"] = json!({ "message_id": r });
    }
    if let Some(via) = tree_client::bot_kit::message_via(&m) {
        let name = s.cached_bot(&via)?.map(|b| b.username).unwrap_or_default();
        v["via_bot"] = json!({ "id": via, "is_bot": true, "first_name": name, "username": name });
    }
    if tree_client::forward::is_forwarded(&m) {
        v["forward_origin"] = json!({ "type": "hidden_user", "sender_user_name": "", "date": m.received_at });
    }
    let ents = tree_client::entities::stored(&m);
    match m.kind.as_str() {
        "text" => {
            v["text"] = json!(m.text);
            if !ents.is_empty() {
                v["entities"] = parse::entities_json(&ents);
            }
        }
        "file" => {
            if let Ok(f) = serde_json::from_value::<FileInfo>(data.clone()) {
                let (kind, fv) = file_fields(s, &f, gid, &m.id)?;
                v[kind.as_str()] = if kind == "photo" { json!([fv]) } else { fv };
                if let Some(c) = data["caption"].as_str().or(f.caption.as_deref()) {
                    v["caption"] = json!(c);
                    let cents: Vec<tree_client::entities::Entity> = serde_json::from_value(data["cents"].clone()).unwrap_or_default();
                    if !cents.is_empty() {
                        v["caption_entities"] = parse::entities_json(&cents);
                    }
                }
                if f.spoiler {
                    v["has_media_spoiler"] = json!(true);
                }
                if let Some(a) = &f.album {
                    v["media_group_id"] = json!(a);
                }
            }
        }
        "sticker" => {
            if let Some((pack_id, index)) = tree_client::stickers::sticker_of(&m) {
                let fid = hex::encode(&Sha256::digest(format!("tree/sticker/{pack_id}/{index}").as_bytes())[..16]);
                if let Some(r) = s.sticker_pack_ref(&pack_id)? {
                    remember(s, &fid, &Known::Sticker { pack: r, index, emoji: m.text.clone().unwrap_or_default() })?;
                }
                v["sticker"] = json!({ "file_id": fid, "file_unique_id": &fid[..16], "type": "regular", "width": 512, "height": 512, "is_animated": false, "is_video": false, "emoji": m.text });
            }
        }
        "poll" => {
            if let Some(p) = s.poll(gid, id)? {
                v["poll"] = crate::messages::poll_json(&p);
            }
        }
        "location" => {
            if let Some(l) = s.location(gid, id)? {
                let mut loc = json!({ "latitude": l.lat, "longitude": l.lon });
                if let Some(a) = l.accuracy_m {
                    loc["horizontal_accuracy"] = json!(a as f64);
                }
                if let (true, Some(until)) = (l.live, l.live_until) {
                    loc["live_period"] = json!(until - m.received_at);
                }
                if let Ok(venue) = serde_json::from_value::<Venue>(data["venue"].clone()) {
                    let mut ve = json!({ "location": loc.clone(), "title": l.label, "address": venue.addr });
                    for (k, x) in [("foursquare_id", &venue.fsq_id), ("foursquare_type", &venue.fsq_type), ("google_place_id", &venue.gp_id), ("google_place_type", &venue.gp_type)] {
                        if let Some(x) = x {
                            ve[k] = json!(x);
                        }
                    }
                    v["venue"] = ve;
                }
                v["location"] = loc;
            }
        }
        "dice" => {
            if let Some(d) = s.dice(gid, id)? {
                v["dice"] = json!({ "emoji": d.emoji, "value": d.value });
            }
        }
        "game" => {
            if let Some(gm) = tree_client::bot_kit::message_game(&m) {
                let mut gv = json!({ "title": gm.title, "description": gm.desc, "photo": [] });
                if let Some(p) = &gm.photo {
                    gv["photo"] = json!([{ "file_id": file_id_of(p), "file_unique_id": unique_of(&file_id_of(p)), "width": 640, "height": 360 }]);
                }
                v["game"] = gv;
            }
        }
        "contact" => {
            v["contact"] = json!({ "phone_number": "", "first_name": m.text, "user_id": data["account"] });
        }
        "game_score" => {
            v["game_high_score"] = json!({ "score": data["score"], "user": { "id": data["user"] } });
        }
        _ => {}
    }
    let kb = tree_client::bots::message_buttons(&m);
    if !kb.is_empty() {
        v["reply_markup"] = markup::keyboard_json(&kb);
    }
    Ok(v)
}

/// The parts of a send call common to every kind.
pub(crate) struct Common {
    pub gid: Vec<u8>,
    pub reply: Option<String>,
    pub markup: Markup,
}

pub(crate) fn common(s: &mut Session, p: &Value) -> Result<Common, ApiError> {
    let gid = chat(s, p)?;
    let rp = json_param(p, "reply_parameters")?;
    let reply = match rp.as_ref().and_then(|r| r.get("message_id")) {
        Some(_) => Some(msg_id(rp.as_ref().expect("present"), "message_id")?),
        None => p.get("reply_to_message_id").filter(|v| !v.is_null()).map(|_| msg_id(p, "reply_to_message_id")).transpose()?,
    };
    Ok(Common { gid, reply, markup: markup::parse(p)? })
}

impl Common {
    pub fn extra(&self) -> Option<BotExtra> {
        let b = BotExtra { kb: self.markup.inline.clone(), rk: self.markup.other.clone(), via: None };
        (!b.is_empty()).then_some(b)
    }
}

/// Width and height of a JPEG, PNG, GIF or WebP from its header (for the photo's size).
pub(crate) fn image_size(b: &[u8]) -> Option<(u32, u32)> {
    if b.starts_with(b"\x89PNG\r\n\x1a\n") && b.len() >= 24 {
        return Some((u32::from_be_bytes(b[16..20].try_into().ok()?), u32::from_be_bytes(b[20..24].try_into().ok()?)));
    }
    if (b.starts_with(b"GIF87a") || b.starts_with(b"GIF89a")) && b.len() >= 10 {
        return Some((u16::from_le_bytes([b[6], b[7]]) as u32, u16::from_le_bytes([b[8], b[9]]) as u32));
    }
    if b.starts_with(b"RIFF") && b.get(8..12) == Some(b"WEBP") && b.len() >= 30 {
        return match &b[12..16] {
            b"VP8X" => Some((1 + (b[24] as u32 | (b[25] as u32) << 8 | (b[26] as u32) << 16), 1 + (b[27] as u32 | (b[28] as u32) << 8 | (b[29] as u32) << 16))),
            b"VP8 " => Some(((u16::from_le_bytes([b[26], b[27]]) & 0x3fff) as u32, (u16::from_le_bytes([b[28], b[29]]) & 0x3fff) as u32)),
            b"VP8L" => {
                let bits = u32::from_le_bytes(b[21..25].try_into().ok()?);
                Some(((bits & 0x3fff) + 1, ((bits >> 14) & 0x3fff) + 1))
            }
            _ => None,
        };
    }
    if b.starts_with(&[0xff, 0xd8]) {
        let mut i = 2;
        while i + 9 < b.len() {
            if b[i] != 0xff {
                i += 1;
                continue;
            }
            let marker = b[i + 1];
            let len = u16::from_be_bytes([b[i + 2], b[i + 3]]) as usize;
            if (0xc0..=0xcf).contains(&marker) && ![0xc4, 0xc8, 0xcc].contains(&marker) {
                return Some((u16::from_be_bytes([b[i + 7], b[i + 8]]) as u32, u16::from_be_bytes([b[i + 5], b[i + 6]]) as u32));
            }
            i += 2 + len;
        }
    }
    None
}

fn guess_mime(name: &str, bytes: &[u8], field: &str) -> String {
    if image_size(bytes).is_some() {
        if bytes.starts_with(b"\x89PNG") {
            return "image/png".into();
        }
        if bytes.starts_with(b"GIF8") {
            return "image/gif".into();
        }
        if bytes.starts_with(b"RIFF") {
            return "image/webp".into();
        }
        return "image/jpeg".into();
    }
    let ext = name.rsplit('.').next().unwrap_or("").to_ascii_lowercase();
    match (ext.as_str(), field) {
        ("mp4", _) | (_, "video") | (_, "video_note") => "video/mp4",
        ("ogg" | "oga", _) | (_, "voice") => "audio/ogg",
        ("mp3", _) | (_, "audio") => "audio/mpeg",
        ("pdf", _) => "application/pdf",
        ("txt", _) => "text/plain",
        ("webm", _) => "video/webm",
        _ => "application/octet-stream",
    }
    .into()
}

/// An InputFile or a String: uploaded bytes (`attach://name` or the
/// field's own part), a `file_id`, or an http(s) URL the gateway fetches.
pub(crate) enum Input {
    Bytes { bytes: Vec<u8>, name: String, mime: String },
    Known(Known),
}

pub(crate) fn input(s: &Session, p: &Value, files: &Files, field: &str, max: usize) -> Result<Input, ApiError> {
    let named = |name: &str| -> Option<Input> {
        files.get(name).map(|b| {
            let fname = str_param(p, &format!("\u{0}name:{name}")).unwrap_or(field).to_string();
            let mime = str_param(p, &format!("\u{0}type:{name}")).filter(|t| !t.is_empty() && *t != "application/octet-stream").map(str::to_string).unwrap_or_else(|| guess_mime(&fname, b, field));
            Input::Bytes { bytes: b.clone(), name: fname, mime }
        })
    };
    if let Some(i) = named(field) {
        return check_size(i, max);
    }
    let v = str_param(p, field).ok_or_else(|| bad(&format!("{field} is required")))?;
    if let Some(a) = v.strip_prefix("attach://") {
        return check_size(named(a).ok_or_else(|| bad(&format!("the attached {field} is missing")))?, max);
    }
    if v.starts_with("https://") || v.starts_with("http://") {
        let r = reqwest::blocking::Client::builder().timeout(std::time::Duration::from_secs(30)).build().map_err(|e| ApiError(500, e.to_string()))?.get(v).send().map_err(|e| bad(&format!("failed to get HTTP URL content: {e}")))?;
        if !r.status().is_success() {
            return Err(bad("wrong file identifier/HTTP URL specified"));
        }
        let ct = r.headers().get("content-type").and_then(|c| c.to_str().ok()).unwrap_or("").to_string();
        let bytes = r.bytes().map_err(|e| bad(&e.to_string()))?.to_vec();
        let name = v.rsplit('/').next().filter(|n| !n.is_empty() && n.len() <= 100).unwrap_or(field).split('?').next().unwrap_or(field).to_string();
        let mime = if ct.is_empty() || ct.starts_with("application/octet-stream") { guess_mime(&name, &bytes, field) } else { ct.split(';').next().unwrap_or("").to_string() };
        return check_size(Input::Bytes { bytes, name, mime }, max);
    }
    known(s, v)?.map(Input::Known).ok_or_else(|| bad("wrong file identifier/HTTP URL specified"))
}

fn check_size(i: Input, max: usize) -> Result<Input, ApiError> {
    match &i {
        Input::Bytes { bytes, .. } if bytes.len() > max => Err(ApiError(413, "Request Entity Too Large".into())),
        Input::Bytes { bytes, .. } if bytes.is_empty() => Err(bad("file must be non-empty")),
        _ => Ok(i),
    }
}

/// sendPhoto, sendDocument, sendVideo, sendAnimation, sendVoice, sendAudio, sendVideoNote.
pub(crate) fn send_media(shared: &Shared, method: &str, p: &Value, files: &Files) -> Result<Value, ApiError> {
    let field = match method {
        "sendPhoto" => "photo",
        "sendDocument" => "document",
        "sendVideo" => "video",
        "sendAnimation" => "animation",
        "sendVoice" => "voice",
        "sendAudio" => "audio",
        "sendVideoNote" => "video_note",
        _ => return Err(bad("unknown method")),
    };
    let mut s = shared.s();
    let c = common(&mut s, p)?;
    let caption = str_param(p, "caption").unwrap_or("");
    let (caption, cents) = parse::formatted(p, caption, "caption_entities")?;
    if caption.chars().count() > tree_client::payload::MAX_CAPTION {
        return Err(bad("Bad Request: message caption is too long"));
    }
    let max = if field == "photo" { MAX_PHOTO } else { MAX_UPLOAD };
    let inp = input(&s, p, files, field, max)?;
    let id = send_input(&mut s, &c, inp, field, if caption.is_empty() { None } else { Some(caption) }, cents, p, files, None)?;
    message_json(shared, &mut s, &c.gid, &id)
}

/// Sends one input as `field`'s kind; returns the message id.
#[allow(clippy::too_many_arguments)]
fn send_input(s: &mut Session, c: &Common, inp: Input, field: &str, caption: Option<String>, cents: Vec<tree_client::entities::Entity>, p: &Value, files: &Files, album: Option<String>) -> Result<String, ApiError> {
    match inp {
        Input::Known(Known::File { f, .. }) => Ok(s.send_file_ref(&c.gid, &f, caption.as_deref(), &cents, c.extra(), c.reply.as_deref())?),
        Input::Known(Known::Blob { r, mime, name }) => Ok(s.send_file_ref(&c.gid, &r.file(&name, &mime), caption.as_deref(), &cents, c.extra(), c.reply.as_deref())?),
        Input::Known(Known::Sticker { pack, index, emoji }) => Ok(s.send_sticker_ref(&c.gid, pack, index, &emoji, c.extra())?),
        Input::Bytes { bytes, name, mime } => {
            let dims = image_size(&bytes);
            let thumb = match files.get("thumbnail").or_else(|| str_param(p, "thumbnail").and_then(|t| t.strip_prefix("attach://")).and_then(|a| files.get(a))) {
                Some(t) if t.len() <= tree_client::payload::MAX_THUMB => Some(t.clone()),
                _ => None,
            };
            let num = |k: &str| u64_param(p, k).map(|n| n as u32);
            let meta = MediaMeta {
                width: num("width").or(dims.map(|d| d.0)).or(num("length")),
                height: num("height").or(dims.map(|d| d.1)).or(num("length")),
                duration_ms: u64_param(p, "duration").map(|d| d * 1000),
                thumb,
            };
            let o = SendOptions {
                voice: field == "voice",
                gif: field == "animation",
                video_note: field == "video_note",
                meta,
                caption,
                caption_entities: cents,
                spoiler: bool_param(p, "has_spoiler"),
                album,
                bot: c.extra(),
                ..Default::default()
            };
            let mime = if field == "photo" && !mime.starts_with("image/") { "image/jpeg".to_string() } else { mime };
            let f = s.send_media(&c.gid, Source::Bytes(&bytes), &name, &mime, &o)?;
            Ok(f.msg_id)
        }
    }
}

/// sendMediaGroup: 2-10 photos and videos (or documents, or audios) as one album.
pub(crate) fn send_media_group(shared: &Shared, p: &Value, files: &Files) -> Result<Value, ApiError> {
    let media = json_param(p, "media")?.and_then(|m| m.as_array().cloned()).ok_or_else(|| bad("media is required"))?;
    if !(2..=10).contains(&media.len()) {
        return Err(bad("media must include 2-10 items"));
    }
    let mut s = shared.s();
    let mut c = common(&mut s, p)?;
    c.markup = Markup::default();
    let album = tree_client::media::new_album();
    let mut ids = Vec::new();
    for item in &media {
        let field = match item["type"].as_str() {
            Some("photo") => "photo",
            Some("video") => "video",
            Some("document") => "document",
            Some("audio") => "audio",
            _ => return Err(bad("media items are InputMediaPhoto, InputMediaVideo, InputMediaDocument or InputMediaAudio")),
        };
        let sub = json!({ field: item["media"], "parse_mode": item["parse_mode"], "caption_entities": item["caption_entities"], "has_spoiler": item["has_spoiler"], "width": item["width"], "height": item["height"], "duration": item["duration"] });
        let sub = Value::Object(sub.as_object().expect("object").iter().filter(|(_, v)| !v.is_null()).map(|(k, v)| (k.clone(), v.clone())).collect());
        let (caption, cents) = parse::formatted(&sub, item["caption"].as_str().unwrap_or(""), "caption_entities")?;
        let inp = input(&s, &sub, files, field, if field == "photo" { MAX_PHOTO } else { MAX_UPLOAD })?;
        let id = match inp {
            Input::Known(Known::File { f, .. }) => {
                let f = FileInfo { album: Some(album.clone()), ..f };
                s.send_file_ref(&c.gid, &f, if caption.is_empty() { None } else { Some(&caption) }, &cents, None, c.reply.as_deref())?
            }
            other => send_input(&mut s, &c, other, field, if caption.is_empty() { None } else { Some(caption) }, cents, &sub, files, Some(album.clone()))?,
        };
        ids.push(id);
    }
    ids.iter().map(|id| message_json(shared, &mut s, &c.gid, id)).collect::<Result<Vec<_>, _>>().map(Value::Array)
}

/// sendSticker: a sticker's `file_id`, or a new image (sent as a one-sticker pack of the bot's own).
pub(crate) fn send_sticker(shared: &Shared, p: &Value, files: &Files) -> Result<Value, ApiError> {
    let mut s = shared.s();
    let c = common(&mut s, p)?;
    let inp = input(&s, p, files, "sticker", tree_client::stickers::MAX_STICKER_BYTES as usize)?;
    let id = match inp {
        Input::Known(Known::Sticker { pack, index, emoji }) => s.send_sticker_ref(&c.gid, pack, index, str_param(p, "emoji").unwrap_or(&emoji), c.extra())?,
        Input::Known(_) => return Err(bad("that file_id is not a sticker")),
        Input::Bytes { bytes, mime, .. } => {
            let emoji = str_param(p, "emoji").unwrap_or("🙂").to_string();
            let pack = s.create_sticker_pack("Sticker", &[tree_client::stickers::NewSticker { name: "sticker".into(), emoji: emoji.clone(), mime, bytes }], false)?;
            let r = s.sticker_pack_ref(&pack.id)?.ok_or_else(|| ApiError(500, "sticker pack".into()))?;
            s.send_sticker_ref(&c.gid, r, 0, &emoji, c.extra())?
        }
    };
    message_json(shared, &mut s, &c.gid, &id)
}

/// getFile.
pub(crate) fn get_file(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let id = str_param(p, "file_id").ok_or_else(|| bad("file_id is required"))?;
    let s = shared.s();
    let (size, unique, name) = match known(&s, id)?.ok_or_else(|| bad("Bad Request: invalid file_id"))? {
        Known::File { f, .. } => (f.size, unique_of(&f.pt_sha256), f.name.clone()),
        Known::Sticker { pack, index, .. } => (0, unique_of(&pack.pt_sha256), format!("sticker{index}.webp")),
        Known::Blob { r, name, .. } => (r.size, unique_of(&r.pt_sha256), name),
    };
    let mut v = json!({ "file_id": id, "file_unique_id": unique });
    if size > 0 {
        v["file_size"] = json!(size);
    }
    if size <= MAX_DOWNLOAD {
        let safe: String = name.chars().map(|c| if c.is_ascii_alphanumeric() || c == '.' || c == '_' || c == '-' { c } else { '_' }).collect();
        v["file_path"] = json!(format!("{id}/{safe}"));
    }
    Ok(v)
}

/// The plaintext of `file_path` (`<file_id>/<name>`), for `GET /file/bot<token>/<file_path>`.
pub(crate) fn file_bytes(shared: &Shared, path: &str) -> Result<Vec<u8>, ApiError> {
    let id = path.split('/').next().unwrap_or("");
    let s = shared.s();
    match known(&s, id)?.ok_or_else(|| ApiError(404, "Not Found".into()))? {
        Known::File { f, .. } if f.size <= MAX_DOWNLOAD => Ok(s.download(&f)?),
        Known::Sticker { pack, index, .. } => Ok(s.sticker_image_by_ref(&pack, index)?),
        Known::Blob { r, .. } if r.size <= MAX_DOWNLOAD => Ok(s.fetch_blob(&r, MAX_DOWNLOAD)?),
        _ => Err(ApiError(400, "Bad Request: file is too big".into())),
    }
}

/// forwardMessage / copyMessage of one message from `from_chat_id`.
fn forward_one(shared: &Shared, s: &mut Session, from: &[u8], id: &str, c: &Common, copy: bool, p: &Value) -> Result<String, ApiError> {
    let m = s.stored_message(from, id)?.filter(|m| !m.deleted).ok_or_else(|| bad("Bad Request: message to forward not found"))?;
    let _ = shared;
    if !copy && matches!(m.kind.as_str(), "text" | "file") && c.markup == Markup::default() {
        return Ok(s.forward(from, id, &c.gid)?);
    }
    if !s.forwarding_allowed(from)? {
        return Err(ApiError(403, "Forbidden: forwarding is released in that chat (chat.forwarding)".into()));
    }
    let data: Value = m.data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).unwrap_or(Value::Null);
    let caption_override = str_param(p, "caption").map(str::to_string);
    Ok(match m.kind.as_str() {
        "text" => {
            let ents = tree_client::entities::stored(&m);
            let o = tree_client::TextOptions { reply_to: c.reply.clone(), entities: ents, bot: c.extra().map(|b| BotExtra { kb: Vec::new(), ..b }), ..Default::default() };
            s.send_bot_text(&c.gid, m.text.as_deref().unwrap_or_default(), &o, c.markup.inline.clone())?
        }
        "file" => {
            let f: FileInfo = serde_json::from_value(data).map_err(|_| bad("this file can no longer be copied"))?;
            let (cap, cents) = match &caption_override {
                Some(t) => parse::formatted(p, t, "caption_entities")?,
                None => (f.caption.clone().unwrap_or_default(), f.cents.clone()),
            };
            s.send_file_ref(&c.gid, &FileInfo { caption: None, ..f }, (!cap.is_empty()).then_some(cap.as_str()), &cents, c.extra(), c.reply.as_deref())?
        }
        "location" => {
            let l = s.location(from, id)?.ok_or_else(|| bad("location not found"))?;
            let venue = serde_json::from_value::<Venue>(data["venue"].clone()).ok();
            s.send_place_with(&c.gid, l.lat, l.lon, l.accuracy_m, l.label.as_deref(), venue, c.extra())?
        }
        "sticker" => {
            let (pack_id, index) = tree_client::stickers::sticker_of(&m).ok_or_else(|| bad("sticker not found"))?;
            let r = s.sticker_pack_ref(&pack_id)?.ok_or_else(|| bad("sticker pack not found"))?;
            s.send_sticker_ref(&c.gid, r, index, m.text.as_deref().unwrap_or("🙂"), c.extra())?
        }
        "contact" => s.send_contact(&c.gid, data["account"].as_str().unwrap_or_default(), m.text.as_deref().unwrap_or("contact"))?,
        "dice" => {
            let d = s.dice(from, id)?.ok_or_else(|| bad("dice not found"))?;
            s.send_dice(&c.gid, &d.emoji, c.extra(), c.reply.as_deref())?
        }
        _ => return Err(bad("Bad Request: message can't be copied")),
    })
}

/// forwardMessage, copyMessage, forwardMessages, copyMessages.
pub(crate) fn forward(shared: &Shared, method: &str, p: &Value) -> Result<Value, ApiError> {
    let copy = method.starts_with("copy");
    let many = method.ends_with('s');
    let mut s = shared.s();
    let from = chat(&mut s, &json!({ "chat_id": p["from_chat_id"] }))?;
    let c = common(&mut s, p)?;
    let ids: Vec<String> = if many {
        let list = json_param(p, "message_ids")?.and_then(|v| v.as_array().cloned()).ok_or_else(|| bad("message_ids is required"))?;
        if !(1..=100).contains(&list.len()) {
            return Err(bad("message_ids lists 1-100 messages"));
        }
        list.iter().map(|v| msg_id(&json!({ "id": v }), "id")).collect::<Result<_, _>>()?
    } else {
        vec![msg_id(p, "message_id")?]
    };
    let mut out = Vec::new();
    for id in &ids {
        // "If some of the specified messages can't be found or forwarded, they are skipped."
        match forward_one(shared, &mut s, &from, id, &c, copy, p) {
            Ok(new) => out.push(new),
            Err(e) if !many => return Err(e),
            Err(_) => {}
        }
    }
    if copy {
        let v: Vec<Value> = out.iter().map(|id| json!({ "message_id": id })).collect();
        return Ok(if many { Value::Array(v) } else { v.into_iter().next().unwrap_or(Value::Null) });
    }
    let v = out.iter().map(|id| message_json(shared, &mut s, &c.gid, id)).collect::<Result<Vec<_>, _>>()?;
    Ok(if many { Value::Array(v.iter().map(|m| json!({ "message_id": m["message_id"] })).collect()) } else { v.into_iter().next().unwrap_or(Value::Null) })
}

/// sendVenue.
pub(crate) fn send_venue(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let f = |k: &str| -> Result<f64, ApiError> {
        match p.get(k) {
            Some(Value::Number(n)) => n.as_f64().ok_or_else(|| bad(&format!("{k} must be a Float"))),
            Some(Value::String(s)) => s.parse().map_err(|_| bad(&format!("{k} must be a Float"))),
            _ => Err(bad(&format!("{k} is required"))),
        }
    };
    let (lat, lon) = (f("latitude")?, f("longitude")?);
    let title = str_param(p, "title").filter(|t| !t.trim().is_empty()).ok_or_else(|| bad("title is required"))?;
    let addr = str_param(p, "address").filter(|t| !t.trim().is_empty()).ok_or_else(|| bad("address is required"))?;
    let o = |k: &str| str_param(p, k).map(str::to_string);
    let venue = Venue { addr: addr.into(), fsq_id: o("foursquare_id"), fsq_type: o("foursquare_type"), gp_id: o("google_place_id"), gp_type: o("google_place_type") };
    let mut s = shared.s();
    let c = common(&mut s, p)?;
    let id = s.send_place_with(&c.gid, lat, lon, None, Some(title), Some(venue), c.extra())?;
    message_json(shared, &mut s, &c.gid, &id)
}

/// sendContact: our contact card names an account, not a phone number.
pub(crate) fn send_contact(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let who = str_param(p, "phone_number").ok_or_else(|| bad("phone_number is required"))?.trim();
    let name = str_param(p, "first_name").filter(|n| !n.trim().is_empty()).ok_or_else(|| bad("first_name is required"))?;
    let mut s = shared.s();
    let c = common(&mut s, p)?;
    let account = if let Some(u) = who.strip_prefix('@') {
        s.find(u)?.ok_or_else(|| bad("no such account"))?
    } else if who.len() == 64 && who.bytes().all(|b| b.is_ascii_hexdigit()) || who.len() >= 16 && who.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_') && !who.bytes().all(|b| b.is_ascii_digit() || b == b'+') {
        who.to_string()
    } else {
        return Err(bad("Bad Request: Secretgram has no phone numbers: phone_number must name a Secretgram account (its id or @username)"));
    };
    let full = match str_param(p, "last_name").filter(|l| !l.is_empty()) {
        Some(l) => format!("{name} {l}"),
        None => name.to_string(),
    };
    let id = s.send_contact(&c.gid, &account, &full)?;
    message_json(shared, &mut s, &c.gid, &id)
}

/// sendDice.
pub(crate) fn send_dice(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let emoji = str_param(p, "emoji").unwrap_or("🎲");
    let mut s = shared.s();
    let c = common(&mut s, p)?;
    let id = s.send_dice(&c.gid, emoji, c.extra(), c.reply.as_deref())?;
    message_json(shared, &mut s, &c.gid, &id)
}

/// sendGame.
pub(crate) fn send_game(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let short = str_param(p, "game_short_name").ok_or_else(|| bad("game_short_name is required"))?;
    let mut s = shared.s();
    let c = common(&mut s, p)?;
    if c.markup.other.is_some() {
        return Err(bad("a game takes an inline keyboard only"));
    }
    let id = s.send_game(&c.gid, short, c.markup.inline.clone(), c.reply.as_deref())?;
    message_json(shared, &mut s, &c.gid, &id)
}

/// setGameScore, getGameHighScores.
pub(crate) fn game_score(shared: &Shared, method: &str, p: &Value) -> Result<Value, ApiError> {
    if p.get("inline_message_id").is_some_and(|v| !v.is_null()) {
        return Err(bad("games sent through inline mode are sent by the person; use chat_id and message_id"));
    }
    let user = str_param(p, "user_id").and_then(tree_client::MemberId::from_hex).ok_or_else(|| bad("user_id is required"))?;
    let id = msg_id(p, "message_id")?;
    let mut s = shared.s();
    let gid = chat(&mut s, p)?;
    if method == "setGameScore" {
        let score = p.get("score").and_then(|v| v.as_i64().or_else(|| v.as_str().and_then(|x| x.parse().ok()))).ok_or_else(|| bad("score is required"))?;
        match s.set_game_score(&gid, &id, &user, score, bool_param(p, "force"), bool_param(p, "disable_edit_message")) {
            Err(tree_client::Error::Usage(u)) if u == "BOT_SCORE_NOT_MODIFIED" => return Err(bad("Bad Request: BOT_SCORE_NOT_MODIFIED")),
            r => r?,
        }
        return message_json(shared, &mut s, &gid, &id);
    }
    // "the score of the specified user and several of their neighbors"
    let table = s.game_scores(&gid, &id)?;
    let at = table.iter().position(|(u, _)| *u == user.to_hex());
    let range = match at {
        Some(i) => i.saturating_sub(2)..(i + 3).min(table.len()),
        None => 0..table.len().min(5),
    };
    let mut out = Vec::new();
    for (pos, (u, score)) in table.iter().enumerate().filter(|(i, _)| range.contains(i)) {
        let mid = tree_client::MemberId::from_hex(u).expect("stored");
        out.push(json!({ "position": pos + 1, "user": user_json(&mut s, &gid, &mid)?, "score": score }));
    }
    Ok(Value::Array(out))
}

/// getUserProfilePhotos: the photo the member shows in a chat the bot shares with them.
pub(crate) fn profile_photos(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let user = str_param(p, "user_id").and_then(tree_client::MemberId::from_hex).ok_or_else(|| bad("Bad Request: user not found"))?;
    let mut s = shared.s();
    for gid in s.group_ids()? {
        if !s.members(&gid)?.iter().any(|m| m.id == user) {
            continue;
        }
        let Some(photo) = s.member_photo(&gid, &user)? else { continue };
        let key = format!("pp/{}", hex::encode(Sha256::digest(&photo.bytes)));
        let r: BlobRef = match s.gateway_get(&key)?.and_then(|v| serde_json::from_slice(&v).ok()) {
            Some(r) => r,
            None => {
                let r = s.upload_public_blob(&photo.bytes)?;
                s.gateway_set(&key, Some(&serde_json::to_vec(&r).expect("JSON")))?;
                r
            }
        };
        let fid = file_id_of(&r.key);
        remember(&s, &fid, &Known::Blob { r: r.clone(), mime: photo.mime.clone(), name: "photo.jpg".into() })?;
        let (w, h) = image_size(&photo.bytes).unwrap_or((640, 640));
        let size = json!({ "file_id": fid, "file_unique_id": unique_of(&r.pt_sha256), "width": w, "height": h, "file_size": r.size });
        return Ok(json!({ "total_count": 1, "photos": [[size]] }));
    }
    Ok(json!({ "total_count": 0, "photos": [] }))
}

pub(crate) fn dispatch(shared: &Shared, method: &str, p: &Value, files: &Files) -> Option<Result<Value, ApiError>> {
    Some(match method {
        "getUserProfilePhotos" => profile_photos(shared, p),
        "sendPhoto" | "sendDocument" | "sendVideo" | "sendAnimation" | "sendVoice" | "sendAudio" | "sendVideoNote" => send_media(shared, method, p, files),
        "sendMediaGroup" => send_media_group(shared, p, files),
        "sendSticker" => send_sticker(shared, p, files),
        "getFile" => get_file(shared, p),
        "forwardMessage" | "forwardMessages" | "copyMessage" | "copyMessages" => forward(shared, method, p),
        "sendVenue" => send_venue(shared, p),
        "sendContact" => send_contact(shared, p),
        "sendDice" => send_dice(shared, p),
        "sendGame" => send_game(shared, p),
        "setGameScore" | "getGameHighScores" => game_score(shared, method, p),
        _ => return None,
    })
}

#[cfg(test)]
mod tests {
    #[test]
    fn image_sizes() {
        let mut png = b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR".to_vec();
        png.extend_from_slice(&640u32.to_be_bytes());
        png.extend_from_slice(&480u32.to_be_bytes());
        assert_eq!(super::image_size(&png), Some((640, 480)));
        assert_eq!(super::image_size(b"GIF89a\x10\x00\x20\x00"), Some((16, 32)));
        let jpeg = [0xff, 0xd8, 0xff, 0xe0, 0, 4, 0, 0, 0xff, 0xc0, 0, 17, 8, 0, 100, 0, 200, 3];
        assert_eq!(super::image_size(&jpeg), Some((200, 100)));
        assert_eq!(super::image_size(b"nope"), None);
    }
}
