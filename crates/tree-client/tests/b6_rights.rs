//! Wave 6b through a real server: admin rights (reference
//! ChatRightsEditActivity), member permissions and exceptions
//! (ChatUsersActivity), invite link editing, approval, uses and the revoked
//! list (LinkEditActivity, ManageLinksActivity), topics with icons, pins,
//! the General topic and deletion (TopicCreateFragment, TopicsFragment),
//! channel admins editing posts, anonymous admins.

mod common;

use common::Env;
use tree_client::{Error, Session};
use tree_core::group_rights::right;

fn trio(env: &Env) -> (Session, Session, Session, Vec<u8>) {
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let mut carol = env.device("carol");
    bob.confirm_contact(alice.account_id()).unwrap();
    carol.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    alice.invite(&g, carol.account_id()).unwrap();
    for s in [&mut bob, &mut carol, &mut alice] {
        s.sync(0).unwrap();
    }
    (alice, bob, carol, g)
}

fn sync(all: &mut [&mut Session]) {
    for s in all.iter_mut() {
        s.sync(0).unwrap();
    }
}

fn r(v: &[&str]) -> Vec<String> {
    v.iter().map(|s| s.to_string()).collect()
}

fn code<T: std::fmt::Debug>(x: Result<T, Error>) -> String {
    match x {
        Err(Error::Feature(c)) => c,
        other => format!("{other:?}"),
    }
}

#[test]
fn admin_rights_title_and_who_may_edit() {
    let env = Env::new("b6rights");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    // Bob: change info and add admins only, with a title.
    alice.set_admin(&g, &bob.member_id(), &r(&[right::CHANGE_INFO, right::ADD_ADMINS]), Some("편집장")).unwrap();
    sync(&mut [&mut bob, &mut carol]);
    let admins = carol.admins(&g).unwrap();
    let b = admins.iter().find(|a| a.member == bob.member_id()).unwrap();
    assert_eq!(b.title.as_deref(), Some("편집장"));
    assert_eq!(b.rights, r(&[right::CHANGE_INFO, right::ADD_ADMINS]));
    assert_eq!(b.by, Some(alice.member_id()));
    assert!(admins.iter().any(|a| a.member == alice.member_id() && a.owner));
    // Bob renames, but may not remove users or touch permissions.
    bob.set_group_about(&g, Some("새 설명")).unwrap();
    assert_eq!(code(bob.ban(&g, carol.account_id())), "NOT_ADMIN");
    assert!(bob.set_member_permissions(&g, &r(&[right::SEND_PHOTOS])).is_err());
    // He promotes Carol with what he holds, not more.
    assert!(bob.set_admin(&g, &carol.member_id(), &r(&[right::BAN_USERS]), None).is_err());
    assert_eq!(bob.default_admin_rights(&g).unwrap(), r(&[right::CHANGE_INFO]), "the reference default: without add admins");
    bob.set_admin(&g, &carol.member_id(), &r(&[right::CHANGE_INFO]), Some("기자")).unwrap();
    sync(&mut [&mut alice, &mut carol]);
    assert_eq!(alice.group_settings(&g).unwrap().admin_title(&carol.member_id()), Some("기자"));
    assert!(alice.group_settings(&g).unwrap().about.as_deref() == Some("새 설명"));
    // Carol (promoted by Bob) cannot edit Bob; Alice (owner) can dismiss Bob.
    assert_eq!(code(carol.dismiss_admin(&g, &bob.member_id())), "NOT_ADMIN");
    alice.dismiss_admin(&g, &bob.member_id()).unwrap();
    sync(&mut [&mut bob, &mut carol]);
    assert!(!carol.group_settings(&g).unwrap().is_admin(&bob.member_id()));
    // Nobody dismisses the owner; the owner may set its own title.
    assert!(carol.dismiss_admin(&g, &alice.member_id()).is_err());
    alice.set_admin(&g, &alice.member_id(), &[], Some("모임장")).unwrap();
    sync(&mut [&mut bob]);
    assert_eq!(bob.group_settings(&g).unwrap().admin_title(&alice.member_id()), Some("모임장"));
    // All agree on the settings.
    assert_eq!(alice.group_settings(&g).unwrap(), bob.group_settings(&g).unwrap());
}

