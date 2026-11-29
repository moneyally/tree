//! Group invite links (PROTOCOL.md 8.7, `chat.invite_link`).
//!
//! An admin device makes a link `tree://join/<secret>` (16 random bytes,
//! base64url) with an expiry and a use limit and registers only the hash
//! of the secret with the server. It keeps which group the link is for. A
//! device that opens the link sends the secret; the server queues a join
//! request for the owner's device, which on its next sync adds the
//! requester through the normal MLS path if the link is still valid, the
//! group still allows links (`chat.invite_link` applied by its admins) and
//! this device is still an admin.
//!
//! Version 2 links (F-025) are `tree://join/<b64url(0x02 || secret(16) ||
//! owner member id(32) || owner account id)>`: the joiner learns the owner
//! from the link itself (out of band), not from the server, sends the
//! server a proof derived from the secret instead of the secret, and seals
//! its nonce to the owner (`tree_core::invite`). Version 1 links (the bare
//! 16-byte secret) still work, but their owner is only the server's word:
//! the group then arrives as a request.
//!
//! With `chat.join_approval` applied (APP_PROTOCOL.md 9.6), the request is
//! not carried out at once: it waits on the link owner's device as a join
//! request ([`Session::join_requests`], [`Event::JoinRequest`]) until the
//! admin approves it (the requester is then added as above) or declines it.
//! Join requests live only on the device that made the link; the server
//! sees the same request either way.

use base64::engine::general_purpose::{STANDARD, URL_SAFE_NO_PAD};
use base64::Engine;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use tree_core::MemberId;

use crate::api::InviteRequest;
use crate::messages::now;
use crate::{CommitOutcome, Error, Event, Session};

const PREFIX: &str = "tree://join/";
const LINK_V2: u8 = 2;
const FEATURE: &str = "chat.invite_link";
/// How long a "I opened this link" marker counts.
const JOIN_WINDOW: i64 = 86400;

/// "The user opened this link of `owner` at `at`" (`linkjoin/<nonce hex>`).
#[derive(Serialize, Deserialize)]
struct LinkJoin {
    owner: String,
    at: i64,
    /// The owner's member id (hex), from a version 2 link.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    member: Option<String>,
    /// The owner came from the link itself (version 2), not from the server.
    #[serde(default)]
    verified: bool,
}

/// What a roster's link field means for this device (see
/// [`Session::take_link_join`]).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum LinkConsent {
    /// Not an answer to a link this device opened.
    None,
    /// The answer to a version 2 link this device opened: the adder is the
    /// device the link named, and the roster names the sealed nonce.
    Verified,
    /// The user opened a version 1 link of this account; the owner was only
    /// the server's word, so the group goes to the request inbox.
    Unverified,
}

/// A parsed invite link.
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum ParsedLink {
    V1 { token: [u8; 16] },
    V2 { token: [u8; 16], member: MemberId, owner: String },
}

/// A join request waiting for an admin (`chat.join_approval`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct JoinRequest {
    pub account: String,
    /// The joiner's nonce (hex), if its client sent one.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub nonce: Option<String>,
    /// When this device received it.
    pub at: i64,
    /// The link it came through (hash hex), for the link's request count.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub link: Option<String>,
}

/// Someone who joined through a link (reference `InviteLinkBottomSheet` "Joined").
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct JoinedVia {
    pub account: String,
    pub at: i64,
}

/// Joiners kept per link.
pub const MAX_JOINED: usize = 100;

fn join_key(gid: &[u8], account: &str) -> String {
    format!("joinreq/{}/{account}", hex::encode(gid))
}

/// Join requests are dropped after this long.
const JOIN_REQUEST_TTL: i64 = 30 * 86400;

