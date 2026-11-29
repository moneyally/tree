//! Formatted texts through a real server: entities sent and received,
//! checked on both sides, kept on edit and forward, dropped where the chat
//! released formatting; older markup messages still read as markup.

mod common;

use common::Env;
use tree_client::entities::{self, Entity, Kind};
use tree_client::organize::message_meta;
use tree_client::{Error, Event, Session, TextOptions};

fn pair(env: &Env) -> (Session, Session, Vec<u8>) {
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();
    (alice, bob, g)
}

fn stored(s: &Session, g: &[u8], id: &str) -> tree_client::StoredMessage {
    s.history(g, 200).unwrap().into_iter().find(|m| m.id == id).expect("message")
}

fn e(kind: Kind, offset: u32, length: u32) -> Entity {
    Entity::new(kind, offset, length)
}

fn rich() -> (String, Vec<Entity>) {
    // "Hi 😀 bold link\ncode\nquoted" — the emoji is two UTF-16 units.
    let text = "Hi 😀 bold link\nfn main() {}\nquoted line".to_string();
    let ents = vec![
        e(Kind::Bold, 6, 4),
        e(Kind::Italic, 6, 4),
        Entity { url: Some("https://example.com/a".into()), ..e(Kind::TextLink, 11, 4) },
        Entity { language: Some("rust".into()), ..e(Kind::Pre, 16, 12) },
        e(Kind::ExpandableBlockquote, 29, 11),
        e(Kind::Spoiler, 29, 6),
        Entity { unix_time: Some(1_767_225_600), date_time_format: Some("wDT".into()), ..e(Kind::DateTime, 0, 2) },
    ];
    assert_eq!(entities::utf16_len(&text), 40);
    (text, ents)
}

#[test]
fn entities_go_end_to_end_and_survive_edits_and_forwards() {
    let env = Env::new("fmt-e2e");
    let (mut alice, mut bob, g) = pair(&env);
    let (text, ents) = rich();
    let id = alice.send_text_with(&g, &text, &TextOptions { entities: ents.clone(), ..Default::default() }).unwrap();
    let mut want = ents.clone();
    entities::sort(&mut want);
    assert_eq!(entities::stored(&stored(&alice, &g, &id)), want, "kept on the sender's device");

    let ev = bob.sync(0).unwrap();
    let got = ev.iter().find_map(|ev| match ev {
        Event::Text { id: i, text: t, entities, formatted, .. } if *i == id => Some((t.clone(), entities.clone(), *formatted)),
        _ => None,
    });
    assert_eq!(got, Some((text.clone(), want.clone(), false)), "the text has no markup; formatting is the entities");
    let m = stored(&bob, &g, &id);
    assert_eq!(entities::stored(&m), want);
    assert!(!message_meta(&m).formatted);

    // Editing keeps formatting: the new text's entities replace the old ones.
    let new_ents = vec![e(Kind::Underline, 0, 3), e(Kind::Strikethrough, 4, 3)];
    alice.edit_with(&g, &id, "new old", &new_ents).unwrap();
    bob.sync(0).unwrap();
    let m = stored(&bob, &g, &id);
    assert_eq!((m.text.as_deref(), entities::stored(&m)), (Some("new old"), new_ents.clone()));
    assert_eq!(entities::stored(&stored(&alice, &g, &id)), new_ents);
    // An edit without entities makes it plain.
    alice.edit(&g, &id, "plain now").unwrap();
    bob.sync(0).unwrap();
    assert!(entities::stored(&stored(&bob, &g, &id)).is_empty());
    alice.edit_with(&g, &id, "new old", &new_ents).unwrap();
    bob.sync(0).unwrap();

    // Forwarding carries the formatting.
    let g2 = bob.create_group().unwrap();
    let fwd = bob.forward(&g, &id, &g2).unwrap();
    assert_eq!(entities::stored(&stored(&bob, &g2, &fwd)), new_ents);
}

