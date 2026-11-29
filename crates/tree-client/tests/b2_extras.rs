//! Chat-screen extras through a real server: quote replies, quizzes with
//! hidden results, checklists, contact cards and deleting for me only.

mod common;

use common::Env;
use tree_client::checklist::TodoDef;
use tree_client::messages::TextOptions;
use tree_client::organize::message_meta;
use tree_client::polls::PollOptions;
use tree_client::Session;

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

fn find(s: &Session, g: &[u8], id: &str) -> tree_client::StoredMessage {
    s.history(g, 200).unwrap().into_iter().find(|m| m.id == id).expect("message")
}

#[test]
fn quote_reply_carries_the_quoted_part() {
    let env = Env::new("b2quote");
    let (mut alice, mut bob, _c, g) = trio(&env);
    let first = alice.send_text(&g, "first line\nsecond line").unwrap();
    bob.sync(0).unwrap();
    let o = TextOptions { reply_to: Some(first.clone()), quote: Some("second line".into()), ..Default::default() };
    let r = bob.send_text_with(&g, "yes", &o).unwrap();
    alice.sync(0).unwrap();
    let meta = message_meta(&find(&alice, &g, &r));
    assert_eq!(meta.quote.as_deref(), Some("second line"));
    // A quote needs the message it quotes, and text from it.
    let o = TextOptions { quote: Some("loose".into()), ..Default::default() };
    assert!(bob.send_text_with(&g, "no reply", &o).is_err());
    let o = TextOptions { reply_to: Some(first), quote: Some("not in it".into()), ..Default::default() };
    assert!(bob.send_text_with(&g, "wrong", &o).is_err());
}

#[test]
fn quiz_is_final_and_hides_results() {
    let env = Env::new("b2quiz");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    let o = PollOptions { correct: Some(1), explanation: Some("because".into()), hide_results: true, ..Default::default() };
    let p = alice.create_poll(&g, "2+2?", &["3".into(), "4".into()], &o).unwrap();
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    let v = bob.poll(&g, &p).unwrap().unwrap();
    assert!(v.quiz && v.results_hidden);
    assert_eq!(v.correct, None, "the answer is not shown before answering");
    assert_eq!(alice.poll(&g, &p).unwrap().unwrap().correct, Some(1), "its creator sees it");
    bob.vote(&g, &p, &[0]).unwrap();
    assert!(bob.vote(&g, &p, &[1]).is_err(), "a quiz answer is final");
    let v = bob.poll(&g, &p).unwrap().unwrap();
    assert_eq!(v.correct, Some(1));
    assert_eq!(v.explanation.as_deref(), Some("because"));
    assert!(v.counts.iter().all(|c| *c == 0), "results hidden until closed");
    // A quiz takes one answer.
    assert!(alice.create_poll(&g, "x", &["a".into(), "b".into()], &PollOptions { multi: true, correct: Some(0), ..Default::default() }).is_err());
    assert!(alice.create_poll(&g, "x", &["a".into(), "b".into()], &PollOptions { correct: Some(5), ..Default::default() }).is_err());
}

