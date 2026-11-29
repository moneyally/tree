//! Bot API 10.5 message methods the engine (crates/tree-client) can carry
//! today. Each maps onto an existing engine call and payload:
//!
//! | Method | Engine call | Payload |
//! |---|---|---|
//! | editMessageText | `Session::edit` | `Edit` (text only; the buttons stay) |
//! | deleteMessage, deleteMessages | `delete_for_all` (own), `delete_as_moderator` (others') | `Delete` |
//! | sendChatAction (`typing`) | `bot_typing` | `Typing` |
//! | pinChatMessage, unpinChatMessage, unpinAllChatMessages | `pin_message`, `unpin_message`, `pins` | `Pin` |
//! | sendPoll, stopPoll | `create_poll`, `close_poll`, `poll` | `Poll`, `PollClose` |
//! | sendLocation (live too), editMessageLiveLocation, stopMessageLiveLocation | `send_location`, `start_live_location`, `update_live_location`, `stop_live_location` | `Location`, `LiveLocation` |
//! | setMessageReaction | `react` | `React` |
//!
//! Not here, for want of an engine payload: editMessageReplyMarkup (`Edit`
//! carries no buttons), sendDice (none), sendVenue (`Location` has one
//! label, not a title and address), sendContact (Secretgram has no phone
//! numbers; `Contact` names an account), url/web_app buttons (`Button` is
//! text + callback data only).

use serde_json::{json, Value};
use tree_client::location::LIVE_CHOICES;
use tree_client::polls::{PollOptions, PollView};
use tree_client::Session;

use crate::{bad, bool_param, chat, chat_json, json_param, keyboard, str_param, user_json, ApiError, Shared};

/// sendChatAction actions (api.html 12804). Only `typing` has an engine
/// payload; the others are refused, not shown as typing.
const ACTIONS: &[&str] = &[
    "typing",
    "upload_photo",
    "record_video",
    "upload_video",
    "record_voice",
    "upload_voice",
    "upload_document",
    "choose_sticker",
    "find_location",
    "record_video_note",
    "upload_video_note",
];

/// A message id: our ids are hex strings; a number is taken as written.
pub(crate) fn msg_id(p: &Value, k: &str) -> Result<String, ApiError> {
    match p.get(k) {
        Some(Value::String(s)) if !s.is_empty() => Ok(s.clone()),
        Some(Value::Number(n)) => Ok(n.to_string()),
        _ => Err(bad(&format!("{k} is required"))),
    }
}

fn f64_param(p: &Value, k: &str) -> Result<Option<f64>, ApiError> {
    match p.get(k) {
        None | Some(Value::Null) => Ok(None),
        Some(Value::Number(n)) => Ok(n.as_f64()),
        Some(Value::String(s)) => s.parse().map(Some).map_err(|_| bad(&format!("{k} must be a Float"))),
        _ => Err(bad(&format!("{k} must be a Float"))),
    }
}

fn int_param(p: &Value, k: &str) -> Result<Option<i64>, ApiError> {
    match p.get(k) {
        None | Some(Value::Null) => Ok(None),
        Some(Value::Number(n)) => n.as_i64().map(Some).ok_or_else(|| bad(&format!("{k} must be an Integer"))),
        Some(Value::String(s)) => s.parse().map(Some).map_err(|_| bad(&format!("{k} must be an Integer"))),
        _ => Err(bad(&format!("{k} must be an Integer"))),
    }
}

/// `inline_message_id`: the gateway has no inline messages.
fn no_inline(p: &Value) -> Result<(), ApiError> {
    if p.get("inline_message_id").is_some_and(|v| !v.is_null()) {
        return Err(bad("inline messages are not supported"));
    }
    Ok(())
}

/// Parameters the engine cannot attach to this kind of message: refused
/// rather than dropped.
fn refuse_extras(p: &Value, what: &str) -> Result<(), ApiError> {
    if !keyboard(p)?.is_empty() {
        return Err(bad(&format!("inline buttons under {what} are not supported")));
    }
    if p.get("reply_parameters").is_some_and(|v| !v.is_null()) || p.get("reply_to_message_id").is_some_and(|v| !v.is_null()) {
        return Err(bad(&format!("replies with {what} are not supported")));
    }
    Ok(())
}

/// The bot as a User.
fn bot_user(shared: &Shared) -> Value {
    let me = shared.me.lock().unwrap_or_else(|e| e.into_inner()).clone();
    match me {
        Some(i) => json!({ "id": i.account, "is_bot": true, "first_name": i.display_name(), "username": i.username }),
        None => json!({ "id": shared.s().account_id(), "is_bot": true, "first_name": "bot" }),
    }
}

