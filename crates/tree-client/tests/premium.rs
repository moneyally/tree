//! Secretgram Premium through a real server: the signed status, the look
//! shared inside MLS, checked by receivers, and its end.

mod common;

use common::{Env, ADMIN_TOKEN};
use tree_client::premium::PremiumLook;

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
fn premium_look_is_signed_shared_and_checked() {
    let env = Env::new("premium");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.sync(0).unwrap();

    let look = PremiumLook { color: Some(2), reply_emoji: Some("🌲".into()), status_emoji: Some("🎁".into()), status_until: None };
    // Not premium: refused.
    assert!(!alice.refresh_premium().unwrap().active());
    assert!(alice.set_premium_look(look.clone()).is_err());

    grant(&env, alice.account_id(), now() + 86400);
    assert!(alice.refresh_premium().unwrap().active());
    alice.set_premium_look(look.clone()).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.member_premium(&g, &alice.member_id()).unwrap(), Some(look.clone()));
    // Bob is not premium: nothing for him.
    assert_eq!(alice.member_premium(&g, &bob.member_id()).unwrap(), None);

    // A bad colour or emoji is refused before anything is sent.
    assert!(alice.set_premium_look(PremiumLook { color: Some(9), ..Default::default() }).is_err());
    assert!(alice.set_premium_look(PremiumLook { reply_emoji: Some("x".repeat(20)), ..Default::default() }).is_err());

    // A forged signature (Bob claims premium with Alice's) shows nothing.
    let forged = alice.premium().unwrap();
    bob.send_premium_raw(&g, forged.until, &forged.sig, look.clone()).unwrap();
    alice.sync(0).unwrap();
    assert_eq!(alice.member_premium(&g, &bob.member_id()).unwrap(), None);

    // The subscription ends: the next sync sends the end.
    grant(&env, alice.account_id(), 0);
    alice.refresh_premium().unwrap();
    alice.sync(0).unwrap();
    bob.sync(0).unwrap();
    assert_eq!(bob.member_premium(&g, &alice.member_id()).unwrap(), None);
}