#[test]
fn poll_revote_shuffle_and_added_options() {
    let env = Env::new("b2poll");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    let o = PollOptions { no_revote: true, shuffle: true, add_options: true, ..Default::default() };
    let opts: Vec<String> = (1..=8).map(|i| format!("o{i}")).collect();
    let p = alice.create_poll(&g, "Pick", &opts, &o).unwrap();
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    // Shuffled per voter, the same order every time on one device.
    let a = bob.poll(&g, &p).unwrap().unwrap().order;
    assert_eq!(a, bob.poll(&g, &p).unwrap().unwrap().order);
    assert_ne!(a, carol.poll(&g, &p).unwrap().unwrap().order, "8 options: orders differ between voters");
    let mut sorted = a.clone();
    sorted.sort();
    assert_eq!(sorted, (0..8).collect::<Vec<u32>>());
    // No revoting.
    bob.vote(&g, &p, &[0]).unwrap();
    assert!(bob.vote(&g, &p, &[1]).is_err());
    assert!(bob.vote(&g, &p, &[]).is_err(), "nor taking it back");
    // Adding options: shown with who added them, voteable, limited to 10, no duplicates.
    carol.add_poll_option(&g, &p, "o9").unwrap();
    assert!(carol.add_poll_option(&g, &p, "o1").is_err());
    for s in [&mut alice, &mut bob] {
        s.sync(0).unwrap();
    }
    let v = alice.poll(&g, &p).unwrap().unwrap();
    assert_eq!(v.options.len(), 9);
    assert_eq!(v.added_by[8], Some(carol.member_id()));
    assert_eq!(v.added_by[0], None);
    alice.vote(&g, &p, &[8]).unwrap();
    bob.add_poll_option(&g, &p, "o10").unwrap();
    assert!(bob.add_poll_option(&g, &p, "o11").is_err(), "10 options at most");
    carol.sync(0).unwrap();
    let v = carol.poll(&g, &p).unwrap().unwrap();
    assert_eq!(v.options.len(), 10);
    assert_eq!(v.counts[8], 1);
    assert!(!v.may_add);
    // Not with quizzes or anonymous polls.
    assert!(alice.create_poll(&g, "q", &["a".into(), "b".into()], &PollOptions { add_options: true, anonymous: true, ..Default::default() }).is_err());
    assert!(alice.create_poll(&g, "q", &["a".into(), "b".into()], &PollOptions { add_options: true, correct: Some(0), ..Default::default() }).is_err());
    // A poll that does not take options drops one sent anyway.
    let plain = alice.create_poll(&g, "plain", &["a".into(), "b".into()], &PollOptions::default()).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.add_poll_option(&g, &plain, "c").is_err());
}

#[test]
fn checklist_marks_and_adds_by_rule() {
    let env = Env::new("b2todo");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    let d = TodoDef { title: "Trip".into(), tasks: vec!["tickets".into(), "hotel".into()], add: false, mark: true };
    let id = alice.create_todo(&g, &d).unwrap();
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    assert_eq!(find(&bob, &g, &id).kind, "todo");
    bob.mark_todo(&g, &id, 1, true).unwrap();
    assert!(bob.add_todo_tasks(&g, &id, &["car".into()]).is_err(), "others may not add");
    assert!(bob.mark_todo(&g, &id, 9, true).is_err());
    alice.sync(0).unwrap();
    carol.sync(0).unwrap();
    for s in [&alice, &carol] {
        let t = s.todo(&g, &id).unwrap().unwrap();
        assert_eq!(t.tasks[1].1.as_ref().map(|x| x.0.clone()), Some(bob.member_id().to_hex()));
        assert!(t.tasks[0].1.is_none());
    }
    alice.add_todo_tasks(&g, &id, &["car".into()]).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.todo(&g, &id).unwrap().unwrap().tasks.len(), 3);
    bob.mark_todo(&g, &id, 1, false).unwrap();
    alice.sync(0).unwrap();
    assert!(alice.todo(&g, &id).unwrap().unwrap().tasks[1].1.is_none());
    // Bad lists are refused.
    assert!(alice.create_todo(&g, &TodoDef { title: " ".into(), tasks: vec!["a".into()], add: false, mark: false }).is_err());
    assert!(alice.create_todo(&g, &TodoDef { title: "t".into(), tasks: vec![], add: false, mark: false }).is_err());
}

