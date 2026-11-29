//! Stories (PROTOCOL.md 8.17): the audience gets the key over its 1:1
//! chats, outsiders and the server do not; edits narrow and widen the
//! audience; views, reactions and replies go back to the poster; stealth
//! mode; expiry on the devices and on the server; channel stories.

mod common;

use common::{Env, ADMIN_TOKEN};
use tree_client::stories::{StoryOptions, StoryPrivacy};
use tree_client::{Event, Session};

fn grant(env: &Env, account: &str, until: i64) {
    let r = reqwest::blocking::Client::new()
        .post(format!("{}/v1/accounts/{account}/premium", env.url))
        .header("X-Tree-Admin", ADMIN_TOKEN)
        .json(&serde_json::json!({ "until": until }))
        .send()
        .unwrap();
    assert!(r.status().is_success());
}

fn now() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_secs() as i64
}

/// A 1:1 chat between `a` (who starts it) and `b`, both sides accepted.
fn chat(a: &mut Session, b: &mut Session) -> Vec<u8> {
    b.confirm_contact(a.account_id()).unwrap();
    let g = a.create_group().unwrap();
    a.invite(&g, b.account_id()).unwrap();
    b.sync(0).unwrap();
    a.sync(0).unwrap();
    g
}

fn photo(tag: &str) -> Vec<u8> {
    let mut v = format!("JPEG-STORY-PLAINTEXT-{tag}-").into_bytes();
    v.resize(6000, 7);
    v
}

fn stories_of(s: &Session, owner: &str) -> Vec<String> {
    s.peer_stories(owner).unwrap().into_iter().map(|i| i.id).collect()
}

fn opts(kind: &str) -> StoryOptions {
    StoryOptions { privacy: StoryPrivacy { kind: kind.into(), ..Default::default() }, ..Default::default() }
}

#[test]
fn audience_gets_the_key_outsiders_and_server_do_not() {
    let env = Env::new("stories-audience");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let mut carol = env.device("carol");
    let mut dave = env.device("dave");
    let g_bob = chat(&mut alice, &mut bob);
    let _g_carol = chat(&mut alice, &mut carol);
    // Dave has no chat with alice.
    let a = alice.account_id().to_string();

    // Contacts except carol.
    let mut o = opts("contacts");
    o.privacy.except = vec![carol.account_id().to_string()];
    let id = alice.post_story(&photo("one"), "image/jpeg", "beach", &[], &o).unwrap();
    for s in [&mut bob, &mut carol, &mut dave] {
        s.sync(0).unwrap();
    }
    assert_eq!(stories_of(&bob, &a), vec![id.clone()]);
    assert!(stories_of(&carol, &a).is_empty(), "excluded");
    assert!(stories_of(&dave, &a).is_empty(), "outsider");
    assert_eq!(bob.story_media(&a, &id).unwrap(), photo("one"));
    assert!(carol.story_media(&a, &id).is_err());
    let peers = bob.story_peers().unwrap();
    assert!(peers[0].mine);
    let p = peers.iter().find(|p| p.owner == a).expect("alice's circle");
    assert_eq!((p.count, p.unread, p.name.as_str()), (1, 1, "alice"));

    // The server holds ciphertext only, with an expiry and a delete token.
    let att = env.dir.join("attachments");
    for f in std::fs::read_dir(&att).unwrap() {
        let bytes = std::fs::read(f.unwrap().path()).unwrap();
        assert!(!bytes.windows(20).any(|w| w == b"JPEG-STORY-PLAINTEXT"), "plaintext on the server");
    }
    let exp = env.sql_i64("SELECT COALESCE(MAX(expires_at), 0) FROM attachments WHERE delete_sha IS NOT NULL AND ?1 = ?1", "x");
    assert!((exp - (now() + 86400)).abs() < 180, "24 h expiry, got {exp}");

    // Widening the audience: carol gets it; narrowing to close friends
    // (bob only) takes it from her again.
    alice.edit_story(&id, None, Some(StoryPrivacy::everyone()), None, None, None).unwrap();
    carol.sync(0).unwrap();
    assert_eq!(stories_of(&carol, &a), vec![id.clone()]);
    alice.set_close_friends(&[bob.account_id().to_string()]).unwrap();
    alice.edit_story(&id, Some(("beach 🌊", &[])), Some(opts("close_friends").privacy), None, None, None).unwrap();
    carol.sync(0).unwrap();
    bob.sync(0).unwrap();
    assert!(stories_of(&carol, &a).is_empty());
    let it = &bob.peer_stories(&a).unwrap()[0];
    assert_eq!((it.caption.as_str(), it.audience.as_str()), ("beach 🌊", "close_friends"));
    assert!(bob.story_peers().unwrap().iter().any(|p| p.owner == a && p.close_friends), "green ring");

    // "Hide my stories from" wins over everything.
    alice.set_story_hide_from(&[bob.account_id().to_string()]).unwrap();
    bob.sync(0).unwrap();
    assert!(stories_of(&bob, &a).is_empty());
    alice.set_story_hide_from(&[]).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(stories_of(&bob, &a), vec![id.clone()]);

    // A blocked account gets nothing.
    alice.block(bob.account_id()).unwrap();
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    assert!(stories_of(&bob, &a).is_empty());
    alice.unblock(bob.account_id()).unwrap();
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(stories_of(&bob, &a), vec![id.clone()]);

    // Views go back to the poster only (never to carol), with reactions.
    bob.view_story(&a, &id).unwrap();
    alice.sync(0).unwrap();
    let (avail, views) = alice.story_views(&id).unwrap();
    assert!(avail);
    assert_eq!(views.len(), 1);
    assert_eq!((views[0].who.as_str(), views[0].name.as_deref()), (bob.account_id(), Some("bob")));
    bob.react_story(&a, &id, "❤", false).unwrap();
    let evs = alice.sync(0).unwrap();
    assert!(evs.iter().any(|e| matches!(e, Event::Story { kind, .. } if kind == "reaction")));
    assert_eq!(alice.story_views(&id).unwrap().1[0].reaction.as_deref(), Some("❤"));
    assert!(bob.story_peers().unwrap().iter().any(|p| p.owner == a && p.unread == 0));

    // "Reply privately...": a text in the 1:1 chat, linked to the story on both sides.
    let msg = bob.reply_story(&a, &id, "nice!").unwrap();
    alice.sync(0).unwrap();
    assert_eq!(alice.story_reply_of(&g_bob, &msg).unwrap(), Some((a.clone(), id.clone())));
    assert_eq!(bob.story_reply_of(&g_bob, &msg).unwrap(), Some((a.clone(), id.clone())));
    assert!(alice.history(&g_bob, 10).unwrap().iter().any(|m| m.text.as_deref() == Some("nice!")));

    // Deleting: gone on bob's device and on the server.
    let before = env.sql_i64("SELECT COUNT(*) FROM attachments WHERE delete_sha IS NOT NULL AND ?1 = ?1", "x");
    alice.delete_story(&id).unwrap();
    bob.sync(0).unwrap();
    assert!(stories_of(&bob, &a).is_empty());
    let after = env.sql_i64("SELECT COUNT(*) FROM attachments WHERE delete_sha IS NOT NULL AND ?1 = ?1", "x");
    assert_eq!(after, before - 1);
}

