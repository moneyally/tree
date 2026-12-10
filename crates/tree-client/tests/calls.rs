//! Voice and video calls with a real server (docs/PROTOCOL.md 8.18): ring,
//! accept, decline, busy, missed, hang up, the call lines and the call log,
//! the "Calls" and "Peer-to-Peer" privacy rules, answering on one of several
//! devices, group calls, SFrame keys and emoji from the MLS exporter, and
//! signalling that the server only ever sees encrypted.

mod common;

use common::Env;
use tree_client::account::{Audience, PrivacyKind};
use tree_client::calls::{CallLine, CallState};
use tree_client::{Event, LinkStatus, NewDevice, Session};

/// A 1:1 chat between two people who are contacts.
fn pair(env: &Env) -> (Session, Session, Vec<u8>) {
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    alice.confirm_contact(bob.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();
    (alice, bob, g)
}

fn line(s: &Session, g: &[u8], call: &str) -> Option<CallLine> {
    s.history(g, 100).unwrap().into_iter().find(|m| m.kind == "call" && m.id == format!("call-{call}")).map(|m| serde_json::from_slice(&m.data.unwrap()).unwrap())
}

fn signals(ev: &[Event]) -> Vec<(String, String)> {
    ev.iter()
        .filter_map(|e| match e {
            Event::CallSignal { kind, data, .. } => Some((kind.clone(), data.clone())),
            _ => None,
        })
        .collect()
}

#[test]
fn ring_accept_signal_and_hang_up() {
    let env = Env::new("calls-basic");
    let (mut alice, mut bob, g) = pair(&env);

    let c = alice.start_call(&g, false).unwrap();
    assert_eq!(c.state, CallState::Waiting);
    assert!(!c.conf);
    let ev = bob.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, Event::CallIncoming { video: false, .. })), "{ev:?}");
    let b = bob.active_call().unwrap().unwrap();
    assert_eq!((b.state, b.id.as_str(), b.outgoing), (CallState::Incoming, c.id.as_str(), false));
    alice.sync(0).unwrap();
    assert_eq!(alice.active_call().unwrap().unwrap().state, CallState::Ringing);

    // Both see the same four emoji and derive the same SFrame base key.
    let (ea, eb) = (alice.call_emoji(&c.id).unwrap(), bob.call_emoji(&c.id).unwrap());
    assert_eq!(ea.len(), 4);
    assert_eq!(ea, eb);
    let (ka, kb) = (alice.call_keys(&c.id).unwrap(), bob.call_keys(&c.id).unwrap());
    assert_eq!(*ka.base_key, *kb.base_key);
    assert_eq!(ka.base_key.len(), 32);
    assert_eq!(ka.epoch, kb.epoch);
    assert_ne!(ka.own_index, kb.own_index);
    assert_eq!(ka.members.len(), 2);

    bob.accept_call(&c.id).unwrap();
    let ev = alice.sync(0).unwrap();
    let by = ev
        .iter()
        .find_map(|e| match e {
            Event::CallAccepted { by, .. } => Some(*by),
            _ => None,
        })
        .expect("accepted");
    assert_eq!(by, bob.member_id());
    assert_eq!(alice.active_call().unwrap().unwrap().state, CallState::ExchangingKeys);

    // Offer, answer and candidates go end-to-end encrypted.
    let offer = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=secret-offer-marker\r\n";
    alice.call_signal(&c.id, &by, "offer", offer).unwrap();
    alice.call_signal(&c.id, &by, "ice", "candidate:1 1 udp 2130706431 192.0.2.7 5000 typ host").unwrap();
    // The server stores only ciphertext.
    assert!(env.sql_i64("SELECT COUNT(*) FROM blobs WHERE length(body) > length(?1)", "x") > 0, "the signals wait on the server");
    assert_eq!(env.sql_i64("SELECT COUNT(*) FROM blobs WHERE instr(body, CAST(?1 AS BLOB)) > 0", "secret-offer-marker"), 0);
    assert_eq!(env.sql_i64("SELECT COUNT(*) FROM blobs WHERE instr(body, CAST(?1 AS BLOB)) > 0", "192.0.2.7"), 0);
    let ev = bob.sync(0).unwrap();
    assert_eq!(signals(&ev), vec![("offer".to_string(), offer.to_string()), ("ice".into(), "candidate:1 1 udp 2130706431 192.0.2.7 5000 typ host".into())]);
    assert_eq!(bob.active_call().unwrap().unwrap().state, CallState::Connecting);
    bob.call_signal(&c.id, &alice.member_id(), "answer", "v=0\r\ns=answer\r\n").unwrap();
    let ev = alice.sync(0).unwrap();
    assert_eq!(signals(&ev)[0].0, "answer");

    // A signal for someone else is not delivered.
    alice.call_signal(&c.id, &alice.member_id(), "ice", "x").unwrap();
    assert!(signals(&bob.sync(0).unwrap()).is_empty());

    // Media up; mic state shows on the other side.
    alice.call_connected(&c.id).unwrap();
    bob.call_connected(&c.id).unwrap();
    assert_eq!(alice.active_call().unwrap().unwrap().state, CallState::Established);
    alice.set_call_media(&c.id, false, false, false).unwrap();
    bob.sync(0).unwrap();
    let p = bob.active_call().unwrap().unwrap().participants;
    assert!(!p[0].mic, "{p:?}");

    std::thread::sleep(std::time::Duration::from_millis(1100));
    bob.hangup_call(&c.id, false).unwrap();
    alice.sync(0).unwrap();
    for s in [&alice, &bob] {
        let a = s.active_call().unwrap().unwrap();
        assert_eq!(a.state, CallState::Ended);
        assert_eq!(a.reason.as_deref(), Some("hangup"));
        let l = line(s, &g, &c.id).expect("call line");
        assert_eq!(l.r, "hangup");
        assert!(l.d >= 1, "{l:?}");
    }
    // Words as the reference: alice "Outgoing Call", bob "Incoming Call".
    assert_eq!(tree_client::calls::line_kind(&line(&alice, &g, &c.id).unwrap(), true), "CallMessageOutgoing");
    assert_eq!(tree_client::calls::line_kind(&line(&bob, &g, &c.id).unwrap(), false), "CallMessageIncoming");
    alice.dismiss_call().unwrap();
    assert!(alice.active_call().unwrap().is_none());

    // The call log: one row each, outgoing for alice.
    let log = alice.call_log().unwrap();
    assert_eq!(log.len(), 1);
    assert!(log[0].outgoing && !log[0].missed);
    assert_eq!(log[0].account.as_deref(), Some(bob.account_id()));
    let blog = bob.call_log().unwrap();
    assert!(!blog[0].outgoing);

    // A second call in the same epoch gets other keys and emoji.
    bob.dismiss_call().unwrap();
    let c2 = alice.start_call(&g, true).unwrap();
    bob.sync(0).unwrap();
    assert_ne!(*alice.call_keys(&c2.id).unwrap().base_key, *ka.base_key);
    assert_eq!(alice.call_emoji(&c2.id).unwrap(), bob.call_emoji(&c2.id).unwrap());
    // Cancelled before an answer: "Cancelled Call" here, "Missed Call" there.
    alice.hangup_call(&c2.id, false).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(line(&alice, &g, &c2.id).unwrap().r, "missed");
    assert_eq!(tree_client::calls::line_kind(&line(&alice, &g, &c2.id).unwrap(), true), "CallMessageVideoOutgoingMissed");
    assert_eq!(tree_client::calls::line_kind(&line(&bob, &g, &c2.id).unwrap(), false), "CallMessageVideoIncomingMissed");
    let log = bob.call_log().unwrap();
    assert_eq!(log.len(), 2);
    assert!(log[0].missed && log[0].video);

    // Delete for everyone removes the lines on both sides.
    let items: Vec<(Vec<u8>, String)> = alice.call_log().unwrap().iter().flat_map(|r| r.calls.iter().map(|i| (i.group.clone(), i.msg.clone()))).collect();
    alice.delete_calls(&items, true).unwrap();
    assert!(alice.call_log().unwrap().is_empty());
    let ev = bob.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, Event::CallLogChanged)));
    assert!(bob.call_log().unwrap().is_empty());
}