/// A Poll (api.html 3182) from what this device holds.
pub(crate) fn poll_json(v: &PollView) -> Value {
    let options: Vec<Value> = v.options.iter().enumerate().map(|(i, t)| json!({ "persistent_id": i.to_string(), "text": t, "voter_count": v.counts.get(i).copied().unwrap_or(0) })).collect();
    let mut out = json!({
        "id": v.id,
        "question": v.question,
        "options": options,
        "total_voter_count": v.voters,
        "is_closed": v.closed,
        "is_anonymous": v.anonymous,
        "type": if v.quiz { "quiz" } else { "regular" },
        "allows_multiple_answers": v.multi,
        "allows_revoting": !v.no_revote,
        "members_only": false,
    });
    if let Some(c) = v.correct {
        out["correct_option_ids"] = json!([c]);
    }
    if let Some(e) = &v.explanation {
        out["explanation"] = json!(e);
    }
    if let Some(t) = v.closes_at {
        out["close_date"] = json!(t);
    }
    out
}

/// A Message (api.html Message) of this chat as this device holds it.
pub(crate) fn message_json(shared: &Shared, s: &mut Session, gid: &[u8], id: &str) -> Result<Value, ApiError> {
    let m = s.stored_message(gid, id)?.ok_or_else(|| bad("message not found"))?;
    let from = if m.sender == s.member_id().to_hex() {
        bot_user(shared)
    } else {
        match tree_client::MemberId::from_hex(&m.sender) {
            Some(mid) => user_json(s, gid, &mid)?,
            None => Value::Null,
        }
    };
    let mut v = json!({ "message_id": m.id, "from": from, "chat": chat_json(s, gid)?, "date": m.received_at });
    if let Some(t) = m.edited_at {
        v["edit_date"] = json!(t);
    }
    match m.kind.as_str() {
        "text" => {
            v["text"] = json!(m.text);
            let kb = tree_client::bots::message_buttons(&m);
            if !kb.is_empty() {
                v["reply_markup"] = json!({ "inline_keyboard": kb.iter().map(|r| r.iter().map(|b| json!({ "text": b.text, "callback_data": b.data })).collect::<Vec<_>>()).collect::<Vec<_>>() });
            }
        }
        "poll" => {
            if let Some(p) = s.poll(gid, id)? {
                v["poll"] = poll_json(&p);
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
                v["location"] = loc;
            }
        }
        _ => {}
    }
    Ok(v)
}

/// deleteMessage: the bot's own message for everyone, or another member's
/// where the bot may delete (admin, or a role with `delete`).
fn delete_one(s: &mut Session, gid: &[u8], id: &str) -> Result<(), ApiError> {
    let m = s.stored_message(gid, id)?.filter(|m| !m.deleted).ok_or_else(|| bad("message to delete not found"))?;
    if m.sender == s.member_id().to_hex() {
        s.delete_for_all(gid, id)?;
    } else {
        s.delete_as_moderator(gid, id)?;
    }
    Ok(())
}

fn poll_options(p: &Value) -> Result<Vec<String>, ApiError> {
    let opts = json_param(p, "options")?.ok_or_else(|| bad("options is required"))?;
    let opts = opts.as_array().ok_or_else(|| bad("options is an Array of InputPollOption"))?;
    opts.iter()
        .map(|o| match o {
            Value::String(t) => Ok(t.clone()),
            o => o["text"].as_str().map(str::to_string).ok_or_else(|| bad("an InputPollOption needs text")),
        })
        .collect()
}

