//! Ghost mode through a real server: no read receipts / typing / "seen"
//! sent while still receiving the others'; what others deleted or edited
//! kept on this device (`tree_ghost`). Every switch toggled both ways.

mod common;

use common::Env;
use tree_client::Event;

#[test]
fn ghost_mode() {
    let env = Env::new("ghost");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();

    // Bob reads in ghost mode: Alice gets no receipt, but Bob still sees hers.
    bob.apply_feature("user.ghost_no_read", None).unwrap();
    let id = alice.send_text(&g, "hello").unwrap();
    bob.sync(0).unwrap();
    bob.mark_read(&g, std::slice::from_ref(&id)).unwrap();
    assert_eq!(bob.unread(&g).unwrap(), 0, "read on his side");
    assert!(!alice.sync(0).unwrap().iter().any(|e| matches!(e, Event::Read { .. })), "no receipt sent");
    let mine = bob.send_text(&g, "hi").unwrap();
    alice.sync(0).unwrap();
    alice.mark_read(&g, std::slice::from_ref(&mine)).unwrap();
    assert!(bob.sync(0).unwrap().iter().any(|e| matches!(e, Event::Read { .. })), "but he sees hers");
    bob.release_feature("user.ghost_no_read").unwrap();
    let id2 = alice.send_text(&g, "again").unwrap();
    bob.sync(0).unwrap();
    bob.mark_read(&g, std::slice::from_ref(&id2)).unwrap();
    assert!(alice.sync(0).unwrap().iter().any(|e| matches!(e, Event::Read { .. })), "released: receipts again");

    // Typing.
    bob.apply_feature("user.ghost_no_typing", None).unwrap();
    bob.set_typing(&g, true).unwrap();
    assert!(!alice.sync(0).unwrap().iter().any(|e| matches!(e, Event::Typing { .. })));
    alice.set_typing(&g, true).unwrap();
    assert!(bob.sync(0).unwrap().iter().any(|e| matches!(e, Event::Typing { on: true, .. })), "he still sees hers");
    bob.release_feature("user.ghost_no_typing").unwrap();
    bob.set_typing(&g, true).unwrap();
    assert!(alice.sync(0).unwrap().iter().any(|e| matches!(e, Event::Typing { on: true, .. })));

    // Offline: Bob sees Alice's "seen", she never gets his.
    alice.apply_feature("user.last_seen", None).unwrap();
    bob.apply_feature("user.last_seen", None).unwrap();
    bob.apply_feature("user.ghost_offline", None).unwrap();
    bob.announce_seen(&g).unwrap();
    alice.announce_seen(&g).unwrap();
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(alice.last_seen(&g, &bob.member_id()).unwrap(), None, "hidden");
    assert!(bob.last_seen(&g, &alice.member_id()).unwrap().is_some(), "he sees hers");
    bob.release_feature("user.ghost_offline").unwrap();
    bob.announce_seen(&g).unwrap();
    alice.sync(0).unwrap();
    assert!(alice.last_seen(&g, &bob.member_id()).unwrap().is_some());

    // Keep deleted: off by default, nothing kept.
    let gone = alice.send_text(&g, "first secret").unwrap();
    bob.sync(0).unwrap();
    alice.delete_for_all(&g, &gone).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.ghost_copies(&g).unwrap().is_empty());
    // On: what Alice deletes stays on Bob's device; the message itself is still deleted.
    bob.apply_feature("user.ghost_keep_deleted", None).unwrap();
    let gone = alice.send_text(&g, "second secret").unwrap();
    bob.sync(0).unwrap();
    alice.delete_for_all(&g, &gone).unwrap();
    bob.sync(0).unwrap();
    let copies = bob.ghost_copies(&g).unwrap();
    assert_eq!(copies.len(), 1);
    assert_eq!((copies[0].id.as_str(), copies[0].kind.as_str(), copies[0].text.as_deref()), (gone.as_str(), "deleted", Some("second secret")));
    assert!(bob.history(&g, 50).unwrap().iter().any(|m| m.id == gone && m.deleted && m.text.is_none()));
    // Bob's own deletes are not kept.
    let own = bob.send_text(&g, "mine").unwrap();
    bob.delete_for_all(&g, &own).unwrap();
    assert_eq!(bob.ghost_copies(&g).unwrap().len(), 1);

    // Keep edits: the text before each edit.
    bob.apply_feature("user.ghost_keep_edits", None).unwrap();
    let e = alice.send_text(&g, "v1").unwrap();
    bob.sync(0).unwrap();
    alice.edit(&g, &e, "v2").unwrap();
    alice.edit(&g, &e, "v3").unwrap();
    bob.sync(0).unwrap();
    let edits: Vec<_> = bob.ghost_copies(&g).unwrap().into_iter().filter(|c| c.kind == "edit").map(|c| c.text.unwrap()).collect();
    assert_eq!(edits, vec!["v1", "v2"]);
    bob.release_feature("user.ghost_keep_edits").unwrap();
    alice.edit(&g, &e, "v4").unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.ghost_copies(&g).unwrap().iter().filter(|c| c.kind == "edit").count(), 2, "released: no more kept");

    // Clearing forgets them.
    assert_eq!(bob.ghost_clear(Some(&g)).unwrap(), 3);
    assert!(bob.ghost_copies(&g).unwrap().is_empty());
}
