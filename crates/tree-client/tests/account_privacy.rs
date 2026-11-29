//! Wave B4 (`account.rs`): the account's profile (names, bio, birthday),
//! privacy rules with "Always / Never Share With" exceptions, the default
//! auto-delete timer and recent searches, through a real server.

mod common;

use common::Env;
use tree_client::account::{Audience, Birthday, PrivacyKind, BIO_LIMIT};
use tree_client::{GroupStatus, MemberId, Session};

fn name_of(s: &mut Session, g: &[u8], m: MemberId) -> Option<String> {
    s.members(g).unwrap().into_iter().find(|x| x.id == m).and_then(|x| x.name)
}

fn sync_all(ss: &mut [&mut Session]) {
    for _ in 0..2 {
        for s in ss.iter_mut() {
            s.sync(0).unwrap();
        }
    }
}

/// alice and bob are contacts in `g`; `g2` is bob's chat with alice and
/// dave, a stranger to alice.
fn setup(env: &Env) -> (Session, Session, Session, Vec<u8>, Vec<u8>) {
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let mut dave = env.device("dave");
    bob.confirm_contact(alice.account_id()).unwrap();
    alice.confirm_contact(bob.account_id()).unwrap();
    dave.confirm_contact(bob.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    let g2 = bob.create_group().unwrap();
    bob.invite(&g2, alice.account_id()).unwrap();
    bob.invite(&g2, dave.account_id()).unwrap();
    sync_all(&mut [&mut alice, &mut dave, &mut bob]);
    (alice, bob, dave, g, g2)
}

#[test]
fn profile_name_bio_and_birthday_follow_their_rules() {
    let env = Env::new("b4profile");
    let (mut alice, mut bob, mut dave, g, g2) = setup(&env);
    let me = alice.member_id();

    // Before any edit the sign-up name is the first name.
    assert_eq!(alice.my_profile().unwrap().first, "alice");
    // Reference checks: first name required, bio 70 characters.
    assert!(alice.set_my_profile("  ", "", "", None).is_err());
    assert!(alice.set_my_profile("Alice", "", &"x".repeat(BIO_LIMIT + 1), None).is_err());
    assert!(alice.set_my_profile("Alice", "", "", Some(Birthday { d: 30, m: 2, y: None })).is_err());
    let bday = Birthday { d: 5, m: 3, y: Some(1990) };
    alice.set_my_profile("Alice", "Kim", "Hello there", Some(bday)).unwrap();
    assert_eq!(alice.name(), "Alice Kim");
    assert_eq!(alice.my_profile().unwrap().last, "Kim");

    sync_all(&mut [&mut alice, &mut bob, &mut dave]);
    assert_eq!(name_of(&mut bob, &g, me).as_deref(), Some("Alice Kim"));
    assert_eq!(name_of(&mut dave, &g2, me).as_deref(), Some("Alice Kim"));
    // Bio: Everybody (default). Birthday: My Contacts (default): bob's
    // chat with a stranger in it does not get it.
    let a = bob.member_about(&g, &me).unwrap().unwrap();
    assert_eq!((a.bio.as_deref(), a.bday), (Some("Hello there"), Some(bday)));
    let d = dave.member_about(&g2, &me).unwrap().unwrap();
    assert_eq!((d.bio.as_deref(), d.bday), (Some("Hello there"), None));
    assert_eq!(alice.privacy_rule(PrivacyKind::Birthday).unwrap().audience, Audience::Contacts);

    // Never share the bio with dave: g2 loses it, g keeps it.
    alice.set_privacy_rule(PrivacyKind::Bio, Audience::Everybody, vec![], vec![dave.account_id().to_string()]).unwrap();
    sync_all(&mut [&mut alice, &mut bob, &mut dave]);
    assert!(dave.member_about(&g2, &me).unwrap().is_none());
    assert_eq!(bob.member_about(&g, &me).unwrap().unwrap().bio.as_deref(), Some("Hello there"));

    // Birthday to everybody: dave gets it now.
    alice.set_privacy_rule(PrivacyKind::Birthday, Audience::Everybody, vec![], vec![]).unwrap();
    sync_all(&mut [&mut alice, &mut bob, &mut dave]);
    assert_eq!(dave.member_about(&g2, &me).unwrap().unwrap().bday, Some(bday));

    // Removing the bio and birthday tells the chats.
    alice.set_my_profile("Alice", "Kim", "", None).unwrap();
    sync_all(&mut [&mut alice, &mut bob, &mut dave]);
    assert!(bob.member_about(&g, &me).unwrap().is_none());
    assert!(dave.member_about(&g2, &me).unwrap().is_none());
    // An own member: the profile itself.
    alice.set_my_profile("Alice", "", "Me", None).unwrap();
    assert_eq!(alice.member_about(&g, &me).unwrap().unwrap().bio.as_deref(), Some("Me"));
    assert_eq!(alice.name(), "Alice");
}

#[test]
fn last_seen_and_photo_rules_take_exceptions() {
    let env = Env::new("b4seen");
    let (mut alice, mut bob, mut dave, g, g2) = setup(&env);
    let (ma, mb) = (alice.member_id(), bob.member_id());
    // Released by default: Nobody.
    assert_eq!(alice.privacy_rule(PrivacyKind::LastSeen).unwrap().audience, Audience::Nobody);
    let r = alice.set_privacy_rule(PrivacyKind::LastSeen, Audience::Contacts, vec![], vec![]).unwrap();
    assert_eq!(r.audience, Audience::Contacts);
    for s in [&mut bob, &mut dave] {
        s.apply_feature("user.last_seen", None).unwrap();
    }
    // My Contacts: bob sees it in g; the chat with stranger dave gets nothing.
    alice.announce_seen(&g).unwrap();
    alice.announce_seen(&g2).unwrap();
    sync_all(&mut [&mut bob, &mut dave]);
    assert!(bob.last_seen(&g, &ma).unwrap().is_some());
    assert!(dave.last_seen(&g2, &ma).unwrap().is_none());

    // Never share with bob: nothing to g, and (both ways) bob's last seen
    // is not shown to alice either.
    bob.announce_seen(&g).unwrap();
    alice.sync(0).unwrap();
    assert!(alice.last_seen(&g, &mb).unwrap().is_some());
    alice.set_privacy_rule(PrivacyKind::LastSeen, Audience::Contacts, vec![], vec![bob.account_id().to_string()]).unwrap();
    assert!(alice.last_seen(&g, &mb).unwrap().is_none());
    assert!(!alice.privacy_allows(PrivacyKind::LastSeen, bob.account_id()).unwrap());
    // Hide Read Time: no receipts in the 1:1 chat with bob (not allowed
    // now), and his are not kept either.
    alice.set_hide_read_time(true).unwrap();
    assert!(alice.hide_read_time().unwrap());
    let id = bob.send_text(&g, "read me").unwrap();
    alice.sync(0).unwrap();
    alice.mark_read(&g, &[id.clone()]).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.read_by(&g, &id).unwrap().is_empty());
    alice.set_hide_read_time(false).unwrap();
    alice.mark_read(&g, &[id.clone()]).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.read_by(&g, &id).unwrap(), vec![ma.to_hex()]);
    // Nobody with bob always: the feature stays applied and g gets it.
    let r = alice.set_privacy_rule(PrivacyKind::LastSeen, Audience::Nobody, vec![bob.account_id().to_string()], vec![]).unwrap();
    assert_eq!((r.audience, r.always.len(), r.never.len()), (Audience::Nobody, 1, 0));
    assert!(alice.privacy_allows(PrivacyKind::LastSeen, bob.account_id()).unwrap());
    assert!(!alice.privacy_allows(PrivacyKind::LastSeen, dave.account_id()).unwrap());
    // Nobody without exceptions releases the feature.
    alice.set_privacy_rule(PrivacyKind::LastSeen, Audience::Nobody, vec![], vec![]).unwrap();
    assert!(alice.feature("user.last_seen").unwrap().state != tree_core::features::State::Applied);

    // Photo: the rule writes user.profile_photo_visibility and honours
    // "never" per chat.
    let pic = b"\x89PNG\r\n\x1a\nalice b4".to_vec();
    alice.set_privacy_rule(PrivacyKind::Photo, Audience::Everybody, vec![], vec![dave.account_id().to_string()]).unwrap();
    assert_eq!(alice.feature("user.profile_photo_visibility").unwrap().option.as_deref(), Some("chats"));
    alice.set_profile_photo(&pic, "image/png").unwrap();
    sync_all(&mut [&mut alice, &mut bob, &mut dave]);
    assert_eq!(bob.member_photo(&g, &ma).unwrap().unwrap().bytes, pic);
    assert!(dave.member_photo(&g2, &ma).unwrap().is_none());
    // Forwarded messages never name the sender: only Nobody.
    assert!(alice.set_privacy_rule(PrivacyKind::Forwards, Audience::Everybody, vec![], vec![]).is_err());
}

