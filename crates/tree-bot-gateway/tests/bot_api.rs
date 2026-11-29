//! Bot API 10.5 methods of the gateway beyond the first eight: the "bot
//! itself" group (setMy*/getMy*, setChatMenuButton, setMySettings), logOut
//! and close, and the message methods the engine carries (edit, delete,
//! chat action, pins, polls, locations, reactions). A real server, people's
//! devices and the bot's own code calling its gateway (docs/BOT_GATEWAY.md).

use std::path::PathBuf;
use std::time::{Duration, Instant};

use serde_json::{json, Value};
use tree_bot_gateway::{Config, Gateway};
use tree_client::{Event, Session};

const POW: u32 = 8;

struct Env {
    dir: PathBuf,
    url: String,
    _rt: tokio::runtime::Runtime,
}

impl Env {
    fn new(tag: &str) -> Self {
        let dir = std::env::temp_dir().join(format!("tree-gwapi-{tag}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let cfg = tree_server::Config {
            database_url: format!("sqlite://{}/server.db", dir.display()),
            bind_addr: "127.0.0.1:0".parse().unwrap(),
            pow_bits: POW,
            attachment_dir: dir.join("att"),
            signup_burst: 1000.0,
            signup_per_hour: 1_000_000.0,
            ..tree_server::Config::default()
        };
        let rt = tokio::runtime::Runtime::new().unwrap();
        let server = rt.block_on(tree_server::start(cfg)).unwrap();
        let db = server.state.db.clone();
        rt.block_on(tree_server::features::set_applied(&db, tree_server::features::NEW_ACCOUNT_LIMITS, false)).unwrap();
        rt.block_on(tree_server::features::set_applied(&db, tree_server::features::BOT_PLATFORM, true)).unwrap();
        let url = format!("http://{}", server.addr);
        std::mem::forget(server);
        Env { dir, url, _rt: rt }
    }

    fn device(&self, name: &str) -> Session {
        Session::create(&self.dir.join(format!("{name}.db")).display().to_string(), "pw", name, &self.url, POW).unwrap()
    }

    fn bot_session(&self, owner: &Session, username: &str) -> (String, String, Session) {
        let (b, token) = owner.create_bot(username, POW).unwrap();
        let s = Session::create_bot_device(&self.dir.join(format!("{username}.db")).display().to_string(), "gw pass", &self.url, &token).unwrap();
        (b.info.account, token, s)
    }
}

impl Drop for Env {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.dir);
    }
}

fn start_with(s: Session, close_after: Duration) -> Gateway {
    let cfg = Config { listen: "127.0.0.1:0".parse().unwrap(), poll_secs: 1, settings_every: Duration::from_secs(1), close_after, ..Config::default() };
    Gateway::start(s, cfg).unwrap()
}

fn call(g: &Gateway, token: &str, method: &str, body: Value) -> (u16, Value) {
    let r = reqwest::blocking::Client::new()
        .post(format!("http://{}/v1/{method}", g.addr))
        .header("Authorization", format!("Bearer {token}"))
        .json(&body)
        .timeout(Duration::from_secs(60))
        .send()
        .unwrap();
    (r.status().as_u16(), r.json().unwrap_or(Value::Null))
}

/// The result of a call that must succeed.
fn ok(g: &Gateway, token: &str, method: &str, body: Value) -> Value {
    let (st, v) = call(g, token, method, body.clone());
    assert_eq!(st, 200, "{method} {body}: {v}");
    v["result"].clone()
}

fn updates(g: &Gateway, token: &str, secs: u64) -> Vec<Value> {
    let mut out: Vec<Value> = Vec::new();
    let mut offset = 0u64;
    let end = Instant::now() + Duration::from_secs(secs);
    while Instant::now() < end {
        let (st, v) = call(g, token, "getUpdates", json!({ "offset": offset, "timeout": 1 }));
        assert_eq!(st, 200, "{v}");
        for u in v["result"].as_array().unwrap() {
            offset = u["update_id"].as_u64().unwrap() + 1;
            out.push(u.clone());
        }
    }
    call(g, token, "getUpdates", json!({ "offset": offset }));
    out
}

