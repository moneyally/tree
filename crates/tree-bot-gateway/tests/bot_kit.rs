//! What bots put in chats beyond text, end to end: every inline button
//! kind, reply keyboards, ForceReply, parse_mode, buttons on edits, inline
//! mode, games, dice, files (send*, getFile), forwards and copies, venues,
//! contact cards and chat management. A real server, people's devices and
//! the bot's own code calling its gateway (docs/BOT_GATEWAY.md).

use std::path::PathBuf;
use std::time::{Duration, Instant};

use serde_json::{json, Value};
use tree_bot_gateway::{Config, Gateway};
use tree_client::bot_kit::{InlineContent, ReplyMarkup, SharedUser};
use tree_client::{Event, Session, TextOptions};

const POW: u32 = 8;

struct Env {
    dir: PathBuf,
    url: String,
    _rt: tokio::runtime::Runtime,
}

impl Env {
    fn new(tag: &str) -> Self {
        let dir = std::env::temp_dir().join(format!("tree-gwkit-{tag}-{}", std::process::id()));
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

    fn bot(&self, owner: &Session, username: &str) -> (String, String, Gateway) {
        let (b, token) = owner.create_bot(username, POW).unwrap();
        let s = Session::create_bot_device(&self.dir.join(format!("{username}.db")).display().to_string(), "gw pass", &self.url, &token).unwrap();
        let cfg = Config { listen: "127.0.0.1:0".parse().unwrap(), poll_secs: 1, settings_every: Duration::from_secs(1), close_after: Duration::from_secs(600), ..Config::default() };
        (b.info.account, token, Gateway::start(s, cfg).unwrap())
    }
}

impl Drop for Env {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.dir);
    }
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

fn ok(g: &Gateway, token: &str, method: &str, body: Value) -> Value {
    let (st, v) = call(g, token, method, body.clone());
    assert_eq!(st, 200, "{method} {body}: {v}");
    v["result"].clone()
}