/// A link this device made.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct InviteLink {
    pub group: String,
    pub expires_at: i64,
    pub max_uses: u32,
    /// A name only this device's admin sees (reference "Link name").
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    /// The link itself, kept in this device's encrypted database to copy again.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub link: Option<String>,
    #[serde(default)]
    pub created_at: i64,
    /// Requests through this link wait for an admin ("Approve New
    /// Members", LinkEditActivity), whatever `chat.join_approval` says.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub approve: bool,
    /// How many joined through it, and who (the last [`MAX_JOINED`]).
    #[serde(default)]
    pub uses: u32,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub joined: Vec<JoinedVia>,
    /// Revoked (kept in the "Revoked Links" list until deleted).
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub revoked: bool,
    /// The group's main link ("Invite Link" at the top, PrimaryLinkHelp).
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub primary: bool,
    /// What the server registered: an edit may tighten the limits on this
    /// device, never loosen them past these.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub server_expires_at: Option<i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub server_max_uses: Option<u32>,
}

impl InviteLink {
    /// Still lets people in at `t`.
    pub fn usable(&self, t: i64) -> bool {
        !self.revoked && self.expires_at > t && self.uses < self.max_uses
    }
}

pub(crate) fn token_hash(token: &[u8]) -> [u8; 32] {
    let mut h = Sha256::new();
    h.update(b"tree/invite/v1");
    h.update(token);
    h.finalize().into()
}

fn key(hash: &[u8]) -> String {
    format!("invite/{}", hex::encode(hash))
}

fn invite_key_key(hash: &[u8]) -> String {
    format!("invitekey/{}", hex::encode(hash))
}

pub(crate) fn parse_link(link: &str) -> Result<ParsedLink, Error> {
    let damaged = || Error::Usage("damaged invite link".into());
    let t = link.trim().strip_prefix(PREFIX).ok_or_else(|| Error::Usage("not a Tree invite link".into()))?;
    let b = URL_SAFE_NO_PAD.decode(t).map_err(|_| damaged())?;
    if b.len() == 16 {
        return Ok(ParsedLink::V1 { token: b.try_into().expect("16 bytes") });
    }
    // 0x02, secret, member id, then the owner's account id (1 to 64 URL-safe characters).
    if b.len() < 1 + 16 + 32 + 1 || b.len() > 1 + 16 + 32 + 64 || b[0] != LINK_V2 {
        return Err(damaged());
    }
    let owner = std::str::from_utf8(&b[49..]).map_err(|_| damaged())?;
    if !owner.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_') {
        return Err(damaged());
    }
    Ok(ParsedLink::V2 {
        token: b[1..17].try_into().expect("length checked"),
        member: MemberId(b[17..49].try_into().expect("length checked")),
        owner: owner.to_string(),
    })
}

fn encode_link(token: &[u8; 16], member: &MemberId, owner: &str) -> String {
    let mut b = vec![LINK_V2];
    b.extend_from_slice(token);
    b.extend_from_slice(member.as_bytes());
    b.extend_from_slice(owner.as_bytes());
    format!("{PREFIX}{}", URL_SAFE_NO_PAD.encode(b))
}

impl Session {
    /// Makes an invite link for a group this device administers. Applies
    /// `chat.invite_link` in the group settings if it was released.
    pub fn create_invite_link(&mut self, gid: &[u8], lifetime_secs: i64, max_uses: u32) -> Result<String, Error> {
        self.create_named_invite_link(gid, lifetime_secs, max_uses, None)
    }

