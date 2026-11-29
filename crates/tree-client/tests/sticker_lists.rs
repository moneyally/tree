//! The lists behind the emoji/sticker/GIF panel (wave B3), through a real
//! server: Recent and Favourite stickers with the reference limits, pack
//! order / Dynamic Pack Order / archive, saved GIFs that are sent again
//! from the device's own copy, and the relay's trending list (empty search).

mod common;

use std::io::{BufRead, BufReader, Write};
use std::net::TcpListener;
use std::sync::{Arc, Mutex};

use common::Env;
use reqwest::Method;
use tree_client::sticker_lists::{StickerItemRef, MAX_FAVE_STICKERS, MAX_RECENT_STICKERS};
use tree_client::stickers::NewSticker;
use tree_client::{Error, Event, Session};

const GIF: &[u8] = b"GIF89a fake animation for the saved list";
const PREVIEW: &[u8] = b"GIF89a small preview";

/// A fake GIF provider: `/search?q=..` (JSON), `/media/<name>`.
fn upstream() -> (String, Arc<Mutex<Vec<String>>>) {
    let l = TcpListener::bind("127.0.0.1:0").unwrap();
    let base = format!("http://{}", l.local_addr().unwrap());
    let seen: Arc<Mutex<Vec<String>>> = Arc::default();
    let (b, s) = (base.clone(), seen.clone());
    std::thread::spawn(move || {
        for conn in l.incoming() {
            let Ok(mut conn) = conn else { continue };
            let mut r = BufReader::new(conn.try_clone().unwrap());
            let mut line = String::new();
            r.read_line(&mut line).unwrap();
            let path = line.split_whitespace().nth(1).unwrap_or("").to_string();
            loop {
                let mut h = String::new();
                r.read_line(&mut h).unwrap();
                if h.trim().is_empty() {
                    break;
                }
            }
            s.lock().unwrap().push(path.clone());
            let (ctype, body): (&str, Vec<u8>) = if path.starts_with("/search") {
                let j = serde_json::json!({ "results": [
                    { "title": "wave", "url": format!("{b}/media/wave.gif"), "preview": format!("{b}/media/wave-small.gif"), "width": 220, "height": 160 },
                ]});
                ("application/json", j.to_string().into_bytes())
            } else if path.contains("small") {
                ("image/gif", PREVIEW.to_vec())
            } else {
                ("image/gif", GIF.to_vec())
            };
            let head = format!("HTTP/1.1 200 OK\r\nContent-Type: {ctype}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", body.len());
            let _ = conn.write_all(head.as_bytes());
            let _ = conn.write_all(&body);
        }
    });
    (base, seen)
}

fn png(tag: u8) -> Vec<u8> {
    let mut v = b"\x89PNG\r\n\x1a\nfake sticker ".to_vec();
    v.extend(std::iter::repeat_n(tag, 64));
    v
}

fn pack(s: &mut Session, title: &str, n: u8) -> String {
    let items: Vec<NewSticker> =
        (0..n).map(|i| NewSticker { name: format!("s{i}"), emoji: "😀".into(), mime: "image/png".into(), bytes: png(i + title.len() as u8) }).collect();
    s.create_sticker_pack(title, &items, false).unwrap().id
}

fn it(pack: &str, index: u32) -> StickerItemRef {
    StickerItemRef { pack: pack.into(), index }
}

