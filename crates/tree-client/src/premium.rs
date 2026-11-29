//! Secretgram Premium on the device (docs/PARITY.md 14; server: tree-server
//! `premium.rs`).
//!
//! The server signs "account A is premium until T" with its premium key.
//! This device keeps its own status (`premium/own`, from
//! [`Session::refresh_premium`]) and look (`premium/look`), and sends both in
//! a `premium` payload inside MLS to every accepted chat whose members have
//! not had them yet (every sync, like profile photos). Receivers keep what
//! each member sent (`premium/<group>/<member>`) and show the look only while
//! the server's signature over the member's account and `until` checks out
//! with the server's premium key (`premium/key`, fetched once) and `until`
//! is still ahead. The look itself never reaches the server.

use base64::engine::general_purpose::STANDARD;
use base64::Engine;
use ed25519_dalek::{Signature, Verifier, VerifyingKey};
use serde::{Deserialize, Serialize};
use tree_core::MemberId;

use crate::messages::now;
use crate::payload::Payload;
use crate::{Error, Event, GroupStatus, Session};

/// Colours a premium member may pick for the name and reply quotes: the
/// reference app's seven peer colours (red, orange, violet, green, cyan, blue, pink).
pub const COLORS: u8 = 7;
/// Longest emoji (reply logo, status), in characters.
pub const MAX_EMOJI_CHARS: usize = 8;

const OWN: &str = "premium/own";
const LOOK: &str = "premium/look";
const KEY: &str = "premium/key";

/// How a premium member looks to others.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct PremiumLook {
    /// Name and reply quote colour, 0..COLORS; none: the default by id.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub color: Option<u8>,
    /// The small emoji repeated in the background of quotes of this member.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_emoji: Option<String>,
    /// The emoji next to the name, until `status_until` (none: no end).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub status_emoji: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub status_until: Option<i64>,
}

impl PremiumLook {
    fn check(&self) -> Result<(), &'static str> {
        if self.color.is_some_and(|c| c >= COLORS) {
            return Err("unknown colour");
        }
        for e in [&self.reply_emoji, &self.status_emoji].into_iter().flatten() {
            if e.is_empty() || e.chars().count() > MAX_EMOJI_CHARS {
                return Err("an emoji is 1 to 8 characters");
            }
        }
        Ok(())
    }
}

/// This account's premium as the server last said.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct PremiumStatus {
    pub until: i64,
    #[serde(default)]
    pub sig: String,
}

impl PremiumStatus {
    pub fn active(&self) -> bool {
        self.until > now() && !self.sig.is_empty()
    }
}

/// What a member sent.
#[derive(Debug, Clone, Serialize, Deserialize)]
struct Received {
    until: i64,
    sig: String,
    look: PremiumLook,
}

/// What a group was last sent (to send again only on a change or new members).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct Shared {
    until: i64,
    look: PremiumLook,
    members: Vec<String>,
}

/// "tree/premium/v1" || len(account) u32 || account || until i64, big-endian.
pub fn signed_bytes(account: &str, until: i64) -> Vec<u8> {
    let mut m = b"tree/premium/v1".to_vec();
    m.extend_from_slice(&(account.len() as u32).to_be_bytes());
    m.extend_from_slice(account.as_bytes());
    m.extend_from_slice(&until.to_be_bytes());
    m
}

fn g(gid: &[u8]) -> String {
    hex::encode(gid)
}

impl Session {
    /// Asks the server for this account's premium and keeps it; shares it
    /// with the chats at the next sync. Also fetches the server's premium key.
    pub fn refresh_premium(&mut self) -> Result<PremiumStatus, Error> {
        let v = self.api.premium_status(&self.creds)?;
        let st = PremiumStatus { until: v["until"].as_i64().unwrap_or(0), sig: v["sig"].as_str().unwrap_or("").to_string() };
        self.app_put(OWN, Some(&st))?;
        self.premium_key()?;
        Ok(st)
    }

    /// This account's premium as last refreshed.
    pub fn premium(&self) -> Result<PremiumStatus, Error> {
        Ok(self.app_get::<PremiumStatus>(OWN)?.unwrap_or_default())
    }

    /// The look this device shows while premium.
    pub fn premium_look(&self) -> Result<PremiumLook, Error> {
        Ok(self.app_get::<PremiumLook>(LOOK)?.unwrap_or_default())
    }