    /// [`Session::create_invite_link`] with a name (at most 32 characters) shown in the link list.
    pub fn create_named_invite_link(&mut self, gid: &[u8], lifetime_secs: i64, max_uses: u32, name: Option<&str>) -> Result<String, Error> {
        if name.is_some_and(|n| n.chars().count() > 32) {
            return Err(Error::Usage("a link name is at most 32 characters".into()));
        }
        let me = self.member_id();
        if !self.group(gid)?.is_admin(&me) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        if !self.chat_feature(gid, FEATURE)?.0 {
            if let CommitOutcome::Lost = self.set_chat_feature(gid, FEATURE, true, None)? {
                return Err(Error::Usage("the group changed meanwhile; sync and try again".into()));
            }
        }
        let mut token = [0u8; 16];
        getrandom::getrandom(&mut token).expect("operating system random number generator failed");
        // Version 2: the server knows only the hash of a proof derived from
        // the secret; this device keeps the key that opens joiners' nonces.
        let h = token_hash(&tree_core::invite::proof(&token));
        let v = self.api.invite_create(&self.creds, &h, lifetime_secs, max_uses)?;
        let expires_at = v["expires_at"].as_i64().unwrap_or(now() + lifetime_secs);
        let link = encode_link(&token, &me, self.account_id());
        let rec = InviteLink {
            group: hex::encode(gid),
            expires_at,
            max_uses,
            name: name.map(|n| n.trim().to_string()).filter(|n| !n.is_empty()),
            link: Some(link.clone()),
            created_at: now(),
            approve: false,
            uses: 0,
            joined: Vec::new(),
            revoked: false,
            primary: false,
            server_expires_at: Some(expires_at),
            server_max_uses: Some(max_uses),
        };
        self.client.set_app_data(&key(&h), Some(&serde_json::to_vec(&rec).expect("JSON")))?;
        self.client.set_app_data(&invite_key_key(&h), Some(&tree_core::invite::nonce_key(&token)[..]))?;
        Ok(link)
    }

    /// Links this device made for a group: (hash hex, link record).
    pub fn invite_links(&self, gid: &[u8]) -> Result<Vec<(String, InviteLink)>, Error> {
        let mut out = Vec::new();
        for k in self.client.app_data_keys("invite/")? {
            if let Some(rec) = self.client.app_data(&k)?.and_then(|v| serde_json::from_slice::<InviteLink>(&v).ok()) {
                if rec.group == hex::encode(gid) {
                    out.push((k["invite/".len()..].to_string(), rec));
                }
            }
        }
        Ok(out)
    }

    fn own_link(&self, gid: &[u8], id: &str) -> Result<(Vec<u8>, InviteLink), Error> {
        let hash = hex::decode(id).map_err(|_| Error::Usage("bad link id".into()))?;
        let rec: Option<InviteLink> = self.client.app_data(&key(&hash))?.and_then(|v| serde_json::from_slice(&v).ok());
        match rec {
            Some(r) if r.group == hex::encode(gid) => Ok((hash, r)),
            _ => Err(Error::Usage("no such link".into())),
        }
    }

    fn put_link(&self, hash: &[u8], rec: &InviteLink) -> Result<(), Error> {
        Ok(self.client.set_app_data(&key(hash), Some(&serde_json::to_vec(rec).expect("JSON")))?)
    }

    /// Revokes one link this device made (`id`: the hash hex from
    /// [`Session::invite_links`]). It stays listed as revoked until
    /// [`Session::delete_revoked_links`].
    pub fn revoke_invite_link(&mut self, gid: &[u8], id: &str) -> Result<(), Error> {
        let (hash, mut rec) = self.own_link(gid, id)?;
        self.api.invite_revoke(&self.creds, &hash)?;
        self.client.set_app_data(&invite_key_key(&hash), None)?;
        rec.revoked = true;
        rec.primary = false;
        self.put_link(&hash, &rec)?;
        let me = self.member_id();
        self.log_admin(gid, &me, "link_edit", None, Some(format!("revoked {}", rec.name.clone().unwrap_or_default())))
    }