fn send_poll(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    refuse_extras(p, "a poll")?;
    for k in ["description", "media", "explanation_media", "country_codes"] {
        if p.get(k).is_some_and(|v| !v.is_null() && v != "" && v != &json!([])) {
            return Err(bad(&format!("{k} is not supported for polls yet")));
        }
    }
    let question = str_param(p, "question").filter(|q| !q.trim().is_empty()).ok_or_else(|| bad("question is required"))?;
    let options = poll_options(p)?;
    let quiz = match str_param(p, "type").unwrap_or("regular") {
        "regular" => false,
        "quiz" => true,
        _ => return Err(bad("type is quiz or regular")),
    };
    let correct = match json_param(p, "correct_option_ids")? {
        None => None,
        Some(Value::Array(ids)) if ids.len() == 1 => Some(ids[0].as_u64().ok_or_else(|| bad("correct_option_ids are Integers"))? as u32),
        Some(Value::Array(ids)) if ids.is_empty() => None,
        Some(_) => return Err(bad("a quiz has one correct answer here")),
    };
    if quiz != correct.is_some() {
        return Err(bad("correct_option_ids is required for quizzes, and only for them"));
    }
    let open = int_param(p, "open_period")?;
    let close_date = int_param(p, "close_date")?;
    if open.is_some() && close_date.is_some() {
        return Err(bad("open_period can't be used together with close_date"));
    }
    let close_in = open.or(close_date.map(|t| t - crate::now()));
    if close_in.is_some_and(|c| !(5..=2_628_000).contains(&c)) {
        return Err(bad("a poll is open 5 to 2628000 seconds"));
    }
    let revoting = match p.get("allows_revoting") {
        None | Some(Value::Null) => !quiz,
        _ => bool_param(p, "allows_revoting"),
    };
    let o = PollOptions {
        multi: bool_param(p, "allows_multiple_answers"),
        anonymous: p.get("is_anonymous").is_none_or(Value::is_null) || bool_param(p, "is_anonymous"),
        close_in,
        correct,
        explanation: str_param(p, "explanation").map(str::to_string),
        hide_results: bool_param(p, "hide_results_until_closes"),
        no_revote: !revoting,
        shuffle: bool_param(p, "shuffle_options"),
        add_options: bool_param(p, "allow_adding_options"),
    };
    let mut s = shared.s();
    let gid = chat(&mut s, p)?;
    let id = s.create_poll(&gid, question, &options, &o)?;
    if bool_param(p, "is_closed") {
        s.close_poll(&gid, &id)?;
    }
    message_json(shared, &mut s, &gid, &id)
}

fn accuracy(p: &Value) -> Result<Option<u32>, ApiError> {
    match f64_param(p, "horizontal_accuracy")? {
        None => Ok(None),
        Some(a) if (0.0..=1500.0).contains(&a) => Ok(Some(a.round() as u32)),
        Some(_) => Err(bad("horizontal_accuracy is 0-1500 meters")),
    }
}

fn coords(p: &Value) -> Result<(f64, f64), ApiError> {
    let lat = f64_param(p, "latitude")?.ok_or_else(|| bad("latitude is required"))?;
    let lon = f64_param(p, "longitude")?.ok_or_else(|| bad("longitude is required"))?;
    Ok((lat, lon))
}

fn send_location(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    refuse_extras(p, "a location")?;
    let (lat, lon) = coords(p)?;
    let acc = accuracy(p)?;
    let mut s = shared.s();
    let gid = chat(&mut s, p)?;
    let id = match int_param(p, "live_period")? {
        None | Some(0) => s.send_location(&gid, lat, lon, acc, None)?,
        Some(n) if n >= 0 && LIVE_CHOICES.contains(&(n as u32)) => s.start_live_location(&gid, lat, lon, acc, n as u32)?,
        Some(_) => return Err(bad("live_period is 900, 3600 or 28800 seconds here (15 minutes, 1 hour, 8 hours)")),
    };
    message_json(shared, &mut s, &gid, &id)
}

fn set_reaction(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let id = msg_id(p, "message_id")?;
    let wanted = match json_param(p, "reaction")? {
        None | Some(Value::Null) => None,
        Some(Value::Array(list)) => match list.as_slice() {
            [] => None,
            [r] => match r["type"].as_str() {
                Some("emoji") => Some(r["emoji"].as_str().filter(|e| !e.is_empty()).ok_or_else(|| bad("a ReactionTypeEmoji needs emoji"))?.to_string()),
                Some("paid") => return Err(bad("paid reactions can't be used by bots")),
                Some("custom_emoji") => return Err(bad("custom emoji reactions are not supported yet")),
                _ => return Err(bad("reaction is an Array of ReactionType")),
            },
            _ => return Err(bad("bots can set up to one reaction per message")),
        },
        Some(_) => return Err(bad("reaction is an Array of ReactionType")),
    };
    let mut s = shared.s();
    let gid = chat(&mut s, p)?;
    let m = s.stored_message(&gid, &id)?.filter(|m| !m.deleted).ok_or_else(|| bad("message not found"))?;
    let me = s.member_id().to_hex();
    let mine: Vec<String> = m.reactions.iter().filter(|(_, who)| who.contains(&me)).map(|(e, _)| e.clone()).collect();
    for e in mine.iter().filter(|e| Some(*e) != wanted.as_ref()) {
        s.react(&gid, &id, e, true)?;
    }
    if let Some(e) = wanted.filter(|e| !mine.contains(e)) {
        s.react(&gid, &id, &e, false)?;
    }
    Ok(json!(true))
}