#[test]
fn bad_entities_are_refused_by_the_sender() {
    let env = Env::new("fmt-bad");
    let (mut alice, _bob, g) = pair(&env);
    let bad = [
        vec![e(Kind::Bold, 0, 99)],
        vec![e(Kind::Bold, 0, 3), e(Kind::Italic, 2, 3)],
        vec![e(Kind::Pre, 0, 5), e(Kind::Bold, 0, 2)],
        vec![e(Kind::Blockquote, 0, 5), e(Kind::Blockquote, 0, 2)],
        vec![Entity { url: Some("javascript:x".into()), ..e(Kind::TextLink, 0, 2) }],
        vec![e(Kind::DateTime, 0, 2)],
        vec![e(Kind::Unknown, 0, 2)],
    ];
    for ents in bad {
        let r = alice.send_text_with(&g, "hello", &TextOptions { entities: ents.clone(), ..Default::default() });
        assert!(matches!(r, Err(Error::Usage(_))), "{ents:?}: {r:?}");
    }
    let id = alice.send_text(&g, "hello").unwrap();
    assert!(alice.edit_with(&g, &id, "hi", &[e(Kind::Bold, 0, 5)]).is_err());
}

#[test]
fn released_formatting_drops_entities_and_old_markup_still_reads() {
    let env = Env::new("fmt-compat");
    let (mut alice, mut bob, g) = pair(&env);
    // An older app's markup message: `fmt`, no entities.
    let old = alice.send_text_with(&g, "**bold** _it_", &TextOptions { formatted: true, ..Default::default() }).unwrap();
    bob.sync(0).unwrap();
    let m = stored(&bob, &g, &old);
    assert!(message_meta(&m).formatted && entities::stored(&m).is_empty());
    // Old stored data without `ents` reads as no entities.
    let legacy: tree_client::Payload = serde_json::from_str(r#"{"t":"text","id":"01","text":"x","fmt":true}"#).unwrap();
    assert!(matches!(legacy, tree_client::Payload::Text { ref ents, fmt: true, .. } if ents.is_empty()));
    let legacy_edit: tree_client::Payload = serde_json::from_str(r#"{"t":"edit","id":"01","text":"x"}"#).unwrap();
    assert!(matches!(legacy_edit, tree_client::Payload::Edit { ref ents, .. } if ents.is_empty()));

    // Released: the sender sends plain text; nothing is refused.
    alice.set_chat_feature(&g, "chat.formatting", false, None).unwrap();
    bob.sync(0).unwrap();
    let id = alice.send_text_with(&g, "hello", &TextOptions { entities: vec![e(Kind::Bold, 0, 5)], ..Default::default() }).unwrap();
    assert!(entities::stored(&stored(&alice, &g, &id)).is_empty());
    bob.sync(0).unwrap();
    assert!(entities::stored(&stored(&bob, &g, &id)).is_empty());
}

#[test]
fn captions_carry_entities() {
    let env = Env::new("fmt-caption");
    let (mut alice, mut bob, g) = pair(&env);
    let o = tree_client::SendOptions {
        caption: Some("a nice photo".into()),
        caption_entities: vec![e(Kind::Bold, 2, 4), e(Kind::Spoiler, 7, 5)],
        ..Default::default()
    };
    alice.send_media(&g, tree_client::Source::Bytes(b"not really a picture"), "p.jpg", "image/jpeg", &o).unwrap();
    let ev = bob.sync(0).unwrap();
    let f = ev.iter().find_map(|ev| match ev {
        Event::File { file, .. } => Some(file.clone()),
        _ => None,
    });
    let f = f.expect("file");
    assert_eq!(f.cents, vec![e(Kind::Bold, 2, 4), e(Kind::Spoiler, 7, 5)]);
    // Entities outside the caption are refused.
    let bad = tree_client::SendOptions { caption: Some("hi".into()), caption_entities: vec![e(Kind::Bold, 0, 9)], ..Default::default() };
    assert!(alice.send_media(&g, tree_client::Source::Bytes(b"x"), "p.jpg", "image/jpeg", &bad).is_err());
}
