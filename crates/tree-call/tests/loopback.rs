//! Two simulated peers on this machine: signalling handed across directly
//! (in the app it goes through MLS), ICE over UDP on 127.0.0.1, DTLS-SRTP,
//! SFrame-encrypted Opus and H.264 — audio and video arrive and decode, and
//! a peer with another call key gets nothing.

use std::time::{Duration, Instant};

use tree_call::codec::{test_pattern, FRAME};
use tree_call::{CallMedia, LinkConfig, MediaEvent};

fn cfg(video: bool) -> LinkConfig {
    LinkConfig { bind: "127.0.0.1".parse().unwrap(), video, gather: Duration::from_millis(50), ..Default::default() }
}

fn tone(i: usize) -> Vec<i16> {
    (0..FRAME).map(|n| (((i * FRAME + n) as f32 * 440.0 * 2.0 * std::f32::consts::PI / 48000.0).sin() * 9000.0) as i16).collect()
}

/// Passes signals between the two until both links are up.
fn connect(a: &CallMedia, b: &CallMedia) {
    a.add_peer("b", true).unwrap();
    let start = Instant::now();
    while !(a.connected("b") && b.connected("a")) {
        assert!(start.elapsed() < Duration::from_secs(10), "no connection");
        for e in a.poll() {
            if let MediaEvent::Signal { kind, data, .. } = e {
                b.signal("a", &kind, &data).unwrap();
            }
        }
        for e in b.poll() {
            if let MediaEvent::Signal { kind, data, .. } = e {
                a.signal("b", &kind, &data).unwrap();
            }
        }
        std::thread::sleep(Duration::from_millis(5));
    }
}

#[test]
fn audio_and_video_flow_encrypted() {
    let key = [42u8; 32];
    let a = CallMedia::new(3, &key, 0, cfg(true)).unwrap();
    let b = CallMedia::new(3, &key, 1, cfg(true)).unwrap();
    connect(&a, &b);

    // b records the call on its device (a WAV file).
    let rec = std::env::temp_dir().join(format!("tree-call-rec-{}.wav", std::process::id()));
    b.start_recording(rec.to_str().unwrap()).unwrap();
    // 1 s of a 440 Hz tone from a to b.
    let mut energy = 0f64;
    let mut got = 0;
    for i in 0..50 {
        a.push_audio(&tone(i)).unwrap();
        std::thread::sleep(Duration::from_millis(20));
        b.poll();
        a.poll();
        let out = b.pull_audio();
        assert_eq!(out.len(), FRAME);
        let e: f64 = out.iter().map(|s| (*s as f64).powi(2)).sum::<f64>() / FRAME as f64;
        if e > 1e5 {
            got += 1;
        }
        energy += e;
    }
    assert!(got > 25, "most frames carry the tone ({got}, energy {energy})");
    let (ok, bad) = b.stats();
    assert!(ok > 25 && bad == 0, "{ok} {bad}");
    let n = b.stop_recording().unwrap();
    assert_eq!(n, 50 * FRAME as u32);
    let wav = std::fs::read(&rec).unwrap();
    assert_eq!(&wav[..4], b"RIFF");
    assert_eq!(wav.len(), 44 + 50 * FRAME * 2);
    assert!(wav[44..].chunks(2).any(|c| i16::from_le_bytes([c[0], c[1]]).abs() > 3000), "the tone is in the recording");
    let _ = std::fs::remove_file(&rec);

    // Video: the fake camera's colour bars arrive as a picture.
    for t in 0..30 {
        a.push_video(&test_pattern(160, 120, t)).unwrap();
        std::thread::sleep(Duration::from_millis(33));
        b.poll();
        a.poll();
        if b.picture(0).is_some() {
            break;
        }
    }
    let p = b.picture(0).expect("a decoded picture from member 0");
    assert_eq!((p.width, p.height), (160, 120));

    // Muted: nothing more is sent.
    a.set_mic(false);
    let before = b.stats().0;
    for i in 0..10 {
        a.push_audio(&tone(i)).unwrap();
        std::thread::sleep(Duration::from_millis(20));
        b.poll();
    }
    assert!(b.stats().0 <= before + 1);
}

