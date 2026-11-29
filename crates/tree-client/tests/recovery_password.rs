//! Two-step verification (recovery_password.rs): a recovery password added to
//! the phrase, through a real server. With it the phrase alone no longer
//! recovers; a new device learns from the server (by the phrase's lookup id)
//! that a password is needed and reads the hint, which the server cannot;
//! change and turn off need the current password; a new phrase drops it.

mod common;

use common::Env;
use tree_client::recovery_password::password_hint;
use tree_client::{Error, Session, Words};

#[test]
fn a_recovery_password_guards_the_phrase() {
    // Many new devices from one address: more than the default signup burst.
    let env = Env::with("recoverypw", |c| c.signup_burst = 100.0);
    let alice = env.device("alice");
    let (phrase, _) = alice.new_recovery_phrase(12, Words::English, None).unwrap();
    let words = phrase.words().to_string();
    assert_eq!(password_hint(&env.url, &words).unwrap(), None, "no password yet");
    assert!(alice.recovery_password().unwrap().is_none());

    // Set: password, hint (not the password itself), the phrase.
    assert!(matches!(alice.set_recovery_password(&words, None, Some("blue moon"), "blue moon"), Err(Error::Usage(c)) if c == "PASSWORD_AS_HINT"));
    let other = tree_client::Phrase::generate(12, Words::English).unwrap();
    assert!(alice.set_recovery_password(other.words(), None, Some("blue moon"), "sky").is_err(), "another phrase is refused");
    let st = alice.set_recovery_password(&words, None, Some("blue moon"), "sky at night").unwrap();
    assert!(st.active && st.pending.is_none(), "signed by the current key: immediate");
    assert_eq!(alice.recovery_password().unwrap().unwrap().hint, "sky at night");
    assert!(alice.check_recovery_password("blue moon").unwrap());
    assert!(!alice.check_recovery_password("blue mood").unwrap());
    assert!(!alice.recovery_password_due().unwrap());

    // A new device with the phrase: the hint, then the password is needed.
    assert_eq!(password_hint(&env.url, &words).unwrap().as_deref(), Some("sky at night"));
    match Session::recover(&env.profile("no-pw"), "pw", "alice", &env.url, &words, false, 8) {
        Err(Error::Server { code, .. }) => assert_eq!(code, "RECOVERY_REFUSED"),
        other => panic!("the phrase alone must not recover: {:?}", other.map(|s| s.account_id().to_string())),
    }
    assert!(Session::recover_with_password(&env.profile("wrong-pw"), "pw", "alice", &env.url, &words, Some("blue mood"), false, 8).is_err());
    let phone = Session::recover_with_password(&env.profile("phone"), "pw", "alice", &env.url, &words, Some("blue moon"), false, 8).unwrap();
    assert_eq!(phone.account_id(), alice.account_id());
    assert!(phone.check_recovery_password("blue moon").unwrap(), "the new device knows the password");

    // Change: the current password is needed for an immediate change.
    assert!(matches!(phone.set_recovery_password(&words, Some("wrong"), Some("new one"), ""), Err(Error::Usage(c)) if c == "WRONG_PHRASE_OR_PASSWORD"));
    phone.set_recovery_password(&words, Some("blue moon"), Some("new one"), "").unwrap();
    assert_eq!(password_hint(&env.url, &words).unwrap().as_deref(), Some(""));
    assert!(Session::recover_with_password(&env.profile("old-pw"), "pw", "a", &env.url, &words, Some("blue moon"), false, 8).is_err());

    // Turn off: the phrase alone recovers again; no hint is kept.
    phone.set_recovery_password(&words, Some("new one"), None, "").unwrap();
    assert_eq!(password_hint(&env.url, &words).unwrap(), None);
    assert!(phone.recovery_password().unwrap().is_none());
    let laptop = Session::recover(&env.profile("laptop"), "pw", "alice", &env.url, &words, false, 8).unwrap();
    assert_eq!(laptop.account_id(), alice.account_id());

    // A new phrase drops a password that was set (immediately, signed by the current key).
    laptop.set_recovery_password(&words, None, Some("third"), "h").unwrap();
    let (phrase2, st) = laptop.new_recovery_phrase(12, Words::English, None).unwrap();
    assert!(st.pending.is_some(), "without the current key a new phrase waits 7 days");
    assert!(laptop.recovery_password().unwrap().is_some(), "the old phrase + password still recover until then");
    assert_eq!(password_hint(&env.url, phrase2.words()).unwrap(), None);
}