/// A multipart call: text fields and one file part.
fn upload(g: &Gateway, token: &str, method: &str, fields: &[(&str, &str)], file: (&str, &str, &str, Vec<u8>)) -> (u16, Value) {
    let mut form = reqwest::blocking::multipart::Form::new();
    for (k, v) in fields {
        form = form.text(k.to_string(), v.to_string());
    }
    let part = reqwest::blocking::multipart::Part::bytes(file.3).file_name(file.1.to_string()).mime_str(file.2).unwrap();
    form = form.part(file.0.to_string(), part);
    let r = reqwest::blocking::Client::new().post(format!("http://{}/bot{token}/{method}", g.addr)).multipart(form).timeout(Duration::from_secs(60)).send().unwrap();
    (r.status().as_u16(), r.json().unwrap_or(Value::Null))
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

/// Waits for an update with `key` (20 s at most).
fn update(g: &Gateway, token: &str, key: &str) -> Value {
    let end = Instant::now() + Duration::from_secs(20);
    while Instant::now() < end {
        for u in updates(g, token, 1) {
            if !u[key].is_null() {
                return u[key].clone();
            }
        }
    }
    panic!("no {key} update");
}

fn until(s: &mut Session, what: &str, f: impl Fn(&Event) -> bool) -> Event {
    let end = Instant::now() + Duration::from_secs(20);
    while Instant::now() < end {
        if let Some(e) = s.sync(1).unwrap().into_iter().find(|e| f(e)) {
            return e;
        }
    }
    panic!("no {what}");
}

fn dm(person: &mut Session, bot: &str, g: &Gateway, token: &str) -> (Vec<u8>, String) {
    let gid = person.create_group().unwrap();
    person.add_bot(&gid, bot).unwrap();
    person.send_text(&gid, "hi").unwrap();
    assert!(!updates(g, token, 3).is_empty(), "the bot did not get the chat");
    (gid.clone(), hex::encode(&gid))
}

fn png(w: u32, h: u32) -> Vec<u8> {
    let mut b = b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR".to_vec();
    b.extend_from_slice(&w.to_be_bytes());
    b.extend_from_slice(&h.to_be_bytes());
    b.extend_from_slice(&[8, 6, 0, 0, 0, 0, 0, 0, 0]);
    b
}

/// Every inline button kind, parse_mode, buttons on edits, the reply
/// keyboard (one-time, remove, request_users), ForceReply.
#[test]
fn buttons_keyboards_and_formatting() {
    let env = Env::new("kb");
    let mut alice = env.device("alice");
    let (bot, token, g) = env.bot(&alice, "kb_bot");
    let (gid, chat) = dm(&mut alice, &bot, &g, &token);

    let kb = json!({ "inline_keyboard": [
        [{ "text": "Vote", "callback_data": "v" }, { "text": "Site", "url": "https://example.com" }],
        [{ "text": "Share", "switch_inline_query": "cats" }, { "text": "Here", "switch_inline_query_current_chat": "dogs" }],
        [{ "text": "Copy", "copy_text": { "text": "PROMO-1" } }, { "text": "Log in", "login_url": { "url": "https://example.com/login" } }],
    ]});
    let m = ok(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "<b>Hello</b> <i>there</i>", "parse_mode": "HTML", "reply_markup": kb }));
    assert_eq!(m["text"], "Hello there");
    assert_eq!(m["entities"][0]["type"], "bold");
    assert_eq!(m["reply_markup"], kb, "every kind comes back as sent");
    let id = m["message_id"].as_str().unwrap().to_string();
    let e = until(&mut alice, "the text", |e| matches!(e, Event::Text { bot: true, .. }));
    let Event::Text { buttons, entities, .. } = e else { unreachable!() };
    let kinds: Vec<&str> = buttons.iter().flatten().map(|b| b.kind()).collect();
    assert_eq!(kinds, vec!["callback", "url", "switch", "switch", "copy", "url"]);
    assert_eq!(entities.len(), 2);
    // Only callback buttons press: a URL button opens in the app.
    assert!(alice.press_button(&gid, &id, "").is_err());
    assert!(call(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "x", "reply_markup": { "inline_keyboard": [[{ "text": "Pay", "pay": true }]] } })).0 == 403, "money");
    assert_eq!(call(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "a.b", "parse_mode": "MarkdownV2" })).0, 400, "reserved character");

    // editMessageReplyMarkup: new buttons reach the person; the same ones are "not modified".
    let new_kb = json!({ "inline_keyboard": [[{ "text": "Done", "callback_data": "done" }]] });
    let e = ok(&g, &token, "editMessageReplyMarkup", json!({ "chat_id": chat, "message_id": id, "reply_markup": new_kb }));
    assert_eq!(e["reply_markup"], new_kb);
    until(&mut alice, "the markup edit", |e| matches!(e, Event::Edited { .. }));
    assert_eq!(alice.buttons(&gid, &id).unwrap()[0][0].data, "done");
    assert_eq!(call(&g, &token, "editMessageReplyMarkup", json!({ "chat_id": chat, "message_id": id, "reply_markup": new_kb })).0, 400);

    // A one-time reply keyboard with a placeholder.
    let rk = json!({ "keyboard": [["Red", "Green"], [{ "text": "Friends", "request_users": { "request_id": 9, "max_quantity": 2 } }]], "one_time_keyboard": true, "resize_keyboard": true, "input_field_placeholder": "Pick a colour" });
    let m = ok(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "Colour?", "reply_markup": rk }));
    let kmsg = m["message_id"].as_str().unwrap().to_string();
    until(&mut alice, "the keyboard", |e| matches!(e, Event::Text { bot: true, .. }));
    let k = alice.reply_keyboard(&gid).unwrap().expect("a keyboard");
    assert_eq!(k.msg, kmsg);
    let ReplyMarkup::Keyboard { rows, one_time, resize, ph, .. } = &k.markup else { panic!() };
    assert_eq!((rows[0][1].text.as_str(), *one_time, *resize, ph.as_deref()), ("Green", true, true, Some("Pick a colour")));
    assert!(!k.used);
    alice.press_key_button(&gid, &kmsg, 0, 1).unwrap();
    let u = update(&g, &token, "message");
    assert_eq!(u["text"], "Green");
    assert!(alice.reply_keyboard(&gid).unwrap().unwrap().used, "one-time: hidden after use");
    // request_users: the picked accounts reach the bot as users_shared.
    alice.share_with_bot(&gid, &kmsg, 9, vec![SharedUser { account: "c".repeat(32), name: Some("Carol".into()), username: None }], None).unwrap();
    let u = update(&g, &token, "message");
    assert_eq!(u["users_shared"]["request_id"], 9);
    assert_eq!(u["users_shared"]["users"][0]["user_id"], "c".repeat(32));
    assert!(alice.share_with_bot(&gid, &kmsg, 10, vec![SharedUser { account: "c".repeat(32), name: None, username: None }], None).is_err(), "no such request");

    // ReplyKeyboardRemove, then ForceReply until the person answers.
    ok(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "Thanks", "reply_markup": { "remove_keyboard": true } }));
    until(&mut alice, "the removal", |e| matches!(e, Event::Text { bot: true, .. }));
    assert!(alice.reply_keyboard(&gid).unwrap().is_none());
    let f = ok(&g, &token, "sendMessage", json!({ "chat_id": chat, "text": "Your name?", "reply_markup": { "force_reply": true, "input_field_placeholder": "Name" } }));
    until(&mut alice, "the question", |e| matches!(e, Event::Text { bot: true, .. }));
    assert_eq!(alice.force_reply(&gid).unwrap(), Some((f["message_id"].as_str().unwrap().to_string(), Some("Name".into()))));
    alice.send_text_with(&gid, "Alice", &TextOptions { reply_to: f["message_id"].as_str().map(str::to_string), ..Default::default() }).unwrap();
    assert!(alice.force_reply(&gid).unwrap().is_none());
    assert_eq!(update(&g, &token, "message")["reply_to_message"]["message_id"], f["message_id"]);
}

