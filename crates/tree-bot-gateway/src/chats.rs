//! Chat management (api.html "Available methods" for chats and forum
//! topics) onto the group engine: every change is an MLS commit or an
//! end-to-end encrypted message that every member's device checks against
//! the group's rights (`tree_client::rights`, `manage`, `invites`,
//! `topics`). The bot needs to be an admin with the right, as in the
//! reference; a device refuses a commit whose committer lacks it.
//!
//! Users are named by their member id (hex) in the chat, as in updates;
//! ban, unban and join requests also take an account id.

use serde_json::{json, Map, Value};
use tree_client::{MemberId, Session};

use crate::form::Files;
use crate::rich::input;
use crate::{bad, bool_param, chat, str_param, u64_param, user_json, ApiError, Shared};

/// ChatPermissions field ↔ member permission (crates/tree-core/src/group_rights.rs).
const PERMS: &[(&str, &str)] = &[
    ("can_send_messages", "send_plain"),
    ("can_send_audios", "send_audios"),
    ("can_send_documents", "send_docs"),
    ("can_send_photos", "send_photos"),
    ("can_send_videos", "send_videos"),
    ("can_send_video_notes", "send_roundvideos"),
    ("can_send_voice_notes", "send_voices"),
    ("can_send_polls", "send_polls"),
    ("can_send_other_messages", "send_stickers"),
    ("can_add_web_page_previews", "embed_links"),
    ("can_change_info", "change_info"),
    ("can_invite_users", "invite_users"),
    ("can_pin_messages", "pin_messages"),
    ("can_manage_topics", "manage_topics"),
    ("can_edit_tag", "edit_rank"),
];

/// ChatAdministratorRights field ↔ admin right.
const RIGHTS: &[(&str, &str)] = &[
    ("is_anonymous", "anonymous"),
    ("can_delete_messages", "delete_messages"),
    ("can_manage_video_chats", "manage_call"),
    ("can_restrict_members", "ban_users"),
    ("can_promote_members", "add_admins"),
    ("can_change_info", "change_info"),
    ("can_invite_users", "invite_users"),
    ("can_post_messages", "post_messages"),
    ("can_edit_messages", "edit_messages"),
    ("can_pin_messages", "pin_messages"),
    ("can_manage_topics", "manage_topics"),
    ("can_send_welcome_messages", "manage_welcome_messages"),
    ("can_manage_tags", "manage_ranks"),
];

fn member(s: &mut Session, gid: &[u8], p: &Value) -> Result<MemberId, ApiError> {
    let id = str_param(p, "user_id").ok_or_else(|| bad("user_id is required"))?;
    let m = MemberId::from_hex(id).ok_or_else(|| bad("Bad Request: user not found"))?;
    if !s.members(gid)?.iter().any(|x| x.id == m) {
        return Err(bad("Bad Request: user not found"));
    }
    Ok(m)
}

/// The account of `user_id`: a member's (from the group's roster) or an account id.
fn account(s: &mut Session, gid: &[u8], p: &Value) -> Result<String, ApiError> {
    let id = str_param(p, "user_id").ok_or_else(|| bad("user_id is required"))?;
    if let Some(m) = MemberId::from_hex(id) {
        if let Some(a) = s.members(gid)?.into_iter().find(|x| x.id == m).and_then(|x| x.account) {
            return Ok(a);
        }
        if let Some(a) = s.gateway_get(&format!("acct/{id}"))? {
            return Ok(String::from_utf8_lossy(&a).to_string());
        }
    }
    Ok(id.to_string())
}

fn permissions_json(denied: &[String]) -> Value {
    let mut m = Map::new();
    for (k, r) in PERMS {
        m.insert(k.to_string(), json!(!denied.iter().any(|d| d == r)));
    }
    Value::Object(m)
}

fn rights_json(rights: &[String], owner: bool) -> Value {
    let mut m = Map::new();
    m.insert("can_manage_chat".into(), json!(true));
    for (k, r) in RIGHTS {
        m.insert(k.to_string(), json!(owner && *r != "anonymous" || rights.iter().any(|x| x == r)));
    }
    for k in ["can_post_stories", "can_edit_stories", "can_delete_stories"] {
        m.insert(k.into(), json!(false));
    }
    Value::Object(m)
}