    /// Edits a link this device made (LinkEditActivity "Save"): its name,
    /// whether joins wait for approval, and its limits — tightened on this
    /// device (the server keeps the limits it registered, the outer bound).
    pub fn edit_invite_link(&mut self, gid: &[u8], id: &str, name: Option<&str>, expires_at: i64, max_uses: u32, approve: bool) -> Result<(), Error> {
        if name.is_some_and(|n| n.chars().count() > 32) {
            return Err(Error::Usage("a link name is at most 32 characters".into()));
        }
        let (hash, mut rec) = self.own_link(gid, id)?;
        if rec.revoked {
            return Err(Error::Usage("the link is revoked".into()));
        }
        let (se, su) = (rec.server_expires_at.unwrap_or(rec.expires_at), rec.server_max_uses.unwrap_or(rec.max_uses));
        if expires_at > se || max_uses > su {
            return Err(Error::Usage("a link's limits can only be tightened; make a new link for more".into()));
        }
        rec.name = name.map(|n| n.trim().to_string()).filter(|n| !n.is_empty());
        rec.expires_at = expires_at;
        rec.max_uses = max_uses.max(1);
        rec.approve = approve;
        self.put_link(&hash, &rec)?;
        let me = self.member_id();
        self.log_admin(gid, &me, "link_edit", None, rec.name.clone())
    }

    /// Deletes the revoked links from the list ("Delete All Revoked Links").
    pub fn delete_revoked_links(&mut self, gid: &[u8]) -> Result<(), Error> {
        for (h, r) in self.invite_links(gid)? {
            if r.revoked {
                let hash = hex::decode(&h).map_err(|_| Error::Protocol("bad invite key".into()))?;
                self.client.set_app_data(&key(&hash), None)?;
            }
        }
        Ok(())
    }

    /// The group's main link from this device: the one marked primary and
    /// still usable, or a new one (30 days, the server's longest, and no
    /// use limit). A primary link cannot be permanent: the server keeps a
    /// link at most 30 days (⛔ vs. the reference's permanent link).
    pub fn primary_invite_link(&mut self, gid: &[u8]) -> Result<(String, InviteLink), Error> {
        let t = now();
        if let Some(found) = self.invite_links(gid)?.into_iter().find(|(_, r)| r.primary && r.usable(t)) {
            return Ok(found);
        }
        self.new_primary(gid)
    }

    /// Revokes the main link and makes a new one (reference "Revoke Link" on the primary link).
    pub fn replace_primary_invite_link(&mut self, gid: &[u8]) -> Result<(String, InviteLink), Error> {
        for (h, r) in self.invite_links(gid)? {
            if r.primary && !r.revoked {
                self.revoke_invite_link(gid, &h)?;
            }
        }
        self.new_primary(gid)
    }

    fn new_primary(&mut self, gid: &[u8]) -> Result<(String, InviteLink), Error> {
        let link = self.create_named_invite_link(gid, 30 * 86400, 10_000, None)?;
        let (h, mut r) = self
            .invite_links(gid)?
            .into_iter()
            .find(|(_, r)| r.link.as_deref() == Some(link.as_str()))
            .ok_or_else(|| Error::Protocol("new link not stored".into()))?;
        r.primary = true;
        let hash = hex::decode(&h).map_err(|_| Error::Protocol("bad invite key".into()))?;
        self.put_link(&hash, &r)?;
        Ok((h, r))
    }

    /// Revokes every link this device made for the group, and releases
    /// `chat.invite_link` for the group (admins only), which stops links
    /// other admins made as well.
    pub fn revoke_invite_links(&mut self, gid: &[u8]) -> Result<(), Error> {
        for (h, r) in self.invite_links(gid)? {
            if r.revoked {
                continue;
            }
            let hash = hex::decode(&h).map_err(|_| Error::Protocol("bad invite key".into()))?;
            self.api.invite_revoke(&self.creds, &hash)?;
            self.client.set_app_data(&key(&hash), None)?;
            self.client.set_app_data(&invite_key_key(&hash), None)?;
        }
        if self.chat_feature(gid, FEATURE)?.0 {
            self.set_chat_feature(gid, FEATURE, false, None)?;
        }
        Ok(())
    }

