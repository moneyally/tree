//! A modified client sends entities that break the rules: the receiving
//! device keeps only the valid ones, and the message still arrives.

use super::*;
use crate::{Event, Payload, Session};

struct Server {
    dir: std::path::PathBuf,
    url: String,
    _rt: tokio::runtime::Runtime,
}

impl Server {
    fn new(tag: &str) -> Self {
        let dir = std::env::temp_dir().join(format!("tree-ents-{tag}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let cfg = tree_server::Config {
            database_url: format!("sqlite://{}/s.db", dir.display()),
            bind_addr: "127.0.0.1:0".parse().unwrap(),
            pow_bits: 8,
            attachment_dir: dir.join("att"),
            signup_burst: 1000.0,
            ..tree_server::Config::default()
        };
        let rt = tokio::runtime::Runtime::new().unwrap();
        let server = rt.block_on(tree_server::start(cfg)).unwrap();
        rt.block_on(tree_server::features::set_applied(&server.state.db, tree_server::features::NEW_ACCOUNT_LIMITS, false)).unwrap();
        let url = format!("http://{}", server.addr);
        std::mem::forget(server);
        Self { dir, url, _rt: rt }
    }

    fn device(&self, name: &str) -> Session {
        Session::create(&self.dir.join(format!("{name}.db")).display().to_string(), "pw", name, &self.url, 8).unwrap()
    }
}

impl Drop for Server {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.dir);
    }
}

#[test]
fn a_receiver_drops_entities_that_break_the_rules() {
    let srv = Server::new("recv");
    let mut alice = srv.device("alice");
    let mut mallory = srv.device("mallory");
    alice.confirm_contact(mallory.account_id()).unwrap();
    let g = mallory.create_group().unwrap();
    mallory.invite(&g, alice.account_id()).unwrap();
    alice.sync(0).unwrap();
    mallory.sync(0).unwrap();

    let id = crate::messages::new_id();
    let ents = vec![
        Entity::new(Kind::Bold, 0, 5),
        Entity::new(Kind::Italic, 3, 5),                                       // crosses the bold
        Entity::new(Kind::Code, 6, 500),                                       // past the end
        Entity { url: Some("javascript:alert(1)".into()), ..Entity::new(Kind::TextLink, 6, 5) }, // not a web link
        Entity { url: Some("https://ok.example".into()), ..Entity::new(Kind::TextLink, 6, 5) },
        Entity::new(Kind::Unknown, 0, 1),
    ];
    let p = Payload::Text { id: id.clone(), text: "hello world".into(), fmt: false, mentions: vec![], all: false, preview: None, silent: false, fwd: false, topic: None, re: None, kb: vec![], q: None, xr: None, ents, bx: None };
    mallory.send_payload(&g, &p).unwrap();
    let ev = alice.sync(0).unwrap();
    let want = vec![Entity::new(Kind::Bold, 0, 5), Entity { url: Some("https://ok.example".into()), ..Entity::new(Kind::TextLink, 6, 5) }];
    assert!(ev.iter().any(|e| matches!(e, Event::Text { id: i, entities, .. } if *i == id && *entities == want)), "{ev:?}");
    let m = alice.history(&g, 50).unwrap().into_iter().find(|m| m.id == id).unwrap();
    assert_eq!(stored(&m), want);

    // An edit with bad entities keeps its text, without them.
    let p = Payload::Edit { id: id.clone(), text: "hi".into(), ents: vec![Entity::new(Kind::Bold, 0, 9)], kb: None };
    mallory.send_payload(&g, &p).unwrap();
    alice.sync(0).unwrap();
    let m = alice.history(&g, 50).unwrap().into_iter().find(|m| m.id == id).unwrap();
    assert_eq!((m.text.as_deref(), stored(&m)), (Some("hi"), vec![]));
}