#[test]
fn decline_busy_and_privacy() {
    let env = Env::new("calls-decline");
    let (mut alice, mut bob, g) = pair(&env);

    // Declined: "Line busy" for the caller, "Declined Call" for the callee.
    let c = alice.start_call(&g, false).unwrap();
    bob.sync(0).unwrap();
    bob.decline_call(&c.id).unwrap();
    alice.sync(0).unwrap();
    assert_eq!(alice.active_call().unwrap().unwrap().state, CallState::Busy);
    assert_eq!(tree_client::calls::line_kind(&line(&bob, &g, &c.id).unwrap(), false), "CallMessageIncomingDeclined");
    assert_eq!(tree_client::calls::line_kind(&line(&alice, &g, &c.id).unwrap(), true), "CallMessageOutgoing");
    alice.dismiss_call().unwrap();
    bob.dismiss_call().unwrap();

    // Busy: bob is in a call with carol when alice rings.
    let mut carol = env.device("carol");
    bob.confirm_contact(carol.account_id()).unwrap();
    let g2 = carol.create_group().unwrap();
    carol.invite(&g2, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    let cc = carol.start_call(&g2, false).unwrap();
    bob.sync(0).unwrap();
    bob.accept_call(&cc.id).unwrap();
    // Starting another call while one goes on is refused.
    assert!(format!("{:?}", bob.start_call(&g, false).unwrap_err()).contains("CALL_IN_PROGRESS"));
    let c = alice.start_call(&g, false).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.active_call().unwrap().unwrap().id, cc.id, "the running call stays");
    alice.sync(0).unwrap();
    assert_eq!(alice.active_call().unwrap().unwrap().state, CallState::Busy);
    assert_eq!(line(&bob, &g, &c.id).unwrap().r, "busy");
    bob.hangup_call(&cc.id, false).unwrap();
    carol.sync(0).unwrap();
    alice.dismiss_call().unwrap();
    bob.dismiss_call().unwrap();

    // "Who can call me?" Nobody: the call fails without ringing.
    bob.set_privacy_rule(PrivacyKind::Calls, Audience::Nobody, vec![], vec![]).unwrap();
    let c = alice.start_call(&g, false).unwrap();
    let ev = bob.sync(0).unwrap();
    assert!(!ev.iter().any(|e| matches!(e, Event::CallIncoming { .. })));
    assert!(bob.active_call().unwrap().is_none());
    alice.sync(0).unwrap();
    let a = alice.active_call().unwrap().unwrap();
    assert_eq!((a.state, a.reason.as_deref()), (CallState::Failed, Some("privacy")));
    assert!(line(&alice, &g, &c.id).is_none() && line(&bob, &g, &c.id).is_none());
    alice.dismiss_call().unwrap();
    // ... unless alice is an exception.
    bob.set_privacy_rule(PrivacyKind::Calls, Audience::Nobody, vec![alice.account_id().to_string()], vec![]).unwrap();
    let c = alice.start_call(&g, false).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.active_call().unwrap().unwrap().id, c.id);

    // Peer-to-Peer: both sides must allow it; bob's rule says nobody.
    assert!(bob.active_call().unwrap().unwrap().p2p_theirs, "alice allows a contact");
    bob.set_privacy_rule(PrivacyKind::P2p, Audience::Nobody, vec![], vec![]).unwrap();
    bob.accept_call(&c.id).unwrap();
    alice.sync(0).unwrap();
    let (a, b) = (alice.active_call().unwrap().unwrap(), bob.active_call().unwrap().unwrap());
    assert!(a.p2p_mine && !a.p2p_theirs && !a.p2p());
    assert!(!b.p2p());
}