#[test]
fn expiry_premium_options_stealth_and_keep() {
    let env = Env::new("stories-expiry");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    chat(&mut alice, &mut bob);
    let a = alice.account_id().to_string();

    // Free: 24 hours only, 200 characters, no formatting.
    let mut o = opts("everyone");
    o.period = 6 * 3600;
    assert!(format!("{:?}", alice.post_story(&photo("p"), "image/jpeg", "", &[], &o).unwrap_err()).contains("PREMIUM_REQUIRED"));
    assert!(alice.post_story(&photo("p"), "image/jpeg", &"x".repeat(201), &[], &opts("everyone")).is_err());
    assert!(alice.post_story(b"", "image/jpeg", "", &[], &opts("everyone")).is_err());
    assert!(alice.post_story(&photo("p"), "text/plain", "", &[], &opts("everyone")).is_err());
    let l = alice.story_limits().unwrap();
    assert_eq!((l.max_caption, l.periods.len(), l.live_limit, l.week_limit), (200, 1, 50, 7));

    let id = alice.post_story(&photo("day"), "image/jpeg", "", &[], &opts("everyone")).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(stories_of(&bob, &a), vec![id.clone()]);

    // The server refuses the blob after its expiry (before the purge runs).
    env.sql("UPDATE attachments SET expires_at = 1 WHERE delete_sha IS NOT NULL AND ?1 = ?1", "x");
    assert!(bob.story_media(&a, &id).is_err(), "expired on the server");

    // On the device: gone after 24 hours; the poster archives it.
    bob.advance_clock_for_tests(86400 + 60);
    bob.sync(0).unwrap();
    assert!(stories_of(&bob, &a).is_empty());
    alice.advance_clock_for_tests(86400 + 60);
    alice.sync(0).unwrap();
    assert!(alice.peer_stories(&a).unwrap().is_empty());
    assert_eq!(alice.story_archive().unwrap().iter().map(|i| i.id.clone()).collect::<Vec<_>>(), vec![id.clone()]);
    // Views list: 24 h after expiry without premium, then gone.
    assert!(alice.story_views(&id).unwrap().0);
    alice.advance_clock_for_tests(86400 + 60);
    assert!(!alice.story_views(&id).unwrap().0);
    alice.advance_clock_for_tests(-2 * (86400 + 60));
    bob.advance_clock_for_tests(-(86400 + 60));

    // Premium: 6/12/48 hours, longer captions, stealth mode.
    assert!(format!("{:?}", bob.activate_stealth().unwrap_err()).contains("PREMIUM_REQUIRED"));
    grant(&env, alice.account_id(), now() + 86400 * 30);
    grant(&env, bob.account_id(), now() + 86400 * 30);
    alice.refresh_premium().unwrap();
    bob.refresh_premium().unwrap();
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();
    let mut o = opts("everyone");
    o.period = 48 * 3600;
    let long = alice.post_story(&photo("48"), "image/jpeg", &"y".repeat(1500), &[], &o).unwrap();
    bob.sync(0).unwrap();
    let it = bob.peer_stories(&a).unwrap().into_iter().find(|i| i.id == long).expect("premium story");
    assert_eq!(it.period, 48 * 3600);
    assert_eq!(alice.story_limits().unwrap().periods.len(), 4);
    let p = bob.story_peers().unwrap().into_iter().find(|p| p.owner == a).unwrap();
    assert!(p.premium, "priority order");

    // Stealth: a view sent just before is taken back; views during it are not sent.
    bob.view_story(&a, &long).unwrap();
    alice.sync(0).unwrap();
    assert_eq!(alice.story_views(&long).unwrap().1.len(), 1);
    let s = bob.activate_stealth().unwrap();
    assert!(s.active_until > now() + 20 * 60 && s.cooldown_until > s.active_until);
    alice.sync(0).unwrap();
    assert!(alice.story_views(&long).unwrap().1.is_empty(), "taken back");
    let third = alice.post_story(&photo("3"), "image/jpeg", "", &[], &opts("everyone")).unwrap();
    bob.sync(0).unwrap();
    bob.view_story(&a, &third).unwrap();
    alice.sync(0).unwrap();
    assert!(alice.story_views(&third).unwrap().1.is_empty(), "stealth");
    // A reaction still shows the viewer.
    bob.react_story(&a, &third, "🔥", false).unwrap();
    alice.sync(0).unwrap();
    assert_eq!(alice.story_views(&third).unwrap().1.len(), 1);

    // Keep on My Page: under "Posts" after it expires.
    let mut o = opts("everyone");
    o.keep = true;
    o.albums = vec!["Travel".into()];
    let kept = alice.post_story(&photo("keep"), "image/jpeg", "kept", &[], &o).unwrap();
    bob.sync(0).unwrap();
    bob.advance_clock_for_tests(86400 + 60);
    bob.sync(0).unwrap();
    assert!(!stories_of(&bob, &a).contains(&kept));
    let posts = bob.kept_stories(&a, None).unwrap();
    assert_eq!(posts.iter().map(|i| i.id.clone()).collect::<Vec<_>>(), vec![kept.clone()]);
    assert_eq!(bob.kept_stories(&a, Some("Travel")).unwrap().len(), 1);
    assert!(bob.kept_stories(&a, Some("Food")).unwrap().is_empty());
    assert_eq!(bob.story_media(&a, &kept).unwrap(), photo("keep"));
    // "Archive Story" takes it off the page.
    alice.edit_story(&kept, None, None, Some(false), None, None).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.kept_stories(&a, None).unwrap().is_empty());
}