#[test]
fn invite_exceptions_default_timer_and_recent_searches() {
    let env = Env::new("b4invite");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let carol = env.device("carol");
    bob.confirm_contact(alice.account_id()).unwrap();
    alice.confirm_contact(bob.account_id()).unwrap();
    // A group (not a 1:1 chat, which is never a group add): carol first.
    let group = |alice: &mut Session| {
        let g = alice.create_group().unwrap();
        alice.invite(&g, carol.account_id()).unwrap();
        g
    };
    // Invites: My Contacts (default) with alice never allowed.
    assert_eq!(bob.privacy_rule(PrivacyKind::Invites).unwrap().audience, Audience::Contacts);
    bob.set_privacy_rule(PrivacyKind::Invites, Audience::Contacts, vec![], vec![alice.account_id().to_string()]).unwrap();
    let g = alice.create_group().unwrap();
    let g1 = group(&mut alice);
    alice.invite(&g1, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.group_status(&g1).unwrap(), GroupStatus::Declined);
    // Everybody: she can again.
    bob.set_privacy_rule(PrivacyKind::Invites, Audience::Everybody, vec![], vec![]).unwrap();
    assert!(bob.feature("user.group_add").unwrap().state != tree_core::features::State::Applied);
    let g3 = group(&mut alice);
    alice.invite(&g3, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.group_status(&g3).unwrap(), GroupStatus::Accepted);
    // Nobody, but alice always: still accepted.
    bob.set_privacy_rule(PrivacyKind::Invites, Audience::Nobody, vec![alice.account_id().to_string()], vec![]).unwrap();
    let g4 = group(&mut alice);
    alice.invite(&g4, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.group_status(&g4).unwrap(), GroupStatus::Accepted);

    // Default auto-delete timer for new chats (AutoDeleteMessagesActivity).
    assert_eq!(alice.default_ttl().unwrap(), None);
    assert!(alice.set_default_ttl(Some(366 * 86400)).is_err());
    alice.set_default_ttl(Some(7 * 86400)).unwrap();
    assert_eq!(alice.default_ttl().unwrap(), Some(7 * 86400));
    assert!(alice.apply_default_ttl(&g).unwrap());
    let f = alice.chat_features(&g).unwrap().into_iter().find(|f| f.key == "chat.disappearing").unwrap();
    assert_eq!((f.state, f.option.as_deref()), (tree_core::features::State::Applied, Some("7d")));
    alice.set_default_ttl(Some(0)).unwrap();
    assert_eq!(alice.default_ttl().unwrap(), None);
    assert!(!alice.apply_default_ttl(&g1).unwrap());

    // Recent searches: newest first, no duplicates, clear one or all.
    alice.note_search_recent(&g).unwrap();
    alice.note_search_recent(&g1).unwrap();
    alice.note_search_recent(&g).unwrap();
    assert_eq!(alice.search_recent().unwrap(), vec![hex::encode(&g), hex::encode(&g1)]);
    alice.clear_search_recent(Some(&g)).unwrap();
    assert_eq!(alice.search_recent().unwrap(), vec![hex::encode(&g1)]);
    alice.clear_search_recent(None).unwrap();
    assert!(alice.search_recent().unwrap().is_empty());
}
