//! Mini apps end to end (docs/BOTFATHER_SPEC.md 3, 7): a real server, a
//! person's device and a bot's gateway. initData signed by the server's own
//! Ed25519 key and checked the way a bot's server checks it; query ids bound
//! to the launch and answered once; answerWebAppQuery sealed to the
//! launching device and sent by it through MLS "via @bot"; sendData;
//! prepared messages and buttons; CloudStorage, DeviceStorage and
//! SecureStorage; emoji status and write access; join request queries.

use std::path::PathBuf;
use std::time::{Duration, Instant};

use serde_json::{json, Value};
use tree_bot_gateway::{Config, Gateway};
use tree_client::webapp::{LaunchRequest, WebAppMsg};
use tree_client::{Event, Session};

const POW: u32 = 8;

struct Env {
    dir: PathBuf,
    url: String,
    _rt: tokio::runtime::Runtime,
}

impl Env {
    fn new(tag: &str) -> Self {
        let dir = std::env::temp_dir().join(format!("tree-webapp-{tag}-{}", std::process::id()));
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

/// Updates until one matches (20 s at most).
fn update(g: &Gateway, token: &str, what: &str, f: impl Fn(&Value) -> bool) -> Value {
    let mut offset = 0u64;
    let end = Instant::now() + Duration::from_secs(20);
    while Instant::now() < end {
        let (st, v) = call(g, token, "getUpdates", json!({ "offset": offset, "timeout": 1 }));
        assert_eq!(st, 200, "{v}");
        for u in v["result"].as_array().unwrap() {
            offset = u["update_id"].as_u64().unwrap() + 1;
            if f(u) {
                call(g, token, "getUpdates", json!({ "offset": offset }));
                return u.clone();
            }
        }
    }
    panic!("no update: {what}");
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

fn launch(s: &mut Session, bot: &str, kind: &str, group: Option<&[u8]>) -> tree_client::webapp::WebAppLaunch {
    s.webapp_launch(&LaunchRequest {
        bot: bot.into(),
        kind: kind.into(),
        group: group.map(<[u8]>::to_vec),
        start_param: None,
        first_name: "Alice".into(),
        last_name: None,
        username: Some("alice_not_registered".into()),
        language_code: Some("ko".into()),
        join_query: None,
    })
    .unwrap()
}

#[test]
fn mini_apps_end_to_end() {
    let env = Env::new("e2e");
    let mut alice = env.device("alice");
    let (b, token) = alice.create_bot("shop_bot", POW).unwrap();
    let bot = b.info.account.clone();
    let bs = Session::create_bot_device(&env.dir.join("bot.db").display().to_string(), "gw", &env.url, &token).unwrap();
    let g = Gateway::start(bs, Config { listen: "127.0.0.1:0".parse().unwrap(), poll_secs: 1, settings_every: Duration::from_secs(1), ..Config::default() }).unwrap();
    let gid = alice.create_group().unwrap();
    alice.add_bot(&gid, &bot).unwrap();
    alice.send_text(&gid, "/start").unwrap();
    update(&g, &token, "the first message", |u| u["message"]["text"] == "/start");

    // initData: the server's key signs it; a bot's server checks it with the
    // public key (third-party validation), never with the token.
    let key: [u8; 32] = alice.webapp_public_key().unwrap();
    let l = launch(&mut alice, &bot, "inline_button", Some(&gid));
    let q = l.query_id.clone().expect("an inline button launch has a query_id");
    let f = tree_server::webapp::verify_init_data(&l.init_data, &bot, &key).expect("signature checks");
    let user: Value = serde_json::from_str(&f["user"]).unwrap();
    assert_eq!(user["id"], json!(alice.account_id()));
    assert_eq!(user["first_name"], json!("Alice"));
    assert!(user.get("username").is_none(), "a username that is not this account's is not signed");
    assert_eq!(f["query_id"], q);
    assert_eq!(f["chat_type"], "private");
    assert_eq!(f.get("chat_instance"), l.chat_instance.as_ref());
    assert!(!f.contains_key("hash"), "no token HMAC");
    assert!(tree_server::webapp::verify_init_data(&l.init_data, "another_bot", &key).is_none(), "bound to the bot");
    assert!(tree_server::webapp::verify_init_data(&l.init_data.replace("Alice", "Mallory"), &bot, &key).is_none(), "tampered");

    // answerWebAppQuery: once; the person's device sends it, "via @shop_bot".
    let article = json!({ "type": "article", "id": "1", "title": "Order", "input_message_content": { "message_text": "Ordered 2 coffees" } });
    assert_eq!(ok(&g, &token, "answerWebAppQuery", json!({ "web_app_query_id": q, "result": article })), json!({}));
    assert_eq!(call(&g, &token, "answerWebAppQuery", json!({ "web_app_query_id": q, "result": article })).0, 400, "answered once");
    assert_eq!(call(&g, &token, "answerWebAppQuery", json!({ "web_app_query_id": "nope", "result": article })).0, 400);
    let answers = alice.webapp_answers().unwrap();
    assert_eq!(answers.len(), 1);
    assert_eq!((answers[0].query_id.as_str(), answers[0].group.as_deref()), (q.as_str(), Some(gid.as_slice())));
    let mid = alice.webapp_send_result(&gid, &bot, &answers[0].result).unwrap();
    assert_eq!(alice.message_via(&gid, &mid).unwrap().as_deref(), Some(bot.as_str()), "marked via the bot (bot_kit BotExtra.via)");
    assert!(alice.webapp_answers().unwrap().is_empty(), "handed out once");
    update(&g, &token, "the via message", |u| u["message"]["text"] == "Ordered 2 coffees");

    // sendData from a keyboard button's mini app: web_app_data.
    let kl = launch(&mut alice, &bot, "keyboard", Some(&gid));
    assert!(kl.query_id.is_none() && !kl.init_data.contains("query_id"));
    alice.webapp_send_data(&gid, &bot, "{\"size\":\"L\"}", "Order").unwrap();
    let u = update(&g, &token, "web_app_data", |u| u["message"]["web_app_data"].is_object());
    assert_eq!(u["message"]["web_app_data"], json!({ "data": "{\"size\":\"L\"}", "button_text": "Order" }));
    assert!(alice.webapp_send_data(&gid, &bot, &"x".repeat(4097), "Order").is_err());

    // requestChat result: users_shared.
    let shared = tree_client::bot_kit::SharedUser { account: "BBBBBBBBBBBBBBBBBBBBBB".into(), name: Some("Bo".into()), username: None };
    alice.webapp_send_shared(&gid, &bot, "btn1", 7, vec![shared], None).unwrap();
    let u = update(&g, &token, "users_shared", |u| u["message"]["users_shared"].is_object());
    assert_eq!(u["message"]["users_shared"]["request_id"], json!(7));

    // Prepared messages (sealed to the latest launch) and buttons.
    let pm = ok(&g, &token, "savePreparedInlineMessage", json!({ "user_id": alice.account_id(), "result": article, "allow_user_chats": true }));
    let (r, allow) = alice.webapp_prepared(&bot, pm["id"].as_str().unwrap()).unwrap();
    assert_eq!((r["id"].clone(), allow["allow_user_chats"].clone(), allow["allow_group_chats"].clone()), (json!("1"), json!(true), json!(false)));
    assert!(pm["expiration_date"].as_i64().unwrap() > 0);
    assert_eq!(call(&g, &token, "savePreparedInlineMessage", json!({ "user_id": alice.account_id(), "result": { "type": "article", "id": "2" } })).0, 400, "nothing to send");
    let pb = ok(&g, &token, "savePreparedKeyboardButton", json!({ "user_id": alice.account_id(), "button": { "text": "Pick", "request_users": { "request_id": 3 } } }));
    assert_eq!(alice.webapp_button(&bot, pb["id"].as_str().unwrap()).unwrap()["request_users"]["request_id"], json!(3));
    assert_eq!(call(&g, &token, "savePreparedKeyboardButton", json!({ "user_id": alice.account_id(), "button": { "text": "x" } })).0, 400);

    // CloudStorage: per bot, opaque on the server.
    alice.webapp_cloud_set(&bot, "theme", "dark").unwrap();
    alice.webapp_cloud_set(&bot, "cart", "2").unwrap();
    assert_eq!(alice.webapp_cloud_get(&bot, &["theme".into(), "none".into()]).unwrap(), vec!["dark".to_string(), String::new()]);
    assert_eq!(alice.webapp_cloud_keys(&bot).unwrap(), vec!["cart".to_string(), "theme".to_string()]);
    alice.webapp_cloud_remove(&bot, &["cart".into()]).unwrap();
    assert_eq!(alice.webapp_cloud_keys(&bot).unwrap(), vec!["theme".to_string()]);
    assert!(alice.webapp_cloud_set(&bot, "bad key", "x").is_err());
    let db = std::fs::read(env.dir.join("server.db")).unwrap();
    assert!(!db.windows(5).any(|w| w == b"theme"), "the server keeps no plaintext key");

    // DeviceStorage / SecureStorage on this device, per bot; 10 secure keys.
    alice.webapp_local_set(false, &bot, "k", Some("v")).unwrap();
    assert_eq!(alice.webapp_local_get(false, &bot, "k").unwrap().as_deref(), Some("v"));
    assert_eq!(alice.webapp_local_get(false, "another", "k").unwrap(), None);
    for i in 0..10 {
        alice.webapp_local_set(true, &bot, &format!("s{i}"), Some("x")).unwrap();
    }
    assert!(alice.webapp_local_set(true, &bot, "s10", Some("x")).unwrap_err().to_string().contains("QUOTA_EXCEEDED"));
    alice.webapp_local_clear(true, &bot).unwrap();
    assert_eq!(alice.webapp_local_get(true, &bot, "s0").unwrap(), None);

    // setUserEmojiStatus only after requestEmojiStatusAccess allowed.
    assert_eq!(call(&g, &token, "setUserEmojiStatus", json!({ "user_id": alice.account_id(), "emoji_status_custom_emoji_id": "5" })).0, 400);
    assert_eq!(alice.webapp_access(&bot, None, Some(true)).unwrap(), (false, true));
    ok(&g, &token, "setUserEmojiStatus", json!({ "user_id": alice.account_id(), "emoji_status_custom_emoji_id": "5", "emoji_status_expiration_date": 0 }));
    let e = until(&mut alice, "emoji status", |e| matches!(e, Event::WebApp { .. }));
    assert!(matches!(e, Event::WebApp { msg: WebAppMsg::EmojiStatus { emoji: Some(ref x), .. }, .. } if x == "5"), "{e:?}");

    // requestWriteAccess: initData says so from then on.
    alice.webapp_access(&bot, Some(true), None).unwrap();
    let l2 = launch(&mut alice, &bot, "menu", Some(&gid));
    let f2 = tree_server::webapp::verify_init_data(&l2.init_data, &bot, &key).unwrap();
    assert_eq!(serde_json::from_str::<Value>(&f2["user"]).unwrap()["allows_write_to_pm"], json!(true));

    // A web_app inline button reaches the person's app.
    ok(&g, &token, "sendMessage", json!({ "chat_id": hex::encode(&gid), "text": "Open the shop", "reply_markup": { "inline_keyboard": [[{ "text": "Shop", "web_app": { "url": "https://shop.example.com/app" } }]] } }));
    let e = until(&mut alice, "the web_app button", |e| matches!(e, Event::Text { buttons, .. } if !buttons.is_empty()));
    let Event::Text { buttons, .. } = e else { unreachable!() };
    assert_eq!(buttons[0][0].web_app.as_deref(), Some("https://shop.example.com/app"));
    assert_eq!(call(&g, &token, "sendMessage", json!({ "chat_id": hex::encode(&gid), "text": "x", "reply_markup": { "inline_keyboard": [[{ "text": "S", "web_app": { "url": "http://plain.example/" } }]] } })).0, 400, "https only");

    // Join request queries: the bot registers one, shows a mini app, answers once.
    let mut bs = g.stop();
    let jq = bs.gateway_join_query(&gid, alice.account_id()).unwrap();
    bs.gateway_join_webapp(&jq, "https://guard.example.com/").unwrap();
    let reqs = alice.webapp_join_requests().unwrap();
    assert_eq!(reqs, vec![(jq.clone(), bot.clone(), hex::encode(&gid), "https://guard.example.com/".to_string())]);
    let jl = alice
        .webapp_launch(&LaunchRequest { bot: bot.clone(), kind: "join_request".into(), join_query: Some(jq.clone()), first_name: "Alice".into(), ..Default::default() })
        .unwrap();
    assert_eq!(tree_server::webapp::verify_init_data(&jl.init_data, &bot, &key).unwrap()["chat_join_request_query_id"], jq);
    bs.gateway_join_answer(&jq, "queue").unwrap();
    assert!(bs.gateway_join_answer(&jq, "approve").is_err(), "answered once");
    assert!(alice.webapp_join_requests().unwrap().is_empty());
    assert!(bs.gateway_join_query(&[0xab, 0x01], alice.account_id()).is_err(), "only a chat the bot is in");
}
