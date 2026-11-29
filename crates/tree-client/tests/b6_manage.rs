//! Group management, wave 6, through a real server: description, owner and
//! its transfer, removed users, allowed reactions, broadcast groups and
//! deleting a group for everyone.

mod common;

use common::Env;
use tree_client::{Error, Event, Session};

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

fn code(r: Result<impl std::fmt::Debug, Error>) -> String {
    match r {
        Err(Error::Feature(c)) => c,
        other => format!("{other:?}"),
    }
}

#[test]
fn description_owner_and_transfer() {
    let env = Env::new("b6owner");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    alice.set_group_about(&g, Some("주말마다 북한산")).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.group_settings(&g).unwrap().about.as_deref(), Some("주말마다 북한산"));
    assert!(bob.set_group_about(&g, Some("x")).is_err(), "admins only");
    assert!(alice.set_group_about(&g, Some(&"가".repeat(256))).is_err());

    // The creator owns it; another admin cannot hand it on.
    assert_eq!(alice.group_owner(&g).unwrap(), Some(alice.member_id()));
    alice.make_admin(&g, bob.member_id(), true).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(code(bob.transfer_ownership(&g, carol.member_id())), "NOT_OWNER");
    // The owner gives it to Carol, who becomes an admin.
    alice.transfer_ownership(&g, carol.member_id()).unwrap();
    for s in [&mut bob, &mut carol] {
        s.sync(0).unwrap();
    }
    assert_eq!(bob.group_owner(&g).unwrap(), Some(carol.member_id()));
    assert!(carol.group_settings(&g).unwrap().is_admin(&carol.member_id()));
    // The new owner cannot be removed by a ban.
    assert!(alice.ban(&g, carol.account_id()).is_err());
}

#[test]
fn removed_users_stay_out_until_unbanned() {
    let env = Env::new("b6ban");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    let carol_acc = carol.account_id().to_string();
    alice.ban(&g, &carol_acc).unwrap();
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    assert!(!alice.members(&g).unwrap().iter().any(|m| m.account.as_deref() == Some(carol_acc.as_str())), "Carol's devices are out");
    assert_eq!(alice.banned(&g).unwrap(), vec![carol_acc.clone()]);
    assert_eq!(code(alice.invite(&g, &carol_acc)), "BANNED");
    alice.unban(&g, &carol_acc).unwrap();
    assert!(alice.banned(&g).unwrap().is_empty());
    assert!(alice.invite(&g, &carol_acc).is_ok());
}

#[test]
fn allowed_reactions_and_broadcast() {
    let env = Env::new("b6react");
    let (mut alice, mut bob, _carol, g) = trio(&env);
    let m = alice.send_text(&g, "안녕").unwrap();
    alice.set_allowed_reactions(&g, Some(vec!["👍".into(), "🔥".into()])).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(code(bob.react(&g, &m, "❤️", false)), "LOCKED_BY_CHAT");
    bob.react(&g, &m, "👍", false).unwrap();
    assert!(alice.set_allowed_reactions(&g, Some(vec![])).is_err());

    // Broadcast: only admins send, for good.
    alice.make_broadcast(&g).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(code(bob.send_text(&g, "나도")), "NOT_ADMIN");
    alice.send_text(&g, "공지").unwrap();
    let mut s = alice.group_settings(&g).unwrap();
    s.broadcast = false;
    let _ = alice.change_group_settings(&g, &s);
    bob.sync(0).unwrap();
    assert!(bob.group_settings(&g).unwrap().broadcast, "a broadcast group cannot go back");
}

#[test]
fn delete_group_for_everyone() {
    let env = Env::new("b6dissolve");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    alice.make_admin(&g, bob.member_id(), true).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(code(bob.dissolve_group(&g)), "NOT_OWNER");
    alice.dissolve_group(&g).unwrap();
    assert!(alice.is_deleted_chat(&g).unwrap());
    let ev = carol.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, Event::Dissolved { .. })), "{ev:?}");
    assert!(carol.is_deleted_chat(&g).unwrap() && carol.is_dissolved(&g).unwrap());
    assert!(carol.chat_list().unwrap().iter().all(|c| c.group != g));
}