/// "@bot query" goes to the bot only (through the person's 1:1 chat with
/// it when it is not in the chat), the answer to the asker only, and the
/// chosen result is sent "via @bot".
#[test]
fn inline_mode() {
    let env = Env::new("inline");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let (bot, token, g) = env.bot(&alice, "inl_bot");
    alice.set_bot_feature(&bot, "bot.inline", true).unwrap();
    alice.edit_bot(&bot, &json!({ "inline_placeholder": "Search…", "inline_feedback": 1 })).unwrap();
    let gid = alice.create_group().unwrap();
    bob.confirm_contact(alice.account_id()).unwrap();
    alice.invite(&gid, bob.account_id()).unwrap();
    bob.sync(0).unwrap();

    let qid = alice.inline_query(&gid, &bot, "cats", "", None).unwrap();
    let q = update(&g, &token, "inline_query");
    assert_eq!((q["query"].as_str(), q["offset"].as_str(), q["from"]["is_bot"].as_bool()), (Some("cats"), Some(""), Some(false)));
    assert_eq!(q["chat_type"], "private", "a chat of two");
    let results = json!([
        { "type": "article", "id": "a1", "title": "Cat facts", "description": "Purr", "input_message_content": { "message_text": "<b>Cats</b> sleep a lot", "parse_mode": "HTML" }, "reply_markup": { "inline_keyboard": [[{ "text": "More", "url": "https://cats.example" }]] } },
        { "type": "venue", "id": "v1", "latitude": 37.5665, "longitude": 126.978, "title": "City Hall", "address": "Jung-gu, Seoul" },
    ]);
    // A callback button in a result could not reach the bot: refused.
    let bad = json!([{ "type": "article", "id": "x", "title": "x", "input_message_content": { "message_text": "x" }, "reply_markup": { "inline_keyboard": [[{ "text": "x", "callback_data": "x" }]] } }]);
    assert_eq!(call(&g, &token, "answerInlineQuery", json!({ "inline_query_id": q["id"], "results": bad })).0, 400);
    ok(&g, &token, "answerInlineQuery", json!({ "inline_query_id": q["id"], "results": results, "next_offset": "2", "button": { "text": "Settings", "start_parameter": "settings" } }));
    until(&mut alice, "the results", |e| matches!(e, Event::InlineResults { id, .. } if *id == qid));
    let a = alice.inline_answer(&qid).unwrap().unwrap();
    assert_eq!(a.results.iter().map(|r| r.id.as_str()).collect::<Vec<_>>(), vec!["a1", "v1"]);
    assert_eq!(a.next.as_deref(), Some("2"));
    assert_eq!(a.button.as_ref().map(|b| b.text.as_str()), Some("Settings"));
    assert!(matches!(&a.results[0].msg, InlineContent::Text { text, ents, .. } if text == "Cats sleep a lot" && ents.len() == 1));
    // Bob never saw the query nor the answer.
    assert!(!bob.sync(1).unwrap().iter().any(|e| matches!(e, Event::InlineResults { .. } | Event::InlineQuery { .. })));

    let sent = alice.send_inline_result(&qid, "a1", None).unwrap();
    let e = until(&mut bob, "the result", |e| matches!(e, Event::Text { id, .. } if *id == sent));
    let Event::Text { text, buttons, .. } = e else { unreachable!() };
    assert_eq!((text.as_str(), buttons[0][0].kind()), ("Cats sleep a lot", "url"));
    let m = bob.history(&gid, 50).unwrap().into_iter().find(|m| m.id == sent).unwrap();
    assert_eq!(tree_client::bot_kit::message_via(&m).as_deref(), Some(bot.as_str()), "via @bot");
    // inline_feedback 1: every choice is reported.
    let c = update(&g, &token, "chosen_inline_result");
    assert_eq!((c["result_id"].as_str(), c["query"].as_str()), (Some("a1"), Some("cats")));
    let v = alice.send_inline_result(&qid, "v1", None).unwrap();
    until(&mut bob, "the venue", |e| matches!(e, Event::Location { id, .. } if *id == v));
}