#[test]
fn contact_card_and_delete_for_me() {
    let env = Env::new("b2contact");
    let (mut alice, mut bob, _c, g) = trio(&env);
    let carol_acc = "acc-carol".to_string();
    let id = alice.send_contact(&g, &carol_acc, "Carol").unwrap();
    bob.sync(0).unwrap();
    let m = find(&bob, &g, &id);
    assert_eq!(m.kind, "contact");
    assert_eq!(m.text.as_deref(), Some("Carol"));
    let data: serde_json::Value = serde_json::from_slice(m.data.as_deref().unwrap()).unwrap();
    assert_eq!(data["account"], carol_acc);
    assert!(alice.send_contact(&g, "", "x").is_err());

    // Delete for me: gone here, still with the others.
    bob.delete_for_me(&g, &id).unwrap();
    assert!(bob.history(&g, 200).unwrap().iter().all(|m| m.id != id));
    alice.sync(0).unwrap();
    assert!(alice.history(&g, 200).unwrap().iter().any(|m| m.id == id));
    assert!(bob.delete_for_me(&g, &id).is_err());
}

#[test]
fn album_with_captions_and_spoiler() {
    use tree_client::media::{new_album, SendOptions, Source};
    let env = Env::new("b2album");
    let (mut alice, mut bob, _c, g) = trio(&env);
    let album = new_album();
    let mut ids = vec![];
    for i in 0..3 {
        let o = SendOptions {
            album: Some(album.clone()),
            caption: (i == 0).then(|| "**산** 사진".to_string()),
            caption_formatted: i == 0,
            spoiler: i == 2,
            ..Default::default()
        };
        ids.push(alice.send_media(&g, Source::Bytes(&[i as u8; 100]), &format!("p{i}.jpg"), "image/jpeg", &o).unwrap().msg_id);
    }
    bob.sync(0).unwrap();
    let files: Vec<tree_client::FileInfo> = ids.iter().map(|id| serde_json::from_slice(find(&bob, &g, id).data.as_deref().unwrap()).unwrap()).collect();
    assert!(files.iter().all(|f| f.album.as_deref() == Some(album.as_str())));
    assert_eq!(files[0].caption.as_deref(), Some("**산** 사진"));
    assert!(files[0].cfmt);
    assert_eq!(files[1].caption, None);
    assert!(files[2].spoiler && !files[0].spoiler);
    // Too long a caption is refused.
    let o = SendOptions { caption: Some("가".repeat(1025)), ..Default::default() };
    assert!(alice.send_media(&g, Source::Bytes(b"x"), "x.jpg", "image/jpeg", &o).is_err());
}

#[test]
fn reply_from_another_chat_and_send_when_online() {
    use tree_client::payload::ExtReply;
    let env = Env::new("b2xr");
    let (mut alice, mut bob, mut carol, g) = trio(&env);
    // Alice answers, in the group, a message she saw elsewhere.
    let x = ExtReply { name: "민준".into(), text: "토요일 9시 출발".into(), chat: Some("산악회".into()) };
    let id = alice.send_text_with(&g, "그 시간 좋아요", &TextOptions { ext_reply: Some(x.clone()), ..Default::default() }).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(message_meta(&find(&bob, &g, &id)).ext_reply, Some(x));
    let bad = ExtReply { name: "".into(), text: "t".into(), chat: None };
    assert!(alice.send_text_with(&g, "x", &TextOptions { ext_reply: Some(bad), ..Default::default() }).is_err());

    // Send when online: waits until another member is seen.
    for s in [&mut alice, &mut bob, &mut carol] {
        s.apply_feature("user.last_seen", None).unwrap();
    }
    let sid = alice.schedule_when_online(&g, "일어나면 봐요", false).unwrap();
    alice.sync(0).unwrap();
    assert_eq!(alice.scheduled(Some(&g)).unwrap().len(), 1, "nobody online yet");
    bob.announce_seen(&g).unwrap();
    alice.sync(0).unwrap();
    assert!(alice.scheduled(Some(&g)).unwrap().is_empty(), "sent once Bob was seen");
    carol.sync(0).unwrap();
    assert!(carol.history(&g, 50).unwrap().iter().any(|m| m.text.as_deref() == Some("일어나면 봐요")));
    let _ = sid;
}