    /// Sets the look (premium only) and shares it now.
    pub fn set_premium_look(&mut self, look: PremiumLook) -> Result<(), Error> {
        if !self.premium()?.active() {
            return Err(Error::Usage("this needs Secretgram Premium".into()));
        }
        look.check().map_err(|e| Error::Usage(e.into()))?;
        self.app_put(LOOK, Some(&look))?;
        self.share_premium()
    }

    fn premium_key(&self) -> Result<VerifyingKey, Error> {
        let b64 = match self.app_get::<String>(KEY)? {
            Some(k) => k,
            None => {
                let k = self.api.premium_key()?;
                self.app_put(KEY, Some(&k))?;
                k
            }
        };
        let bytes: [u8; 32] = STANDARD.decode(&b64).ok().and_then(|b| b.try_into().ok()).ok_or_else(|| Error::Usage("bad premium key".into()))?;
        VerifyingKey::from_bytes(&bytes).map_err(|_| Error::Usage("bad premium key".into()))
    }

    /// Sends this device's premium (or its end) to every accepted chat whose
    /// members have not had the current one.
    pub(crate) fn share_premium(&mut self) -> Result<(), Error> {
        let st = self.premium()?;
        let (until, sig, look) = if st.active() { (st.until, st.sig.clone(), self.premium_look()?) } else { (0, String::new(), PremiumLook::default()) };
        for gid in self.group_ids()? {
            if !self.group(&gid)?.is_member() || self.group_status(&gid)? != GroupStatus::Accepted || self.other_devices(&gid)?.is_empty() {
                continue;
            }
            let mut members: Vec<String> = self.group(&gid)?.members().iter().map(MemberId::to_hex).collect();
            members.sort();
            let target = Shared { until, look: look.clone(), members };
            let key = format!("premiumshared/{}", g(&gid));
            let last = self.app_get::<Shared>(&key)?;
            let same = match &last {
                None => until == 0,
                Some(l) => l.until == target.until && l.look == target.look && (until == 0 || target.members.iter().all(|m| l.members.contains(m))),
            };
            if same {
                continue;
            }
            // Queued in the outbox; a refused send stays there to retry.
            let _ = self.send_payload(&gid, &Payload::Premium { until, sig: sig.clone(), look: look.clone() });
            self.app_put(&key, Some(&target))?;
        }
        Ok(())
    }

    pub(crate) fn on_premium(&mut self, gid: &[u8], from: MemberId, until: i64, sig: String, look: PremiumLook, events: &mut Vec<Event>) -> Result<(), Error> {
        let key = format!("premium/{}/{}", g(gid), from.to_hex());
        if until <= 0 {
            self.app_put::<Received>(&key, None)?;
        } else {
            if look.check().is_err() || sig.len() > 200 {
                events.push(Event::Dropped { reason: "malformed premium look".into() });
                return Ok(());
            }
            // Checked when shown (the key may not be here yet; no network now).
            self.app_put(&key, Some(&Received { until, sig, look }))?;
        }
        events.push(Event::Premium { group: gid.to_vec(), member: from });
        Ok(())
    }

    /// A member's premium look in this chat, if the server's signature
    /// checks out and it has not run out; else none (shown as everyone).
    pub fn member_premium(&mut self, gid: &[u8], member: &MemberId) -> Result<Option<PremiumLook>, Error> {
        let Some(r) = self.app_get::<Received>(&format!("premium/{}/{}", g(gid), member.to_hex()))? else { return Ok(None) };
        if r.until <= now() {
            return Ok(None);
        }
        let Some(account) = self.members(gid)?.into_iter().find(|m| &m.id == member).and_then(|m| m.account) else { return Ok(None) };
        let key = self.premium_key()?;
        let Some(sig) = STANDARD.decode(&r.sig).ok().and_then(|b| Signature::from_slice(&b).ok()) else { return Ok(None) };
        if key.verify(&signed_bytes(&account, r.until), &sig).is_err() {
            return Ok(None);
        }
        let mut look = r.look;
        if look.status_until.is_some_and(|t| t <= now()) {
            look.status_emoji = None;
            look.status_until = None;
        }
        Ok(Some(look))
    }

    /// Test hook: sends any premium payload as is (to check that receivers
    /// refuse a signature that is not the sender's).
    #[doc(hidden)]
    pub fn send_premium_raw(&mut self, gid: &[u8], until: i64, sig: &str, look: PremiumLook) -> Result<(), Error> {
        self.send_payload(gid, &Payload::Premium { until, sig: sig.to_string(), look }).map(|_| ())
    }
}