#[test]
fn recent_and_favourite_stickers_follow_the_reference_limits() {
    let env = Env::new("stickerlists");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();

    let p = pack(&mut alice, "Lists pack", 8);
    assert!(alice.recent_stickers().unwrap().is_empty());

    // Recent: a sent sticker goes to the front, once.
    alice.send_sticker(&g, &p, 0).unwrap();
    alice.send_sticker(&g, &p, 1).unwrap();
    alice.send_sticker(&g, &p, 0).unwrap();
    assert_eq!(alice.recent_stickers().unwrap(), vec![it(&p, 0), it(&p, 1)]);
    alice.remove_recent_sticker(&p, 0).unwrap();
    assert_eq!(alice.recent_stickers().unwrap(), vec![it(&p, 1)]);
    alice.clear_recent_stickers().unwrap();
    assert!(alice.recent_stickers().unwrap().is_empty());
    assert_eq!(MAX_RECENT_STICKERS, 30);

    // Favourites: at most 5 without premium; one more replaces the oldest.
    assert_eq!(alice.fave_sticker_limit(), MAX_FAVE_STICKERS);
    for i in 0..5 {
        assert!(!alice.fave_sticker(&p, i, false).unwrap());
    }
    assert!(alice.fave_sticker(&p, 5, false).unwrap(), "the limit was reached: the oldest was replaced");
    let faves = alice.fave_stickers().unwrap();
    assert_eq!(faves.len(), 5);
    assert_eq!(faves[0], it(&p, 5));
    assert!(!faves.contains(&it(&p, 0)), "the oldest one left");
    // Adding one already there moves it to the front, nothing is replaced.
    assert!(!alice.fave_sticker(&p, 2, false).unwrap());
    assert_eq!(alice.fave_stickers().unwrap()[0], it(&p, 2));
    alice.fave_sticker(&p, 2, true).unwrap();
    assert_eq!(alice.fave_stickers().unwrap().len(), 4);
    // A sticker that does not exist cannot be a favourite.
    assert!(alice.fave_sticker(&p, 99, false).is_err());
    assert!(alice.fave_sticker("../nope", 0, false).is_err());

    // Bob never installed the pack: a sticker he received can still be a
    // favourite and be sent from there (as the reference sends any sticker).
    let ev = bob.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, Event::Sticker { pack, .. } if *pack == p)));
    assert!(!bob.fave_sticker(&p, 1, false).unwrap());
    assert_eq!(bob.fave_stickers().unwrap(), vec![it(&p, 1)]);
    bob.send_sticker(&g, &p, 1).unwrap();
    assert_eq!(bob.recent_stickers().unwrap(), vec![it(&p, 1)]);
    let ev = alice.sync(0).unwrap();
    assert!(ev.iter().any(|e| matches!(e, Event::Sticker { pack, index: 1, .. } if *pack == p)));
    // A pack he has never seen: refused.
    assert!(bob.send_sticker(&g, "0123abcd", 0).is_err());
}

#[test]
fn pack_order_dynamic_order_and_archive() {
    let env = Env::new("packorder");
    let mut alice = env.device("alice");
    let a = pack(&mut alice, "First", 2);
    let b = pack(&mut alice, "Second", 2);
    let c = pack(&mut alice, "Third", 2);
    let ids = |s: &Session| s.sticker_packs().unwrap().into_iter().filter(|p| !p.archived).map(|p| p.id).collect::<Vec<_>>();
    assert_eq!(ids(&alice).len(), 3);
    // Never placed yet: moving one puts it first of all.
    let last = ids(&alice)[2].clone();
    alice.move_sticker_pack_to_front(&last).unwrap();
    assert_eq!(ids(&alice)[0], last);

    // Reorder.
    alice.reorder_sticker_packs(&[c.clone(), a.clone(), b.clone()]).unwrap();
    assert_eq!(ids(&alice), vec![c.clone(), a.clone(), b.clone()]);
    // Dynamic Pack Order: the used pack moves to the front.
    alice.move_sticker_pack_to_front(&b).unwrap();
    assert_eq!(ids(&alice), vec![b.clone(), c.clone(), a.clone()]);

    // Archive: off the panel, still on the device, listed as archived.
    alice.archive_sticker_pack(&c, true).unwrap();
    assert_eq!(ids(&alice), vec![b.clone(), a.clone()]);
    assert_eq!(alice.archived_sticker_packs().unwrap(), vec![c.clone()]);
    assert!(alice.sticker_packs().unwrap().iter().any(|p| p.id == c && p.archived));
    assert!(alice.sticker_image(&c, 0).is_ok(), "an archived pack keeps its pictures");
    // Adding it again by its link brings it back, at the front.
    let link = alice.sticker_packs().unwrap().into_iter().find(|p| p.id == c).unwrap().link;
    alice.install_sticker_pack(&link).unwrap();
    assert!(alice.archived_sticker_packs().unwrap().is_empty());
    assert_eq!(ids(&alice), vec![c.clone(), b.clone(), a.clone()]);
    // Archiving a pack that is not installed is refused.
    assert!(alice.archive_sticker_pack("feedbeef", true).is_err());

    // Removing forgets it everywhere; a pack installed later comes first.
    alice.archive_sticker_pack(&a, true).unwrap();
    alice.remove_sticker_pack(&a).unwrap();
    assert!(alice.archived_sticker_packs().unwrap().is_empty());
    assert_eq!(ids(&alice), vec![c.clone(), b.clone()]);
    let d = pack(&mut alice, "Fourth", 1);
    assert_eq!(ids(&alice)[0], d);
}

