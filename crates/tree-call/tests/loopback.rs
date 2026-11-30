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