#[test]
fn member_permissions_and_exceptions_hold_on_both_sides() {
    let env = Env::new("b6perms");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    // Members may not send photos; text is fine.
    alice.set_member_permissions(&g, &r(&[right::SEND_PHOTOS])).unwrap();
    sync(&mut [&mut bob, &mut carol]);
    assert_eq!(code(bob.send_file(&g, &[1u8; 300], "a.png", "image/png", false)), "RESTRICTED");
    bob.send_file(&g, &[1u8; 300], "a.txt", "text/plain", false).unwrap();
    bob.send_text(&g, "글은 돼요").unwrap();
    // Admins are not held back.
    alice.send_file(&g, &[2u8; 300], "b.png", "image/png", false).unwrap();
    // Carol gets an exception: no text, for an hour.
    let until = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_secs() as i64 + 3600;
    alice.set_exception(&g, &carol.member_id(), &r(&[right::SEND_PLAIN]), until).unwrap();
    sync(&mut [&mut bob, &mut carol]);
    assert_eq!(code(carol.send_text(&g, "안 돼요")), "RESTRICTED");
    assert_eq!(code(carol.send_text(&g, "https://example.org")), "RESTRICTED", "links need text");
    assert_eq!(bob.exceptions(&g).unwrap().len(), 1);
    // Exceptions only for members; lifting with an empty list.
    assert!(alice.set_exception(&g, &alice.member_id(), &r(&[right::SEND_PLAIN]), 0).is_err());
    alice.set_exception(&g, &carol.member_id(), &[], 0).unwrap();
    sync(&mut [&mut carol]);
    carol.send_text(&g, "다시 돼요").unwrap();
    sync(&mut [&mut alice]);
    let texts: Vec<String> = alice.history(&g, 50).unwrap().into_iter().filter_map(|m| m.text).collect();
    assert!(texts.contains(&"글은 돼요".to_string()) && texts.contains(&"다시 돼요".to_string()));
    // Members may change the info only while allowed.
    assert!(bob.set_group_about(&g, Some("멤버가 씀")).is_err(), "default: admins only");
    alice.set_member_permissions(&g, &[]).unwrap();
    sync(&mut [&mut bob, &mut carol]);
    bob.set_group_about(&g, Some("멤버가 씀")).unwrap();
    sync(&mut [&mut carol]);
    assert_eq!(carol.group_settings(&g).unwrap().about.as_deref(), Some("멤버가 씀"));
    // Members pin while allowed (Pin Messages on).
    let id = carol.send_text(&g, "고정할 글").unwrap();
    sync(&mut [&mut bob]);
    bob.pin_message(&g, &id, None).unwrap();
    // Add Users off: Bob may not add anymore.
    alice.sync(0).unwrap();
    alice.set_member_permissions(&g, &r(&[right::INVITE_USERS])).unwrap();
    sync(&mut [&mut bob]);
    assert!(!bob.may_add(&g).unwrap());
}