fn code(s: &LinkStatus) -> String {
    match s {
        LinkStatus::Code { code } | LinkStatus::Confirmed { code } => code.clone(),
        other => panic!("no code: {other:?}"),
    }
}

fn link(env: &Env, phone: &mut Session, name: &str) -> Session {
    let mut nd: NewDevice = Session::start_link_new_device(&env.profile(&format!("{name}-2")), "second pw", name, &env.url).unwrap();
    phone.scan_link(&nd.link()).unwrap();
    let a = nd.poll().unwrap();
    assert_eq!(code(&a), code(&phone.link_status().unwrap()));
    phone.confirm_link(true).unwrap();
    nd.confirm(true).unwrap();
    assert!(matches!(phone.link_status().unwrap(), LinkStatus::Linked { .. }));
    assert!(matches!(nd.poll().unwrap(), LinkStatus::Linked { .. }));
    let mut desk = nd.finish().unwrap();
    desk.sync(0).unwrap();
    phone.sync(0).unwrap();
    desk.sync(0).unwrap();
    desk
}

#[test]
fn answered_on_another_device() {
    let env = Env::new("calls-devices");
    let (mut alice, mut bob, g) = pair(&env);
    let mut bob2 = link(&env, &mut bob, "bob");
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    bob2.sync(0).unwrap();
    alice.sync(0).unwrap();

    let c = alice.start_call(&g, false).unwrap();
    assert!(bob.sync(0).unwrap().iter().any(|e| matches!(e, Event::CallIncoming { .. })));
    assert!(bob2.sync(0).unwrap().iter().any(|e| matches!(e, Event::CallIncoming { .. })));
    bob2.accept_call(&c.id).unwrap();
    bob.sync(0).unwrap();
    let b1 = bob.active_call().unwrap().unwrap();
    assert_eq!((b1.state, b1.reason.as_deref()), (CallState::Ended, Some("elsewhere")));
    alice.sync(0).unwrap();
    let a = alice.active_call().unwrap().unwrap();
    assert_eq!(a.peer_member.as_deref(), Some(bob2.member_id().to_hex().as_str()));
    alice.call_connected(&c.id).unwrap();
    alice.hangup_call(&c.id, false).unwrap();
    bob2.sync(0).unwrap();
    bob.sync(0).unwrap();
    // Both of bob's devices have the line.
    assert_eq!(line(&bob2, &g, &c.id).unwrap().r, "hangup");
    assert_eq!(line(&bob, &g, &c.id).unwrap().r, "hangup");
    // A call from bob's phone does not ring on bob's other device.
    bob.dismiss_call().unwrap();
    bob2.dismiss_call().unwrap();
    alice.dismiss_call().unwrap();
    let c = bob.start_call(&g, false).unwrap();
    assert!(!bob2.sync(0).unwrap().iter().any(|e| matches!(e, Event::CallIncoming { .. })));
    assert!(bob2.active_call().unwrap().is_none());
    assert!(alice.sync(0).unwrap().iter().any(|e| matches!(e, Event::CallIncoming { .. })));
    assert_eq!(alice.active_call().unwrap().unwrap().id, c.id);
}