#[test]
fn channel_stories_and_hidden_peers() {
    let env = Env::new("stories-channel");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    let mut carol = env.device("carol");
    bob.confirm_contact(alice.account_id()).unwrap();
    carol.confirm_contact(alice.account_id()).unwrap();
    let ch = alice.create_channel("News").unwrap();
    alice.invite(&ch, bob.account_id()).unwrap();
    alice.invite(&ch, carol.account_id()).unwrap();
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    alice.sync(0).unwrap();
    let owner = format!("c:{}", hex::encode(&ch));

    // Members cannot post channel stories.
    assert!(bob.post_channel_story(&ch, &photo("x"), "image/jpeg", "", &[], &StoryOptions::default()).is_err());
    let id = alice.post_channel_story(&ch, &photo("ch"), "image/jpeg", "news", &[], &StoryOptions::default()).unwrap();
    bob.sync(0).unwrap();
    carol.sync(0).unwrap();
    assert_eq!(stories_of(&bob, &owner), vec![id.clone()]);
    let p = bob.story_peers().unwrap().into_iter().find(|p| p.owner == owner).unwrap();
    assert!(p.channel);
    assert_eq!(p.name, "News");
    // Bob's view goes to the posting admin only.
    bob.view_story(&owner, &id).unwrap();
    alice.sync(0).unwrap();
    carol.sync(0).unwrap();
    assert_eq!(alice.story_views(&id).unwrap().1.len(), 1);
    // No replies to channel stories.
    assert!(bob.reply_story(&owner, &id, "hi").is_err());

    // Hide Stories: the circle is marked for the archive row; no notification.
    bob.set_stories_hidden(&owner, true).unwrap();
    assert!(bob.story_peers().unwrap().iter().any(|p| p.owner == owner && p.hidden));
    let id2 = alice.post_channel_story(&ch, &photo("ch2"), "image/jpeg", "", &[], &StoryOptions::default()).unwrap();
    let evs = bob.sync(0).unwrap();
    assert!(evs.iter().any(|e| matches!(e, Event::Story { id, notify: false, .. } if *id == id2)));
}