/// Games from BotFather, the Play button answered with the game's URL,
/// scores; dice whose face the server draws and signs.
#[test]
fn games_and_dice() {
    let env = Env::new("games");
    let mut alice = env.device("alice");
    let (bot, token, g) = env.bot(&alice, "game_bot");
    alice.put_bot_app(&bot, &tree_client::BotApp { kind: "game".into(), short_name: "snake".into(), title: "Snake".into(), description: "Eat the apples".into(), photo: None, gif: None, url: "https://snake.example".into() }).unwrap();
    let (gid, chat) = dm(&mut alice, &bot, &g, &token);

    let m = ok(&g, &token, "sendGame", json!({ "chat_id": chat, "game_short_name": "snake" }));
    assert_eq!(m["game"]["title"], "Snake");
    assert_eq!(m["reply_markup"]["inline_keyboard"][0][0], json!({ "text": "Play Snake", "callback_game": {} }));
    let id = m["message_id"].as_str().unwrap().to_string();
    until(&mut alice, "the game", |e| matches!(e, Event::Game { .. }));
    assert_eq!(call(&g, &token, "sendGame", json!({ "chat_id": chat, "game_short_name": "nope" })).0, 400);

    alice.press_game(&gid, &id).unwrap();
    let q = update(&g, &token, "callback_query");
    assert_eq!(q["game_short_name"], "snake");
    assert!(q["data"].is_null());
    ok(&g, &token, "answerCallbackQuery", json!({ "callback_query_id": q["id"], "url": "https://snake.example/play?u=1" }));
    let e = until(&mut alice, "the game URL", |e| matches!(e, Event::CallbackAnswer { .. }));
    assert!(matches!(e, Event::CallbackAnswer { url: Some(u), .. } if u == "https://snake.example/play?u=1"));

    let me = alice.member_id().to_hex();
    ok(&g, &token, "setGameScore", json!({ "chat_id": chat, "message_id": id, "user_id": me, "score": 42 }));
    let e = until(&mut alice, "the score", |e| matches!(e, Event::GameScore { .. }));
    assert!(matches!(e, Event::GameScore { score: 42, .. }));
    assert_eq!(alice.game_scores(&gid, &id).unwrap(), vec![(me.clone(), 42)]);
    assert_eq!(call(&g, &token, "setGameScore", json!({ "chat_id": chat, "message_id": id, "user_id": me, "score": 10 })).0, 400, "lower: not modified");
    ok(&g, &token, "setGameScore", json!({ "chat_id": chat, "message_id": id, "user_id": me, "score": 10, "force": true, "disable_edit_message": true }));
    let hs = ok(&g, &token, "getGameHighScores", json!({ "chat_id": chat, "message_id": id, "user_id": me }));
    assert_eq!((hs[0]["position"].as_u64(), hs[0]["score"].as_i64()), (Some(1), Some(10)));

    let d = ok(&g, &token, "sendDice", json!({ "chat_id": chat, "emoji": "🎰" }));
    let v = d["dice"]["value"].as_u64().unwrap();
    assert!((1..=64).contains(&v));
    let e = until(&mut alice, "the dice", |e| matches!(e, Event::Dice { .. }));
    let Event::Dice { id, value, .. } = e else { unreachable!() };
    assert_eq!(value as u64, v);
    assert!(alice.dice(&gid, &id).unwrap().unwrap().verified, "the server's signature");
    assert_eq!(call(&g, &token, "sendDice", json!({ "chat_id": chat, "emoji": "🃏" })).0, 400);
    // People throw dice too, and the bot sees them.
    alice.send_dice(&gid, "🎲", None, None).unwrap();
    let u = update(&g, &token, "message");
    assert_eq!(u["dice"]["emoji"], "🎲");
}