    /// Uses an invite link. The link's owner adds this account when its
    /// device next syncs; for a version 2 link the group then arrives as
    /// accepted (the user asked to join), for a version 1 link as a request.
    /// Returns the owner's account id. Fails if the server names another
    /// owner than the link does (F-025).
    pub fn join_invite_link(&mut self, link: &str) -> Result<String, Error> {
        let mut nonce = [0u8; 16];
        getrandom::getrandom(&mut nonce).expect("operating system random number generator failed");
        let (owner, mark) = match parse_link(link)? {
            ParsedLink::V2 { token, member, owner } => {
                // The owner's account and device come from the link (out of
                // band). The nonce is sealed to whoever holds the link's
                // secret; the server relays it to the owner's device without
                // reading it. A roster naming it, sent by the device the link
                // names, is the answer to exactly this request (F-018, F-025).
                let sealed = tree_core::invite::seal_nonce(&token, self.account_id(), &nonce);
                let proof = tree_core::invite::proof(&token);
                let said = self.api.invite_join(&self.creds, &STANDARD.encode(proof), Some(&sealed))?;
                if said != owner {
                    return Err(Error::Protocol("the server named another owner than the invite link: not joined".into()));
                }
                let mark = LinkJoin { owner: owner.clone(), at: now(), member: Some(member.to_hex()), verified: true };
                (owner, mark)
            }
            ParsedLink::V1 { token } => {
                // An old link: the owner is the server's word, the request
                // carries no nonce, and the group arrives as a request.
                let owner = self.api.invite_join(&self.creds, &STANDARD.encode(token), None)?;
                let mark = LinkJoin { owner: owner.clone(), at: now(), member: None, verified: false };
                (owner, mark)
            }
        };
        self.client.set_app_data(&format!("linkjoin/{}", hex::encode(nonce)), Some(&serde_json::to_vec(&mark).expect("JSON")))?;
        Ok(owner)
    }

    /// Whether a group added by `from` (claiming `account`) answers a link
    /// this device opened (each marker counts once, for a day):
    /// [`LinkConsent::Verified`] if `link` is the nonce (hex) sent with a
    /// version 2 request whose link named `account` and the device `from`;
    /// [`LinkConsent::Unverified`] if the user opened a version 1 link whose
    /// owner the server said was `account`.
    pub(crate) fn take_link_join(&mut self, account: &str, from: &MemberId, link: Option<&str>) -> Result<LinkConsent, Error> {
        let read = |s: &Self, k: &str| -> Result<Option<LinkJoin>, Error> {
            Ok(s.client.app_data(k)?.and_then(|v| serde_json::from_slice::<LinkJoin>(&v).ok()))
        };
        if let Some(h) = link.filter(|h| h.len() == 32 && h.bytes().all(|b| b.is_ascii_hexdigit())) {
            let k = format!("linkjoin/{h}");
            if let Some(mark) = read(self, &k)? {
                if mark.verified && mark.owner == account && mark.member.as_deref() == Some(from.to_hex().as_str()) {
                    self.client.set_app_data(&k, None)?;
                    return Ok(if now() - mark.at <= JOIN_WINDOW { LinkConsent::Verified } else { LinkConsent::None });
                }
            }
        }
        for k in self.client.app_data_keys("linkjoin/")? {
            if let Some(mark) = read(self, &k)? {
                if !mark.verified && mark.owner == account && now() - mark.at <= JOIN_WINDOW {
                    self.client.set_app_data(&k, None)?;
                    return Ok(LinkConsent::Unverified);
                }
            }
        }
        Ok(LinkConsent::None)
    }