#[test]
fn invite_link_edit_approval_uses_and_revoked_list() {
    let env = Env::new("b6links");
    let mut alice = env.device("alice");
    let mut dan = env.device("dan");
    let mut eve = env.device("eve");
    let g = alice.create_group().unwrap();
    let link = alice.create_named_invite_link(&g, 86400, 10, Some("카톡")).unwrap();
    let (id, rec) = alice.invite_links(&g).unwrap().into_iter().next().unwrap();
    assert_eq!(rec.uses, 0);
    // Tighten to 5 uses and require approval; loosening is refused.
    assert!(alice.edit_invite_link(&g, &id, Some("카톡"), rec.expires_at, 11, false).is_err());
    alice.edit_invite_link(&g, &id, Some("카톡방"), rec.expires_at, 5, true).unwrap();
    dan.join_invite_link(&link).unwrap();
    alice.sync(0).unwrap();
    let reqs = alice.join_requests(&g).unwrap();
    assert_eq!(reqs.len(), 1, "per-link approval");
    assert_eq!(reqs[0].link.as_deref(), Some(id.as_str()));
    alice.approve_join(&g, dan.account_id()).unwrap();
    let rec = alice.invite_links(&g).unwrap().into_iter().find(|(h, _)| *h == id).unwrap().1;
    assert_eq!((rec.uses, rec.joined.len(), rec.name.as_deref()), (1, 1, Some("카톡방")));
    // Revoked: still listed, refuses joins, then deleted from the list.
    alice.revoke_invite_link(&g, &id).unwrap();
    assert!(alice.invite_links(&g).unwrap().iter().any(|(h, r)| *h == id && r.revoked));
    assert!(eve.join_invite_link(&link).is_err());
    alice.delete_revoked_links(&g).unwrap();
    assert!(alice.invite_links(&g).unwrap().is_empty());
    // The main link: made once, replaced on revoke.
    let (p1, _) = alice.primary_invite_link(&g).unwrap();
    assert_eq!(alice.primary_invite_link(&g).unwrap().0, p1);
    let (p2, _) = alice.replace_primary_invite_link(&g).unwrap();
    assert_ne!(p1, p2);
    dan.sync(0).unwrap();
}

#[test]
fn topics_icons_pins_general_and_delete() {
    let env = Env::new("b6topics");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    alice.set_chat_feature(&g, "chat.topics", true, None).unwrap();
    sync(&mut [&mut bob, &mut carol]);
    let t = alice.create_topic_with(&g, "일정", tree_client::topics::TOPIC_COLORS[2], Some("📅")).unwrap();
    let t2 = alice.create_topic(&g, "잡담").unwrap();
    alice.pin_topic(&g, &t2, true).unwrap();
    alice.hide_general_topic(&g, true).unwrap();
    sync(&mut [&mut bob]);
    let list = bob.topics(&g).unwrap();
    assert_eq!(list[0].id, t2, "pinned first");
    let cal = list.iter().find(|x| x.id == t).unwrap();
    assert_eq!((cal.color, cal.icon.as_deref()), (0xCB86DB, Some("📅")));
    assert!(bob.general_hidden(&g).unwrap());
    // Members may not pin; a bad colour is refused.
    assert!(bob.pin_topic(&g, &t, true).is_err());
    assert!(alice.create_topic_with(&g, "x", 0x123456, None).is_err());
    // Edit, then delete with its messages, for everyone.
    alice.edit_topic(&g, &t, "일정표", tree_client::topics::TOPIC_COLORS[0], None).unwrap();
    alice.send_text_with(&g, "토요일 9시", &tree_client::TextOptions { topic: Some(t.clone()), ..Default::default() }).unwrap();
    sync(&mut [&mut bob]);
    assert_eq!(bob.topics(&g).unwrap().iter().find(|x| x.id == t).unwrap().name, "일정표");
    assert_eq!(bob.topic_history(&g, Some(&t), 10).unwrap().len(), 1);
    alice.delete_topic(&g, &t).unwrap();
    sync(&mut [&mut bob]);
    assert!(!bob.topics(&g).unwrap().iter().any(|x| x.id == t));
    assert!(bob.topic_history(&g, Some(&t), 10).unwrap().is_empty());
}