/// Files both ways (multipart, file_id, getFile and the file route),
/// albums, stickers, forwards and copies, venues and contact cards.
#[test]
fn files_forwards_and_places() {
    let env = Env::new("files");
    let mut alice = env.device("alice");
    let (bot, token, g) = env.bot(&alice, "file_bot");
    let (gid, chat) = dm(&mut alice, &bot, &g, &token);

    let pic = png(64, 48);
    let (st, v) = upload(&g, &token, "sendPhoto", &[("chat_id", &chat), ("caption", "*nice*"), ("parse_mode", "MarkdownV2")], ("photo", "p.png", "image/png", pic.clone()));
    assert_eq!(st, 200, "{v}");
    let photo = &v["result"]["photo"][0];
    assert_eq!((photo["width"].as_u64(), photo["height"].as_u64()), (Some(64), Some(48)));
    assert_eq!(v["result"]["caption"], "nice");
    let e = until(&mut alice, "the photo", |e| matches!(e, Event::File { .. }));
    let Event::File { file, .. } = e else { unreachable!() };
    assert_eq!(alice.download(&file).unwrap(), pic);
    assert_eq!(file.caption.as_deref(), Some("nice"));

    // A person's document: file_id, getFile, download through the gateway.
    let doc = b"hello, bot".to_vec();
    alice.send_file(&gid, &doc, "note.txt", "text/plain", false).unwrap();
    let u = update(&g, &token, "message");
    let fid = u["document"]["file_id"].as_str().unwrap().to_string();
    assert_eq!(u["document"]["file_name"], "note.txt");
    let f = ok(&g, &token, "getFile", json!({ "file_id": fid }));
    let path = f["file_path"].as_str().unwrap();
    let got = reqwest::blocking::get(format!("http://{}/file/bot{token}/{path}", g.addr)).unwrap().bytes().unwrap().to_vec();
    assert_eq!(got, doc);
    assert_eq!(reqwest::blocking::get(format!("http://{}/file/botwrong/{path}", g.addr)).unwrap().status().as_u16(), 401);
    // Sent again by file_id, with buttons.
    let m = ok(&g, &token, "sendDocument", json!({ "chat_id": chat, "document": fid, "reply_markup": { "inline_keyboard": [[{ "text": "Open", "url": "https://x.example" }]] } }));
    assert_eq!(m["document"]["file_name"], "note.txt");
    assert_eq!(m["reply_markup"]["inline_keyboard"][0][0]["url"], "https://x.example");
    until(&mut alice, "the document", |e| matches!(e, Event::File { .. }));
    assert_eq!(alice.buttons(&gid, m["message_id"].as_str().unwrap()).unwrap()[0][0].kind(), "url");

    // An album of two photos (multipart attach://).
    let mut form = reqwest::blocking::multipart::Form::new().text("chat_id", chat.clone()).text("media", json!([{ "type": "photo", "media": "attach://a" }, { "type": "photo", "media": "attach://b", "caption": "two" }]).to_string());
    for n in ["a", "b"] {
        form = form.part(n.to_string(), reqwest::blocking::multipart::Part::bytes(png(10, 10)).file_name(format!("{n}.png")).mime_str("image/png").unwrap());
    }
    let r: Value = reqwest::blocking::Client::new().post(format!("http://{}/bot{token}/sendMediaGroup", g.addr)).multipart(form).send().unwrap().json().unwrap();
    let album = r["result"].as_array().unwrap();
    assert_eq!(album.len(), 2, "{r}");
    assert_eq!(album[0]["media_group_id"], album[1]["media_group_id"]);

    // A sticker from an image, then by its file_id.
    let (st, v) = upload(&g, &token, "sendSticker", &[("chat_id", &chat), ("emoji", "😺")], ("sticker", "s.png", "image/png", png(512, 512)));
    assert_eq!(st, 200, "{v}");
    let sfid = v["result"]["sticker"]["file_id"].as_str().unwrap().to_string();
    until(&mut alice, "the sticker", |e| matches!(e, Event::Sticker { .. }));
    let again = ok(&g, &token, "sendSticker", json!({ "chat_id": chat, "sticker": sfid }));
    assert_eq!(again["sticker"]["emoji"], "😺");

    // forwardMessage and copyMessage of the person's text.
    let hi = alice.history(&gid, 50).unwrap().into_iter().find(|m| m.text.as_deref() == Some("hi")).unwrap().id;
    let fw = ok(&g, &token, "forwardMessage", json!({ "chat_id": chat, "from_chat_id": chat, "message_id": hi }));
    assert_eq!(fw["text"], "hi");
    assert!(!fw["forward_origin"].is_null());
    let cp = ok(&g, &token, "copyMessage", json!({ "chat_id": chat, "from_chat_id": chat, "message_id": hi }));
    assert!(cp["message_id"].is_string());
    let many = ok(&g, &token, "copyMessages", json!({ "chat_id": chat, "from_chat_id": chat, "message_ids": [hi, "nope"] }));
    assert_eq!(many.as_array().unwrap().len(), 1, "missing ones are skipped");

    // sendVenue, sendContact (an account, never a phone number).
    let ven = ok(&g, &token, "sendVenue", json!({ "chat_id": chat, "latitude": 37.5665, "longitude": 126.978, "title": "City Hall", "address": "Jung-gu, Seoul" }));
    assert_eq!((ven["venue"]["title"].as_str(), ven["venue"]["address"].as_str()), (Some("City Hall"), Some("Jung-gu, Seoul")));
    alice.set_username("alice_kit").unwrap();
    let c = ok(&g, &token, "sendContact", json!({ "chat_id": chat, "phone_number": "@alice_kit", "first_name": "Alice" }));
    assert_eq!(c["contact"]["user_id"], alice.account_id());
    assert_eq!(call(&g, &token, "sendContact", json!({ "chat_id": chat, "phone_number": "+15550100", "first_name": "X" })).0, 400);
}