    fn handle_invite_request(&mut self, req: &InviteRequest, events: &mut Vec<Event>) -> Result<(), Error> {
        let (hash, account) = (&req.hash[..], req.account.as_str());
        let k = key(hash);
        let Some(mut rec) = self.client.app_data(&k)?.and_then(|v| serde_json::from_slice::<InviteLink>(&v).ok()) else {
            return Ok(()); // revoked here, or made by another device
        };
        let gid = hex::decode(&rec.group).map_err(|_| Error::Protocol("bad invite record".into()))?;
        let refuse = |events: &mut Vec<Event>, why: &str| events.push(Event::Dropped { reason: format!("invite link request from {account}: {why}") });
        if self.group(&gid).is_err() {
            self.client.set_app_data(&k, None)?;
            refuse(events, "the group is gone");
            return Ok(());
        }
        // The limits as edited on this device (tighter than the server's).
        if !rec.usable(now()) {
            refuse(events, "the link is revoked, expired or used up");
            return Ok(());
        }
        let me = self.member_id();
        if !self.group(&gid)?.is_admin(&me) || !self.chat_feature(&gid, FEATURE)?.0 {
            refuse(events, "links are no longer allowed in this group");
            return Ok(());
        }
        if self.contact(account)?.is_some_and(|c| c.blocked) {
            refuse(events, "blocked account");
            return Ok(());
        }
        // A version 2 link: open the joiner's sealed nonce (bound to its
        // account). A version 1 link: an older joiner's nonce in the clear.
        // Without one the group arrives as a request on the joiner's side.
        let nonce = match self.client.app_data(&invite_key_key(hash))? {
            Some(k) => {
                let k: [u8; 32] = k.as_slice().try_into().map_err(|_| Error::Protocol("damaged invite key".into()))?;
                req.nonce.as_deref().and_then(|n| tree_core::invite::open_nonce(&k, account, n).ok()).map(hex::encode)
            }
            None => req.nonce.as_ref().filter(|n| n.len() == 16).map(hex::encode),
        };
        if rec.approve || self.chat_feature(&gid, "chat.join_approval")?.0 {
            if account.len() > 64 {
                refuse(events, "bad account id");
                return Ok(());
            }
            // The nonce kept is the opened one (version 2) or an old
            // client's clear one; approving later sends it in the roster
            // from this device, which is the device the link names, so a
            // version 2 joiner accepts the group and a version 1 joiner
            // gets it as a request, exactly as without approval (F-025).
            let r = JoinRequest { account: account.to_string(), nonce, at: now(), link: Some(hex::encode(hash)) };
            self.app_put(&join_key(&gid, account), Some(&r))?;
            events.push(Event::JoinRequest { group: gid, account: account.to_string() });
            return Ok(());
        }
        match self.invite_via(&gid, account, nonce)? {
            (CommitOutcome::Accepted { .. }, ev) => {
                rec.uses += 1;
                rec.joined.push(JoinedVia { account: account.to_string(), at: now() });
                let extra = rec.joined.len().saturating_sub(MAX_JOINED);
                rec.joined.drain(..extra);
                self.put_link(hash, &rec)?;
                events.extend(ev);
                events.push(Event::InviteLinkUsed { group: gid, account: account.to_string() });
            }
            (CommitOutcome::Lost, _) => refuse(events, "the group changed meanwhile; ask again"),
        }
        Ok(())
    }

    /// Join requests waiting on this device for the group, oldest first
    /// (`chat.join_approval`).
    pub fn join_requests(&self, gid: &[u8]) -> Result<Vec<JoinRequest>, Error> {
        let prefix = format!("joinreq/{}/", hex::encode(gid));
        let mut out = Vec::new();
        for k in self.client.app_data_keys(&prefix)? {
            match self.app_get::<JoinRequest>(&k)? {
                Some(r) if now() - r.at <= JOIN_REQUEST_TTL => out.push(r),
                _ => self.client.set_app_data(&k, None)?,
            }
        }
        out.sort_by_key(|r| r.at);
        Ok(out)
    }