#[test]
fn a_different_call_key_hears_nothing() {
    let a = CallMedia::new(3, &[1u8; 32], 0, cfg(false)).unwrap();
    let b = CallMedia::new(3, &[2u8; 32], 1, cfg(false)).unwrap();
    connect(&a, &b);
    for i in 0..20 {
        a.push_audio(&tone(i)).unwrap();
        std::thread::sleep(Duration::from_millis(20));
        b.poll();
    }
    let (ok, bad) = b.stats();
    assert_eq!(ok, 0);
    assert!(bad > 10, "frames arrive but do not decrypt ({bad})");
    assert!(b.pull_audio().iter().all(|s| *s == 0));
}

#[test]
fn relay_only_without_a_relay_fails() {
    let a = CallMedia::new(3, &[1u8; 32], 0, LinkConfig { relay_only: true, ..cfg(false) }).unwrap();
    a.add_peer("b", true).unwrap();
    let start = Instant::now();
    loop {
        let ev = a.poll();
        if ev.iter().any(|e| matches!(e, MediaEvent::Failed { .. })) {
            break;
        }
        assert!(!ev.iter().any(|e| matches!(e, MediaEvent::Signal { .. })), "no address may leak");
        assert!(start.elapsed() < Duration::from_secs(5));
        std::thread::sleep(Duration::from_millis(10));
    }
}

/// Big group calls: three participants through the relay (`tree-sfu`),
/// which forwards frames it cannot read.
#[test]
fn three_participants_through_the_relay() {
    let sfu = tree_sfu::Sfu::start("127.0.0.1:0".parse().unwrap(), None, b"relay test secret").unwrap();
    let room = "room-abc";
    let key = [9u8; 32];
    let cfg = LinkConfig { sfu: true, ..cfg(true) };
    let ps: Vec<CallMedia> = (0..3).map(|i| CallMedia::new(4, &key, i, cfg.clone()).unwrap()).collect();
    for p in &ps {
        p.add_peer("sfu", true).unwrap();
    }
    let start = Instant::now();
    while !ps.iter().all(|p| p.connected("sfu")) {
        assert!(start.elapsed() < Duration::from_secs(10), "no relay connection");
        for p in &ps {
            for e in p.poll() {
                if let MediaEvent::Signal { kind, data, .. } = e {
                    if kind == "offer" {
                        let token = tree_sfu::issue_token(b"relay test secret", room, 4_000_000_000);
                        let answer = sfu.join(room, &token, &data).unwrap();
                        p.signal("sfu", "answer", &answer).unwrap();
                    }
                }
            }
        }
        std::thread::sleep(Duration::from_millis(5));
    }
    assert_eq!(sfu.rooms().get(room).copied(), Some(3));
    // A wrong token is refused.
    assert!(sfu.join(room, "1:2:3", "v=0").is_err());
    // Everyone hears everyone else.
    std::thread::sleep(Duration::from_millis(300));
    for i in 0..30 {
        for p in &ps {
            p.push_audio(&tone(i)).unwrap();
        }
        std::thread::sleep(Duration::from_millis(20));
        for p in &ps {
            p.poll();
            p.pull_audio();
        }
    }
    for (i, p) in ps.iter().enumerate() {
        let (ok, bad) = p.stats();
        assert!(ok > 30 && bad == 0, "participant {i}: {ok} frames from the two others, {bad} refused");
    }
    // Video through the relay too.
    for t in 0..40 {
        ps[0].push_video(&test_pattern(160, 120, t)).unwrap();
        std::thread::sleep(Duration::from_millis(33));
        for p in &ps {
            p.poll();
        }
        if ps[1].picture(0).is_some() && ps[2].picture(0).is_some() {
            break;
        }
    }
    assert!(ps[1].picture(0).is_some() && ps[2].picture(0).is_some());
}