/// The bot as an admin: chat info, members, title, description,
/// permissions, restrictions, promotion, invite links, topics, bans.
#[test]
fn chat_management() {
    let env = Env::new("chats");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let (bot, token, g) = env.bot(&alice, "admin_bot");
    let gid = alice.create_group().unwrap();
    bob.confirm_contact(alice.account_id()).unwrap();
    alice.invite(&gid, bob.account_id()).unwrap();
    alice.add_bot(&gid, "@admin_bot").unwrap();
    bob.sync(0).unwrap();
    let chat = hex::encode(&gid);
    let bot_member = alice.members(&gid).unwrap().into_iter().find(|m| m.bot.as_deref() == Some(bot.as_str())).unwrap().id;
    let rights: Vec<String> = ["change_info", "delete_messages", "ban_users", "invite_users", "pin_messages", "add_admins", "manage_topics"].iter().map(|s| s.to_string()).collect();
    alice.set_admin(&gid, &bot_member, &rights, None).unwrap();
    alice.send_text(&gid, "/start").unwrap();
    assert!(!updates(&g, &token, 3).is_empty());

    let c = ok(&g, &token, "getChat", json!({ "chat_id": chat }));
    assert_eq!(c["type"], "supergroup");
    assert_eq!(ok(&g, &token, "getChatMemberCount", json!({ "chat_id": chat })), json!(3));
    let admins = ok(&g, &token, "getChatAdministrators", json!({ "chat_id": chat }));
    assert!(admins.as_array().unwrap().iter().any(|a| a["status"] == "creator"));
    let bob_id = bob.member_id().to_hex();
    assert_eq!(ok(&g, &token, "getChatMember", json!({ "chat_id": chat, "user_id": bob_id }))["status"], "member");

    ok(&g, &token, "setChatTitle", json!({ "chat_id": chat, "title": "Book club" }));
    ok(&g, &token, "setChatDescription", json!({ "chat_id": chat, "description": "We read" }));
    alice.sync(1).unwrap();
    let st = alice.group_settings(&gid).unwrap();
    assert_eq!((st.name.as_deref(), st.about.as_deref()), (Some("Book club"), Some("We read")));

    ok(&g, &token, "setChatPermissions", json!({ "chat_id": chat, "permissions": { "can_send_polls": false } }));
    alice.sync(1).unwrap();
    assert!(alice.member_permissions_denied(&gid).unwrap().contains(&"send_polls".to_string()));
    ok(&g, &token, "restrictChatMember", json!({ "chat_id": chat, "user_id": bob_id, "permissions": { "can_send_photos": false } }));
    assert_eq!(ok(&g, &token, "getChatMember", json!({ "chat_id": chat, "user_id": bob_id }))["status"], "restricted");
    ok(&g, &token, "restrictChatMember", json!({ "chat_id": chat, "user_id": bob_id, "permissions": { "can_send_photos": true } }));
    ok(&g, &token, "promoteChatMember", json!({ "chat_id": chat, "user_id": bob_id, "can_pin_messages": true }));
    let m = ok(&g, &token, "getChatMember", json!({ "chat_id": chat, "user_id": bob_id }));
    assert_eq!((m["status"].as_str(), m["can_pin_messages"].as_bool()), (Some("administrator"), Some(true)));
    ok(&g, &token, "setChatAdministratorCustomTitle", json!({ "chat_id": chat, "user_id": bob_id, "custom_title": "Reader" }));
    assert_eq!(ok(&g, &token, "getChatMember", json!({ "chat_id": chat, "user_id": bob_id }))["custom_title"], "Reader");
    ok(&g, &token, "promoteChatMember", json!({ "chat_id": chat, "user_id": bob_id }));
    assert_eq!(ok(&g, &token, "getChatMember", json!({ "chat_id": chat, "user_id": bob_id }))["status"], "member");

    let link = ok(&g, &token, "createChatInviteLink", json!({ "chat_id": chat, "name": "Friends", "member_limit": 5 }));
    assert_eq!((link["name"].as_str(), link["member_limit"].as_u64()), (Some("Friends"), Some(5)));
    let revoked = ok(&g, &token, "revokeChatInviteLink", json!({ "chat_id": chat, "invite_link": link["invite_link"] }));
    assert_eq!(revoked["is_revoked"], true);
    assert!(ok(&g, &token, "exportChatInviteLink", json!({ "chat_id": chat })).is_string());

    // Alice first takes the bot's commits, then hers is in the current epoch.
    loop {
        alice.sync(1).unwrap();
        if matches!(alice.set_chat_feature(&gid, "chat.topics", true, None).unwrap(), tree_client::CommitOutcome::Accepted { .. }) {
            break;
        }
    }
    // The bot's device takes the commit on its next receive.
    let end = Instant::now() + Duration::from_secs(20);
    let t = loop {
        let (st, v) = call(&g, &token, "createForumTopic", json!({ "chat_id": chat, "name": "News" }));
        if st == 200 || Instant::now() > end {
            assert_eq!(st, 200, "{v}");
            break v["result"].clone();
        }
        std::thread::sleep(Duration::from_millis(500));
    };
    let tid = t["message_thread_id"].as_str().unwrap().to_string();
    until(&mut alice, "the topic", |e| matches!(e, Event::TopicChanged { .. }));
    assert!(alice.topics(&gid).unwrap().iter().any(|t| t.name == "News"));
    ok(&g, &token, "editForumTopic", json!({ "chat_id": chat, "message_thread_id": tid, "name": "Headlines" }));
    ok(&g, &token, "closeForumTopic", json!({ "chat_id": chat, "message_thread_id": tid }));
    std::thread::sleep(Duration::from_secs(1));
    alice.sync(1).unwrap();
    let topic = alice.topics(&gid).unwrap().into_iter().find(|t| t.id == tid).unwrap();
    assert_eq!((topic.name.as_str(), topic.closed), ("Headlines", true));

    ok(&g, &token, "banChatMember", json!({ "chat_id": chat, "user_id": bob_id }));
    let end = Instant::now() + Duration::from_secs(20);
    while alice.members(&gid).unwrap().len() != 2 && Instant::now() < end {
        alice.sync(1).unwrap();
    }
    assert_eq!(alice.members(&gid).unwrap().len(), 2, "bob was removed");
    assert_eq!(ok(&g, &token, "getChatMember", json!({ "chat_id": chat, "user_id": bob_id }))["status"], "left");
    assert_eq!(alice.banned(&gid).unwrap().len(), 1, "banned for good");
    ok(&g, &token, "unbanChatMember", json!({ "chat_id": chat, "user_id": bob_id }));
    let end = Instant::now() + Duration::from_secs(20);
    while !alice.banned(&gid).unwrap().is_empty() && Instant::now() < end {
        alice.sync(1).unwrap();
    }
    assert!(alice.banned(&gid).unwrap().is_empty());
}