/// Syncs `s` until an event matches (20 s at most).
fn until(s: &mut Session, what: &str, f: impl Fn(&Event) -> bool) -> Event {
    let end = Instant::now() + Duration::from_secs(20);
    while Instant::now() < end {
        if let Some(e) = s.sync(1).unwrap().into_iter().find(|e| f(e)) {
            return e;
        }
    }
    panic!("no {what}");
}

/// A 1:1 chat `person` starts with the bot, accepted by the gateway.
fn dm(person: &mut Session, bot: &str, g: &Gateway, token: &str) -> (Vec<u8>, String) {
    let gid = person.create_group().unwrap();
    person.add_bot(&gid, bot).unwrap();
    person.send_text(&gid, "hi").unwrap();
    assert!(!updates(g, token, 3).is_empty(), "the bot did not get the chat");
    let chat = hex::encode(&gid);
    (gid, chat)
}

/// setMyCommands / getMyCommands / deleteMyCommands per scope and language,
/// setMyName, setMyDescription, setMyShortDescription per language,
/// setChatMenuButton for the default and one chat, the default
/// administrator rights, setMySettings read back through getMe, and the
/// profile photo over multipart/form-data. The owner's BotFather view and
/// people's apps read the same store.
#[test]
fn bot_itself_methods_share_the_botfather_store() {
    let env = Env::new("myself");
    let mut alice = env.device("alice");
    let (bot, token, s) = env.bot_session(&alice, "self_bot");
    let g = start_with(s, Duration::from_secs(600));
    let (gid, chat) = dm(&mut alice, &bot, &g, &token);

    // Commands: default, per language, per scope; getMyCommands reads exactly that list.
    let start = json!([{ "command": "start", "description": "Start the bot" }]);
    assert_eq!(ok(&g, &token, "setMyCommands", json!({ "commands": start })), json!(true));
    ok(&g, &token, "setMyCommands", json!({ "commands": [{ "command": "hilfe", "description": "Hilfe" }], "language_code": "de" }));
    ok(&g, &token, "setMyCommands", json!({ "commands": [{ "command": "here", "description": "This chat", "is_ephemeral": true }], "scope": { "type": "chat", "chat_id": chat } }));
    ok(&g, &token, "setMyCommands", json!({ "commands": [{ "command": "ban", "description": "Ban" }], "scope": { "type": "all_chat_administrators" } }));
    assert_eq!(ok(&g, &token, "getMyCommands", json!({})), start);
    assert_eq!(ok(&g, &token, "getMyCommands", json!({ "language_code": "de" }))[0]["command"], json!("hilfe"));
    assert_eq!(ok(&g, &token, "getMyCommands", json!({ "scope": { "type": "chat", "chat_id": chat } }))[0], json!({ "command": "here", "description": "This chat", "is_ephemeral": true }));
    assert_eq!(ok(&g, &token, "getMyCommands", json!({ "scope": { "type": "all_private_chats" } })), json!([]), "not set: an empty list");
    ok(&g, &token, "deleteMyCommands", json!({ "scope": { "type": "all_chat_administrators" } }));
    assert_eq!(ok(&g, &token, "getMyCommands", json!({ "scope": { "type": "all_chat_administrators" } })), json!([]));
    for bad in [
        json!({ "commands": [{ "command": "Start", "description": "x" }] }),
        json!({ "commands": [{ "command": "start", "description": "" }] }),
        json!({ "commands": [{ "command": "start", "description": "x" }], "scope": { "type": "chat", "chat_id": "ab01" } }),
        json!({}),
    ] {
        assert_eq!(call(&g, &token, "setMyCommands", bad.clone()).0, 400, "{bad}");
    }
    // The owner's app (BotFather) shows the default list the bot set.
    assert_eq!(alice.owned_bot(&bot).unwrap().info.commands[0].command, "start");

    // Name, description, short description, with a dedicated German text.
    ok(&g, &token, "setMyName", json!({ "name": "Helper" }));
    ok(&g, &token, "setMyName", json!({ "name": "Helfer", "language_code": "de" }));
    ok(&g, &token, "setMyDescription", json!({ "description": "What this bot can do" }));
    ok(&g, &token, "setMyShortDescription", json!({ "short_description": "A helper" }));
    ok(&g, &token, "setMyShortDescription", json!({ "short_description": "Ein Helfer", "language_code": "de" }));
    assert_eq!(ok(&g, &token, "getMyName", json!({})), json!({ "name": "Helper" }));
    assert_eq!(ok(&g, &token, "getMyName", json!({ "language_code": "de" })), json!({ "name": "Helfer" }));
    assert_eq!(ok(&g, &token, "getMyName", json!({ "language_code": "fr" })), json!({ "name": "Helper" }), "no dedicated name: the default");
    assert_eq!(ok(&g, &token, "getMyDescription", json!({ "language_code": "de" })), json!({ "description": "What this bot can do" }));
    assert_eq!(ok(&g, &token, "getMyShortDescription", json!({ "language_code": "de" })), json!({ "short_description": "Ein Helfer" }));
    ok(&g, &token, "setMyShortDescription", json!({ "language_code": "de" }));
    assert_eq!(ok(&g, &token, "getMyShortDescription", json!({ "language_code": "de" })), json!({ "short_description": "A helper" }), "removed for de");
    assert_eq!(call(&g, &token, "setMyName", json!({ "name": "x".repeat(65) })).0, 400);
    let info = alice.owned_bot(&bot).unwrap().info;
    assert_eq!((info.name.as_str(), info.about.as_str(), info.description.as_str()), ("Helper", "A helper", "What this bot can do"));
    assert_eq!(ok(&g, &token, "getMe", json!({}))["first_name"], json!("Helper"));

    // Menu buttons: the default, and this chat's own; the person's app reads its chat's.
    let web = json!({ "type": "web_app", "text": "Shop", "web_app": { "url": "https://shop.example.com/" } });
    assert_eq!(ok(&g, &token, "getChatMenuButton", json!({})), json!({ "type": "default" }));
    ok(&g, &token, "setChatMenuButton", json!({ "menu_button": { "type": "commands" } }));
    ok(&g, &token, "setChatMenuButton", json!({ "chat_id": chat, "menu_button": web }));
    assert_eq!(ok(&g, &token, "getChatMenuButton", json!({})), json!({ "type": "commands" }));
    assert_eq!(ok(&g, &token, "getChatMenuButton", json!({ "chat_id": chat })), web);
    let mine = alice.bot_chat_settings(&bot, &gid).unwrap();
    assert_eq!(mine["menu_button"], web);
    assert_eq!(mine["command_lists"][0]["commands"][0]["command"], json!("here"));
    assert_eq!(alice.find_bot("@self_bot").unwrap().unwrap().menu_button, json!({ "type": "commands" }));
    ok(&g, &token, "setChatMenuButton", json!({ "chat_id": chat }));
    assert_eq!(ok(&g, &token, "getChatMenuButton", json!({ "chat_id": chat })), json!({ "type": "default" }), "MenuButtonDefault: the default applies");
    assert_eq!(call(&g, &token, "setChatMenuButton", json!({ "menu_button": { "type": "web_app", "text": "x", "web_app": { "url": "http://evil.example/" } } })).0, 400);
    assert_eq!(call(&g, &token, "setChatMenuButton", json!({ "chat_id": "ab01", "menu_button": web })).0, 400, "not one of its chats");

    // Default administrator rights, groups and channels apart.
    let r = ok(&g, &token, "getMyDefaultAdministratorRights", json!({}));
    assert_eq!((r["can_delete_messages"].clone(), r["can_send_welcome_messages"].clone()), (json!(false), json!(false)));
    ok(&g, &token, "setMyDefaultAdministratorRights", json!({ "rights": { "can_delete_messages": true, "can_pin_messages": true } }));
    ok(&g, &token, "setMyDefaultAdministratorRights", json!({ "rights": { "can_post_messages": true }, "for_channels": true }));
    assert_eq!(ok(&g, &token, "getMyDefaultAdministratorRights", json!({}))["can_pin_messages"], json!(true));
    let ch = ok(&g, &token, "getMyDefaultAdministratorRights", json!({ "for_channels": true }));
    assert_eq!((ch["can_post_messages"].clone(), ch["can_delete_messages"].clone()), (json!(true), json!(false)));
    ok(&g, &token, "setMyDefaultAdministratorRights", json!({}));
    assert_eq!(ok(&g, &token, "getMyDefaultAdministratorRights", json!({}))["can_pin_messages"], Value::Null, "cleared");
    assert_eq!(call(&g, &token, "setMyDefaultAdministratorRights", json!({ "rights": { "can_fly": true } })).0, 400);

    // setMySettings, read back through getMe (BotFullInfo); business stays refused.
    ok(&g, &token, "setMySettings", json!({ "supports_inline_queries": true, "inline_query_placeholder": "Search…", "needs_inline_query_location": true,
        "inline_feedback_share_denominator": 10, "can_read_all_group_messages": true, "has_topics_enabled": true, "supports_guest_queries": true }));
    let me = ok(&g, &token, "getMe", json!({}));
    for (k, want) in [("supports_inline_queries", json!(true)), ("inline_query_placeholder", json!("Search…")), ("needs_inline_query_location", json!(true)),
        ("can_read_all_group_messages", json!(true)), ("has_topics_enabled", json!(true)), ("supports_guest_queries", json!(true)), ("can_join_groups", json!(true)),
        ("can_connect_to_business", json!(false)), ("has_main_web_app", json!(false))] {
        assert_eq!(me[k], want, "{k}: {me}");
    }
    let owned = alice.owned_bot(&bot).unwrap().info;
    assert_eq!((owned.inline, owned.privacy_mode, owned.inline_feedback), (true, false, 10), "the bot switches BotFather shows");
    let (st, v) = call(&g, &token, "setMySettings", json!({ "can_connect_to_business": true }));
    assert_eq!((st, v["description"].as_str()), (403, Some("NOT_DECIDED")));
    assert_eq!(call(&g, &token, "setMySettings", json!({ "inline_feedback_share_denominator": 7 })).0, 400);
    assert_eq!(call(&g, &token, "setMySettings", json!({ "can_join_groups": "maybe" })).0, 400);

    // callback_query_mode "inline": presses arrive with inline_message_id.
    ok(&g, &token, "setMySettings", json!({ "callback_query_mode": "inline" }));
    let m = ok(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "Press", "reply_markup": { "inline_keyboard": [[{ "text": "Go", "callback_data": "go" }]] } }));
    let msg = m["message_id"].as_str().unwrap().to_string();
    until(&mut alice, "the buttons", |e| matches!(e, Event::Text { bot: true, .. }));
    std::thread::sleep(Duration::from_secs(2)); // the gateway reads the setting again
    alice.press_button(&gid, &msg, "go").unwrap();
    let cq = updates(&g, &token, 3).into_iter().find_map(|u| u.get("callback_query").cloned()).expect("a press");
    assert_eq!((cq["inline_message_id"].as_str(), cq.get("message")), (Some(msg.as_str()), None));

    // A form body and multipart/form-data work like JSON; the photo is a .JPG upload.
    let http = reqwest::blocking::Client::new();
    let url = |m: &str| format!("http://{}/bot{token}/{m}", g.addr);
    let r: Value = http.post(url("setMyName")).header("Content-Type", "application/x-www-form-urlencoded").body("name=Form%20name&language_code=fr").send().unwrap().json().unwrap();
    assert_eq!(r["result"], json!(true), "{r}");
    assert_eq!(ok(&g, &token, "getMyName", json!({ "language_code": "fr" })), json!({ "name": "Form name" }));
    let jpeg: Vec<u8> = [&[0xFFu8, 0xD8, 0xFF, 0xE0][..], &[7u8; 2000][..]].concat();
    let multipart = |pic: &[u8]| {
        let mut body = b"--BND\r\nContent-Disposition: form-data; name=\"photo\"\r\n\r\n{\"type\":\"static\",\"photo\":\"attach://pic\"}\r\n--BND\r\nContent-Disposition: form-data; name=\"pic\"; filename=\"me.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".to_vec();
        body.extend_from_slice(pic);
        body.extend_from_slice(b"\r\n--BND--\r\n");
        let r = http.post(url("setMyProfilePhoto")).header("Content-Type", "multipart/form-data; boundary=BND").body(body).send().unwrap();
        (r.status().as_u16(), r.json::<Value>().unwrap())
    };
    let (st, v) = multipart(&jpeg);
    assert_eq!(st, 200, "{v}");
    let pic = alice.owned_bot(&bot).unwrap().info.userpic.expect("a photo");
    assert_eq!(alice.bot_picture(&pic).unwrap(), jpeg, "the owner's app opens the uploaded photo");
    assert_eq!(multipart(b"GIF89a not a jpeg").0, 400);
    ok(&g, &token, "removeMyProfilePhoto", json!({}));
    assert_eq!(alice.owned_bot(&bot).unwrap().info.userpic, None);
    g.stop();
}