#[test]
fn saved_gifs_are_kept_and_sent_again_and_trending_is_an_empty_search() {
    let (base, seen) = upstream();
    let env = Env::with("savedgifs", |c| {
        c.gif_provider_url = Some(format!("{base}/search"));
        c.relay_allow_http = true;
    });
    assert_eq!(env.operator(Method::POST, "/v1/features/server.gif_relay/apply").0, 200);
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();

    // Trending: an empty search reaches the provider as `q=`.
    let trending = alice.gif_search("", 20).unwrap();
    assert_eq!(trending.len(), 1);
    assert!(seen.lock().unwrap().iter().any(|p| p == "/search?q=&limit=20"), "{:?}", seen.lock().unwrap());
    // A category chip searches its emoji.
    alice.gif_search("👍", 20).unwrap();

    // Sending saves it to the front of the saved GIFs (the GIF already
    // fetched; its preview is not fetched again).
    assert!(alice.saved_gifs().unwrap().is_empty());
    alice.send_gif(&g, &trending[0]).unwrap();
    let saved = alice.saved_gifs().unwrap();
    assert_eq!(saved.len(), 1);
    assert_eq!((saved[0].title.as_str(), saved[0].width, saved[0].height, saved[0].has_preview), ("wave", Some(220), Some(160), false));
    assert_eq!(alice.saved_gif_bytes(&saved[0].id, false).unwrap(), GIF);
    assert_eq!(alice.saved_gif_bytes(&saved[0].id, true).unwrap(), GIF, "no preview kept: the GIF itself");
    let (with_prev, _) = alice.save_gif(b"GIF89a with a preview", "image/gif", "p", None, None, Some(PREVIEW)).unwrap();
    assert_eq!(alice.saved_gif_bytes(&with_prev.id, true).unwrap(), PREVIEW);
    alice.remove_saved_gif(&with_prev.id).unwrap();
    bob.sync(0).unwrap();

    // Sent again from this device's copy: the relay is not asked.
    let before = seen.lock().unwrap().len();
    let f = alice.send_saved_gif(&g, &saved[0].id).unwrap();
    assert!(f.gif);
    assert_eq!(seen.lock().unwrap().len(), before, "a saved GIF does not go through the relay");
    let ev = bob.sync(0).unwrap();
    let got = ev.iter().find_map(|e| match e { Event::File { file, .. } if file.gif => Some(file.clone()), _ => None }).unwrap();
    assert_eq!(bob.download(&got).unwrap(), GIF);

    // "Save to GIFs" from any bytes; the same animation is kept once.
    let (other, replaced) = alice.save_gif(b"GIF89a another one", "image/gif", "other", None, None, None).unwrap();
    assert!(!replaced);
    alice.save_gif(GIF, "image/gif", "wave", Some(220), Some(160), None).unwrap();
    let l = alice.saved_gifs().unwrap();
    assert_eq!(l.len(), 2);
    assert_eq!(l[0].id, saved[0].id);
    assert!(alice.save_gif(b"<html>", "text/html", "x", None, None, None).is_err(), "only pictures and videos");
    assert_eq!(alice.saved_gif_limit(), 200);

    // Delete.
    alice.remove_saved_gif(&other.id).unwrap();
    assert_eq!(alice.saved_gifs().unwrap().len(), 1);
    assert!(alice.saved_gif_bytes(&other.id, false).is_err());

    // chat.gifs released: a saved GIF is refused too.
    alice.set_chat_feature(&g, "chat.gifs", false, None).unwrap();
    assert!(matches!(alice.send_saved_gif(&g, &saved[0].id), Err(Error::Feature(c)) if c == "LOCKED_BY_CHAT"));
}