/// A ChatMember.
fn chat_member(s: &mut Session, gid: &[u8], m: &MemberId) -> Result<Value, ApiError> {
    let user = user_json(s, gid, m)?;
    let admins = s.admins(gid)?;
    if let Some(a) = admins.iter().find(|a| a.member == *m) {
        if a.owner {
            return Ok(json!({ "status": "creator", "user": user, "is_anonymous": a.rights.iter().any(|r| r == "anonymous"), "custom_title": a.title }));
        }
        let mut v = rights_json(&a.rights, false);
        v["status"] = json!("administrator");
        v["user"] = user;
        v["can_be_edited"] = json!(a.editable);
        if let Some(t) = &a.title {
            v["custom_title"] = json!(t);
        }
        return Ok(v);
    }
    if !s.members(gid)?.iter().any(|x| x.id == *m) {
        return Ok(json!({ "status": "left", "user": user }));
    }
    if let Some((_, denied, until)) = s.exceptions(gid)?.into_iter().find(|(x, _, _)| x == m) {
        let mut v = permissions_json(&denied);
        v["status"] = json!("restricted");
        v["user"] = user;
        v["is_member"] = json!(true);
        v["until_date"] = json!(until);
        return Ok(v);
    }
    Ok(json!({ "status": "member", "user": user }))
}

fn denied_from(perms: &Value, base: &[String]) -> Vec<String> {
    let mut out: Vec<String> = base.to_vec();
    for (k, r) in PERMS {
        match perms.get(*k).and_then(Value::as_bool) {
            Some(true) => out.retain(|x| x != r),
            Some(false) if !out.iter().any(|x| x == r) => out.push(r.to_string()),
            _ => {}
        }
    }
    // "can_send_messages: … implies can_send_..." is the app's business; the engine checks each.
    out
}

fn json_obj(p: &Value, k: &str) -> Result<Value, ApiError> {
    crate::json_param(p, k)?.ok_or_else(|| bad(&format!("{k} is required")))
}

fn link_json(link: &str, l: &tree_client::invites::InviteLink, creator: Value) -> Value {
    let mut v = json!({ "invite_link": link, "creator": creator, "creates_join_request": l.approve, "is_primary": false, "is_revoked": l.revoked });
    if let Some(n) = &l.name {
        v["name"] = json!(n);
    }
    if l.expires_at > 0 {
        v["expire_date"] = json!(l.expires_at);
    }
    if l.max_uses > 0 && l.max_uses < 10_000 {
        v["member_limit"] = json!(l.max_uses);
    }
    v
}