    /// An admin approves a join request: the account is added (its device
    /// accepts the group, as for any link join).
    pub fn approve_join(&mut self, gid: &[u8], account: &str) -> Result<CommitOutcome, Error> {
        let me = self.member_id();
        if !self.group(gid)?.is_admin(&me) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        if self.is_banned(gid, account)? {
            return Err(Error::Feature("BANNED".into()));
        }
        let k = join_key(gid, account);
        let r: JoinRequest = self.app_get(&k)?.ok_or_else(|| Error::Usage("no such join request".into()))?;
        let (o, _) = self.invite_via(gid, account, r.nonce.clone())?;
        if let CommitOutcome::Accepted { .. } = o {
            self.client.set_app_data(&k, None)?;
            self.log_admin(gid, &me, "join_approve", Some(account.to_string()), None)?;
            // Count the join on the link it came through.
            if let Some(h) = r.link.as_deref() {
                if let Ok((hash, mut rec)) = self.own_link(gid, h) {
                    rec.uses += 1;
                    rec.joined.push(JoinedVia { account: account.to_string(), at: now() });
                    let extra = rec.joined.len().saturating_sub(MAX_JOINED);
                    rec.joined.drain(..extra);
                    self.put_link(&hash, &rec)?;
                }
            }
        }
        Ok(o)
    }

    /// An admin declines a join request; nothing is sent.
    pub fn decline_join(&mut self, gid: &[u8], account: &str) -> Result<(), Error> {
        let me = self.member_id();
        if !self.group(gid)?.is_admin(&me) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        let k = join_key(gid, account);
        if self.client.app_data(&k)?.is_none() {
            return Err(Error::Usage("no such join request".into()));
        }
        self.client.set_app_data(&k, None)?;
        self.log_admin(gid, &me, "join_decline", Some(account.to_string()), None)
    }

    /// Handles join requests for this device's links (called by `sync`).
    pub(crate) fn handle_invite_requests(&mut self, events: &mut Vec<Event>) -> Result<(), Error> {
        if self.client.app_data_keys("invite/")?.is_empty() {
            return Ok(());
        }
        let mut done = Vec::new();
        for req in self.api.invite_requests(&self.creds)? {
            done.push(req.id.clone());
            // One bad request must not stop the others or block the ack.
            if let Err(e) = self.handle_invite_request(&req, events) {
                events.push(Event::Dropped { reason: format!("invite link request from {}: {e}", req.account) });
            }
        }
        if !done.is_empty() {
            self.api.invite_ack(&self.creds, &done)?;
        }
        // Forget links that expired.
        for k in self.client.app_data_keys("invite/")? {
            if let Some(rec) = self.client.app_data(&k)?.and_then(|v| serde_json::from_slice::<InviteLink>(&v).ok()) {
                if !rec.revoked && rec.expires_at + 7 * 86400 < now() {
                    self.client.set_app_data(&k, None)?;
                    self.client.set_app_data(&format!("invitekey/{}", &k["invite/".len()..]), None)?;
                }
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn links_parse() {
        let t = [5u8; 16];
        let link = format!("{PREFIX}{}", URL_SAFE_NO_PAD.encode(t));
        assert_eq!(parse_link(&format!(" {link}\n")).unwrap(), ParsedLink::V1 { token: t });
        assert!(parse_link("https://example.org/x").is_err());
        assert!(parse_link(&format!("{PREFIX}{}", URL_SAFE_NO_PAD.encode([1u8; 15]))).is_err());
        assert!(parse_link(&format!("{PREFIX}!!")).is_err());
        assert_eq!(hex::encode(token_hash(&t)).len(), 64);
        // Version 2 carries the owner's device and account.
        let m = MemberId([3; 32]);
        let v2 = encode_link(&t, &m, "QWxpY2UtYWNjb3VudA");
        assert_eq!(parse_link(&v2).unwrap(), ParsedLink::V2 { token: t, member: m, owner: "QWxpY2UtYWNjb3VudA".into() });
        let mut b = URL_SAFE_NO_PAD.decode(v2.strip_prefix(PREFIX).unwrap()).unwrap();
        b[0] = 3;
        assert!(parse_link(&format!("{PREFIX}{}", URL_SAFE_NO_PAD.encode(&b))).is_err(), "unknown version");
        assert!(parse_link(&encode_link(&t, &m, "bad owner!")).is_err());
        assert!(parse_link(&encode_link(&t, &m, "")).is_err());
    }
}