/// logOut and close stop the gateway (there is no cloud server to leave);
/// close is refused with 429 and retry_after in the first minutes.
#[test]
fn log_out_and_close() {
    let env = Env::new("close");
    let alice = env.device("alice");
    let (_bot, token, s) = env.bot_session(&alice, "close_bot");
    let g = start_with(s, Duration::from_secs(600));
    let (st, v) = call(&g, &token, "close", json!({}));
    assert_eq!(st, 429, "{v}");
    assert!(v["parameters"]["retry_after"].as_u64().is_some_and(|n| n > 500), "{v}");
    assert!(!g.is_closed());
    assert_eq!(ok(&g, &token, "logOut", json!({})), json!(true));
    assert!(g.is_closed());
    assert_eq!(call(&g, &token, "getMe", json!({})).0, 401, "closed: nothing more is answered");
    let s = g.stop();
    // The profile is kept: it runs again, and after the first minutes close works.
    let g = start_with(s, Duration::ZERO);
    assert_eq!(ok(&g, &token, "getMe", json!({}))["username"], json!("close_bot"));
    assert_eq!(ok(&g, &token, "close", json!({})), json!(true));
    assert!(g.is_closed());
    g.stop();
}

/// The message methods the engine carries, as people's devices see them.
#[test]
fn message_methods_map_onto_engine_calls() {
    let env = Env::new("msgs");
    let mut alice = env.device("alice");
    let (bot, token, s) = env.bot_session(&alice, "msg_bot");
    let g = start_with(s, Duration::from_secs(600));
    let (gid, chat) = dm(&mut alice, &bot, &g, &token);
    let text_from_bot = |e: &Event| matches!(e, Event::Text { bot: true, .. });

    // sendMessage with reply_parameters, then editMessageText (buttons stay).
    let hi = alice.history(&gid, 10).unwrap().into_iter().find(|m| m.text.as_deref() == Some("hi")).unwrap().id;
    let kb = json!({ "inline_keyboard": [[{ "text": "A", "callback_data": "a" }]] });
    let m = ok(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "first", "reply_markup": kb, "reply_parameters": { "message_id": hi } }));
    let id = m["message_id"].as_str().unwrap().to_string();
    assert_eq!((m["from"]["is_bot"].clone(), m["from"]["username"].clone()), (json!(true), json!("msg_bot")));
    until(&mut alice, "the bot's text", text_from_bot);
    let e = ok(&g, &token, "editMessageText", json!({ "chat_id": chat, "message_id": id, "text": "first, edited" }));
    assert_eq!((e["text"].as_str(), e["reply_markup"]["inline_keyboard"][0][0]["callback_data"].as_str()), (Some("first, edited"), Some("a")));
    assert!(e["edit_date"].as_i64().is_some(), "{e}");
    let ev = until(&mut alice, "the edit", |e| matches!(e, Event::Edited { .. }));
    assert!(matches!(ev, Event::Edited { text, .. } if text == "first, edited"));
    assert_eq!(alice.buttons(&gid, &id).unwrap().len(), 1, "the buttons stay");
    // Buttons on edits (the engine's Edit carries them now).
    let e = ok(&g, &token, "editMessageText", json!({ "chat_id": chat, "message_id": id, "text": "x", "reply_markup": { "inline_keyboard": [[{ "text": "B", "callback_data": "b" }]] } }));
    assert_eq!(e["reply_markup"]["inline_keyboard"][0][0]["callback_data"], "b");
    until(&mut alice, "the second edit", |e| matches!(e, Event::Edited { .. }));
    assert_eq!(alice.buttons(&gid, &id).unwrap()[0][0].data, "b");
    assert_eq!(call(&g, &token, "editMessageText", json!({ "inline_message_id": "x", "text": "x" })).0, 400);

    // sendChatAction typing.
    assert_eq!(ok(&g, &token, "sendChatAction", json!({ "chat_id": chat, "action": "typing" })), json!(true));
    until(&mut alice, "typing", |e| matches!(e, Event::Typing { on: true, .. }));
    assert_eq!(call(&g, &token, "sendChatAction", json!({ "chat_id": chat, "action": "upload_photo" })).0, 400);
    assert_eq!(call(&g, &token, "sendChatAction", json!({ "chat_id": chat, "action": "dancing" })).0, 400);

    // Pins.
    let second = ok(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "second" }))["message_id"].as_str().unwrap().to_string();
    until(&mut alice, "the second text", text_from_bot);
    ok(&g, &token, "pinChatMessage", json!({ "chat_id": chat, "message_id": id }));
    ok(&g, &token, "pinChatMessage", json!({ "chat_id": chat, "message_id": second }));
    until(&mut alice, "a pin", |e| matches!(e, Event::Pinned { pinned: true, .. }));
    std::thread::sleep(Duration::from_secs(1));
    alice.sync(1).unwrap();
    assert_eq!(alice.pins(&gid).unwrap().len(), 2);
    ok(&g, &token, "unpinChatMessage", json!({ "chat_id": chat }));
    until(&mut alice, "an unpin", |e| matches!(e, Event::Pinned { pinned: false, .. }));
    assert_eq!(alice.pins(&gid).unwrap().iter().map(|p| p.message_id.clone()).collect::<Vec<_>>(), vec![id.clone()], "the most recent one went");
    ok(&g, &token, "unpinAllChatMessages", json!({ "chat_id": chat }));
    until(&mut alice, "an unpin", |e| matches!(e, Event::Pinned { pinned: false, .. }));
    assert!(alice.pins(&gid).unwrap().is_empty());

    // Reactions: one per message; another replaces it; none removes it.
    let hearts = |s: &mut Session, id: &str| s.history(&gid, 50).unwrap().into_iter().find(|m| m.id == id).unwrap().reactions;
    ok(&g, &token, "setMessageReaction", json!({ "chat_id": chat, "message_id": hi, "reaction": [{ "type": "emoji", "emoji": "👍" }] }));
    until(&mut alice, "a reaction", |e| matches!(e, Event::Reaction { remove: false, .. }));
    assert!(hearts(&mut alice, &hi).contains_key("👍"));
    ok(&g, &token, "setMessageReaction", json!({ "chat_id": chat, "message_id": hi, "reaction": [] }));
    until(&mut alice, "a removed reaction", |e| matches!(e, Event::Reaction { remove: true, .. }));
    assert!(hearts(&mut alice, &hi).is_empty());
    assert_eq!(call(&g, &token, "setMessageReaction", json!({ "chat_id": chat, "message_id": hi, "reaction": [{ "type": "emoji", "emoji": "👍" }, { "type": "emoji", "emoji": "🔥" }] })).0, 400);
    assert_eq!(call(&g, &token, "setMessageReaction", json!({ "chat_id": chat, "message_id": hi, "reaction": [{ "type": "paid" }] })).0, 400);

    // Polls: sent, voted on by the person, stopped with the counts.
    let p = ok(&g, &token, "sendPoll", json!({ "chat_id": chat, "question": "Lunch?", "options": [{ "text": "Pizza" }, { "text": "Soup" }], "is_anonymous": false }));
    let poll = p["message_id"].as_str().unwrap().to_string();
    assert_eq!((p["poll"]["question"].as_str(), p["poll"]["options"].as_array().map(Vec::len), p["poll"]["is_anonymous"].as_bool()), (Some("Lunch?"), Some(2), Some(false)));
    until(&mut alice, "the poll", |e| matches!(e, Event::Poll { .. }));
    alice.vote(&gid, &poll, &[1]).unwrap();
    std::thread::sleep(Duration::from_secs(2));
    let stopped = ok(&g, &token, "stopPoll", json!({ "chat_id": chat, "message_id": poll }));
    assert_eq!((stopped["is_closed"].as_bool(), stopped["options"][1]["voter_count"].as_u64(), stopped["total_voter_count"].as_u64()), (Some(true), Some(1), Some(1)), "{stopped}");
    until(&mut alice, "the poll closing", |e| matches!(e, Event::PollUpdated { .. }));
    let quiz = ok(&g, &token, "sendPoll", json!({ "chat_id": chat, "question": "2+2?", "options": ["3", "4"], "type": "quiz", "correct_option_ids": [1], "explanation": "Count", "open_period": 600 }));
    assert_eq!((quiz["poll"]["type"].as_str(), quiz["poll"]["correct_option_ids"].clone(), quiz["poll"]["allows_revoting"].as_bool()), (Some("quiz"), json!([1]), Some(false)));
    for bad in [
        json!({ "chat_id": chat, "question": "q", "options": ["a"] }),
        json!({ "chat_id": chat, "question": "q", "options": ["a", "b"], "type": "quiz" }),
        json!({ "chat_id": chat, "question": "q", "options": ["a", "b"], "open_period": 3 }),
        json!({ "chat_id": chat, "question": "q", "options": ["a", "b"], "description": "more" }),
    ] {
        assert_eq!(call(&g, &token, "sendPoll", bad.clone()).0, 400, "{bad}");
    }

    // Locations: a place, and a live one edited and stopped.
    let place = ok(&g, &token, "sendLocation", json!({ "chat_id": chat, "latitude": 37.5665, "longitude": 126.978, "horizontal_accuracy": 20 }));
    assert_eq!((place["location"]["latitude"].as_f64(), place["location"]["horizontal_accuracy"].as_f64()), (Some(37.5665), Some(20.0)));
    until(&mut alice, "the place", |e| matches!(e, Event::Location { live: false, .. }));
    let live = ok(&g, &token, "sendLocation", json!({ "chat_id": chat, "latitude": 37.5, "longitude": 127.0, "live_period": 900 }));
    let live_id = live["message_id"].as_str().unwrap().to_string();
    assert_eq!(live["location"]["live_period"].as_i64(), Some(900));
    until(&mut alice, "the live location", |e| matches!(e, Event::Location { live: true, .. }));
    ok(&g, &token, "editMessageLiveLocation", json!({ "chat_id": chat, "message_id": live_id, "latitude": 37.51, "longitude": 127.01 }));
    let stop = ok(&g, &token, "stopMessageLiveLocation", json!({ "chat_id": chat, "message_id": live_id }));
    assert!(stop["location"].get("live_period").is_none(), "{stop}");
    until(&mut alice, "the live location stopping", |e| matches!(e, Event::LocationUpdated { stopped: true, .. }));
    let view = alice.location(&gid, &live_id).unwrap().unwrap();
    assert!(view.ended && (view.lat - 37.51).abs() < 1e-6, "{view:?}");
    assert_eq!(call(&g, &token, "sendLocation", json!({ "chat_id": chat, "latitude": 1, "longitude": 2, "live_period": 120 })).0, 400);
    assert_eq!(call(&g, &token, "sendLocation", json!({ "chat_id": chat, "latitude": 1, "longitude": 2, "horizontal_accuracy": 2000 })).0, 400);

    // Deleting: its own message, several at once (unknown ids skipped).
    ok(&g, &token, "deleteMessage", json!({ "chat_id": chat, "message_id": second }));
    until(&mut alice, "a deletion", |e| matches!(e, Event::Deleted { .. }));
    ok(&g, &token, "deleteMessages", json!({ "chat_id": chat, "message_ids": [id, "00ff", place["message_id"]] }));
    let mut gone = 0;
    let end = Instant::now() + Duration::from_secs(20);
    while gone < 2 && Instant::now() < end {
        gone += alice.sync(1).unwrap().iter().filter(|e| matches!(e, Event::Deleted { .. })).count();
    }
    assert_eq!(gone, 2);
    assert_eq!(call(&g, &token, "deleteMessage", json!({ "chat_id": chat, "message_id": "00ff" })).0, 400);
    assert_eq!(call(&g, &token, "deleteMessages", json!({ "chat_id": chat, "message_ids": [] })).0, 400);

    // The person's message in a 1:1 chat: the reference lets a bot delete
    // it ("Bots can delete incoming messages in private chats"); the engine
    // needs the `delete` permission, which the bot does not have there. Gap.
    let (st, v) = call(&g, &token, "deleteMessage", json!({ "chat_id": chat, "message_id": hi }));
    assert_eq!((st, v["description"].as_str()), (403, Some("NOT_ADMIN")));

    // Now carried by the engine (tests/bot_kit.rs): offered, and these calls lack parameters.
    for m in ["editMessageReplyMarkup", "sendContact", "sendVenue"] {
        assert_eq!(call(&g, &token, m, json!({ "chat_id": chat })).0, 400, "{m}");
    }
    g.stop();
}