/// A bot's sticker sets are Secretgram sticker packs: every change
/// publishes a new pack; the stickers send by their file_id.
#[test]
fn sticker_sets() {
    let env = Env::new("stickers");
    let mut alice = env.device("alice");
    let (bot, token, g) = env.bot(&alice, "pack_bot");
    let (_gid, chat) = dm(&mut alice, &bot, &g, &token);
    let me = alice.member_id().to_hex();
    let form = reqwest::blocking::multipart::Form::new()
        .text("user_id", me.clone())
        .text("name", "cats_by_pack_bot")
        .text("title", "Cats")
        .text("stickers", json!([{ "sticker": "attach://one", "format": "static", "emoji_list": ["😺"] }]).to_string())
        .part("one", reqwest::blocking::multipart::Part::bytes(png(512, 512)).file_name("one.png").mime_str("image/png").unwrap());
    let r: Value = reqwest::blocking::Client::new().post(format!("http://{}/bot{token}/createNewStickerSet", g.addr)).multipart(form).send().unwrap().json().unwrap();
    assert_eq!(r["result"], true, "{r}");
    assert_eq!(call(&g, &token, "createNewStickerSet", json!({ "user_id": me, "name": "cats", "title": "x", "stickers": [] })).0, 400, "the name ends in _by_<bot>");
    let (st, up) = upload(&g, &token, "uploadStickerFile", &[("user_id", &me), ("sticker_format", "static")], ("sticker", "two.png", "image/png", png(512, 512)));
    assert_eq!(st, 200, "{up}");
    ok(&g, &token, "addStickerToSet", json!({ "user_id": me, "name": "cats_by_pack_bot", "sticker": { "sticker": up["result"]["file_id"], "format": "static", "emoji_list": ["😸"] } }));
    let set = ok(&g, &token, "getStickerSet", json!({ "name": "cats_by_pack_bot" }));
    assert_eq!(set["stickers"].as_array().unwrap().len(), 2);
    assert!(set["link"].as_str().unwrap().len() > 10, "the pack link people install");
    let second = set["stickers"][1]["file_id"].as_str().unwrap().to_string();
    ok(&g, &token, "setStickerPositionInSet", json!({ "sticker": second, "position": 0 }));
    ok(&g, &token, "setStickerSetTitle", json!({ "name": "cats_by_pack_bot", "title": "More cats" }));
    let set = ok(&g, &token, "getStickerSet", json!({ "name": "cats_by_pack_bot" }));
    assert_eq!((set["title"].as_str(), set["stickers"][0]["emoji"].as_str()), (Some("More cats"), Some("😸")));
    let m = ok(&g, &token, "sendSticker", json!({ "chat_id": chat, "sticker": second }));
    assert_eq!(m["sticker"]["emoji"], "😸");
    until(&mut alice, "the sticker", |e| matches!(e, Event::Sticker { .. }));
    assert_eq!(call(&g, &token, "setStickerMaskPosition", json!({ "sticker": second })).0, 400);
    ok(&g, &token, "deleteStickerFromSet", json!({ "sticker": second }));
    assert_eq!(ok(&g, &token, "getStickerSet", json!({ "name": "cats_by_pack_bot" }))["stickers"].as_array().unwrap().len(), 1);
    ok(&g, &token, "deleteStickerSet", json!({ "name": "cats_by_pack_bot" }));
    assert_eq!(call(&g, &token, "getStickerSet", json!({ "name": "cats_by_pack_bot" })).0, 400);
}
