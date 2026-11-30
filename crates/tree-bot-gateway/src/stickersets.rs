//! Sticker sets (api.html "Stickers"): a bot's sets are Secretgram sticker
//! packs (`tree_client::stickers`): an encrypted manifest naming encrypted
//! images. A pack never changes once published, so every change publishes
//! a new manifest over the same images; the gateway keeps each set by its
//! name (`gw/set/<name>`) and the newest pack. Stickers already sent keep
//! working from the pack they were sent from. `link` (our addition to
//! StickerSet) is the pack link people install it with.
//!
//! Masks are not drawn by Secretgram apps: `mask` sets and
//! setStickerMaskPosition are refused.

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use tree_client::payload::BlobRef;
use tree_client::stickers::PackItem;
use tree_client::Session;

use crate::form::Files;
use crate::rich::{input, remember, Input, Known};
use crate::{bad, json_param, str_param, u64_param, ApiError, Shared};

#[derive(Serialize, Deserialize, Clone)]
struct Item {
    file: BlobRef,
    mime: String,
    emoji: Vec<String>,
    #[serde(default)]
    keywords: Vec<String>,
}

#[derive(Serialize, Deserialize, Clone)]
struct Set {
    title: String,
    /// "regular" or "custom_emoji".
    kind: String,
    items: Vec<Item>,
    pack: Option<BlobRef>,
    #[serde(default)]
    thumb: Option<BlobRef>,
}

fn sticker_file_id(r: &BlobRef) -> String {
    hex::encode(&Sha256::digest(format!("tree/sticker-file/{}", r.key).as_bytes())[..16])
}

fn load(s: &Session, name: &str) -> Result<Set, ApiError> {
    s.gateway_get(&format!("set/{name}"))?.and_then(|v| serde_json::from_slice(&v).ok()).ok_or_else(|| bad("Bad Request: STICKERSET_INVALID"))
}

fn save(s: &Session, name: &str, set: &Set) -> Result<(), ApiError> {
    s.gateway_set(&format!("set/{name}"), Some(&serde_json::to_vec(set).expect("JSON")))?;
    Ok(())
}

/// The set a sticker's file_id belongs to.
fn set_of(s: &Session, fid: &str) -> Result<(String, Set, usize), ApiError> {
    let name = s.gateway_get(&format!("setitem/{fid}"))?.map(|v| String::from_utf8_lossy(&v).to_string()).ok_or_else(|| bad("Bad Request: STICKER_INVALID"))?;
    let set = load(s, &name)?;
    let i = set.items.iter().position(|it| sticker_file_id(&it.file) == fid).ok_or_else(|| bad("Bad Request: STICKER_INVALID"))?;
    Ok((name, set, i))
}

/// Publishes the set's newest pack and remembers every sticker's file_id.
fn publish(s: &mut Session, name: &str, mut set: Set) -> Result<Set, ApiError> {
    let items: Vec<PackItem> = set.items.iter().map(|i| PackItem { name: String::new(), emoji: i.emoji.first().cloned().unwrap_or_else(|| "🙂".into()), mime: i.mime.clone(), file: i.file.clone() }).collect();
    let pack = s.publish_sticker_manifest(&set.title, items, set.kind == "custom_emoji")?;
    let r = s.sticker_pack_ref(&pack.id)?.ok_or_else(|| ApiError(500, "sticker pack".into()))?;
    for (n, it) in set.items.iter().enumerate() {
        let fid = sticker_file_id(&it.file);
        remember(s, &fid, &Known::Sticker { pack: r.clone(), index: n as u32, emoji: it.emoji.first().cloned().unwrap_or_default() })?;
        s.gateway_set(&format!("setitem/{fid}"), Some(name.as_bytes()))?;
    }
    set.pack = Some(r);
    save(s, name, &set)?;
    Ok(set)
}