#[test]
fn group_call_join_mute_and_end() {
    let env = Env::new("calls-group");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let mut carol = env.device("carol");
    for s in [&bob, &carol] {
        s.confirm_contact(alice.account_id()).unwrap();
    }
    let g = alice.create_group().unwrap();
    alice.set_group_name(&g, Some("Team".into())).unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    alice.invite(&g, carol.account_id()).unwrap();
    for _ in 0..2 {
        bob.sync(0).unwrap();
        carol.sync(0).unwrap();
        alice.sync(0).unwrap();
    }

    let c = alice.start_call(&g, false).unwrap();
    assert!(c.conf);
    assert_eq!(c.state, CallState::Established);
    let ev = bob.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, Event::GroupCallStarted { .. })), "{ev:?}");
    carol.sync(0).unwrap();
    assert_eq!(bob.group_call(&g).unwrap().unwrap().participants.len(), 1);

    // Bob joins: alice hears of him and tells him about herself.
    let b = bob.join_group_call(&g, false).unwrap();
    assert_eq!(b.participants.len(), 1);
    let ev = alice.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, Event::CallParticipant { joined: true, .. })), "{ev:?}");
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    assert_eq!(carol.group_call(&g).unwrap().unwrap().participants.len(), 2);
    // Same emoji for everyone in the epoch.
    assert_eq!(alice.call_emoji(&c.id).unwrap(), bob.call_emoji(&c.id).unwrap());
    // Carol joins too: everyone knows the two others.
    let cj = carol.join_group_call(&g, false).unwrap();
    assert_eq!(cj.participants.len(), 2, "{:?}", cj.participants);
    for _ in 0..2 {
        alice.sync(0).unwrap();
        bob.sync(0).unwrap();
        carol.sync(0).unwrap();
    }
    for s in [&alice, &bob, &carol] {
        assert_eq!(s.active_call().unwrap().unwrap().participants.len(), 2, "{:?}", s.active_call().unwrap().unwrap().participants);
    }
    carol.hangup_call(&c.id, false).unwrap();
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(alice.active_call().unwrap().unwrap().participants.len(), 1);

    // Bob raises his hand; the admin mutes him for everyone.
    bob.raise_hand(&c.id, true).unwrap();
    alice.sync(0).unwrap();
    let a = alice.active_call().unwrap().unwrap();
    assert!(a.participants.iter().any(|p| p.member == bob.member_id().to_hex() && p.hand));
    assert!(bob.mute_participant(&c.id, &alice.member_id(), true).is_err(), "only admins mute others");
    alice.mute_participant(&c.id, &bob.member_id(), true).unwrap();
    bob.sync(0).unwrap();
    let b = bob.active_call().unwrap().unwrap();
    assert!(b.muted_by_admin && !b.mic);
    assert!(format!("{:?}", bob.set_call_media(&c.id, true, false, false).unwrap_err()).contains("MUTED_BY_ADMIN"));

    // Group calls' keys rotate with the MLS epoch: carol leaves the chat.
    let before = alice.call_emoji(&c.id).unwrap();
    let kb = alice.call_keys(&c.id).unwrap();
    alice.remove(&g, &[carol.member_id()]).unwrap();
    bob.sync(0).unwrap();
    let ka = alice.call_keys(&c.id).unwrap();
    assert_eq!(ka.epoch, kb.epoch + 1);
    assert_ne!(*ka.base_key, *kb.base_key);
    assert_eq!(*ka.base_key, *bob.call_keys(&c.id).unwrap().base_key);
    assert_ne!(before, alice.call_emoji(&c.id).unwrap());

    // The admin ends the call for everyone.
    alice.hangup_call(&c.id, true).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.active_call().unwrap().unwrap().state, CallState::Ended);
    assert!(bob.group_call(&g).unwrap().is_none());
    let lines: Vec<_> = bob.history(&g, 100).unwrap().into_iter().filter(|m| m.kind == "call").collect();
    assert_eq!(lines.len(), 2, "started and ended lines");
    assert!(bob.call_log().unwrap().is_empty(), "group calls are not in the 1:1 log");
}

