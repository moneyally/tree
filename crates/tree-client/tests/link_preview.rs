//! Link previews made by the sender's device (`link_preview.rs`): the
//! sender fetches the page itself (a fake site here), sends title,
//! description, site name and the picture (an encrypted blob) inside the
//! encrypted text with "above" / "small"; the receiver gets the picture from
//! the Tree server and never contacts the site; the setting stops fetching.

mod common;

use std::io::{BufRead, BufReader, Write};
use std::net::TcpListener;
use std::sync::{Arc, Mutex};

use common::Env;
use tree_client::link_preview::FetchedLink;
use tree_client::payload::LinkPreview;
use tree_client::{Event, TextOptions};

const PNG: &[u8] = b"\x89PNG\r\n\x1a\nfake picture of the page";

/// Paths the fake site was asked for, with their header lines.
type Seen = Arc<Mutex<Vec<(String, Vec<String>)>>>;

fn site() -> (String, Seen) {
    let l = TcpListener::bind("127.0.0.1:0").unwrap();
    let base = format!("http://{}", l.local_addr().unwrap());
    let seen: Seen = Arc::default();
    let s = seen.clone();
    std::thread::spawn(move || {
        for conn in l.incoming() {
            let Ok(mut conn) = conn else { continue };
            let mut r = BufReader::new(conn.try_clone().unwrap());
            let mut line = String::new();
            r.read_line(&mut line).unwrap();
            let path = line.split_whitespace().nth(1).unwrap_or("").to_string();
            let mut headers = Vec::new();
            loop {
                let mut h = String::new();
                r.read_line(&mut h).unwrap();
                if h.trim().is_empty() {
                    break;
                }
                headers.push(h.trim().to_ascii_lowercase());
            }
            s.lock().unwrap().push((path.clone(), headers));
            let (status, ctype, body): (&str, &str, Vec<u8>) = match path.as_str() {
                "/article" => ("200 OK", "text/html; charset=utf-8", br#"<html><head><title>ignored</title>
                    <meta property="og:site_name" content="Example News">
                    <meta property="og:title" content="Trees &amp; forests">
                    <meta property="og:description" content="Why trees matter.">
                    <meta property="og:image" content="/pic.png"></head><body>..</body></html>"#.to_vec()),
                "/pic.png" => ("200 OK", "image/png", PNG.to_vec()),
                "/moved" => ("301 Moved Permanently", "text/plain", Vec::new()),
                "/empty" => ("200 OK", "text/html", b"<html><body>nothing</body></html>".to_vec()),
                _ => ("404 Not Found", "text/plain", Vec::new()),
            };
            let extra = if path == "/moved" { "Location: /article\r\n" } else { "" };
            let head = format!("HTTP/1.1 {status}\r\nContent-Type: {ctype}\r\n{extra}Content-Length: {}\r\nConnection: close\r\n\r\n", body.len());
            let _ = conn.write_all(head.as_bytes());
            let _ = conn.write_all(&body);
        }
    });
    (base, seen)
}

#[test]
fn sender_made_previews_with_pictures() {
    let (base, seen) = site();
    let env = Env::new("linkpreview");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();

    // The sender's device reads the page (after a redirect) and its picture.
    let url = format!("{base}/moved");
    let f: FetchedLink = alice.fetch_link_preview(&url).unwrap().expect("a preview");
    assert_eq!(f.title, "Trees & forests");
    assert_eq!(f.description.as_deref(), Some("Why trees matter."));
    assert_eq!(f.site.as_deref(), Some("Example News"));
    assert_eq!(f.image.as_ref().map(|(b, m)| (b.as_slice(), m.as_str())), Some((PNG, "image/png")));
    assert!(alice.fetch_link_preview(&format!("{base}/empty")).unwrap().is_none(), "nothing to show");
    assert!(alice.fetch_link_preview("file:///etc/passwd").is_err());
    // No Tree credentials ever go to the site.
    assert!(seen.lock().unwrap().iter().all(|(_, h)| h.iter().all(|l| !l.starts_with("x-tree"))));

    // The picture goes up as an encrypted blob; the preview inside the encrypted text.
    let (bytes, mime) = f.image.clone().unwrap();
    let img = alice.attach_preview_image(&bytes, &mime, 640, 360).unwrap();
    assert!(alice.attach_preview_image(b"<svg/>", "image/svg+xml", 1, 1).is_err(), "pictures only, by their bytes");
    let p = LinkPreview { url: url.clone(), title: f.title.clone(), description: f.description.clone(), site: f.site.clone(), img: Some(img.clone()), above: true, small: true };
    let text = format!("read this {url}");
    alice.send_text_with(&g, &text, &TextOptions { preview: Some(p.clone()), ..Default::default() }).unwrap();
    let before = seen.lock().unwrap().len();
    let ev = bob.sync(0).unwrap();
    let got = ev.iter().find_map(|e| match e { Event::Text { preview, .. } => preview.clone(), _ => None }).expect("bob got the preview");
    assert_eq!(got, p);
    // The receiver's picture comes from the Tree server, checked; the site hears nothing.
    assert_eq!(bob.preview_image(got.img.as_ref().unwrap()).unwrap().as_slice(), PNG);
    assert_eq!(seen.lock().unwrap().len(), before, "receivers never fetch the page");
    // Stored with the message (both sides), for the bubble.
    let mine = alice.history(&g, 10).unwrap().into_iter().rev().find(|m| m.kind == "text").unwrap();
    assert_eq!(tree_client::link_preview::stored_preview(&mine), Some(p.clone()));
    let theirs = bob.history(&g, 10).unwrap().into_iter().rev().find(|m| m.kind == "text").unwrap();
    assert_eq!(tree_client::link_preview::stored_preview(&theirs), Some(p.clone()));

    // A picture that lies about its type is refused by the receiver.
    let mut liar = p.clone();
    liar.img.as_mut().unwrap().mime = "image/jpeg".into();
    assert!(bob.preview_image(liar.img.as_ref().unwrap()).is_err());

    // With the setting off the device fetches nothing.
    alice.release_feature("user.link_preview").unwrap();
    let n = seen.lock().unwrap().len();
    assert!(alice.fetch_link_preview(&format!("{base}/article")).unwrap().is_none());
    assert_eq!(seen.lock().unwrap().len(), n);
}