pub(crate) fn dispatch(shared: &Shared, method: &str, p: &Value) -> Option<Result<Value, ApiError>> {
    let r = match method {
        "editMessageText" => (|| {
            no_inline(p)?;
            if p.get("rich_message").is_some_and(|v| !v.is_null()) {
                return Err(bad("rich messages are not supported yet"));
            }
            let id = msg_id(p, "message_id")?;
            let text = str_param(p, "text").filter(|t| !t.is_empty()).ok_or_else(|| bad("text is required"))?;
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            if p.get("reply_markup").is_some_and(|v| !v.is_null()) && keyboard(p)? != s.buttons(&gid, &id)? {
                return Err(bad("changing the buttons of a message is not supported yet"));
            }
            s.edit(&gid, &id, text)?;
            message_json(shared, &mut s, &gid, &id)
        })(),
        "deleteMessage" => (|| {
            let id = msg_id(p, "message_id")?;
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            delete_one(&mut s, &gid, &id)?;
            Ok(json!(true))
        })(),
        "deleteMessages" => (|| {
            let ids = json_param(p, "message_ids")?.and_then(|v| v.as_array().cloned()).ok_or_else(|| bad("message_ids is required"))?;
            if !(1..=100).contains(&ids.len()) {
                return Err(bad("message_ids lists 1-100 messages"));
            }
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            for v in &ids {
                let id = msg_id(&json!({ "id": v }), "id")?;
                // "If some of the specified messages can't be found, they are skipped."
                if s.stored_message(&gid, &id)?.is_some_and(|m| !m.deleted) {
                    delete_one(&mut s, &gid, &id)?;
                }
            }
            Ok(json!(true))
        })(),
        "sendChatAction" => (|| {
            let action = str_param(p, "action").ok_or_else(|| bad("action is required"))?;
            if !ACTIONS.contains(&action) {
                return Err(bad("wrong type of the chat action"));
            }
            if action != "typing" {
                return Err(bad("only the typing action is supported yet"));
            }
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            s.bot_typing(&gid)?;
            Ok(json!(true))
        })(),
        "pinChatMessage" => (|| {
            let id = msg_id(p, "message_id")?;
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            s.pin_message(&gid, &id, None)?;
            Ok(json!(true))
        })(),
        "unpinChatMessage" => (|| {
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            let id = match p.get("message_id").filter(|v| !v.is_null()) {
                Some(_) => msg_id(p, "message_id")?,
                // "the most recent pinned message (by sending date)"
                None => {
                    let pinned: Vec<String> = s.pins(&gid)?.into_iter().map(|p| p.message_id).collect();
                    // History is oldest first: the last pinned one in it was sent last.
                    let order = s.history(&gid, 10_000)?;
                    let newest = order.iter().rev().find(|m| pinned.contains(&m.id)).map(|m| m.id.clone());
                    newest.or_else(|| pinned.first().cloned()).ok_or_else(|| bad("there are no pinned messages"))?
                }
            };
            s.unpin_message(&gid, &id)?;
            Ok(json!(true))
        })(),
        "unpinAllChatMessages" => (|| {
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            for pin in s.pins(&gid)? {
                s.unpin_message(&gid, &pin.message_id)?;
            }
            Ok(json!(true))
        })(),
        "sendPoll" => send_poll(shared, p),
        "stopPoll" => (|| {
            if !keyboard(p)?.is_empty() {
                return Err(bad("inline buttons under a poll are not supported"));
            }
            let id = msg_id(p, "message_id")?;
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            s.close_poll(&gid, &id)?;
            let v = s.poll(&gid, &id)?.ok_or_else(|| bad("poll not found"))?;
            Ok(poll_json(&v))
        })(),
        "sendLocation" => send_location(shared, p),
        "editMessageLiveLocation" => (|| {
            no_inline(p)?;
            if !keyboard(p)?.is_empty() {
                return Err(bad("inline buttons under a location are not supported"));
            }
            if p.get("live_period").is_some_and(|v| !v.is_null()) {
                return Err(bad("changing live_period is not supported yet"));
            }
            let id = msg_id(p, "message_id")?;
            let (lat, lon) = coords(p)?;
            let acc = accuracy(p)?;
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            s.update_live_location(&gid, &id, lat, lon, acc)?;
            message_json(shared, &mut s, &gid, &id)
        })(),
        "stopMessageLiveLocation" => (|| {
            no_inline(p)?;
            let id = msg_id(p, "message_id")?;
            let mut s = shared.s();
            let gid = chat(&mut s, p)?;
            s.stop_live_location(&gid, &id)?;
            message_json(shared, &mut s, &gid, &id)
        })(),
        "setMessageReaction" => set_reaction(shared, p),
        _ => return None,
    };
    Some(r)
}