#[test]
fn relay_credentials_from_the_server() {
    let env = Env::with("calls-turn", |c| {
        c.stun_urls = vec!["stun:turn.example:3478".into()];
        c.turn_urls = vec!["turn:turn.example:3478?transport=udp".into(), "turns:turn.example:5349".into()];
        c.turn_secret = Some(tree_server::config::Secret("not-a-real-secret".into()));
        c.turn_ttl_secs = 3600;
    });
    let alice = env.device("alice");
    let (servers, ttl) = alice.call_ice_servers().unwrap();
    assert_eq!(ttl, 3600);
    assert_eq!(servers.len(), 2);
    assert_eq!(servers[0].urls, vec!["stun:turn.example:3478"]);
    let t = &servers[1];
    let user = t.username.clone().unwrap();
    let (exp, id) = user.split_once(':').unwrap();
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_secs() as i64;
    let exp: i64 = exp.parse().unwrap();
    assert!((exp - now - 3600).abs() < 5);
    assert_eq!(id.len(), 24, "a random id, no account or device");
    assert!(!user.contains(alice.account_id()) && !user.contains(alice.device_id()));
    assert_eq!(t.credential.as_deref(), Some(tree_server::calls::turn_password("not-a-real-secret", &user).as_str()));
    // A server without relays answers an empty list.
    let env = Env::new("calls-noturn");
    let (servers, _) = env.device("bob").call_ice_servers().unwrap();
    assert!(servers.is_empty());
}

#[test]
fn group_call_among_strangers() {
    let env = Env::new("calls-strangers");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let g = alice.create_group().unwrap();
    alice.set_group_name(&g, Some("Team".into())).unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    let _ = bob.accept_request(&g);
    for _ in 0..3 {
        alice.sync(0).unwrap();
        bob.sync(0).unwrap();
    }
    let c = alice.start_call(&g, false).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.group_call(&g).unwrap().is_some_and(|x| x.id == c.id));
    // As the desktop app does next: keys, relay servers, "connecting", ticks.
    alice.call_keys(&c.id).unwrap();
    let _ = alice.call_ice_servers().unwrap();
    alice.call_connecting(&c.id, false).unwrap();
    alice.call_tick().unwrap();
    for _ in 0..3 {
        alice.sync(0).unwrap();
        bob.sync(0).unwrap();
    }
    assert!(bob.group_call(&g).unwrap().is_some_and(|x| x.id == c.id), "still running");
}