fn bot_username(shared: &Shared) -> String {
    shared.me.lock().unwrap_or_else(|e| e.into_inner()).as_ref().map(|i| i.username.clone()).unwrap_or_default()
}

/// One InputSticker: the image (upload, URL or a file_id) and its emoji.
fn input_sticker(s: &Session, v: &Value, files: &Files) -> Result<Item, ApiError> {
    let emoji: Vec<String> = v["emoji_list"].as_array().map(|a| a.iter().filter_map(|e| e.as_str().map(str::to_string)).collect()).unwrap_or_default();
    if emoji.is_empty() || emoji.len() > 20 {
        return Err(bad("emoji_list has 1-20 emoji"));
    }
    if v["format"].as_str().is_some_and(|f| f != "static") {
        return Err(bad("Bad Request: only static stickers (PNG or WEBP images) are drawn by Secretgram apps"));
    }
    let keywords = v["keywords"].as_array().map(|a| a.iter().filter_map(|e| e.as_str().map(str::to_string)).take(20).collect()).unwrap_or_default();
    let sub = json!({ "sticker": v["sticker"] });
    let (file, mime) = match input(s, &sub, files, "sticker", tree_client::stickers::MAX_STICKER_BYTES as usize)? {
        Input::Bytes { bytes, mime, .. } => {
            if !mime.starts_with("image/") {
                return Err(bad("Bad Request: a sticker is a PNG or WEBP image"));
            }
            (s.upload_public_blob(&bytes)?, mime)
        }
        Input::Known(Known::Blob { r, mime, .. }) => (r, mime),
        Input::Known(_) => return Err(bad("Bad Request: use uploadStickerFile's file_id or a new file")),
    };
    Ok(Item { file, mime, emoji, keywords })
}

fn sticker_json(it: &Item, set: &str, kind: &str) -> Value {
    let fid = sticker_file_id(&it.file);
    let mut v = json!({ "file_id": fid, "file_unique_id": &fid[..16], "type": kind, "width": 512, "height": 512, "is_animated": false, "is_video": false, "emoji": it.emoji.first(), "set_name": set, "file_size": it.file.size });
    if kind == "custom_emoji" {
        v["custom_emoji_id"] = json!(fid);
    }
    v
}

fn set_json(name: &str, set: &Set) -> Value {
    let mut v = json!({ "name": name, "title": set.title, "sticker_type": set.kind, "stickers": set.items.iter().map(|i| sticker_json(i, name, &set.kind)).collect::<Vec<_>>() });
    if let Some(p) = &set.pack {
        v["link"] = json!(tree_client::stickers::pack_link(p));
    }
    v
}

