//! Chat wallpapers (docs/WALLPAPER_PREMIUM_SPEC.md A.8): for me on this
//! device; for both sides of a 1:1 chat only with premium, end-to-end
//! encrypted, shown on the other side only while the sender's premium holds.

mod common;

use common::{Env, ADMIN_TOKEN};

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

#[test]
fn for_me_and_for_both_sides() {
    let env = Env::new("wallpaper");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();

    // For me: only on this device.
    alice.set_chat_wallpaper(&g, "c;dbddbb,6ba587,d5d88d,88b884;45;1;34;0;0", None, false).unwrap();
    assert!(alice.chat_wallpaper(&g).unwrap().is_some());
    bob.sync(0).unwrap();
    assert!(bob.chat_wallpaper(&g).unwrap().is_none());

    // For both: premium only.
    let err = alice.set_chat_wallpaper(&g, "c;8dc0eb;45;0;0;0;0", None, true).unwrap_err();
    assert!(format!("{err:?}").contains("PREMIUM_REQUIRED"), "{err:?}");
    grant(&env, alice.account_id(), now() + 86400);
    alice.refresh_premium().unwrap();
    alice.sync(0).unwrap(); // shares the premium status
    let photo = vec![7u8; 5000];
    alice.set_chat_wallpaper(&g, "p;;0;0;0;1;0", Some(&photo), true).unwrap();
    bob.sync(0).unwrap();
    let w = bob.chat_wallpaper(&g).unwrap().expect("applied for both");
    assert_eq!((w.spec.as_str(), w.for_both, w.by_peer.is_some()), ("p;;0;0;0;1;0", true, true));
    assert_eq!(bob.chat_wallpaper_photo(&g).unwrap(), Some(photo));

    // The sender's premium ends: no longer shown on the other side.
    grant(&env, alice.account_id(), 0);
    alice.refresh_premium().unwrap();
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.chat_wallpaper(&g).unwrap().is_none());

    // Removing clears it on the other side; bob's own choice stays his.
    grant(&env, alice.account_id(), now() + 86400);
    alice.refresh_premium().unwrap();
    alice.sync(0).unwrap();
    alice.set_chat_wallpaper(&g, "c;ffc3b2;45;0;0;0;0", None, true).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.chat_wallpaper(&g).unwrap().is_some());
    alice.set_chat_wallpaper(&g, "", None, false).unwrap();
    bob.sync(0).unwrap();
    assert!(bob.chat_wallpaper(&g).unwrap().is_none());
    bob.set_chat_wallpaper(&g, "c;000000;45;0;0;0;0", None, false).unwrap();
    alice.set_chat_wallpaper(&g, "", None, false).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.chat_wallpaper(&g).unwrap().unwrap().spec, "c;000000;45;0;0;0;0");

    // Not for groups.
    let mut carol = env.device("carol");
    carol.confirm_contact(alice.account_id()).unwrap();
    alice.invite(&g, carol.account_id()).unwrap();
    assert!(alice.set_chat_wallpaper(&g, "c;8dc0eb;45;0;0;0;0", None, true).is_err());
}