#[test]
fn channel_admins_edit_posts_and_anonymous_admins() {
    let env = Env::new("b6chan");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let mut carol = env.device("carol");
    bob.confirm_contact(alice.account_id()).unwrap();
    carol.confirm_contact(alice.account_id()).unwrap();
    let c = alice.create_channel("소식").unwrap();
    alice.invite(&c, bob.account_id()).unwrap();
    alice.invite(&c, carol.account_id()).unwrap();
    sync(&mut [&mut bob, &mut carol, &mut alice]);
    // Bob may post and edit others' posts.
    alice.set_admin(&c, &bob.member_id(), &r(&[right::POST_MESSAGES, right::EDIT_MESSAGES]), None).unwrap();
    let post = alice.send_text(&c, "첫 소식").unwrap();
    sync(&mut [&mut bob, &mut carol]);
    bob.edit_post(&c, &post, "첫 소식 (고침)").unwrap();
    sync(&mut [&mut carol]);
    assert_eq!(carol.history(&c, 10).unwrap().iter().find(|m| m.id == post).unwrap().text.as_deref(), Some("첫 소식 (고침)"));
    // Without post_messages an admin does not post.
    alice.set_admin(&c, &bob.member_id(), &r(&[right::EDIT_MESSAGES]), None).unwrap();
    sync(&mut [&mut bob]);
    assert_eq!(code(bob.send_text(&c, "못 써요")), "NOT_ADMIN");

    // A group: an anonymous admin's messages show as the group's.
    let env2 = Env::new("b6anon");
    let (mut a2, mut b2, _c2, g) = trio(&env2);
    a2.set_admin(&g, &b2.member_id(), &r(&[right::CHANGE_INFO, right::ANONYMOUS]), None).unwrap();
    b2.sync(0).unwrap();
    let id = b2.send_text(&g, "익명 공지").unwrap();
    a2.sync(0).unwrap();
    let m = a2.history(&g, 20).unwrap().into_iter().find(|m| m.id == id).unwrap();
    assert_eq!(a2.author_shown(&g, &m).unwrap(), None);
}

#[test]
fn payload_rights_follow_the_reference_kinds() {
    use tree_client::rights::{has_link, payload_right};
    assert!(has_link("see https://x.org") && !has_link("그냥 글"));
    let p = tree_client::Payload::decode(br#"{"t":"text","id":"a","text":"hi"}"#).unwrap();
    assert_eq!(payload_right(&p), Some(right::SEND_PLAIN));
    let p = tree_client::Payload::decode(br#"{"t":"text","id":"a","text":"www.x.org"}"#).unwrap();
    assert_eq!(payload_right(&p), Some(right::EMBED_LINKS));
}

#[test]
fn group_photo_and_look_reach_every_member() {
    let env = Env::new("b6look");
    let (mut alice, mut bob, _carol, g) = trio(&env);
    alice.set_group_photo(&g, Some(&[7u8; 2000])).unwrap();
    let mut look = alice.group_look(&g).unwrap();
    look.name_color = Some(5);
    look.status_emoji = Some("⛰️".into());
    alice.set_group_look(&g, look).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.group_photo(&g).unwrap(), Some(vec![7u8; 2000]));
    let l = bob.group_look(&g).unwrap();
    assert_eq!((l.name_color, l.status_emoji.as_deref()), (Some(5), Some("⛰️")));
    // Members may not change it by default.
    assert!(bob.set_group_photo(&g, None).is_err());
    let mut bad = bob.group_look(&g).unwrap();
    bad.name_color = Some(99);
    assert!(alice.set_group_look(&g, bad).is_err());
}

#[test]
fn receivers_drop_what_a_modified_app_sends_against_permissions() {
    let env = Env::new("b6drop");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    alice.set_exception(&g, &bob.member_id(), &r(&[right::SEND_PLAIN]), 0).unwrap();
    alice.set_member_permissions(&g, &r(&[right::SEND_STICKERS])).unwrap();
    sync(&mut [&mut bob, &mut carol]);
    // Bob's modified app skips its own checks; every receiver drops it.
    let p = tree_client::Payload::decode(br#"{"t":"text","id":"0123456789abcdef0123456789abcdef","text":"forged"}"#).unwrap();
    bob.send_unchecked(&g, &p).unwrap();
    let ev = carol.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, tree_client::Event::Dropped { reason } if reason.contains("send_plain"))), "{ev:?}");
    assert!(!carol.history(&g, 20).unwrap().iter().any(|m| m.text.as_deref() == Some("forged")));
    // A forged settings commit by a member is refused by every device
    // (tree-core group_rights::authorize; see its unit tests for each right).
    let before = carol.group_settings(&g).unwrap();
    assert!(bob.set_member_permissions(&g, &[]).is_err());
    carol.sync(0).unwrap();
    assert_eq!(carol.group_settings(&g).unwrap(), before);
}