/// Big group calls through the relay: the server hands out relay tokens,
/// the relay (`tree-sfu`, here in this process) admits only those, and
/// participants hear each other through it; recording, live streams
/// (new participants muted), call links.
#[test]
fn group_call_through_the_relay() {
    use std::time::{Duration, Instant};
    let secret = "a relay secret of at least thirty-two characters";
    // The relay: UDP media and HTTP joins on 127.0.0.1.
    let rt = tokio::runtime::Runtime::new().unwrap();
    let sfu = std::sync::Arc::new(tree_sfu::Sfu::start("127.0.0.1:0".parse().unwrap(), None, secret.as_bytes()).unwrap());
    let listener = rt.block_on(tokio::net::TcpListener::bind("127.0.0.1:0")).unwrap();
    let http = listener.local_addr().unwrap();
    let router = tree_sfu::router(sfu.clone());
    rt.spawn(async move { axum::serve(listener, router).await.unwrap() });
    let env = Env::with("calls-sfu", |c| {
        c.sfu_url = Some(format!("http://{http}"));
        c.sfu_secret = Some(tree_server::config::Secret(secret.into()));
    });
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.set_group_name(&g, Some("Big".into())).unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();

    let c = alice.start_call(&g, false).unwrap();
    assert!(c.sfu, "the server has a relay");
    bob.sync(0).unwrap();
    assert!(bob.group_call(&g).unwrap().unwrap().sfu);
    bob.join_group_call(&g, false).unwrap();
    alice.sync(0).unwrap();

    // Each participant: one link to the relay, SFrame keys from MLS.
    let media: Vec<tree_call::CallMedia> = [&mut alice, &mut bob]
        .into_iter()
        .map(|s| {
            let k = s.call_keys(&c.id).unwrap();
            let cfg = tree_call::LinkConfig { bind: "127.0.0.1".parse().unwrap(), sfu: true, gather: Duration::from_millis(50), ..Default::default() };
            let m = tree_call::CallMedia::new(k.epoch, &k.base_key, k.own_index, cfg).unwrap();
            m.add_peer("sfu", true).unwrap();
            m
        })
        .collect();
    let sessions = [&alice, &bob];
    let start = Instant::now();
    while !media.iter().all(|m| m.connected("sfu")) {
        assert!(start.elapsed() < Duration::from_secs(15), "no relay connection");
        for (m, s) in media.iter().zip(sessions) {
            for e in m.poll() {
                if let tree_call::MediaEvent::Signal { kind, data, .. } = e {
                    if kind == "offer" {
                        let answer = s.call_sfu_join(&c.id, &data).unwrap();
                        m.signal("sfu", "answer", &answer).unwrap();
                    }
                }
            }
        }
        std::thread::sleep(Duration::from_millis(5));
    }
    assert_eq!(sfu.rooms().get(&tree_client::Session::call_room(&c.id)).copied(), Some(2));
    std::thread::sleep(Duration::from_millis(300));
    let tone: Vec<i16> = (0..960).map(|n| ((n as f32 * 0.06).sin() * 8000.0) as i16).collect();
    for _ in 0..30 {
        media[0].push_audio(&tone).unwrap();
        std::thread::sleep(Duration::from_millis(20));
        for m in &media {
            m.poll();
            m.pull_audio();
        }
    }
    assert!(media[1].stats().0 > 20, "bob hears alice through the relay: {:?}", media[1].stats());

    // Recording on bob's device; alice sees it.
    bob.set_call_recording(&c.id, true).unwrap();
    alice.sync(0).unwrap();
    assert!(alice.active_call().unwrap().unwrap().participants.iter().any(|p| p.rec));
    // A live stream: new participants join muted.
    alice.set_call_muted_new(&c.id, true).unwrap();
    assert!(bob.set_call_muted_new(&c.id, false).is_err(), "only admins");
    bob.sync(0).unwrap();
    assert!(bob.active_call().unwrap().unwrap().muted_new);
    // A call link: an invite link that opens the call.
    let link = alice.create_call_link(&g).unwrap();
    assert!(link.starts_with(tree_client::calls::CALL_LINK_PREFIX));
    let carol = env.device("carol");
    let mut carol = carol;
    carol.join_call_link(&link).unwrap();
    alice.sync(0).unwrap();
    carol.sync(0).unwrap();
    alice.sync(0).unwrap();
    carol.sync(0).unwrap();
    assert!(carol.group_ids().unwrap().contains(&g), "joined the chat by the call link");
    // The rating stays on this device.
    bob.rate_call(&c.id, 4).unwrap();
    assert_eq!(bob.call_rating(&c.id).unwrap(), Some(4));
    // Without the relay the server says so.
    let env2 = Env::new("calls-nosfu");
    let dave = env2.device("dave");
    assert!(!dave.call_relay_available());
}