pub(crate) fn dispatch(shared: &Shared, method: &str, p: &Value, files: &Files) -> Option<Result<Value, ApiError>> {
    if !KNOWN.contains(&method) {
        return None;
    }
    let r = (|| -> Result<Value, ApiError> {
        match method {
            "getChat" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let mut v = crate::chat_json(&mut s, &gid)?;
                let st = s.group_settings(&gid)?;
                if st.channel {
                    v["type"] = json!("channel");
                } else if v["type"] == "group" {
                    v["type"] = json!("supergroup");
                }
                v["accent_color_id"] = json!(0);
                v["max_reaction_count"] = json!(11);
                if let Some(a) = &st.about {
                    v["description"] = json!(a);
                }
                v["permissions"] = permissions_json(&s.member_permissions_denied(&gid)?);
                v["is_forum"] = json!(s.chat_feature_on(&gid, "chat.topics")?);
                if s.my_admin_rights(&gid)?.iter().any(|r| r == "invite_users") {
                    if let Ok((link, _)) = s.primary_invite_link(&gid) {
                        v["invite_link"] = json!(link);
                    }
                }
                if let Some(slow) = s.slow_mode(&gid)? {
                    v["slow_mode_delay"] = json!(slow);
                }
                Ok(v)
            }
            "getChatMemberCount" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                Ok(json!(s.members(&gid)?.len()))
            }
            "getChatAdministrators" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let admins: Vec<MemberId> = s.admins(&gid)?.into_iter().map(|a| a.member).collect();
                admins.iter().map(|m| chat_member(&mut s, &gid, m)).collect::<Result<Vec<_>, _>>().map(Value::Array)
            }
            "getChatMember" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let id = str_param(p, "user_id").ok_or_else(|| bad("user_id is required"))?;
                let m = MemberId::from_hex(id).ok_or_else(|| bad("Bad Request: user not found"))?;
                chat_member(&mut s, &gid, &m)
            }
            "banChatMember" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let a = account(&mut s, &gid, p)?;
                if let Some(id) = str_param(p, "user_id") {
                    s.gateway_set(&format!("acct/{id}"), Some(a.as_bytes()))?;
                }
                s.ban(&gid, &a)?;
                // A member whose account this device was never told: removed by its member id.
                if let Some(m) = str_param(p, "user_id").and_then(MemberId::from_hex) {
                    if s.members(&gid)?.iter().any(|x| x.id == m) {
                        s.remove(&gid, &[m])?;
                    }
                }
                Ok(json!(true))
            }
            "unbanChatMember" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let a = account(&mut s, &gid, p)?;
                if !s.banned(&gid)?.contains(&a) {
                    // only_if_banned, or a member: nothing to do (api.html: "returns True").
                    return Ok(json!(true));
                }
                s.unban(&gid, &a)?;
                Ok(json!(true))
            }
            "restrictChatMember" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let m = member(&mut s, &gid, p)?;
                let perms = json_obj(p, "permissions")?;
                let current = s.exceptions(&gid)?.into_iter().find(|(x, _, _)| *x == m).map(|e| e.1).unwrap_or_default();
                let base = s.member_permissions_denied(&gid)?;
                let mut denied = denied_from(&perms, &current);
                denied.retain(|d| !base.contains(d) || perms.get(PERMS.iter().find(|(_, r)| r == d).map(|x| x.0).unwrap_or("")).and_then(Value::as_bool) == Some(false));
                let until = p.get("until_date").and_then(|v| v.as_i64().or_else(|| v.as_str().and_then(|x| x.parse().ok()))).unwrap_or(0);
                // "If user is restricted for more than 366 days or less than 30 seconds from the current time, they are considered to be restricted forever"
                let now = crate::now();
                let until = if until != 0 && (until - now < 30 || until - now > 366 * 86_400) { 0 } else { until };
                s.set_exception(&gid, &m, &denied, until)?;
                Ok(json!(true))
            }
            "promoteChatMember" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let m = member(&mut s, &gid, p)?;
                let rights: Vec<String> = RIGHTS.iter().filter(|(k, _)| bool_param(p, k)).map(|(_, r)| r.to_string()).collect();
                let any = rights.len() + usize::from(bool_param(p, "can_manage_chat")) > 0;
                if any {
                    let title = s.admins(&gid)?.into_iter().find(|a| a.member == m).and_then(|a| a.title);
                    s.set_admin(&gid, &m, &rights, title.as_deref())?;
                } else if s.admins(&gid)?.iter().any(|a| a.member == m) {
                    s.dismiss_admin(&gid, &m)?;
                }
                Ok(json!(true))
            }
            "setChatAdministratorCustomTitle" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let m = member(&mut s, &gid, p)?;
                let title = str_param(p, "custom_title").unwrap_or("");
                if title.chars().count() > tree_core_max_title() {
                    return Err(bad("Bad Request: ADMIN_RANK_INVALID: custom_title is 0-16 characters"));
                }
                let a = s.admins(&gid)?.into_iter().find(|a| a.member == m).ok_or_else(|| bad("Bad Request: user is not an administrator"))?;
                s.set_admin(&gid, &m, &a.rights, (!title.is_empty()).then_some(title))?;
                Ok(json!(true))
            }
            "setChatPermissions" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let perms = json_obj(p, "permissions")?;
                let denied = denied_from(&perms, &s.member_permissions_denied(&gid)?);
                s.set_member_permissions(&gid, &denied)?;
                Ok(json!(true))
            }
            "setChatTitle" => {
                let title = str_param(p, "title").map(str::trim).filter(|t| !t.is_empty()).ok_or_else(|| bad("title is required"))?;
                if title.chars().count() > 128 {
                    return Err(bad("Bad Request: chat title is 1-128 characters"));
                }
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                s.set_group_name(&gid, Some(title.to_string()))?;
                Ok(json!(true))
            }
            "setChatDescription" => {
                let d = str_param(p, "description").unwrap_or("");
                if d.chars().count() > 255 {
                    return Err(bad("Bad Request: chat description is 0-255 characters"));
                }
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                s.set_group_about(&gid, (!d.is_empty()).then_some(d))?;
                Ok(json!(true))
            }
            "setChatPhoto" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let bytes = match input(&s, p, files, "photo", 10 * 1024 * 1024)? {
                    crate::rich::Input::Bytes { bytes, .. } => bytes,
                    _ => return Err(bad("Bad Request: photo must be uploaded with multipart/form-data")),
                };
                s.set_group_photo(&gid, Some(&bytes))?;
                Ok(json!(true))
            }
            "deleteChatPhoto" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                s.set_group_photo(&gid, None)?;
                Ok(json!(true))
            }
            "exportChatInviteLink" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let (link, _) = s.replace_primary_invite_link(&gid)?;
                Ok(json!(link))
            }
            "createChatInviteLink" | "editChatInviteLink" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let name = str_param(p, "name").filter(|n| !n.is_empty());
                let expire = p.get("expire_date").and_then(|v| v.as_i64().or_else(|| v.as_str().and_then(|x| x.parse().ok()))).unwrap_or(0);
                let limit = u64_param(p, "member_limit").unwrap_or(0);
                if limit > 99_999 {
                    return Err(bad("member_limit is 1-99999"));
                }
                let approve = bool_param(p, "creates_join_request");
                if approve && limit > 0 {
                    return Err(bad("member_limit can't be specified with creates_join_request"));
                }
                // The server keeps a link at most 30 days and 10,000 uses: "no limit" is that.
                let uses = if limit > 0 { limit as u32 } else { 10_000 };
                let link = if method == "createChatInviteLink" {
                    let life = if expire > 0 { (expire - crate::now()).clamp(60, 30 * 86_400) } else { 30 * 86_400 };
                    s.create_named_invite_link(&gid, life, uses, name)?
                } else {
                    str_param(p, "invite_link").ok_or_else(|| bad("invite_link is required"))?.to_string()
                };
                let (id, l) = s.invite_links(&gid)?.into_iter().find(|(_, l)| l.link.as_deref() == Some(link.as_str())).ok_or_else(|| bad("Bad Request: INVITE_HASH_EXPIRED"))?;
                if method == "editChatInviteLink" || approve {
                    s.edit_invite_link(&gid, &id, name, if expire > 0 { expire } else { l.expires_at }, if limit > 0 { limit as u32 } else { l.max_uses }, approve)?;
                }
                let l = s.invite_links(&gid)?.into_iter().find(|(i, _)| *i == id).map(|x| x.1).ok_or_else(|| bad("link not found"))?;
                Ok(link_json(&link, &l, crate::rich::bot_user(&s)))
            }
            "revokeChatInviteLink" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let link = str_param(p, "invite_link").ok_or_else(|| bad("invite_link is required"))?;
                let (id, _) = s.invite_links(&gid)?.into_iter().find(|(_, l)| l.link.as_deref() == Some(link)).ok_or_else(|| bad("Bad Request: INVITE_HASH_EXPIRED"))?;
                s.revoke_invite_link(&gid, &id)?;
                let l = s.invite_links(&gid)?.into_iter().find(|(i, _)| *i == id).map(|x| x.1).ok_or_else(|| bad("link not found"))?;
                Ok(link_json(link, &l, crate::rich::bot_user(&s)))
            }
            "approveChatJoinRequest" | "declineChatJoinRequest" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let a = account(&mut s, &gid, p)?;
                if !s.join_requests(&gid)?.iter().any(|r| r.account == a) {
                    return Err(bad("Bad Request: HIDE_REQUESTER_MISSING"));
                }
                if method.starts_with("approve") {
                    s.approve_join(&gid, &a)?;
                } else {
                    s.decline_join(&gid, &a)?;
                }
                Ok(json!(true))
            }
            // Forum topics (topics.rs).
            "createForumTopic" => {
                let name = str_param(p, "name").filter(|n| !n.trim().is_empty()).ok_or_else(|| bad("name is required"))?;
                let color = u64_param(p, "icon_color").map(|c| c as u32).unwrap_or(tree_client::topics::TOPIC_COLORS[0]);
                if !tree_client::topics::TOPIC_COLORS.contains(&color) {
                    return Err(bad("Bad Request: icon_color is one of 7322096, 16766590, 13338331, 9367192, 16749490, 16478047"));
                }
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let id = s.create_topic_with(&gid, name, color, str_param(p, "icon_custom_emoji_id"))?;
                Ok(json!({ "message_thread_id": id, "name": name, "icon_color": color }))
            }
            "editForumTopic" | "editGeneralForumTopic" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let id = if method == "editGeneralForumTopic" { tree_client::topics::GENERAL.to_string() } else { str_param(p, "message_thread_id").ok_or_else(|| bad("message_thread_id is required"))?.to_string() };
                let t = s.topics(&gid)?.into_iter().find(|t| t.id == id).ok_or_else(|| bad("Bad Request: TOPIC_ID_INVALID"))?;
                let name = str_param(p, "name").filter(|n| !n.is_empty()).unwrap_or(&t.name).to_string();
                let icon = match p.get("icon_custom_emoji_id") {
                    Some(Value::String(i)) => Some(i.clone()),
                    _ => t.icon.clone(),
                };
                s.edit_topic(&gid, &id, &name, t.color, icon.as_deref())?;
                Ok(json!(true))
            }
            "closeForumTopic" | "reopenForumTopic" | "closeGeneralForumTopic" | "reopenGeneralForumTopic" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let id = if method.contains("General") { tree_client::topics::GENERAL.to_string() } else { str_param(p, "message_thread_id").ok_or_else(|| bad("message_thread_id is required"))?.to_string() };
                s.close_topic(&gid, &id, method.starts_with("close"))?;
                Ok(json!(true))
            }
            "deleteForumTopic" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let id = str_param(p, "message_thread_id").ok_or_else(|| bad("message_thread_id is required"))?;
                s.delete_topic(&gid, id)?;
                Ok(json!(true))
            }
            "hideGeneralForumTopic" | "unhideGeneralForumTopic" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                s.hide_general_topic(&gid, method.starts_with("hide"))?;
                Ok(json!(true))
            }
            "unpinAllForumTopicMessages" | "unpinAllGeneralForumTopicMessages" => {
                let mut s = shared.s();
                let gid = chat(&mut s, p)?;
                let topic = if method.contains("General") { None } else { Some(str_param(p, "message_thread_id").ok_or_else(|| bad("message_thread_id is required"))?.to_string()) };
                for pin in s.pins(&gid)? {
                    let in_topic = s.stored_message(&gid, &pin.message_id)?.map(|m| tree_client::topics::message_topic(&m)).unwrap_or(None);
                    if in_topic == topic || (topic.is_none() && in_topic.as_deref() == Some(tree_client::topics::GENERAL)) {
                        s.unpin_message(&gid, &pin.message_id)?;
                    }
                }
                Ok(json!(true))
            }
            // Topic icons are emoji here, not a custom emoji sticker set.
            "getForumTopicIconStickers" => Ok(json!([])),
            _ => Err(ApiError(404, "Not Found: no such method".into())),
        }
    })();
    Some(r)
}

const KNOWN: &[&str] = &[
    "getChat", "getChatMemberCount", "getChatAdministrators", "getChatMember", "banChatMember", "unbanChatMember", "restrictChatMember", "promoteChatMember",
    "setChatAdministratorCustomTitle", "setChatPermissions", "setChatTitle", "setChatDescription", "setChatPhoto", "deleteChatPhoto", "exportChatInviteLink",
    "createChatInviteLink", "editChatInviteLink", "revokeChatInviteLink", "approveChatJoinRequest", "declineChatJoinRequest", "createForumTopic", "editForumTopic",
    "editGeneralForumTopic", "closeForumTopic", "reopenForumTopic", "closeGeneralForumTopic", "reopenGeneralForumTopic", "deleteForumTopic", "hideGeneralForumTopic",
    "unhideGeneralForumTopic", "unpinAllForumTopicMessages", "unpinAllGeneralForumTopicMessages", "getForumTopicIconStickers",
];

fn tree_core_max_title() -> usize {
    16
}