pub(crate) fn dispatch(shared: &Shared, method: &str, p: &Value, files: &Files) -> Option<Result<Value, ApiError>> {
    let known = [
        "uploadStickerFile", "createNewStickerSet", "addStickerToSet", "getStickerSet", "getCustomEmojiStickers", "setStickerPositionInSet", "deleteStickerFromSet",
        "replaceStickerInSet", "setStickerEmojiList", "setStickerKeywords", "setStickerMaskPosition", "setStickerSetTitle", "setStickerSetThumbnail",
        "setCustomEmojiStickerSetThumbnail", "deleteStickerSet",
    ];
    if !known.contains(&method) {
        return None;
    }
    Some((|| -> Result<Value, ApiError> {
        let mut s = shared.s();
        match method {
            "uploadStickerFile" => {
                if str_param(p, "sticker_format").is_some_and(|f| f != "static") {
                    return Err(bad("Bad Request: only static stickers are drawn by Secretgram apps"));
                }
                let (bytes, mime, name) = match input(&s, p, files, "sticker", tree_client::stickers::MAX_STICKER_BYTES as usize)? {
                    Input::Bytes { bytes, mime, name } => (bytes, mime, name),
                    _ => return Err(bad("Bad Request: upload the file with multipart/form-data")),
                };
                let r = s.upload_public_blob(&bytes)?;
                let fid = sticker_file_id(&r);
                remember(&s, &fid, &Known::Blob { r: r.clone(), mime, name })?;
                Ok(json!({ "file_id": fid, "file_unique_id": &fid[..16], "file_size": r.size }))
            }
            "createNewStickerSet" => {
                let name = str_param(p, "name").ok_or_else(|| bad("name is required"))?.to_string();
                let suffix = format!("_by_{}", bot_username(shared));
                if !name.to_ascii_lowercase().ends_with(&suffix.to_ascii_lowercase()) || name.len() > 64 || !name.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_') || !name.as_bytes()[0].is_ascii_alphabetic() {
                    return Err(bad(&format!("Bad Request: STICKERSET_INVALID: a name is 1-64 of a-z, 0-9, _, starts with a letter and ends in \"{suffix}\"")));
                }
                if s.gateway_get(&format!("set/{name}"))?.is_some() {
                    return Err(bad("Bad Request: sticker set name is already occupied"));
                }
                let title = str_param(p, "title").filter(|t| !t.trim().is_empty() && t.chars().count() <= 64).ok_or_else(|| bad("title is 1-64 characters"))?;
                let kind = match str_param(p, "sticker_type").unwrap_or("regular") {
                    "regular" => "regular",
                    "custom_emoji" => "custom_emoji",
                    _ => return Err(bad("Bad Request: mask sticker sets are not drawn by Secretgram apps")),
                };
                let list = json_param(p, "stickers")?.and_then(|v| v.as_array().cloned()).ok_or_else(|| bad("stickers is required"))?;
                if !(1..=50).contains(&list.len()) {
                    return Err(bad("stickers has 1-50 items"));
                }
                let items = list.iter().map(|v| input_sticker(&s, v, files)).collect::<Result<Vec<_>, _>>()?;
                publish(&mut s, &name, Set { title: title.into(), kind: kind.into(), items, pack: None, thumb: None })?;
                Ok(json!(true))
            }
            "addStickerToSet" => {
                let name = str_param(p, "name").ok_or_else(|| bad("name is required"))?.to_string();
                let mut set = load(&s, &name)?;
                let v = json_param(p, "sticker")?.ok_or_else(|| bad("sticker is required"))?;
                if set.items.len() >= tree_client::stickers::MAX_PACK_ITEMS {
                    return Err(bad("Bad Request: STICKERS_TOO_MUCH"));
                }
                set.items.push(input_sticker(&s, &v, files)?);
                publish(&mut s, &name, set)?;
                Ok(json!(true))
            }
            "getStickerSet" => {
                let name = str_param(p, "name").ok_or_else(|| bad("name is required"))?;
                Ok(set_json(name, &load(&s, name)?))
            }
            "getCustomEmojiStickers" => {
                let ids = json_param(p, "custom_emoji_ids")?.and_then(|v| v.as_array().cloned()).ok_or_else(|| bad("custom_emoji_ids is required"))?;
                let mut out = Vec::new();
                for id in ids.iter().filter_map(Value::as_str).take(200) {
                    if let Ok((name, set, i)) = set_of(&s, id) {
                        out.push(sticker_json(&set.items[i], &name, &set.kind));
                    }
                }
                Ok(Value::Array(out))
            }
            "setStickerPositionInSet" | "deleteStickerFromSet" | "setStickerEmojiList" | "setStickerKeywords" => {
                let fid = str_param(p, "sticker").ok_or_else(|| bad("sticker is required"))?.to_string();
                let (name, mut set, i) = set_of(&s, &fid)?;
                match method {
                    "setStickerPositionInSet" => {
                        let to = u64_param(p, "position").ok_or_else(|| bad("position is required"))? as usize;
                        if to >= set.items.len() {
                            return Err(bad("Bad Request: STICKER_POSITION_INVALID"));
                        }
                        let it = set.items.remove(i);
                        set.items.insert(to, it);
                    }
                    "deleteStickerFromSet" => {
                        if set.items.len() == 1 {
                            return Err(bad("Bad Request: a set keeps at least one sticker; use deleteStickerSet"));
                        }
                        set.items.remove(i);
                        s.gateway_set(&format!("setitem/{fid}"), None)?;
                    }
                    "setStickerEmojiList" => {
                        let e: Vec<String> = json_param(p, "emoji_list")?.and_then(|v| v.as_array().cloned()).unwrap_or_default().iter().filter_map(|x| x.as_str().map(str::to_string)).collect();
                        if e.is_empty() || e.len() > 20 {
                            return Err(bad("emoji_list has 1-20 emoji"));
                        }
                        set.items[i].emoji = e;
                    }
                    _ => {
                        set.items[i].keywords = json_param(p, "keywords")?.and_then(|v| v.as_array().cloned()).unwrap_or_default().iter().filter_map(|x| x.as_str().map(str::to_string)).take(20).collect();
                        save(&s, &name, &set)?;
                        return Ok(json!(true));
                    }
                }
                publish(&mut s, &name, set)?;
                Ok(json!(true))
            }
            "replaceStickerInSet" => {
                let name = str_param(p, "name").ok_or_else(|| bad("name is required"))?.to_string();
                let old = str_param(p, "old_sticker").ok_or_else(|| bad("old_sticker is required"))?.to_string();
                let (n2, mut set, i) = set_of(&s, &old)?;
                if n2 != name {
                    return Err(bad("Bad Request: STICKER_INVALID"));
                }
                let v = json_param(p, "sticker")?.ok_or_else(|| bad("sticker is required"))?;
                set.items[i] = input_sticker(&s, &v, files)?;
                s.gateway_set(&format!("setitem/{old}"), None)?;
                publish(&mut s, &name, set)?;
                Ok(json!(true))
            }
            "setStickerMaskPosition" => Err(bad("Bad Request: mask stickers are not drawn by Secretgram apps")),
            "setStickerSetTitle" => {
                let name = str_param(p, "name").ok_or_else(|| bad("name is required"))?.to_string();
                let title = str_param(p, "title").filter(|t| !t.trim().is_empty() && t.chars().count() <= 64).ok_or_else(|| bad("title is 1-64 characters"))?;
                let mut set = load(&s, &name)?;
                set.title = title.into();
                publish(&mut s, &name, set)?;
                Ok(json!(true))
            }
            "setStickerSetThumbnail" | "setCustomEmojiStickerSetThumbnail" => {
                let name = str_param(p, "name").ok_or_else(|| bad("name is required"))?.to_string();
                let mut set = load(&s, &name)?;
                set.thumb = match (method, str_param(p, "thumbnail"), str_param(p, "custom_emoji_id")) {
                    ("setStickerSetThumbnail", Some(_), _) | ("setStickerSetThumbnail", None, _) if files.contains_key("thumbnail") || str_param(p, "thumbnail").is_some() => match input(&s, p, files, "thumbnail", 128 * 1024)? {
                        Input::Bytes { bytes, .. } => Some(s.upload_public_blob(&bytes)?),
                        Input::Known(Known::Blob { r, .. }) => Some(r),
                        _ => None,
                    },
                    (_, _, Some(id)) => set_of(&s, id).ok().map(|(_, st, i)| st.items[i].file.clone()),
                    _ => None,
                };
                save(&s, &name, &set)?;
                Ok(json!(true))
            }
            "deleteStickerSet" => {
                let name = str_param(p, "name").ok_or_else(|| bad("name is required"))?.to_string();
                let set = load(&s, &name)?;
                for it in &set.items {
                    s.gateway_set(&format!("setitem/{}", sticker_file_id(&it.file)), None)?;
                }
                s.gateway_set(&format!("set/{name}"), None)?;
                Ok(json!(true))
            }
            _ => Err(ApiError(404, "Not Found".into())),
        }
    })())
}
